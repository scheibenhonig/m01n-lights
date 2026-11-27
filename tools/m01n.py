#!/usr/bin/env python3
"""Command-line control for M01N / Mirfak lamps (BLE), using bleak.

    uv run --with bleak tools/m01n.py scan
    uv run --with bleak tools/m01n.py status  MAC [MAC ...]
    uv run --with bleak tools/m01n.py on      MAC [MAC ...]
    uv run --with bleak tools/m01n.py off     MAC [MAC ...]
    uv run --with bleak tools/m01n.py warm 50 MAC [MAC ...]
    uv run --with bleak tools/m01n.py cool 50 MAC [MAC ...]
    uv run --with bleak tools/m01n.py strobe FLASH DARK MAC [MAC ...]    # times in s, lamp timer
    uv run --with bleak tools/m01n.py strobe-off MAC [MAC ...]
    uv run --with bleak tools/m01n.py sync-strobe FLASH DARK SECONDS MAC [MAC ...]  # app-clocked

Several MACs act as a group: every command goes to all of them.
Firmware update commands (B1-B5) are deliberately not offered.
"""

import asyncio
import sys
import time

CHAR = "0000ffe1-0000-1000-8000-00805f9b34fb"
NAME_MARKER = "MOIN_"
STROBE_TIMES = [0.01, 0.05, 0.1, 0.5, 1.0, 2.0, 3.0, 4.0]
POLY = 0x04C11DB7


def checksum(data: bytes) -> int:
    """Lowest byte of an STM32 CRC32 over little-endian words, last word zero-padded."""
    crc = 0xFFFFFFFF
    for i in range(0, len(data), 4):
        word = int.from_bytes(data[i:i + 4].ljust(4, b"\0"), "little")
        for bit in range(31, -1, -1):
            msb = crc >> 31
            crc = (crc << 1) & 0xFFFFFFFF
            if msb ^ ((word >> bit) & 1):
                crc ^= POLY
    return crc & 0xFF


def frame(cmd: int, payload: bytes = b"") -> bytes:
    body = bytes([cmd]) + len(payload).to_bytes(2, "big") + payload
    return b"\xaa\x55" + body + bytes([checksum(body)])


class Parser:
    """Reassembles notifications into checksum-checked frames."""

    def __init__(self):
        self.buf = b""

    def feed(self, data: bytes):
        self.buf += data
        out = []
        while True:
            i = self.buf.find(b"\xaa\x55")
            if i < 0:
                self.buf = self.buf[-1:] if self.buf.endswith(b"\xaa") else b""
                return out
            self.buf = self.buf[i:]
            if len(self.buf) < 5:
                return out
            n = int.from_bytes(self.buf[3:5], "big")
            total = 6 + n
            if n > 64:
                self.buf = self.buf[2:]
                continue
            if len(self.buf) < total:
                j = self.buf.find(b"\xaa\x55", 2)
                if 0 < j < total:  # truncated frame
                    self.buf = self.buf[j:]
                    continue
                return out
            body, crc = self.buf[2:total - 1], self.buf[total - 1]
            if checksum(body) == crc:
                out.append((body[0], body[3:]))
                self.buf = self.buf[total:]
            else:
                self.buf = self.buf[2:]


def describe(cmd: int, p: bytes) -> str:
    if cmd == 0x07 and len(p) >= 13:
        return (f"status warm={p[0]} cool={p[1]} battery={p[2]}% on={p[3]} strobe={p[6]}"
                f"({STROBE_TIMES[min(p[7], 7)]}s/{STROBE_TIMES[min(p[8], 7)]}s) charging={p[12]}")
    if cmd == 0x00 and len(p) >= 6:
        v = int.from_bytes(p[2:6], "little")
        return f"firmware {v // 1000000}.{v // 1000 % 1000}.{v % 1000}"
    return f"cmd {cmd:02x} {p.hex()}"


def index_for(seconds: float) -> int:
    return min(range(len(STROBE_TIMES)), key=lambda i: abs(STROBE_TIMES[i] - seconds))


async def scan():
    from bleak import BleakScanner
    found = await BleakScanner.discover(timeout=15)
    for d in found:
        if d.name and NAME_MARKER in d.name.upper():
            print(d.address, d.name)


async def run(addresses, frames, keep_s=1.0, sync=None):
    from bleak import BleakClient
    clients = [BleakClient(a) for a in addresses]
    for c in clients:  # BlueZ cannot set up several connections at once
        await c.connect()
    try:
        for a, c in zip(addresses, clients):
            parser = Parser()

            def on_notify(_, data, a=a, parser=parser):
                for cmd, p in parser.feed(bytes(data)):
                    print(f"{a} <- {describe(cmd, p)}")

            await c.start_notify(CHAR, on_notify)

        async def send_all(f):
            await asyncio.gather(*(c.write_gatt_char(CHAR, f, response=False) for c in clients))

        await send_all(frame(0, b"\xf1"))
        await asyncio.sleep(0.3)
        for f in frames:
            print("->", f.hex())
            await send_all(f)
            await asyncio.sleep(0.3)
        if sync:
            flash, dark, seconds = sync
            end = time.monotonic() + seconds
            t = time.monotonic()
            while time.monotonic() < end:
                await send_all(frame(1, b"\x01"))
                t += flash
                await asyncio.sleep(max(0, t - time.monotonic()))
                await send_all(frame(1, b"\x00"))
                t += dark
                await asyncio.sleep(max(0, t - time.monotonic()))
            await send_all(frame(1, b"\x01"))
        await asyncio.sleep(keep_s)
    finally:
        await asyncio.gather(*(c.disconnect() for c in clients), return_exceptions=True)


def main(argv):
    if not argv:
        print(__doc__)
        return
    cmd, rest = argv[0], argv[1:]
    if cmd == "scan":
        asyncio.run(scan())
    elif cmd == "status":
        asyncio.run(run(rest, [frame(7)]))
    elif cmd in ("on", "off"):
        asyncio.run(run(rest, [frame(1, b"\x01" if cmd == "on" else b"\x00"), frame(7)]))
    elif cmd in ("warm", "cool"):
        level = max(0, min(100, int(rest[0])))
        asyncio.run(run(rest[1:], [frame(2 if cmd == "warm" else 3, bytes([level])), frame(7)]))
    elif cmd == "strobe":
        on_i, off_i = index_for(float(rest[0])), index_for(float(rest[1]))
        asyncio.run(run(rest[2:], [frame(8, bytes([1, on_i, off_i])), frame(7)]))
    elif cmd == "strobe-off":
        asyncio.run(run(rest, [frame(8, bytes([0, 3, 3])), frame(1, b"\x01"), frame(7)]))
    elif cmd == "sync-strobe":
        flash, dark, seconds = float(rest[0]), float(rest[1]), float(rest[2])
        asyncio.run(run(rest[3:], [], sync=(flash, dark, seconds)))
    elif cmd == "selftest":
        assert frame(0, b"\xf1").hex() == "aa55000001f151"
        assert frame(8, bytes([1, 3, 3])).hex() == "aa55080003010303ac"
        p = Parser()
        assert p.feed(bytes.fromhex("aa5507000e0000")) == []
        got = p.feed(bytes.fromhex("aa5507000e000059000000000002000201000083"))
        assert len(got) == 1 and got[0][1][2] == 89
        print("ok")
    else:
        print(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
