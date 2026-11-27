package de.m01n.light.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

class ProtocolTest {
    @Test fun framesMatchOriginalApp() {
        assertEquals("aa55000001f151", Protocol.connect().toHex())
        assertEquals("aa5501000101fc", Protocol.power(true).toHex())
        assertEquals("aa55010001004b", Protocol.power(false).toHex())
        assertEquals("aa550200013219", Protocol.warm(50).toHex())
        assertEquals("aa5503000132ae", Protocol.cool(50).toHex())
        assertEquals("aa550700007e", Protocol.status().toHex())
        assertEquals("aa55080003010303ac", Protocol.strobe(true, 3, 3).toHex())
    }

    @Test fun parsesHandshakeAndStatus() {
        val p = FrameParser()
        val frames = p.feed(hex("aa5500000e000040420f00000000000000000011")) +
            p.feed(hex("aa5507000e0a0a5a0000000000020002010000fb"))
        assertEquals(2, frames.size)
        assertEquals("1.0.0", parseVersion(frames[0].payload))
        val s = LampStatus.parse(frames[1].payload)!!
        assertEquals(10, s.warm); assertEquals(10, s.cool); assertEquals(90, s.battery)
        assertFalse(s.lightOn); assertEquals(false, s.boost)
    }

    @Test fun strobeStatus() {
        val f = FrameParser().feed(hex("aa5507000e1e0054000000010303000201000039")).single()
        val s = LampStatus.parse(f.payload)!!
        assertTrue(s.strobeActive); assertEquals(3, s.strobeOnIndex); assertEquals(3, s.strobeOffIndex)
    }

    @Test fun reassemblesSplitNotifications() {
        val p = FrameParser()
        assertTrue(p.feed(hex("aa5507000e0a0a5a00")).isEmpty())
        assertEquals(1, p.feed(hex("00000000020002010000fb")).size)
    }

    @Test fun dropsTruncatedFrameAndRecovers() {
        // Seen on a real lamp: a status frame cut off after 7 bytes, followed by a full one.
        val bad = mutableListOf<ByteArray>()
        val p = FrameParser { bad += it }
        val frames = p.feed(hex("aa5507000e0000")) + p.feed(hex("aa5507000e000059000000000002000201000083"))
        assertEquals(1, frames.size)
        assertEquals(1, bad.size)
        assertEquals(89, LampStatus.parse(frames[0].payload)!!.battery)
    }

    @Test fun dropsBadChecksum() {
        val p = FrameParser()
        assertTrue(p.feed(hex("aa5507000e0a0a5a0000000000020002010000fc")).isEmpty())
        assertNull(LampStatus.parse(ByteArray(3)))
    }
}
