package de.m01n.light.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import de.m01n.light.protocol.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class FoundLamp(val address: String, val name: String, val rssi: Int, val firstSeen: Long, val lastSeen: Long)

/**
 * Owns scanning, all lamp connections, remembered lamps and groups.
 * Every control call takes a list of addresses, so a single lamp and a group work the same way.
 */
@SuppressLint("MissingPermission")
class LampManager(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = Store(context)
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val _found = MutableStateFlow<Map<String, FoundLamp>>(emptyMap())
    val found: StateFlow<Map<String, FoundLamp>> = _found
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _known = MutableStateFlow(store.loadLamps().associateBy { it.address })
    val known: StateFlow<Map<String, KnownLamp>> = _known
    private val _groups = MutableStateFlow(store.loadGroups())
    val groups: StateFlow<List<LampGroup>> = _groups

    private val _connections = MutableStateFlow<Map<String, Lamp>>(emptyMap())

    /** Live state of every lamp that has a connection object. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val states: StateFlow<Map<String, LampState>> = _connections.flatMapLatest { conns ->
        if (conns.isEmpty()) flowOf(emptyMap())
        else combine(conns.values.map { it.state }) { arr -> arr.associateBy { it.address } }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val bluetoothOn: Boolean get() = adapter?.isEnabled == true

    // ---------- scanning ----------

    private var scanJob: Job? = null
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = onResult(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::onResult)
        override fun onScanFailed(errorCode: Int) {
            DebugLog.error("scan failed: $errorCode"); _scanning.value = false
        }
    }

    private fun onResult(r: ScanResult) {
        val name = r.scanRecord?.deviceName ?: r.device.name
        val hasService = r.scanRecord?.serviceUuids?.contains(ParcelUuid(UUID.fromString(Protocol.SERVICE_UUID))) == true
        if (name == null || !name.uppercase().contains(Protocol.NAME_MARKER)) {
            if (!hasService) return
        }
        val addr = r.device.address
        val now = System.currentTimeMillis()
        val isNew = addr !in _found.value
        _found.update { m ->
            val old = m[addr]
            m + (addr to FoundLamp(addr, name ?: old?.name ?: addr, r.rssi, old?.firstSeen ?: now, now))
        }
        if (isNew) DebugLog.info("found ${name ?: "?"} rssi=${r.rssi}", addr)
    }

    fun startScan(seconds: Int = 20) {
        val scanner = adapter?.bluetoothLeScanner ?: return
        if (_scanning.value) return
        _scanning.value = true
        DebugLog.info("scan started")
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanJob = scope.launch { delay(seconds * 1000L); stopScan() }
    }

    fun stopScan() {
        scanJob?.cancel(); scanJob = null
        if (!_scanning.value) return
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        _scanning.value = false
        DebugLog.info("scan stopped")
    }

    // ---------- connections ----------

    fun connection(address: String): Lamp? = _connections.value[address]

    fun connect(address: String) {
        _connections.value[address]?.let { if (it is DemoLamp) { it.connect(); return } }
        val dev = runCatching { adapter?.getRemoteDevice(address) }.getOrNull() ?: return
        val name = _found.value[address]?.name ?: _known.value[address]?.name ?: address
        if (address !in _known.value) {
            _known.update { it + (address to KnownLamp(address, name)) }
            store.saveLamps(_known.value.values)
        }
        val conn = _connections.value[address] ?: LampConnection(context, dev, name, scope).also { c ->
            _connections.update { it + (address to c) }
        }
        conn.connect()
    }

    fun disconnect(address: String) = connection(address)?.disconnect()

    /** Display name: alias, else "M01N xxxx" from the advertised name, else the address. */
    fun label(address: String): String =
        _known.value[address]?.label
            ?: (_found.value[address]?.name ?: _connections.value[address]?.state?.value?.name)
                ?.let { KnownLamp(address, it).label }
            ?: address

    /** Reconnect to all remembered lamps (called on start). */
    fun connectKnown() = _known.value.keys.forEach(::connect)

    fun forget(address: String) {
        disconnect(address)
        _connections.update { it - address }
        _known.update { it - address }
        store.saveLamps(_known.value.values)
        _groups.update { gs -> gs.map { it.copy(members = it.members - address) }.filter { it.members.size > 1 } }
        store.saveGroups(_groups.value)
    }

    fun rename(address: String, alias: String) {
        _known.update { m -> m[address]?.let { m + (address to it.copy(alias = alias.trim().ifBlank { null })) } ?: m }
        store.saveLamps(_known.value.values)
    }

    // ---------- groups ----------

    fun createGroup(name: String, members: List<String>): LampGroup {
        val g = LampGroup(UUID.randomUUID().toString(), name, members.distinct())
        _groups.update { it + g }
        store.saveGroups(_groups.value)
        DebugLog.info("group '${g.name}' created: ${g.members.joinToString()}")
        return g
    }

    fun updateGroup(g: LampGroup) {
        _groups.update { gs -> gs.map { if (it.id == g.id) g else it } }
        store.saveGroups(_groups.value)
    }

    fun deleteGroup(id: String) {
        _groups.update { gs -> gs.filterNot { it.id == id } }
        store.saveGroups(_groups.value)
    }

    // ---------- control (one lamp or many) ----------

    // ---------- app in background ----------

    private var backgroundJob: Job? = null

    /** The app went to the background: let the lamps go after a while. */
    fun onBackground() {
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            delay(60_000)
            stopScan()
            if (_boostUntil.value.isNotEmpty()) { boost(_boostUntil.value.keys.toList(), false); delay(1000) }
            DebugLog.info("app in background: disconnecting")
            _connections.value.values.filterNot { it is DemoLamp }.forEach { it.disconnect() }
        }
    }

    /** The app is visible again: reconnect remembered lamps. */
    fun onForeground() {
        backgroundJob?.cancel()
        backgroundJob = null
        if (bluetoothOn) connectKnown()
    }

    // ---------- demo ----------

    fun isDemo(address: String) = address.startsWith(DEMO_PREFIX)

    /** Adds three simulated lamps, to try the app without real ones. */
    fun addDemoLamps() {
        val now = System.currentTimeMillis()
        listOf("a1c0" to 90, "4664" to 76, "7b21" to 34).forEachIndexed { i, (n, bat) ->
            val a = "$DEMO_PREFIX${i + 1}"
            if (a in _connections.value) return@forEachIndexed
            _connections.update { it + (a to DemoLamp(a, "MOIN_$n", scope, bat)) }
            _found.update { it + (a to FoundLamp(a, "MOIN_$n", -55 - 8 * i, now + i * 700L, now)) }
        }
        DebugLog.info("demo lamps added")
    }

    private fun each(targets: List<String>, f: (Lamp) -> Unit) =
        targets.mapNotNull(::connection).forEach(f)

    fun power(targets: List<String>, on: Boolean) = each(targets) { it.power(on) }

    private val boostJobs = mutableMapOf<String, Job>()
    private val _boostUntil = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Lamps in super brightness, with the time (ms) at which the app switches it off again. */
    val boostUntil: StateFlow<Map<String, Long>> = _boostUntil

    /** Super brightness for [seconds], then off again; the original app had no limit at all. */
    fun boost(targets: List<String>, on: Boolean, seconds: Int = 60) {
        val until = System.currentTimeMillis() + seconds * 1000L
        for (a in targets) {
            val lamp = connection(a) ?: continue
            synchronized(boostJobs) { boostJobs.remove(a)?.cancel() }
            lamp.boost(on)
            if (on) {
                _boostUntil.update { it + (a to until) }
                val job = scope.launch {
                    delay(seconds * 1000L)
                    DebugLog.info("super brightness time is up", a)
                    lamp.boost(false)
                    _boostUntil.update { it - a }
                }
                synchronized(boostJobs) { boostJobs[a] = job }
            } else {
                _boostUntil.update { it - a }
            }
        }
    }
    fun warm(targets: List<String>, p: Int) = each(targets) { it.warm(p) }
    fun cool(targets: List<String>, p: Int) = each(targets) { it.cool(p) }

    /**
     * Each lamp runs the strobe on its own timer (command 08), like the original app's
     * "synchronous control". Switching the strobe off leaves a lamp dark, so steady light is restored.
     */
    fun strobe(targets: List<String>, on: Boolean, onIdx: Int, offIdx: Int) = each(targets) {
        it.strobe(on, onIdx, offIdx)
        if (!on) it.power(true)
    }

    companion object {
        const val DEMO_PREFIX = "00:DE:00:00:00:0"
    }
}
