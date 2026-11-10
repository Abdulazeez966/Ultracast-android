import com.rheo.ultracast.core.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Runs the phone's Handshake against the REAL laptop server (server.js), over a real WebSocket.
fun main(args: Array<String>) {
    val laptopDir = args[0]
    val peerJs = args[1]
    var passed = 0; var failed = 0
    fun check(n: String, c: Boolean) { if (c) { passed++; println("  ok   $n") } else { failed++; println("  FAIL $n") } }

    val proc = ProcessBuilder("node", peerJs, laptopDir).redirectErrorStream(false).start()
    val rx = BufferedReader(InputStreamReader(proc.inputStream))
    val toNode = proc.outputStream.bufferedWriter()
    var port = 0
    while (true) { val l = rx.readLine() ?: break; if (l.startsWith("PORT ")) { port = l.substring(5).trim().toInt(); break } }
    check("the real laptop server started", port > 0)

    // Returns "ready:true", "ready:false" or "failed:<reason>".
    fun attempt(mode: HandshakeMode): String {
        val result = LinkedBlockingQueue<String>()
        var hs: Handshake? = null
        val sendBox = arrayOfNulls<WebSocket>(1)
        hs = Handshake(mode, { m -> sendBox[0]?.sendText(Json.stringify(m), true) }, { t -> result.add("ready:$t") }, { r -> result.add("failed:$r") })
        val listener = object : WebSocket.Listener {
            override fun onOpen(ws: WebSocket) { sendBox[0] = ws; ws.request(1); hs!!.start() }
            override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                val m = Json.obj(data.toString()); if (m != null) hs!!.onMessage(m)
                ws.request(1); return CompletableFuture.completedFuture(null)
            }
            override fun onClose(ws: WebSocket, code: Int, reason: String): CompletionStage<*>? { result.add("closed"); return null }
        }
        val ws = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI("ws://127.0.0.1:$port/ws"), listener).get(5, TimeUnit.SECONDS)
        val r = result.poll(5, TimeUnit.SECONDS) ?: "timeout"
        try { ws.sendClose(1000, "bye") } catch (e: Exception) { }
        Thread.sleep(150)
        return r
    }

    check("a trusted phone with the right key gets in and the laptop proves itself", attempt(HandshakeMode.Trusted("dev1", "secret1")) == "ready:true")
    check("a wrong key is refused", attempt(HandshakeMode.Trusted("dev1", "not-the-secret")) == "failed:bad-proof")
    check("an unknown device is refused", attempt(HandshakeMode.Trusted("nobody", "x")) == "failed:unknown-device")
    check("a new phone is refused while the laptop is not adding devices", attempt(HandshakeMode.NewPhone("Pixel")) == "failed:expired")
    toNode.write("OPEN\n"); toNode.flush()
    Thread.sleep(400)
    check("a new phone is welcomed while 'Add new device' is open", attempt(HandshakeMode.NewPhone("Pixel")) == "ready:false")

    toNode.close()
    proc.waitFor(5, TimeUnit.SECONDS)
    println("$passed handshake checks passed" + if (failed > 0) ", $failed FAILED" else "")
    if (failed > 0) System.exit(1)
}
