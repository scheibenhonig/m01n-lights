package de.m01n.light.ble

import de.m01n.light.protocol.Protocol
import kotlinx.coroutines.flow.StateFlow

/** A lamp the app can talk to: a real BLE connection or a simulated demo lamp. */
interface Lamp {
    val address: String
    val state: StateFlow<LampState>
    fun connect()
    fun disconnect()
    /** Queue a frame. Frames with the same [key] replace each other until sent. */
    fun send(frame: ByteArray, key: String? = null)

    fun power(on: Boolean) = send(Protocol.power(on), "power")
    fun warm(p: Int) = send(Protocol.warm(p), "warm")
    fun cool(p: Int) = send(Protocol.cool(p), "cool")
    fun strobe(on: Boolean, onIdx: Int, offIdx: Int) = send(Protocol.strobe(on, onIdx, offIdx), "strobe")
    fun requestStatus() = send(Protocol.status(), "status")

    /**
     * Super brightness on/off, like the original app: protection on first (we never switch it off),
     * then the boost command, then the current levels again (only while the light is on).
     */
    fun boost(on: Boolean) {
        if (on) send(Protocol.overheatProtection(true), "overheat")
        send(Protocol.boost(on), "boost")
        // levels switch the light on, so only while it is on
        state.value.status?.takeIf { it.lightOn }?.let { s -> warm(s.warm); cool(s.cool) }
    }
}
