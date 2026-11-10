package com.rheo.ultracast.core

/** One laptop heard on the network. Nothing in here is secret. */
data class Laptop(val host: String, val port: Int, val name: String, val hid: String, val open: Boolean)

object Beacon {
    const val PORT = 8766
    private val hidRe = Regex("^[0-9a-f]{16}$")

    /** Reads one announcement. Anything that is not exactly an UltraCast note is ignored (returns null). */
    fun parse(packet: ByteArray, length: Int, fromHost: String): Laptop? {
        if (length <= 0 || length > 512) return null
        val m = Json.obj(String(packet, 0, length, Charsets.UTF_8)) ?: return null
        if (m.str("a") != "ultracast" || m.num("v") != 1.0) return null
        val port = m.num("port") ?: return null
        if (port < 1.0 || port > 65535.0 || port != Math.floor(port)) return null
        val hid = m.str("hid") ?: ""
        if (hid.isNotEmpty() && !hidRe.matches(hid)) return null
        val name = (m.str("name") ?: "Laptop").filter { it >= ' ' && it != '<' && it != '>' }.trim().take(40).ifEmpty { "Laptop" }
        return Laptop(fromHost, port.toInt(), name, hid, m.bool("open") == true)
    }
}
