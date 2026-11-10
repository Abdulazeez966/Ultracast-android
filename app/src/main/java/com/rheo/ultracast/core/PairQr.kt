package com.rheo.ultracast.core

import java.net.URLDecoder

/** What the laptop's pairing QR code says: where to find the laptop. It holds no secret and cannot add a phone by itself (the matching number still decides). */
data class PairInfo(val hosts: List<String>, val port: Int, val name: String)

object PairQr {
    private val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    /** Only ordinary home/hotspot addresses are accepted, so a code cannot point the phone at the internet. */
    private fun privateV4(h: String): Boolean {
        val m = ipv4.matchEntire(h) ?: return false
        val p = m.groupValues.drop(1).map { it.toIntOrNull() ?: return false }
        if (p.any { it !in 0..255 }) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) || (p[0] == 169 && p[1] == 254)
    }

    /** ultracast://pair?a=10.0.0.2,192.168.43.5&p=8765&n=My%20Laptop  ->  PairInfo, or null for anything else. */
    fun parse(text: String): PairInfo? {
        val t = text.trim()
        if (t.length > 400 || !t.startsWith("ultracast://pair?")) return null
        val q = HashMap<String, String>()
        for (part in t.substringAfter('?').split('&')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            try { q[part.substring(0, i)] = URLDecoder.decode(part.substring(i + 1), "UTF-8") } catch (e: Exception) { return null }
        }
        val hosts = (q["a"] ?: return null).split(',').map { it.trim() }.filter { privateV4(it) }.distinct().take(6)
        if (hosts.isEmpty()) return null
        val port = q["p"]?.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val name = (q["n"] ?: "Laptop").filter { it >= ' ' && it != '<' && it != '>' }.trim().take(40).ifEmpty { "Laptop" }
        return PairInfo(hosts, port, name)
    }
}
