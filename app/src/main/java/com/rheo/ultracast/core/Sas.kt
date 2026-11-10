package com.rheo.ultracast.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The matching number and the key proofs. These must give exactly the same answers as the laptop's
 * renderer/sas.js and server.js, which is checked by test vectors made by the laptop code itself.
 */
object Sas {
    private val rng = SecureRandom()

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) { val v = x.toInt() and 0xff; if (v < 16) sb.append('0'); sb.append(Integer.toHexString(v)) }
        return sb.toString()
    }

    fun hmacHex(key: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return hex(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
    }

    /** The "a=fingerprint:" lines of a call description, upper-cased, e.g. "SHA-256 AB:CD:...". */
    fun fingerprints(sdp: String): List<String> {
        val re = Regex("^a=fingerprint:(\\S+)\\s+(\\S+)", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        return re.findAll(sdp).map { (it.groupValues[1] + " " + it.groupValues[2]).uppercase() }.toList()
    }

    /** Four digits both sides can work out from the two descriptions of the same call, or null. */
    fun sas(localSdp: String, remoteSdp: String): String? {
        val uniq = (fingerprints(localSdp) + fingerprints(remoteSdp)).distinct().sorted()
        if (uniq.isEmpty()) return null
        val h = sha256(("ultracast-sas:" + uniq.joinToString("|")).toByteArray(Charsets.UTF_8))
        val n = ((h[0].toLong() and 0xff) shl 24) or ((h[1].toLong() and 0xff) shl 16) or ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
        return (n % 10000L).toString().padStart(4, '0')
    }

    /** What a returning phone sends to answer the laptop's challenge. */
    fun proofFor(secret: String, nonce: String): String = hmacHex(secret, "ultracast-proof:$nonce")

    /** What the laptop must send back so the phone knows it is the real laptop. */
    fun hostProofFor(secret: String, cnonce: String): String = hmacHex(secret, "ultracast-host:$cnonce")

    /**
     * The signature on a call description, so nobody in between can swap the call's encryption keys.
     * role is "host" for what the laptop made and "phone" for what this phone made; type is "offer" or "answer".
     */
    fun sdpMac(secret: String, role: String, type: String, sdp: String): String = hmacHex(secret, "ultracast-sdp:$role:$type:$sdp")

    fun randomHex(bytes: Int): String { val b = ByteArray(bytes); rng.nextBytes(b); return hex(b) }

    /** Compares two strings without stopping at the first difference. */
    fun safeEqual(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}
