package de.m01n.light.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import de.m01n.light.protocol.Frame
import de.m01n.light.protocol.FrameParser
import de.m01n.light.protocol.LampStatus
import de.m01n.light.protocol.Protocol
import de.m01n.light.protocol.parseVersion
import de.m01n.light.protocol.toHex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED }

data class LampState(
    val address: String,
    val name: String,
    val link: LinkState = LinkState.DISCONNECTED,
    val status: LampStatus? = null,
    val firmware: String? = null,
    val lastUpdate: Long = 0,
)

/**
 * One GATT connection to a lamp. All GATT operations are serialised through a
 * single writer coroutine. Commands of the same kind (e.g. slider moves) replace
 * each other while queued, so dragging a slider never builds up a backlog.
 */
@SuppressLint("MissingPermission") // permissions are checked before the manager creates connections
class LampConnection(
    private val context: Context,
    private val device: BluetoothDevice,
    name: String,
    private val scope: CoroutineScope,
) : Lamp {
    override val address: String = device.address
    private val _state = MutableStateFlow(LampState(address, name))
    override val state: StateFlow<LampState> = _state

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var char: BluetoothGattCharacteristic? = null
    private val parser = FrameParser { DebugLog.add(address, DebugLog.Kind.BAD, it.toHex()) }

    // pending commands: key -> frame. A key per command kind gives "latest wins".
    private val pending = LinkedHashMap<String, ByteArray>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var opDone: CompletableDeferred<Boolean>? = null
    @Volatile private var retryJob: Job? = null
    @Volatile private var watchdog: Job? = null
    @Volatile private var writer: Job? = null
    @Volatile private var poller: Job? = null
    @Volatile private var wanted = false
    @Volatile private var retries = 0
    private var uniq = 0L

    override fun connect() {
        retries = 0
        open()
    }

    @Synchronized
    private fun open() {
        wanted = true
        if (_state.value.link != LinkState.DISCONNECTED) return
        _state.update { it.copy(link = LinkState.CONNECTING) }
        DebugLog.info("connecting", address)
        gatt?.close()
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        // Some stacks never call back; do not stay in "connecting" forever.
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (_state.value.link == LinkState.CONNECTING) {
                DebugLog.error("connect timeout", address)
                failed()
            }
        }
    }

    /** Setup failed or the link dropped: clean up and retry with back-off while the lamp is wanted. */
    private fun failed() {
        teardown()
        _state.update { it.copy(link = LinkState.DISCONNECTED) }
        if (wanted && retries < MAX_RETRIES) {
            retries++
            retryJob = scope.launch { delay(1000L * retries); if (wanted) open() }
        } else if (wanted) {
            DebugLog.error("giving up after $MAX_RETRIES attempts; tap the lamp to try again", address)
        }
    }

    override fun disconnect() {
        wanted = false
        teardown()
        _state.update { it.copy(link = LinkState.DISCONNECTED) }
        DebugLog.info("disconnected by user", address)
    }

    private fun teardown() {
        retryJob?.cancel(); watchdog?.cancel()
        writer?.cancel(); poller?.cancel()
        writer = null; poller = null
        opDone?.complete(false)
        gatt?.let { it.disconnect(); it.close() }
        gatt = null; char = null
        synchronized(pending) { pending.clear() }
        parser.reset()
    }

    override fun send(frame: ByteArray, key: String?) {
        synchronized(pending) {
            val k = key ?: "u${uniq++}"
            pending.remove(k)
            pending[k] = frame
        }
        wake.trySend(Unit)
    }

    private fun startWorkers() {
        writer = scope.launch {
            while (isActive) {
                val next = synchronized(pending) {
                    pending.entries.firstOrNull()?.also { pending.remove(it.key) }?.value
                }
                if (next == null) { wake.receive(); continue }
                for (chunk in next.toList().chunked(20)) writeRaw(chunk.toByteArray())
                delay(8)
            }
        }
        poller = scope.launch {
            while (isActive) { delay(5000); requestStatus() }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun writeRaw(bytes: ByteArray) {
        val g = gatt ?: return
        val c = char ?: return
        val done = CompletableDeferred<Boolean>()
        opDone = done
        DebugLog.add(address, DebugLog.Kind.TX, bytes.toHex())
        val type = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val started = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(c, bytes, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            c.writeType = type
            c.value = bytes
            g.writeCharacteristic(c)
        }
        if (!started) {
            // the stack is still busy with the previous write: try once more
            delay(30)
            val again = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, bytes, type) == BluetoothGatt.GATT_SUCCESS
            else g.writeCharacteristic(c)
            if (!again) { DebugLog.error("write could not start, frame dropped", address); return }
        }
        withTimeoutOrNull(1000) { done.await() } ?: DebugLog.error("write timeout", address)
    }

    private fun onFrame(f: Frame) {
        DebugLog.add(address, DebugLog.Kind.RX, describe(f))
        when (f.cmd) {
            Protocol.CMD_CONNECT -> parseVersion(f.payload)?.let { v -> _state.update { it.copy(firmware = v) } }
            Protocol.CMD_STATUS -> LampStatus.parse(f.payload)?.let { s ->
                _state.update { it.copy(status = s, lastUpdate = System.currentTimeMillis()) }
            }
        }
    }

    private fun describe(f: Frame): String {
        val raw = Protocol.frame(f.cmd, f.payload).toHex()
        val s = if (f.cmd == Protocol.CMD_STATUS) LampStatus.parse(f.payload) else null
        return if (s == null) raw else
            "$raw  warm=${s.warm} cool=${s.cool} bat=${s.battery}% on=${s.lightOn} strobe=${s.strobeActive}(${s.strobeOnIndex}/${s.strobeOffIndex}) charging=${s.charging}"
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) { g.close(); return } // callback of an earlier, already closed connection
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                DebugLog.info("connected, discovering services", address)
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                DebugLog.info("link lost (status $status)", address)
                teardown()
                _state.update { it.copy(link = LinkState.DISCONNECTED) }
                if (wanted && retries < 5) {
                    retries++
                    scope.launch { delay(1000L * retries); if (wanted) open() }
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                DebugLog.error("service discovery failed (status $status)", address)
                failed(); return
            }
            val c = g.getService(UUID.fromString(Protocol.SERVICE_UUID))
                ?.getCharacteristic(UUID.fromString(Protocol.CHAR_UUID))
            if (c == null) {
                DebugLog.error("service ffe0/ffe1 not found", address)
                disconnect(); return
            }
            char = c
            g.setCharacteristicNotification(c, true)
            val d = c.getDescriptor(UUID.fromString(Protocol.CCCD_UUID))
            val ok = if (d == null) false else if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(d)
            }
            if (!ok) onReady(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (d.uuid != UUID.fromString(Protocol.CCCD_UUID)) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                DebugLog.error("enabling notifications failed (status $status)", address)
                failed(); return
            }
            onReady(g)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            opDone?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) received(c.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
            received(value)
    }

    private fun onReady(g: BluetoothGatt) {
        if (writer != null) return
        retries = 0
        _state.update { it.copy(link = LinkState.CONNECTED) }
        DebugLog.info("ready", address)
        startWorkers()
        send(Protocol.connect(), "connect")
        requestStatus()
    }

    private fun received(value: ByteArray) {
        synchronized(parser) { parser.feed(value) }.forEach(::onFrame)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val MAX_RETRIES = 5
    }
}
