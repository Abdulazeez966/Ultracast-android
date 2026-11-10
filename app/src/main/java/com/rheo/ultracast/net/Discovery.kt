package com.rheo.ultracast.net

import android.content.Context
import com.rheo.ultracast.SeenLaptop
import com.rheo.ultracast.core.Beacon
import com.rheo.ultracast.core.Subnet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Finds laptops by knocking on the doors of the hotspot network: every few seconds it asks each address
 * "are you UltraCast?" (GET /ping on the usual port). The laptop answers with only its name.
 * Only wifi/hotspot-style networks are searched, never mobile data. Nothing secret is sent or received.
 */
class Discovery(@Suppress("unused") private val ctx: Context) {
    private val seen = MutableStateFlow<List<SeenLaptop>>(emptyList())
    val laptops: StateFlow<List<SeenLaptop>> = seen

    @Volatile private var running = false
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "uc-discovery").also { it.isDaemon = true; it.start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        seen.value = emptyList()
    }

    /** Our own addresses on wifi/hotspot-style networks, with the size of each network. */
    private fun myNetworks(): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        try {
            val all = NetworkInterface.getNetworkInterfaces() ?: return out
            for (nif in all) {
                if (!nif.isUp || nif.isLoopback || !Subnet.searchableInterface(nif.name)) continue
                for (ia in nif.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) out.add(Pair(a.hostAddress ?: continue, ia.networkPrefixLength.toInt()))
                }
            }
        } catch (e: Exception) { /* no network right now */ }
        return out
    }

    /** Ask one address (from a QR code) whether it is UltraCast. Returns it, or null. Call from a worker thread. */
    fun probe(host: String, port: Int): SeenLaptop? = knock(host, port)

    private fun knock(host: String, port: Int = Subnet.PORT): SeenLaptop? {
        var c: HttpURLConnection? = null
        try {
            c = URL("http://$host:$port/ping").openConnection() as HttpURLConnection
            c.connectTimeout = 400
            c.readTimeout = 800
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("Connection", "close")
            if (c.responseCode != 200) return null
            val buf = ByteArray(600)
            var n = 0
            c.inputStream.use { s ->
                while (n < buf.size) {
                    val r = s.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
            }
            val l = Beacon.parse(buf, n, host) ?: return null
            return SeenLaptop(l.host, l.port, l.name, l.hid, l.open, System.currentTimeMillis())
        } catch (e: Exception) {
            return null
        } finally {
            try { c?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun loop() {
        val pool = Executors.newFixedThreadPool(48) { r -> Thread(r, "uc-knock").also { it.isDaemon = true } }
        val table = HashMap<String, SeenLaptop>()
        try {
            while (running) {
                val hosts = myNetworks().flatMap { Subnet.hosts(it.first, it.second) }.distinct()
                val jobs = hosts.map { h -> Callable<SeenLaptop?> { knock(h) } }
                try {
                    for (f in pool.invokeAll(jobs, 8, TimeUnit.SECONDS)) {
                        try {
                            val l = f.get() ?: continue
                            table[l.host + ":" + l.port] = l
                        } catch (e: Exception) { /* that door did not answer */ }
                    }
                } catch (e: InterruptedException) {
                    break
                }
                val now = System.currentTimeMillis()
                val it = table.entries.iterator()
                while (it.hasNext()) if (now - it.next().value.lastSeen > 12000) it.remove()
                val list = table.values.sortedBy { it.name }
                if (list != seen.value) seen.value = list
                try { Thread.sleep(2000) } catch (e: InterruptedException) { break }
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
