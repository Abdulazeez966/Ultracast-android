import com.rheo.ultracast.core.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Base64

// Runs the Android transfer engine against the REAL laptop transfer.js, over a pipe.
fun main(args: Array<String>) {
    val laptopDir = args[0]
    val peerJs = args[1]
    var passed = 0; var failed = 0
    fun check(n: String, c: Boolean) { if (c) { passed++; println("  ok   $n") } else { failed++; println("  FAIL $n") } }

    val proc = ProcessBuilder("node", peerJs, laptopDir).redirectErrorStream(false).start()
    val toNode = proc.outputStream.bufferedWriter()
    val rx = BufferedReader(InputStreamReader(proc.inputStream))
    fun write(s: String) = synchronized(toNode) { toNode.write(s); toNode.write("\n"); toNode.flush() }

    val nodeSaid = ArrayList<String>()
    var saved: ByteArray? = null
    val buf = java.io.ByteArrayOutputStream()
    val list = ArrayList<Entry>()
    val sink = object : Sink {
        override fun offer(name: String, size: Long): OfferResult { buf.reset(); return OfferResult(true, name) }
        override fun chunk(data: ByteArray) { buf.write(data) }
        override fun end(): EndResult { saved = buf.toByteArray(); return EndResult(true, "memory") }
        override fun abort() {}
    }
    val lane = object : Lane {
        override fun sendText(s: String) = write("T $s")
        override fun sendBytes(b: ByteArray, off: Int, len: Int) = write("B " + Base64.getEncoder().encodeToString(b.copyOfRange(off, off + len)))
    }
    val engine = TransferEngine("P", lane, sink, { _, _ -> true }, { synchronized(list) { list.clear(); list.addAll(it) } })
    val reader = Thread {
        while (true) {
            val line = rx.readLine() ?: break
            when {
                line.startsWith("T ") -> engine.onText(line.substring(2))
                line.startsWith("B ") -> engine.onBinary(Base64.getDecoder().decode(line.substring(2)))
                else -> synchronized(nodeSaid) { nodeSaid.add(line) }
            }
        }
    }
    reader.isDaemon = true; reader.start()
    fun until(ms: Long, f: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(20) }; return f() }

    // phone -> laptop
    val data = ByteArray(600_000) { ((it * 17) % 253).toByte() }
    var pos = 0
    engine.sendFiles(listOf(object : Source {
        override val name = "from-phone.bin"; override val size = data.size.toLong()
        override fun read(buf: ByteArray): Int { if (pos >= data.size) return -1; val n = Math.min(buf.size, data.size - pos); System.arraycopy(data, pos, buf, 0, n); pos += n; return n }
        override fun close() {}
    }))
    val want = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    check("the real laptop engine receives the phone's file intact", until(20000) { synchronized(nodeSaid) { nodeSaid.contains("R $want ${data.size}") } })
    check("the phone engine sees it as done", until(5000) { synchronized(list) { list.firstOrNull()?.state == "done" } })

    // laptop -> phone
    write("SEND 400000")
    check("the phone engine receives the real laptop engine's file intact", until(20000) { saved != null } && saved!!.size == 400_000 && saved!!.indices.all { saved!![it] == ((it * 31) % 251).toByte() })
    check("the real laptop engine sees it as done", until(5000) { synchronized(nodeSaid) { nodeSaid.contains("S done") } })

    println("\n$passed interop checks passed" + if (failed > 0) ", $failed FAILED" else "")
    proc.destroy()
    System.exit(if (failed > 0) 1 else 0)
}
