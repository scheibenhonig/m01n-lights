package de.m01n.light.ble

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class KnownLamp(val address: String, val name: String, val alias: String? = null) {
    val label: String get() = alias?.takeIf { it.isNotBlank() } ?: name.removePrefix("MOIN_").let { "M01N $it" }
}

/** A set of lamps controlled together ("synchronous control" in the original app). */
data class LampGroup(val id: String, val name: String, val members: List<String>)

/** Small persistent store for remembered lamps and groups (SharedPreferences + JSON). */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("m01n", Context.MODE_PRIVATE)

    fun loadLamps(): List<KnownLamp> = parse(prefs.getString("lamps", null)) { o ->
        KnownLamp(o.getString("address"), o.getString("name"), o.optString("alias").ifBlank { null })
    }

    fun saveLamps(lamps: Collection<KnownLamp>) = prefs.edit().putString("lamps", JSONArray().apply {
        lamps.forEach { put(JSONObject().put("address", it.address).put("name", it.name).put("alias", it.alias ?: "")) }
    }.toString()).apply()

    fun loadGroups(): List<LampGroup> = parse(prefs.getString("groups", null)) { o ->
        val m = o.getJSONArray("members")
        LampGroup(o.getString("id"), o.getString("name"), List(m.length()) { m.getString(it) })
    }

    fun saveGroups(groups: Collection<LampGroup>) = prefs.edit().putString("groups", JSONArray().apply {
        groups.forEach { g ->
            put(JSONObject().put("id", g.id).put("name", g.name).put("members", JSONArray(g.members)))
        }
    }.toString()).apply()

    private fun <T> parse(json: String?, f: (JSONObject) -> T): List<T> {
        if (json == null) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            List(a.length()) { f(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }
}
