package com.lumen.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Launcher-wide settings, backed by SharedPreferences with defaults from [Schema]. */
class Prefs(context: Context) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun int(key: String): Int = sp.getInt(key, Schema.byKey[key]?.default as? Int ?: 0)
    fun bool(key: String): Boolean = sp.getBoolean(key, Schema.byKey[key]?.default as? Boolean ?: false)
    fun str(key: String): String =
        sp.getString(key, Schema.byKey[key]?.default as? String ?: "") ?: ""

    fun put(key: String, value: Any) {
        val e = sp.edit()
        when (value) {
            is Int -> e.putInt(key, value)
            is Boolean -> e.putBoolean(key, value)
            else -> e.putString(key, value.toString())
        }
        e.apply()
    }

    /** Schema values only, colors as #RRGGBB. Used by the phone page and backups. */
    fun toJson(): JSONObject {
        val o = JSONObject()
        for (s in Schema.all) {
            when (s.type) {
                SType.COLOR -> o.put(s.key, hex(int(s.key)))
                SType.INT -> o.put(s.key, int(s.key))
                SType.BOOL -> o.put(s.key, bool(s.key))
                SType.CHOICE, SType.TEXT -> o.put(s.key, str(s.key))
            }
        }
        return o
    }

    fun applyJson(o: JSONObject) {
        val e = sp.edit()
        for (k in o.keys()) {
            val s = Schema.byKey[k] ?: continue
            when (s.type) {
                SType.COLOR -> {
                    val v = when (val raw = o.opt(k)) {
                        is Number -> raw.toInt()
                        is String -> parseColor(raw)
                        else -> null
                    } ?: continue
                    e.putInt(k, v)
                }
                SType.INT -> e.putInt(k, o.optInt(k, int(k)).coerceIn(s.min, s.max))
                SType.BOOL -> e.putBoolean(k, o.optBoolean(k))
                SType.CHOICE -> {
                    val v = o.optString(k)
                    if (s.options.any { it.first == v }) e.putString(k, v)
                }
                SType.TEXT -> e.putString(k, o.optString(k).take(200))
            }
        }
        e.apply()
    }

    fun resetSchemaValues() {
        val e = sp.edit()
        Schema.all.forEach { e.remove(it.key) }
        e.apply()
    }

    companion object {
        const val FILE = "settings"
        fun hex(c: Int): String = String.format("#%06X", c and 0xFFFFFF)
        fun parseColor(s: String): Int? = try {
            val t = s.trim()
            Color.parseColor(if (t.startsWith("#")) t else "#$t")
        } catch (_: Exception) {
            null
        }
    }
}

/** Per-app customizations: custom names, custom artwork, hidden apps and the favorites order. */
class AppStore(context: Context) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun customName(pkg: String): String? = sp.getString("name:$pkg", null)
    fun setCustomName(pkg: String, name: String?) {
        val e = sp.edit()
        if (name.isNullOrBlank()) e.remove("name:$pkg") else e.putString("name:$pkg", name.trim().take(80))
        e.apply()
    }

    fun customIcon(pkg: String): String? = sp.getString("icon:$pkg", null)?.takeIf { File(it).exists() }
    fun setCustomIcon(pkg: String, path: String?) {
        sp.getString("icon:$pkg", null)?.let { old -> if (old != path) File(old).delete() }
        val e = sp.edit()
        if (path == null) e.remove("icon:$pkg") else e.putString("icon:$pkg", path)
        e.apply()
    }

    fun isHidden(pkg: String): Boolean = sp.getBoolean("hidden:$pkg", false)

    /** Hidden apps disappear from the launcher entirely (favorites included). */
    fun setHidden(pkg: String, hidden: Boolean) {
        val e = sp.edit()
        if (hidden) e.putBoolean("hidden:$pkg", true) else e.remove("hidden:$pkg")
        e.apply()
        if (hidden && pkg in favorites()) setFavorites(favorites() - pkg)
    }

    /** Custom order of the all-apps grid; apps not listed go after, alphabetically. Empty = alphabetical. */
    fun order(): List<String> =
        (sp.getString("order", "") ?: "").split("\n").filter { it.isNotBlank() }

    fun setOrder(list: List<String>) {
        sp.edit().putString("order", list.distinct().joinToString("\n")).apply()
    }

    fun resetOrder() {
        sp.edit().remove("order").apply()
    }

    fun favorites(): MutableList<String> =
        (sp.getString("favorites", "") ?: "").split("\n").filter { it.isNotBlank() }.toMutableList()

    fun setFavorites(list: List<String>) {
        sp.edit().putString("favorites", list.distinct().joinToString("\n")).apply()
    }

    fun toggleFavorite(pkg: String) {
        val f = favorites()
        if (!f.remove(pkg)) f.add(pkg)
        setFavorites(f)
    }

    fun resetAll() {
        sp.all.keys.filter { it.startsWith("icon:") }.forEach { k -> sp.getString(k, null)?.let { File(it).delete() } }
        val favs = favorites()
        val order = order()
        sp.edit().clear().apply()
        setFavorites(favs)
        setOrder(order)
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        for ((k, v) in sp.all) {
            if (k.startsWith("icon:")) continue // artwork files are device-specific
            o.put(k, v)
        }
        o.put("favorites", JSONArray(favorites()))
        o.put("order", JSONArray(order()))
        return o
    }

    fun applyJson(o: JSONObject) {
        val e = sp.edit()
        for (k in o.keys()) {
            when {
                k == "favorites" || k == "order" -> {
                    val arr = o.optJSONArray(k) ?: continue
                    e.putString(k, (0 until arr.length()).map { arr.optString(it) }.joinToString("\n"))
                }
                k.startsWith("name:") -> e.putString(k, o.optString(k))
                k.startsWith("hidden:") -> e.putBoolean(k, o.optBoolean(k))
            }
        }
        e.apply()
    }

    companion object {
        const val FILE = "apps"
    }
}
