package de.m01n.light.ble

import de.m01n.light.protocol.LampStatus
import de.m01n.light.protocol.Protocol
import de.m01n.light.protocol.toHex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A simulated lamp that understands the same frames as a real one. For trying the app without lamps. */
class DemoLamp(override val address: String, name: String, private val scope: CoroutineScope, battery: Int) : Lamp {
    private val _state = MutableStateFlow(
        LampState(
            address, name,
            status = LampStatus(40, 10, battery, false, 0, false, false, 3, 3, 0, 2, true, false, false),
        ),
    )
    override val state: StateFlow<LampState> = _state

    override fun connect() {
        if (_state.value.link != LinkState.DISCONNECTED) return
        _state.update { it.copy(link = LinkState.CONNECTING) }
        scope.launch {
            delay(600)
            _state.update { it.copy(link = LinkState.CONNECTED, firmware = "1.0.0 (demo)") }
            DebugLog.info("demo lamp connected", address)
        }
    }

    override fun disconnect() = _state.update { it.copy(link = LinkState.DISCONNECTED) }

    override fun send(frame: ByteArray, key: String?) {
        if (_state.value.link != LinkState.CONNECTED) return
        DebugLog.add(address, DebugLog.Kind.TX, frame.toHex())
        val cmd = frame[2].toInt() and 0xFF
        val p = frame.copyOfRange(5, frame.size - 1).map { it.toInt() and 0xFF }
        _state.update { st ->
            val s = st.status ?: return@update st
            val next = when (cmd) {
                Protocol.CMD_POWER -> s.copy(lightOn = p[0] != 0, strobeActive = false)
                Protocol.CMD_WARM -> s.copy(warm = p[0], lightOn = p[0] + s.cool > 0)
                Protocol.CMD_COOL -> s.copy(cool = p[0], lightOn = s.warm + p[0] > 0)
                Protocol.CMD_BOOST -> s.copy(boost = p[0] != 0)
                Protocol.CMD_STROBE -> s.copy(strobeActive = p[0] != 0, lightOn = false, strobeOnIndex = p[1], strobeOffIndex = p[2])
                else -> s
            }
            st.copy(status = next, lastUpdate = System.currentTimeMillis())
        }
    }
}
