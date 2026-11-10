import com.rheo.ultracast.core.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

var ok = 0
var bad = 0
fun check(name: String, cond: Boolean) { if (cond) { ok++; println("  ok   $name") } else { bad++; println("  FAIL $name") } }
fun until(ms: Long, f: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (f()) return true; Thread.sleep(10) }; return f() }

@Suppress("UNCHECKED_CAST")
fun main(args: Array<String>) {
    val fx = Json.parse(File(args[0]).readText()) as Map<String, Any?>

    // ---------- Json ----------
    run {
        val v = Json.parse("""{"a":1,"b":[true,null,"x\né\"q"],"c":{"d":-2.5e1}}""") as Map<String, Any?>
        check("json parses objects, arrays, escapes and numbers", v["a"] == 1.0 && (v["b"] as List<*>)[2] == "x\né\"q" && ((v["c"] as Map<*, *>)["d"] == -25.0))
        check("json writes whole numbers without .0", Json.stringify(mapOf("n" to 3.0, "m" to 5L, "s" to "a\"b\u0001")) == """{"n":3,"m":5,"s":"a\"b\u0001"}""")
        check("json round-trips", Json.parse(Json.stringify(v)) == v)
        run {
            val ok1 = PairQr.parse("ultracast://pair?a=192.168.43.5,10.0.0.2&p=8765&n=My%20Laptop")
            check("pairing code: reads addresses, port and name", ok1 != null && ok1.hosts == listOf("192.168.43.5", "10.0.0.2") && ok1.port == 8765 && ok1.name == "My Laptop")
            check("pairing code: refuses public addresses", PairQr.parse("ultracast://pair?a=8.8.8.8&p=8765&n=x") == null)
            check("pairing code: keeps only the private ones", PairQr.parse("ultracast://pair?a=8.8.8.8,192.168.1.9&p=1&n=x")?.hosts == listOf("192.168.1.9"))
            check("pairing code: refuses other text and bad ports", PairQr.parse("http://evil/") == null && PairQr.parse("ultracast://pair?a=10.0.0.2&p=99999&n=x") == null && PairQr.parse("ultracast://pair?a=10.0.0.2&n=x") == null)
            check("pairing code: cleans the name", PairQr.parse("ultracast://pair?a=10.0.0.2&p=80&n=%3Cb%3EHi%3C%2Fb%3E")?.name == "bHi/b")
        }
        check("json rejects junk", Json.tryParse("{\"a\":") == null && Json.tryParse("[1,2") == null && Json.tryParse("{} x") == null && Json.tryParse("") == null)
        check("json refuses absurd nesting", Json.tryParse("[".repeat(100) + "]".repeat(100)) == null)
    }

    // ---------- Sas, HMAC, proofs: identical to the laptop code ----------
    run {
        val cases = fx["sas"] as List<Map<String, Any?>>
        check("matching number equals the laptop's for ${cases.size} sample calls", cases.all { Sas.sas(it["local"] as String, it["remote"] as String) == it["sas"] })
        check("order of the two sides does not matter", cases.all { Sas.sas(it["remote"] as String, it["local"] as String) == it["sasSwapped"] })
        check("a swapped fingerprint changes the number", cases.take(10).count { Sas.sas(it["local"] as String, cases[0]["remote"] as String) != it["sas"] } >= 8)
        check("no fingerprints gives no number", Sas.sas("v=0", "v=0") == null)
        val hm = fx["hmac"] as List<Map<String, Any?>>
        check("HMAC equals the laptop's (short, long and unicode keys)", hm.all { Sas.hmacHex(it["key"] as String, it["msg"] as String) == it["hex"] })
        val pr = fx["proofs"] as List<Map<String, Any?>>
        check("returning-phone proof equals the server's", pr.all { Sas.proofFor(it["secret"] as String, it["nonce"] as String) == it["proof"] })
        check("laptop proof equals the server's", pr.all { Sas.hostProofFor(it["secret"] as String, it["cnonce"] as String) == it["hostProof"] })
        val sm = fx["sdpMacs"] as List<Map<String, Any?>>
        check("call-description signature equals the laptop's", sm.size >= 8 && sm.all { Sas.sdpMac(it["secret"] as String, it["role"] as String, it["type"] as String, it["sdp"] as String) == it["mac"] })
        check("SHA-256 works", Sas.hex(Sas.sha256("abc".toByteArray())) == (fx["sha256"] as Map<String, Any?>)["hex"])
        check("random hex has the right length and varies", Sas.randomHex(16).length == 32 && Sas.randomHex(16) != Sas.randomHex(16))
    }

    // ---------- Subnet (which doors to knock on) ----------
    run {
        val h = Subnet.hosts("192.168.43.1", 24)
        check("a hotspot street has 253 other houses", h.size == 253 && "192.168.43.1" !in h && "192.168.43.2" in h && "192.168.43.254" in h)
        check("network and broadcast addresses are never knocked on", "192.168.43.0" !in h && "192.168.43.255" !in h)
        check("a small network is respected", Subnet.hosts("10.0.0.5", 28).size == 13)
        check("a big network is cut to the 254 around us", Subnet.hosts("10.1.7.9", 16).size == 253 && Subnet.hosts("10.1.7.9", 16).all { it.startsWith("10.1.7.") })
        check("public or odd addresses give nothing", Subnet.hosts("8.8.8.8", 24).isEmpty() && Subnet.hosts("junk", 24).isEmpty() && Subnet.hosts("192.168.1.1", 31).isEmpty())
        check("only wifi-style interfaces are searched", Subnet.searchableInterface("wlan0") && Subnet.searchableInterface("swlan0") && Subnet.searchableInterface("ap0") && !Subnet.searchableInterface("rmnet_data1") && !Subnet.searchableInterface("ccmni0") && !Subnet.searchableInterface("lo"))
    }

    // ---------- Beacon ----------
    run {
        fun p(s: String) = Beacon.parse(s.toByteArray(), s.toByteArray().size, "192.168.43.7")
        val good = p("""{"a":"ultracast","v":1,"port":8765,"name":"My <PC>","open":true,"hid":"0123456789abcdef"}""")
        check("a real note is read", good != null && good.port == 8765 && good.name == "My PC" && good.open && good.host == "192.168.43.7" && good.hid == "0123456789abcdef")
        check("other apps' notes and junk are ignored", p("""{"a":"other","v":1,"port":1}""") == null && p("not json") == null && p("""{"a":"ultracast","v":2,"port":1}""") == null)
        check("bad ports and bad name tags are ignored", p("""{"a":"ultracast","v":1,"port":0}""") == null && p("""{"a":"ultracast","v":1,"port":70000}""") == null && p("""{"a":"ultracast","v":1,"port":80,"hid":"zz"}""") == null)
        check("oversized packets are ignored", Beacon.parse(ByteArray(600) { 'a'.code.toByte() }, 600, "1.2.3.4") == null)
    }

    // ---------- Handshake against a pretend laptop ----------
    run {
        val secret = "ab".repeat(32)
        fun laptop(mode: HandshakeMode, honest: Boolean): Triple<Boolean?, String?, List<Map<String, Any?>>> {
            val sent = ArrayList<Map<String, Any?>>()
            var ready: Boolean? = null
            var failed: String? = null
            lateinit var h: Handshake
            h = Handshake(mode, { m -> sent.add(m) }, { ready = it }, { failed = it })
            h.start()
            if (mode is HandshakeMode.Trusted) {
                h.onMessage(mapOf("type" to "challenge", "nonce" to "11".repeat(16)))
                val proof = sent.last()
                val goodProof = proof["mac"] == Sas.proofFor(secret, "11".repeat(16))
                val cn = proof["cnonce"] as String
                val hp = if (honest) Sas.hostProofFor(secret, cn) else Sas.hostProofFor("cd".repeat(32), cn)
                h.onMessage(mapOf("type" to "ready", "role" to "viewer", "trusted" to goodProof, "hostProof" to hp))
            } else {
                h.onMessage(mapOf("type" to "ready", "role" to "viewer", "trusted" to false))
            }
            return Triple(ready, failed, sent)
        }
        val a = laptop(HandshakeMode.Trusted("dev1", secret), true)
        check("trusted phone: sends its id, answers the challenge, accepts the real laptop", a.first == true && a.third[0]["deviceId"] == "dev1" && a.third[1]["type"] == "proof" && !a.third[0].containsKey("secret"))
        val b = laptop(HandshakeMode.Trusted("dev1", secret), false)
        check("trusted phone: refuses a laptop that cannot prove itself", b.first == null && b.second == "not-the-laptop")
        val c = laptop(HandshakeMode.NewPhone("Pixel 8"), true)
        check("new phone: says pair with its name and no secret", c.first == false && c.third[0]["pair"] == true && c.third[0]["name"] == "Pixel 8")
        var why: String? = null
        val h2 = Handshake(HandshakeMode.NewPhone("x"), {}, {}, { why = it })
        h2.onMessage(mapOf("type" to "error", "reason" to "expired"))
        check("laptop errors are passed on, with plain words", why == "expired" && Handshake.explain("expired").contains("Add new device"))
        val h3 = Handshake(HandshakeMode.Trusted("d", secret), {}, {}, { why = it })
        h3.onMessage(mapOf("type" to "ready", "trusted" to true))
        check("a trusted ready with no laptop proof is refused", why == "not-the-laptop")
    }

    // ---------- Typing ----------
    run {
        val out = ArrayList<Map<String, Any?>>()
        val t = Typing { out.add(it) }
        var box = t.fresh()
        fun type(newText: String, composing: Boolean) { if (t.onChanged(newText, composing)) box = t.fresh() else box = newText }
        type(Typing.SENT + "a", false)
        check("a letter is typed", out.last() == mapOf("t" to "k", "s" to "a") && box == Typing.SENT)
        type("", false)
        check("deleting the invisible mark is Backspace", out.last() == mapOf("t" to "key", "k" to "Backspace"))
        out.clear()
        type(Typing.SENT + "h", true); type(Typing.SENT + "he", true); type(Typing.SENT + "hel", true)
        check("composed word is sent as it grows", out.map { it["s"] }.joinToString("") == "hel")
        out.clear()
        type(Typing.SENT + "help", true)                 // the keyboard replaces "hel" with "help"
        check("a suggestion only adds the new letter", out.size == 1 && out[0]["s"] == "p")
        out.clear()
        type(Typing.SENT + "held", true)                 // the keyboard swaps the last letter
        check("a swapped letter is one Backspace then the new letter", out.size == 2 && out[0]["k"] == "Backspace" && out[1]["s"] == "d")
        out.clear()
        type(Typing.SENT + "held ", false)               // word finished with a space
        check("finishing the word adds only the space", out.size == 1 && out[0]["s"] == " ")
        out.clear(); t.enter()
        check("Enter is sent", out[0] == mapOf("t" to "key", "k" to "Enter"))
    }

    // ---------- Gestures ----------
    run {
        val out = ArrayList<Map<String, Any?>>()
        var buzz = 0
        val g = Gestures({ out.add(it) }, { buzz++ })
        g.viewport = Viewport(0.0, 0.0, 400.0, 200.0, 1920.0, 1080.0)   // picture is letterboxed: 355.55 wide, 200 tall, centred
        g.down(listOf(Pt(200.0, 100.0)), 0)
        g.up(0, 100)
        check("a tap moves there and clicks", out.size == 2 && out[0]["t"] == "m" && (out[0]["x"] as Double) in 0.49..0.51 && (out[0]["y"] as Double) in 0.49..0.51 && out[1] == mapOf("t" to "c", "b" to "l"))
        out.clear()
        g.down(listOf(Pt(100.0, 100.0)), 0); out.clear()
        g.tick(400); check("no right-click before 0.5 s", out.isEmpty())
        g.tick(520); g.up(0, 600)
        check("long press is one right-click and a buzz, and no left click", out == listOf(mapOf("t" to "c", "b" to "r")) && buzz == 1)
        out.clear()
        g.down(listOf(Pt(100.0, 100.0)), 0); out.clear()
        g.move(listOf(Pt(130.0, 100.0)), 20); g.move(listOf(Pt(160.0, 100.0)), 40); g.up(0, 60)
        check("touch drag: press, moves, release", out.first() == mapOf("t" to "d", "b" to "l") && out.last() == mapOf("t" to "u", "b" to "l") && out.count { it["t"] == "m" } == 2)
        out.clear()
        g.down(listOf(Pt(100.0, 100.0)), 0); g.move(listOf(Pt(130.0, 100.0)), 20); out.clear(); g.tick(900)
        check("moving cancels the long press", out.isEmpty())
        g.up(0, 950); out.clear()
        g.down(listOf(Pt(100.0, 80.0), Pt(140.0, 80.0)), 0)
        g.move(listOf(Pt(100.0, 100.0), Pt(140.0, 100.0)), 10); g.move(listOf(Pt(100.0, 130.0), Pt(140.0, 130.0)), 20)
        check("two fingers moving together scroll", out.isNotEmpty() && out.all { it["t"] == "w" } && out.sumOf { it["dy"] as Double } == 50.0)
        g.up(1, 30); g.up(0, 40); out.clear()
        g.down(listOf(Pt(100.0, 100.0), Pt(140.0, 100.0)), 0)
        g.move(listOf(Pt(70.0, 100.0), Pt(170.0, 100.0)), 10)
        g.move(listOf(Pt(20.0, 100.0), Pt(220.0, 100.0)), 20)
        check("two fingers spreading zoom in", out.any { it["t"] == "z" && (it["dz"] as Int) > 0 })
        g.up(0, 30); out.clear()
        g.mode = "pad"
        g.down(listOf(Pt(100.0, 100.0)), 0)
        check("trackpad mode: touching does not jump the pointer", out.isEmpty())
        g.move(listOf(Pt(135.0, 100.0)), 20)
        check("trackpad mode: dragging moves it relatively", out.size == 1 && out[0]["t"] == "m")
        g.up(0, 30)
        out.clear()
        g.down(listOf(Pt(1.0, 1.0)), 0); g.down(listOf(Pt(1.0, 1.0), Pt(2.0, 2.0), Pt(3.0, 3.0)), 5); g.up(0, 10)
        check("three fingers do nothing", out.none { it["t"] == "c" })
    }

    // ---------- Control state ----------
    run {
        val sent = ArrayList<Map<String, Any?>>()
        var lane = true
        val log = ArrayList<String>()
        val c = ControlState({ sent.add(it) }, { lane }, { s, n -> log.add("$s|$n") })
        lane = false; c.toggle(0)
        check("asking while the lane is not ready explains and stays off", c.state == "off" && sent.isEmpty() && log.last().contains("not ready"))
        lane = true; c.toggle(0)
        check("asking sends a request", c.state == "asking" && sent.last() == mapOf("t" to "req"))
        c.onHost(mapOf("t" to "grant"))
        check("grant turns control on", c.state == "on")
        c.toggle(10)
        check("releasing tells the laptop", c.state == "off" && sent.last() == mapOf("t" to "rel"))
        c.toggle(20); c.onHost(mapOf("t" to "deny"))
        check("deny turns it off with a message", c.state == "off" && log.last().contains("no"))
        c.toggle(30); c.tick(30 + 61_000)
        check("no answer in 60 s gives up", c.state == "off" && log.last().contains("did not answer"))
        sent.clear(); c.onHost(mapOf("t" to "grant"))
        check("a late grant after giving up is handed back", c.state == "off" && sent.last() == mapOf("t" to "rel"))
        c.toggle(0); c.onHost(mapOf("t" to "grant")); c.onHost(mapOf("t" to "revoked"))
        check("the laptop stopping control is shown", c.state == "off" && log.last().contains("stopped on the laptop"))
        c.toggle(0); c.onHost(mapOf("t" to "grant")); sent.clear(); c.pause()
        check("going to the background releases control", c.state == "off" && sent.last() == mapOf("t" to "rel"))
    }

    // ---------- File transfer: two engines facing each other ----------
    run {
        class Pipe { lateinit var other: TransferEngine; val q = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } } }
        class MemSink(val answer: (String, Long) -> OfferResult) : Sink {
            var buf = java.io.ByteArrayOutputStream(); var saved: ByteArray? = null; var name = ""; var aborted = 0
            override fun offer(name: String, size: Long): OfferResult { this.name = name; buf = java.io.ByteArrayOutputStream(); return answer(name, size) }
            override fun chunk(data: ByteArray) { buf.write(data) }
            override fun end(): EndResult { saved = buf.toByteArray(); return EndResult(true, "Downloads/UltraCast") }
            override fun abort() { aborted++ }
        }
        class MemSource(override val name: String, val data: ByteArray, val slow: Boolean = false) : Source {
            override val size = data.size.toLong(); var pos = 0
            override fun read(buf: ByteArray): Int { if (pos >= data.size) return -1; if (slow) Thread.sleep(5); val n = Math.min(buf.size, data.size - pos); System.arraycopy(data, pos, buf, 0, n); pos += n; return n }
            override fun close() {}
        }
        fun pair(sinkA: Sink, sinkB: Sink, bigOk: Boolean = true): Triple<TransferEngine, TransferEngine, Pair<ArrayList<Entry>, ArrayList<Entry>>> {
            val pa = Pipe(); val pb = Pipe()
            val la = ArrayList<Entry>(); val lb = ArrayList<Entry>()
            val laneA = object : Lane {
                override fun sendText(s: String) { pa.q.execute { pa.other.onText(s) } }
                override fun sendBytes(b: ByteArray, off: Int, len: Int) { val c = b.copyOfRange(off, off + len); pa.q.execute { pa.other.onBinary(c) } }
            }
            val laneB = object : Lane {
                override fun sendText(s: String) { pb.q.execute { pb.other.onText(s) } }
                override fun sendBytes(b: ByteArray, off: Int, len: Int) { val c = b.copyOfRange(off, off + len); pb.q.execute { pb.other.onBinary(c) } }
            }
            val a = TransferEngine("P", laneA, sinkA, { _, _ -> bigOk }, { synchronized(la) { la.clear(); la.addAll(it) } })
            val b = TransferEngine("L", laneB, sinkB, { _, _ -> true }, { synchronized(lb) { lb.clear(); lb.addAll(it) } })
            pa.other = b; pb.other = a
            return Triple(a, b, Pair(la, lb))
        }
        fun state(l: ArrayList<Entry>) = synchronized(l) { l.firstOrNull()?.state }

        val data = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val sinkB = MemSink { _, _ -> OfferResult(true, "report.bin") }
        val (a, _, lists) = pair(MemSink { _, _ -> OfferResult(true) }, sinkB)
        a.sendFiles(listOf(MemSource("report.bin", data)))
        check("accepted file arrives byte for byte", until(5000) { sinkB.saved != null } && sinkB.saved!!.contentEquals(data))
        check("both sides end 'done'", until(3000) { state(lists.first) == "done" && state(lists.second) == "done" })
        check("receiver's list says where it was saved", synchronized(lists.second) { lists.second.first().path == "Downloads/UltraCast" })

        val sinkC = MemSink { _, _ -> OfferResult(false, reason = "Declined on the laptop") }
        val (a2, _, l2) = pair(MemSink { _, _ -> OfferResult(true) }, sinkC)
        a2.sendFiles(listOf(MemSource("no.bin", ByteArray(100))))
        check("declined file is reported and nothing is saved", until(3000) { state(l2.first) == "rejected" } && synchronized(l2.first) { l2.first.first().note == "Declined on the laptop" } && sinkC.saved == null)

        val sinkD = MemSink { _, _ -> OfferResult(true) }
        val (a3, _, l3) = pair(MemSink { _, _ -> OfferResult(true) }, sinkD)
        val big = ByteArray(2_000_000) { 7 }
        a3.sendFiles(listOf(MemSource("big.bin", big, slow = true)))
        until(3000) { synchronized(l3.first) { l3.first.firstOrNull()?.state == "sending" && l3.first.first().done > 0 } }
        a3.cancel(synchronized(l3.first) { l3.first.first().id })
        check("cancel mid-way stops both sides and discards the partial file", until(4000) { state(l3.first) == "cancelled" && state(l3.second) == "cancelled" } && sinkD.saved == null && sinkD.aborted >= 1)

        val (a4, b4, l4) = pair(MemSink { _, _ -> OfferResult(true) }, MemSink { _, _ -> OfferResult(true) })
        a4.sendFiles(listOf(MemSource("one.bin", ByteArray(20_000)), MemSource("two.bin", ByteArray(30_000))))
        check("two files queue and both arrive", until(6000) { synchronized(l4.first) { l4.first.count { it.state == "done" } == 2 } })

        val sinkE = MemSink { _, _ -> OfferResult(true) }
        val (a5, b5, l5) = pair(MemSink { _, _ -> OfferResult(true) }, sinkE, bigOk = false)
        a5.sendFiles(listOf(object : Source {
            override val name = "huge.bin"; override val size = 2L * 1024 * 1024 * 1024
            override fun read(buf: ByteArray) = -1; override fun close() {}
        }))
        check("a file over 1 GB asks first and 'no' sends nothing", until(3000) { state(l5.first) == "cancelled" } && sinkE.saved == null)

        // a hostile or confused sender: announces 10 bytes, sends 20
        val sinkF = MemSink { _, _ -> OfferResult(true) }
        val told = ArrayList<String>()
        val eng = TransferEngine("X", object : Lane { override fun sendText(s: String) { synchronized(told) { told.add(s) } }; override fun sendBytes(b: ByteArray, off: Int, len: Int) {} }, sinkF, { _, _ -> true }, {})
        eng.onText("""{"t":"offer","id":"z1","name":"x.bin","size":10}""")
        until(2000) { synchronized(told) { told.any { it.contains("accept") } } }
        eng.onBinary(ByteArray(20))
        check("more data than announced aborts the transfer and tells the sender", sinkF.aborted == 1 && synchronized(told) { told.any { it.contains("cancel") } })
        eng.onText("""{"t":"offer","id":"z2","name":"y.bin","size":-5}""")
        eng.onText("""{"t":"offer","id":"${"i".repeat(60)}","name":"y.bin","size":5}""")
        eng.onText("""{"t":"offer","id":"z3","name":"y.bin","size":1.5}""")
        Thread.sleep(200)
        check("malformed offers are ignored", synchronized(told) { told.none { it.contains("z2") || it.contains("z3") } })
        // a second offer while one is being received is refused
        val sinkG = MemSink { _, _ -> OfferResult(true) }
        val told2 = ArrayList<String>()
        val eng2 = TransferEngine("X", object : Lane { override fun sendText(s: String) { synchronized(told2) { told2.add(s) } }; override fun sendBytes(b: ByteArray, off: Int, len: Int) {} }, sinkG, { _, _ -> true }, {})
        eng2.onText("""{"t":"offer","id":"a1","name":"a.bin","size":10}""")
        until(2000) { synchronized(told2) { told2.any { it.contains("accept") } } }
        eng2.onText("""{"t":"offer","id":"a2","name":"b.bin","size":10}""")
        check("a second offer while busy is refused", until(2000) { synchronized(told2) { told2.any { it.contains("reject") && it.contains("a2") } } })
        eng2.onBinary(ByteArray(5)); eng2.onText("""{"t":"end","id":"a1"}""")
        check("an incomplete file is not saved", until(2000) { synchronized(told2) { told2.any { it.contains("\"done\"") && it.contains("false") } } } && sinkG.saved == null)
    }

    println("\n$ok checks passed" + if (bad > 0) ", $bad FAILED" else "")
    System.exit(if (bad > 0) 1 else 0)
}
