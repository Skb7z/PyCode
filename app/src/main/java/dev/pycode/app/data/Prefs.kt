package dev.pycode.app.data

import android.content.Context
import java.util.concurrent.Executors

/** Persistent settings (Room-backed key/value store with an in-memory cache). */
object Prefs {
    private val map = HashMap<String, String>()
    private lateinit var db: AppDb
    private val io = Executors.newSingleThreadExecutor()

    fun init(ctx: Context) {
        db = AppDb.get(ctx)
        synchronized(map) { db.settings().all().forEach { map[it.k] = it.v } }
    }
    fun db(): AppDb = db
    fun str(k: String, d: String): String = synchronized(map) { map[k] } ?: d
    fun int(k: String, d: Int): Int = str(k, "").toIntOrNull() ?: d
    fun bool(k: String, d: Boolean): Boolean = when (str(k, "")) { "true" -> true; "false" -> false; else -> d }
    fun set(k: String, v: Any) {
        synchronized(map) { map[k] = v.toString() }
        io.execute { db.settings().put(SettingRow(k, v.toString())) }
    }
    fun remove(k: String) { synchronized(map) { map.remove(k) }; io.execute { db.settings().remove(k) } }
    fun keysWithPrefix(p: String): List<String> = synchronized(map) { map.keys.filter { it.startsWith(p) } }
    fun clearAll() { val ks = synchronized(map) { map.keys.toList() }; ks.forEach { remove(it) } }
}
