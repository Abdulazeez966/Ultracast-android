package com.rheo.ultracast.core

/**
 * Works out which doors to knock on. Like walking down one street of a housing estate: we only try the houses
 * on our own street (the hotspot network), never the rest of the world.
 */
object Subnet {
    const val PORT = 8765
    private val PRIVATE_A = Regex("^10\\..*")
    private val PRIVATE_B = Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..*")
    private val PRIVATE_C = Regex("^192\\.168\\..*")

    fun isPrivate(ip: String): Boolean = PRIVATE_A.matches(ip) || PRIVATE_B.matches(ip) || PRIVATE_C.matches(ip)

    /** Only wifi-style and hotspot-style networks are searched. Mobile data (rmnet, ccmni...) belongs to the phone company: never knocked on. */
    fun searchableInterface(name: String): Boolean {
        val n = name.lowercase()
        return listOf("wlan", "swlan", "ap", "softap", "eth", "rndis", "usb").any { n.startsWith(it) }
    }

    private fun toInt(ip: String): Long? {
        val p = ip.split('.')
        if (p.size != 4) return null
        var v = 0L
        for (s in p) {
            val b = s.toIntOrNull() ?: return null
            if (b < 0 || b > 255) return null
            v = (v shl 8) or b.toLong()
        }
        return v
    }

    private fun toIp(v: Long): String = "${(v shr 24) and 255}.${(v shr 16) and 255}.${(v shr 8) and 255}.${v and 255}"

    /**
     * Every other address on our street. The street is our own network, but never wider than 254 houses:
     * on a bigger network only the 254 houses around our own number are tried.
     */
    fun hosts(myIp: String, prefix: Int): List<String> {
        val me = toInt(myIp) ?: return emptyList()
        if (!isPrivate(myIp) || prefix < 8 || prefix > 30) return emptyList()
        val usePrefix = if (prefix < 24) 24 else prefix
        val mask = (0xFFFFFFFFL shl (32 - usePrefix)) and 0xFFFFFFFFL
        val net = me and mask
        val bcast = net or (mask.inv() and 0xFFFFFFFFL)
        val out = ArrayList<String>()
        var a = net + 1
        while (a < bcast) {
            if (a != me) out.add(toIp(a))
            a++
        }
        return out
    }
}
