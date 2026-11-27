#!/usr/bin/env python3
"""Keep M01N lamps connected (they switch off after about a minute without a connection)
and accept commands while holding them.

    uv run --with bleak tools/m01n_hold.py [--fifo /tmp/m01n.cmd]

Commands, one per line, written to the FIFO (echo "on" > /tmp/m01n.cmd):
    status | on | off | warm N | cool N | strobe FLASH DARK | strobe-off
    sync-strobe FLASH DARK SECONDS        (app-clocked, all lamps together)
    only MAC[,MAC]  /  all               (restrict the following commands)
"""

import argparse
import asyncio
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from m01n import CHAR, NAME_MARKER, Parser, describe, frame, index_for  # noqa: E402

from bleak import BleakClient, BleakScanner  # noqa: E402

clients: dict[str, BleakClient] = {}
selected: set[str] | None = None


def log(msg):
    print(time.strftime("%H:%M:%S"), msg, flush=True)


async def hold(address: str, name: str) -> bool:
    """Connect (no scan may run meanwhile); then keep polling in the background."""
    try:
        c = BleakClient(address, disconnected_callback=lambda _: log(f"{name} disconnected"))
        await c.connect(timeout=20)
        parser = Parser()

        def on_notify(_, data):
            for cmd, p in parser.feed(bytes(data)):
                if cmd not in (0x02, 0x03):  # skip level echoes
                    log(f"{name} <- {describe(cmd, p)}")

        await c.start_notify(CHAR, on_notify)
        await c.write_gatt_char(CHAR, frame(0, b"\xf1"), response=False)
        await asyncio.sleep(0.3)
        await c.write_gatt_char(CHAR, frame(7), response=False)
        clients[address] = c
        log(f"{name} ({address}) connected and held")
        asyncio.create_task(poll(address, name, c))
        return True
    except Exception as e:  # noqa: BLE001
        log(f"{name}: {type(e).__name__}: {e}")
        return False


async def poll(address, name, c):
    try:
        while c.is_connected:
            await asyncio.sleep(8)
            if c.is_connected:
                await c.write_gatt_char(CHAR, frame(7), response=False)
    except Exception as e:  # noqa: BLE001
        log(f"{name} poll: {e}")
    finally:
        clients.pop(address, None)


async def scanner_loop(expect: int):
    """Scan only while lamps are missing, then stop scanning and connect one after the other."""
    while True:
        if len(clients) >= expect:
            await asyncio.sleep(2)
            continue
        found = {}

        def seen(dev, adv):
            name = adv.local_name or dev.name or ""
            if NAME_MARKER in name.upper() and dev.address not in clients:
                found[dev.address] = name

        scanner = BleakScanner(seen)
        await scanner.start()
        t_end = time.monotonic() + 12
        while time.monotonic() < t_end and len(found) + len(clients) < expect:
            await asyncio.sleep(0.5)
        await scanner.stop()
        for addr, name in found.items():
            log(f"found {name}, connecting")
            await hold(addr, name)


def targets():
    return [c for a, c in clients.items() if selected is None or a in selected]


async def send_all(f: bytes):
    await asyncio.gather(*(c.write_gatt_char(CHAR, f, response=False) for c in targets()),
                         return_exceptions=True)


async def run_command(line: str):
    global selected
    w = line.split()
    if not w:
        return
    log(f"command: {line}")
    cmd = w[0]
    if cmd == "only":
        selected = set(w[1].upper().split(","))
    elif cmd == "all":
        selected = None
    elif cmd == "status":
        await send_all(frame(7))
    elif cmd in ("on", "off"):
        await send_all(frame(1, b"\x01" if cmd == "on" else b"\x00"))
    elif cmd in ("warm", "cool"):
        await send_all(frame(2 if cmd == "warm" else 3, bytes([max(0, min(100, int(w[1])))])))
    elif cmd == "strobe":
        await send_all(frame(8, bytes([1, index_for(float(w[1])), index_for(float(w[2]))])))
    elif cmd == "strobe-off":
        await send_all(frame(8, bytes([0, 3, 3])))
        await asyncio.sleep(0.1)
        await send_all(frame(1, b"\x01"))
    elif cmd == "sync-strobe":
        flash, dark, seconds = float(w[1]), float(w[2]), float(w[3])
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
        log("sync-strobe done")
    else:
        log(f"unknown command {cmd}")


async def fifo_loop(path: str):
    if not os.path.exists(path):
        os.mkfifo(path)
    loop = asyncio.get_running_loop()
    while True:
        lines = await loop.run_in_executor(None, lambda: open(path).read().splitlines())
        for line in lines:
            try:
                await run_command(line.strip())
            except Exception as e:  # noqa: BLE001
                log(f"command failed: {e}")


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--fifo", default="/tmp/m01n.cmd")
    ap.add_argument("--expect", type=int, default=2, help="number of lamps to hold")
    args = ap.parse_args()
    log(f"holding M01N lamps; commands via {args.fifo}")
    await asyncio.gather(scanner_loop(args.expect), fifo_loop(args.fifo))


async def release_all():
    """Close every connection; otherwise BlueZ may keep the lamps connected (and awake)."""
    await asyncio.gather(*(c.disconnect() for c in list(clients.values())), return_exceptions=True)


async def run():
    import signal
    loop = asyncio.get_running_loop()
    task = asyncio.ensure_future(main())
    for sig in (signal.SIGINT, signal.SIGTERM):
        loop.add_signal_handler(sig, task.cancel)
    try:
        await task
    except asyncio.CancelledError:
        pass
    finally:
        await release_all()
        log("released all lamps")


if __name__ == "__main__":
    asyncio.run(run())
