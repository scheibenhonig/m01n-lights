package de.m01n.light.ble

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-memory log of everything the app sends to and receives from lamps. */
object DebugLog {
    enum class Kind { TX, RX, BAD, INFO, ERROR }

    data class Entry(val time: Long, val address: String?, val kind: Kind, val text: String)

    private const val MAX = 5000
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries

    @Synchronized
    fun add(address: String?, kind: Kind, text: String) {
        val list = _entries.value
        val next = if (list.size >= MAX) list.drop(list.size - MAX + 1) else list
        _entries.value = next + Entry(System.currentTimeMillis(), address, kind, text)
    }

    fun info(text: String, address: String? = null) = add(address, Kind.INFO, text)
    fun error(text: String, address: String? = null) = add(address, Kind.ERROR, text)

    @Synchronized
    fun clear() { _entries.value = emptyList() }

    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    fun format(e: Entry): String {
        val dir = when (e.kind) {
            Kind.TX -> "->"; Kind.RX -> "<-"; Kind.BAD -> "!!"; Kind.INFO -> "  "; Kind.ERROR -> "E "
        }
        val who = e.address?.takeLast(5) ?: "  -  "
        return "${fmt.format(Date(e.time))} $who $dir ${e.text}"
    }
}
