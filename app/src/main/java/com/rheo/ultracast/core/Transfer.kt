package com.rheo.ultracast.core

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** One line in the transfer list. state: asking, receiving, sending, done, failed, rejected, cancelled. */
data class Entry(
    val id: String,
    val dir: String,            // "in" (from the laptop) or "out" (to the laptop)
    var name: String,
    val size: Long,
    var done: Long = 0,
    var state: String = "asking",
    var note: String = "",
    var path: String = ""
)

/** The "files" lane of the call. */
interface Lane {
    fun sendText(s: String)
    /** Must copy or finish with the bytes before returning (the buffer is reused). Blocks while the link is full. Throws if the link is down. */
    fun sendBytes(b: ByteArray, off: Int, len: Int)
}

data class OfferResult(val ok: Boolean, val name: String? = null, val reason: String? = null)
data class EndResult(val ok: Boolean, val path: String? = null, val reason: String? = null)

/** Where an incoming file goes. offer() may show a question to the user and wait for the answer. */
interface Sink {
    fun offer(name: String, size: Long): OfferResult
    fun chunk(data: ByteArray)
    fun end(): EndResult
    fun abort()
}

/** A file to send, read from start to end. read() returns -1 at the end. */
interface Source {
    val name: String
    val size: Long
    fun read(buf: ByteArray): Int
    fun close()
}

/**
 * The file transfer steps, the same ones the laptop's renderer/transfer.js speaks:
 * offer, accept or reject, 16 KB crates, end, done; either side may cancel. One file each way at a time.
 */
class TransferEngine(
    private val prefix: String,
    private val lane: Lane,
    private val sink: Sink,
    private val confirmLarge: (String, Long) -> Boolean,
    private val onChange: (List<Entry>) -> Unit,
    private val io: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "uc-transfer").apply { isDaemon = true } }
) {
    companion object {
        const val CHUNK = 16 * 1024
        const val BIG = 1024L * 1024L * 1024L
        private val CANCEL_MARK: Map<String, Any?> = mapOf("t" to "cancel")
    }

    private class Incoming(val id: String, val size: Long, val e: Entry) {
        var got = 0L
        var open = false
    }

    private class Outgoing(val id: String) {
        @Volatile var cancelled = false
        @Volatile var expecting = false
        val mail = LinkedBlockingQueue<Map<String, Any?>>()
    }

    private val lock = Any()
    private val list = ArrayList<Entry>()
    private var inc: Incoming? = null
    private var out: Outgoing? = null
    private val queue = ArrayDeque<Source>()
    private var busy = false
    private var seq = 0
    private var lastPaint = 0L

    // ---------- helpers ----------

    private fun paint(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val snap = synchronized(lock) {
            if (!force && now - lastPaint < 120) null else { lastPaint = now; list.map { it.copy() } }
        } ?: return
        try { onChange(snap) } catch (e: Exception) { /* the screen is not our problem */ }
    }

    private fun tell(obj: Map<String, Any?>) {
        try { lane.sendText(Json.stringify(obj)) } catch (e: Exception) { /* link gone */ }
    }

    private fun entry(id: String, dir: String, name: String, size: Long): Entry = synchronized(lock) {
        val e = Entry(id, dir, name, size)
        list.add(0, e)
        if (list.size > 30) list.removeAt(list.size - 1)
        e
    }

    private fun finish(e: Entry, state: String, note: String) {
        synchronized(lock) { e.state = state; e.note = note }
        paint(true)
    }

    // ---------- messages from the other device ----------

    fun onBinary(d: ByteArray) = chunk(d)

    fun onText(s: String) {
        val m = Json.obj(s) ?: return
        when (m.str("t")) {
            "offer" -> offer(m)
            "end" -> end(m)
            "cancel" -> theyCancelled(m)
            "accept", "reject", "done" -> {
                val o = synchronized(lock) { out }
                if (o != null && o.expecting && m.str("id") == o.id) o.mail.offer(m)
            }
        }
    }

    // ---------- receiving ----------

    private fun chunk(d: ByteArray) {
        var overflow = false
        synchronized(lock) {
            val cur = inc ?: return
            if (!cur.open) return
            if (cur.got + d.size > cur.size) overflow = true else { cur.got += d.size; cur.e.done = cur.got }
        }
        if (overflow) { abortIn("More data arrived than was announced", true); return }
        try { sink.chunk(d) } catch (e: Exception) { abortIn("Could not write the file", true); return }
        paint()
    }

    private fun abortIn(reason: String, tellThem: Boolean) {
        val mine = synchronized(lock) { val i = inc; inc = null; i } ?: return
        try { sink.abort() } catch (e: Exception) { }
        finish(mine.e, "failed", reason)
        if (tellThem) tell(mapOf("t" to "cancel", "id" to mine.id))
    }

    private fun offer(m: Map<String, Any?>) {
        val id = m.str("id")
        val name = m.str("name")
        val sd = m.num("size")
        if (id == null || id.length > 40 || name == null || name.length > 1024) return
        if (sd == null || sd.isNaN() || sd.isInfinite() || Math.floor(sd) != sd || sd < 0 || sd > 9e15) return
        val size = sd.toLong()
        val mine = synchronized(lock) {
            if (inc != null) null else Incoming(id, size, entry(id, "in", name, size)).also { inc = it }
        }
        if (mine == null) {
            tell(mapOf("t" to "reject", "id" to id, "reason" to "The other device is busy with another file"))
            return
        }
        paint(true)
        io.execute { askAndAnswer(mine, name, size) }
    }

    private fun askAndAnswer(mine: Incoming, name: String, size: Long) {
        val res = try { sink.offer(name, size) } catch (e: Exception) { OfferResult(false, reason = "Could not start receiving") }
        // Decide under the lock: if it was cancelled while the question was open, nothing more happens.
        val stillMine = synchronized(lock) {
            if (inc !== mine) false else {
                if (res.ok) { mine.open = true; res.name?.let { mine.e.name = it }; mine.e.state = "receiving" } else inc = null
                true
            }
        }
        if (!stillMine) { if (res.ok) try { sink.abort() } catch (e: Exception) { }; return }
        if (!res.ok) {
            val why = res.reason ?: "Declined"
            finish(mine.e, "rejected", why)
            tell(mapOf("t" to "reject", "id" to mine.id, "reason" to why))
            return
        }
        paint(true)
        tell(mapOf("t" to "accept", "id" to mine.id))
    }

    private fun end(m: Map<String, Any?>) {
        val mine = synchronized(lock) {
            val cur = inc
            if (cur == null || cur.id != m.str("id")) null else { inc = null; cur }
        } ?: return
        if (mine.got != mine.size) {
            try { sink.abort() } catch (e: Exception) { }
            finish(mine.e, "failed", "The file arrived incomplete")
            tell(mapOf("t" to "done", "id" to mine.id, "ok" to false))
            return
        }
        val r = try { sink.end() } catch (e: Exception) { EndResult(false, reason = "Could not save the file") }
        synchronized(lock) { mine.e.done = mine.e.size; mine.e.path = r.path ?: "" }
        finish(mine.e, if (r.ok) "done" else "failed", if (r.ok) "Saved" else (r.reason ?: "Failed"))
        tell(mapOf("t" to "done", "id" to mine.id, "ok" to r.ok))
    }

    private fun theyCancelled(m: Map<String, Any?>) {
        val id = m.str("id")
        val gone = synchronized(lock) {
            val i = inc
            if (i != null && i.id == id) { inc = null; i } else {
                val o = out
                if (o != null && o.id == id) { o.cancelled = true; o.mail.offer(CANCEL_MARK) }
                null
            }
        }
        if (gone != null) {
            try { sink.abort() } catch (e: Exception) { }
            finish(gone.e, "cancelled", "Cancelled by the other device")
        }
    }

    // ---------- sending ----------

    fun sendFiles(files: List<Source>) {
        synchronized(lock) { queue.addAll(files) }
        pump()
    }

    private fun pump() {
        synchronized(lock) { if (busy) return; busy = true }
        io.execute {
            try {
                while (true) {
                    val f = synchronized(lock) { queue.removeFirstOrNull() } ?: break
                    sendOne(f)
                }
            } finally {
                val again = synchronized(lock) { busy = false; queue.isNotEmpty() }
                if (again) pump()
            }
        }
    }

    private fun sendOne(f: Source) {
        val e = entry(prefix + synchronized(lock) { ++seq } + java.lang.Long.toString(System.currentTimeMillis(), 36), "out", f.name, f.size)
        if (f.size > BIG && !confirmLarge(f.name, f.size)) {
            finish(e, "cancelled", "Not sent"); try { f.close() } catch (x: Exception) { }
            return
        }
        val me = Outgoing(e.id)
        synchronized(lock) { out = me }
        try {
            me.expecting = true
            lane.sendText(Json.stringify(mapOf("t" to "offer", "id" to e.id, "name" to f.name, "size" to f.size)))
            val a = me.mail.poll(120, TimeUnit.SECONDS)   // generous: the other person may take a while to press Accept
            me.expecting = false
            if (me.cancelled || a?.str("t") == "cancel") { finish(e, "cancelled", "Cancelled"); return }
            if (a == null) { finish(e, "failed", "No answer from the other device"); return }
            if (a.str("t") == "reject") { finish(e, "rejected", a.str("reason") ?: "Declined"); return }
            synchronized(lock) { e.state = "sending" }
            paint(true)
            val buf = ByteArray(CHUNK)
            var sent = 0L
            while (!me.cancelled) {
                val n = f.read(buf)
                if (n < 0) break
                if (n == 0) continue
                lane.sendBytes(buf, 0, n)    // waits here whenever the link is full
                sent += n
                synchronized(lock) { e.done = sent }
                paint()
            }
            if (me.cancelled) { finish(e, "cancelled", "Cancelled"); return }
            if (sent != f.size) {
                tell(mapOf("t" to "cancel", "id" to e.id))
                finish(e, "failed", "The file changed while it was being sent")
                return
            }
            me.expecting = true
            lane.sendText(Json.stringify(mapOf("t" to "end", "id" to e.id)))
            val d = me.mail.poll(60, TimeUnit.SECONDS)
            me.expecting = false
            when {
                d != null && d.str("t") == "done" && d.bool("ok") == true -> { synchronized(lock) { e.done = f.size }; finish(e, "done", "Sent") }
                d != null && d.str("t") == "cancel" -> finish(e, "cancelled", "Cancelled")
                d != null && d.str("t") == "done" -> finish(e, "failed", "The other device could not save it")
                else -> finish(e, "failed", "The other device did not confirm")
            }
        } catch (ex: Exception) {
            finish(e, if (me.cancelled) "cancelled" else "failed", if (me.cancelled) "Cancelled" else "The link was lost")
        } finally {
            synchronized(lock) { if (out === me) out = null }
            try { f.close() } catch (x: Exception) { }
        }
    }

    /** The Cancel button. */
    fun cancel(id: String) {
        var tellThem = false
        val mine = synchronized(lock) {
            val o = out
            if (o != null && o.id == id) { o.cancelled = true; tellThem = true; o.mail.offer(CANCEL_MARK); null }
            else { val i = inc; if (i != null && i.id == id) { inc = null; i } else null }
        }
        if (tellThem) tell(mapOf("t" to "cancel", "id" to id))
        if (mine != null) {
            try { sink.abort() } catch (e: Exception) { }
            finish(mine.e, "cancelled", "Cancelled")
            tell(mapOf("t" to "cancel", "id" to id))
        }
    }

    /** The bridge fell down: stop everything cleanly. */
    fun linkDown() {
        val (i, o) = synchronized(lock) {
            queue.clear()
            val a = inc; inc = null
            Pair(a, out)
        }
        if (i != null) {
            try { sink.abort() } catch (e: Exception) { }
            finish(i.e, "failed", "The link was lost")
        }
        if (o != null) { o.cancelled = true; o.mail.offer(CANCEL_MARK) }
    }
}
