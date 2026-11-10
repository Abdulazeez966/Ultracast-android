package com.rheo.ultracast.store

import android.content.Context
import android.os.Build
import com.rheo.ultracast.AppSettings
import com.rheo.ultracast.HistItem
import com.rheo.ultracast.core.Json
import com.rheo.ultracast.core.bool
import com.rheo.ultracast.core.num
import com.rheo.ultracast.core.str

/** What this phone remembers: the laptops it was added to (keys locked in the key store) and its settings. */
class Store(ctx: Context) {
    class Rec(val hid: String, val name: String, val deviceId: String, val secret: String, val lastSeen: Long)

    private val sp = ctx.applicationContext.getSharedPreferences("ultracast", Context.MODE_PRIVATE)

    /** A short friendly name for this phone, sent to the laptop. */
    fun phoneName(): String {
        val maker = Build.MANUFACTURER ?: ""
        val model = Build.MODEL ?: "Android phone"
        val full = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
        return full.trim().filter { it >= ' ' && it != '<' && it != '>' }.take(40).ifEmpty { "Android phone" }
    }

    @Suppress("UNCHECKED_CAST")
    fun recs(): List<Rec> {
        val raw = sp.getString("laptops", null) ?: return emptyList()
        val list = Json.tryParse(raw) as? List<Any?> ?: return emptyList()
        val out = ArrayList<Rec>()
        for (item in list) {
            val m = item as? Map<String, Any?> ?: continue
            val hid = m.str("hid") ?: continue
            val sealed = m.str("secret") ?: continue
            val secret = SecretBox.open(sealed) ?: continue
            out.add(Rec(hid, m.str("name") ?: "Laptop", m.str("id") ?: continue, secret, (m.num("seen") ?: 0.0).toLong()))
        }
        return out
    }

    private fun write(list: List<Rec>): Boolean {
        val arr = ArrayList<Map<String, Any?>>()
        for (r in list) {
            val sealed = SecretBox.seal(r.secret) ?: return false
            arr.add(mapOf("hid" to r.hid, "name" to r.name, "id" to r.deviceId, "secret" to sealed, "seen" to r.lastSeen))
        }
        sp.edit().putString("laptops", Json.stringify(arr)).apply()
        return true
    }

    /** Saves (or replaces) a laptop. Returns false if the key could not be locked away. */
    fun save(rec: Rec): Boolean = write(recs().filter { it.hid != rec.hid } + rec)

    fun remove(hid: String) { write(recs().filter { it.hid != hid }) }

    fun touch(hid: String, now: Long) {
        val all = recs()
        val r = all.firstOrNull { it.hid == hid } ?: return
        write(all.filter { it.hid != hid } + Rec(r.hid, r.name, r.deviceId, r.secret, now))
    }

    @Suppress("UNCHECKED_CAST")
    fun history(): List<HistItem> {
        val raw = sp.getString("history", null) ?: return emptyList()
        val list = Json.tryParse(raw) as? List<Any?> ?: return emptyList()
        val out = ArrayList<HistItem>()
        for (item in list) {
            val m = item as? Map<String, Any?> ?: continue
            out.add(HistItem(m.str("d") ?: "in", m.str("n") ?: "file", (m.num("s") ?: 0.0).toLong(), m.str("st") ?: "done", m.str("no") ?: "", m.str("p") ?: "", (m.num("t") ?: 0.0).toLong()))
        }
        return out
    }

    /** Adds finished transfers (newest first) and keeps the last 200. */
    fun addHistory(items: List<HistItem>): List<HistItem> {
        val all = (items + history()).take(200)
        val arr = all.map { mapOf("d" to it.dir, "n" to it.name, "s" to it.size, "st" to it.state, "no" to it.note, "p" to it.path, "t" to it.time) }
        sp.edit().putString("history", Json.stringify(arr)).apply()
        return all
    }

    fun clearHistory() { sp.edit().remove("history").apply() }

    fun settings(): AppSettings {
        val d = AppSettings()
        fun pick(key: String, ok: List<String>, def: String): String { val v = sp.getString(key, def) ?: def; return if (v in ok) v else def }
        return AppSettings(
            theme = pick("theme", listOf("dark", "light", "system"), d.theme),
            touchMode = pick("touchMode", listOf("touch", "pad"), d.touchMode),
            receiveMode = pick("receiveMode", listOf("every", "session", "auto"), d.receiveMode),
            shareApproval = pick("shareApproval", listOf("ask", "auto"), d.shareApproval),
            quality = pick("quality", listOf("auto", "low", "med", "high"), d.quality),
            sound = sp.getBoolean("sound", d.sound),
            saveMode = pick("saveMode", listOf("folder", "ask"), d.saveMode),
            idle = pick("idle", listOf("never", "ten"), d.idle),
            clip = sp.getBoolean("clip", d.clip),
            phoneSound = sp.getBoolean("phoneSound", d.phoneSound),
            autoConnect = sp.getBoolean("autoConnect", d.autoConnect),
            lastMode = pick("lastMode", listOf("in", "out"), d.lastMode),
            tourSeen = sp.getBoolean("tourSeen", d.tourSeen)
        )
    }

    fun saveSettings(s: AppSettings) {
        sp.edit().putString("theme", s.theme).putString("touchMode", s.touchMode)
            .putString("receiveMode", s.receiveMode).putString("shareApproval", s.shareApproval)
            .putString("quality", s.quality).putBoolean("sound", s.sound).putString("saveMode", s.saveMode).putString("idle", s.idle).putBoolean("clip", s.clip).putBoolean("phoneSound", s.phoneSound)
            .putBoolean("autoConnect", s.autoConnect).putString("lastMode", s.lastMode).putBoolean("tourSeen", s.tourSeen).apply()
    }
}
