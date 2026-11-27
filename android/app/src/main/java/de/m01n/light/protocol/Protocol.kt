package de.m01n.light.protocol

/**
 * M01N / Mirfak lamp BLE protocol (Gudsen "MOIN" lamps).
 *
 * Frame: AA 55 | cmd | len (2 bytes, big-endian) | payload | crc
 * crc = lowest byte of an STM32 hardware CRC32 (poly 0x04C11DB7, init 0xFFFFFFFF,
 * no reflection) over cmd|len|payload, read as little-endian 32-bit words,
 * the last partial word padded with zero bytes.
 *
 * See docs/PROTOCOL.md in the repository.
 */
object Protocol {
    const val SERVICE_UUID = "0000ffe0-0000-1000-8000-00805f9b34fb"
    const val CHAR_UUID = "0000ffe1-0000-1000-8000-00805f9b34fb"
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"
    const val NAME_MARKER = "MOIN_"

    const val CMD_CONNECT = 0x00
    const val CMD_POWER = 0x01
    const val CMD_WARM = 0x02
    const val CMD_COOL = 0x03
    const val CMD_STATUS = 0x07
    const val CMD_STROBE = 0x08
    const val CMD_OVERHEAT = 0x0E
    const val CMD_BOOST = 0x11
    const val CMD_VERSION = 0x13

    /** Strobe on/off times selectable by index (seconds). */
    val STROBE_TIMES = listOf(0.01, 0.05, 0.1, 0.5, 1.0, 2.0, 3.0, 4.0)

    private const val POLY = 0x04C11DB7

    private fun crcWord(start: Int, word: Int): Int {
        var crc = start
        for (i in 31 downTo 0) {
            val bit = (word ushr i) and 1
            val msb = crc ushr 31
            crc = crc shl 1
            if ((msb xor bit) != 0) crc = crc xor POLY
        }
        return crc
    }

    /** Checksum byte over [data] (cmd|len|payload). */
    fun checksum(data: ByteArray): Int {
        var crc = -1 // 0xFFFFFFFF
        var i = 0
        while (i < data.size) {
            var w = 0
            for (k in 0 until 4) {
                val b = if (i + k < data.size) data[i + k].toInt() and 0xFF else 0
                w = w or (b shl (8 * k))
            }
            crc = crcWord(crc, w)
            i += 4
        }
        return crc and 0xFF
    }

    fun frame(cmd: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val body = ByteArray(3 + payload.size)
        body[0] = cmd.toByte()
        body[1] = (payload.size ushr 8).toByte()
        body[2] = payload.size.toByte()
        payload.copyInto(body, 3)
        return byteArrayOf(0xAA.toByte(), 0x55) + body + checksum(body).toByte()
    }

    fun connect() = frame(CMD_CONNECT, byteArrayOf(0xF1.toByte()))
    fun power(on: Boolean) = frame(CMD_POWER, byteArrayOf(if (on) 1 else 0))
    fun warm(percent: Int) = frame(CMD_WARM, byteArrayOf(percent.coerceIn(0, 100).toByte()))
    fun cool(percent: Int) = frame(CMD_COOL, byteArrayOf(percent.coerceIn(0, 100).toByte()))
    fun status() = frame(CMD_STATUS)
    /** "Super bright mode": up to twice the maximum brightness; the levels stay 0..100. */
    fun boost(on: Boolean) = frame(CMD_BOOST, byteArrayOf(if (on) 1 else 0))
    /** The lamp's overheat protection. This app only ever switches it on. */
    fun overheatProtection(on: Boolean) = frame(CMD_OVERHEAT, byteArrayOf(if (on) 1 else 0))
    fun strobe(on: Boolean, onIndex: Int, offIndex: Int) = frame(
        CMD_STROBE,
        byteArrayOf(
            if (on) 1 else 0,
            onIndex.coerceIn(0, STROBE_TIMES.lastIndex).toByte(),
            offIndex.coerceIn(0, STROBE_TIMES.lastIndex).toByte(),
        ),
    )
}

/** A complete, checksum-verified frame received from a lamp. */
class Frame(val cmd: Int, val payload: ByteArray) {
    override fun toString() = "cmd=%02x len=%d %s".format(cmd, payload.size, payload.toHex())
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/**
 * Reassembles frames from BLE notifications. Notifications can be split or lose
 * bytes, so the parser re-synchronises on AA 55 and drops frames with a bad checksum.
 */
class FrameParser(private val onBadFrame: (ByteArray) -> Unit = {}) {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<Frame> {
        buf += chunk
        val out = mutableListOf<Frame>()
        while (true) {
            val start = findHeader()
            if (start < 0) {
                // keep a trailing 0xAA, it may be the start of the next header
                buf = if (buf.isNotEmpty() && buf.last() == 0xAA.toByte()) byteArrayOf(0xAA.toByte()) else ByteArray(0)
                return out
            }
            if (start > 0) buf = buf.copyOfRange(start, buf.size)
            if (buf.size < 5) return out
            val len = ((buf[3].toInt() and 0xFF) shl 8) or (buf[4].toInt() and 0xFF)
            if (len > MAX_PAYLOAD) { buf = buf.copyOfRange(2, buf.size); continue }
            val total = 2 + 3 + len + 1
            if (buf.size < total) {
                // A new header inside the incomplete frame means this one was truncated.
                val next = findHeader(2)
                if (next in 2 until buf.size && next < total) {
                    onBadFrame(buf.copyOfRange(0, next))
                    buf = buf.copyOfRange(next, buf.size)
                    continue
                }
                return out
            }
            val body = buf.copyOfRange(2, total - 1)
            val crc = buf[total - 1].toInt() and 0xFF
            if (Protocol.checksum(body) == crc) {
                out += Frame(body[0].toInt() and 0xFF, body.copyOfRange(3, body.size))
                buf = buf.copyOfRange(total, buf.size)
            } else {
                onBadFrame(buf.copyOfRange(0, total))
                buf = buf.copyOfRange(2, buf.size)
            }
        }
    }

    private fun findHeader(from: Int = 0): Int {
        for (i in from until buf.size - 1) {
            if (buf[i] == 0xAA.toByte() && buf[i + 1] == 0x55.toByte()) return i
        }
        return -1
    }

    fun reset() { buf = ByteArray(0) }

    companion object { const val MAX_PAYLOAD = 64 }
}

/** Lamp state from the status frame (cmd 07, 14 bytes; older firmware 13). */
data class LampStatus(
    val warm: Int,
    val cool: Int,
    val battery: Int,
    val lightOn: Boolean,
    val strobeType: Int,
    val morseActive: Boolean,
    val strobeActive: Boolean,
    val strobeOnIndex: Int,
    val strobeOffIndex: Int,
    val tripleClick: Int,
    val idleTimeout: Int,
    val morseLoop: Boolean,
    val charging: Boolean,
    val boost: Boolean?,
) {
    companion object {
        fun parse(p: ByteArray): LampStatus? {
            if (p.size < 13) return null
            fun u(i: Int) = p[i].toInt() and 0xFF
            return LampStatus(
                warm = u(0), cool = u(1), battery = u(2), lightOn = u(3) != 0,
                strobeType = u(4), morseActive = u(5) != 0, strobeActive = u(6) != 0,
                strobeOnIndex = u(7), strobeOffIndex = u(8), tripleClick = u(9),
                idleTimeout = u(10), morseLoop = u(11) != 0, charging = u(12) != 0,
                boost = if (p.size >= 14) u(13) != 0 else null,
            )
        }
    }
}

/** Firmware version from the handshake reply: bytes 2..5 little-endian = a*10^6 + b*10^3 + c. */
fun parseVersion(p: ByteArray): String? {
    if (p.size < 6) return null
    var v = 0L
    for (k in 0 until 4) v = v or ((p[2 + k].toLong() and 0xFF) shl (8 * k))
    return "${v / 1_000_000}.${(v / 1000) % 1000}.${v % 1000}"
}
