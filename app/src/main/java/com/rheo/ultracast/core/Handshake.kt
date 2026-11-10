package com.rheo.ultracast.core

/** How this phone introduces itself to a laptop. */
sealed class HandshakeMode {
    /** A brand-new phone: the laptop is open for new devices and the owner will compare a number. */
    class NewPhone(val name: String) : HandshakeMode()
    /** A phone the laptop already trusts: it proves it holds the key without sending it. */
    class Trusted(val deviceId: String, val secret: String) : HandshakeMode()
}

/**
 * The opening conversation with the laptop (see server.js). One instance per connection.
 *   new phone:     hello(pair) -> ready                        -> the pairing call follows
 *   trusted phone: hello(id) -> challenge -> proof -> ready(+hostProof) -> the real call follows
 */
class Handshake(
    private val mode: HandshakeMode,
    private val send: (Map<String, Any?>) -> Unit,
    private val onReady: (trusted: Boolean) -> Unit,
    private val onFailed: (reason: String) -> Unit
) {
    private var cnonce = ""
    private var finished = false

    fun start() {
        when (mode) {
            is HandshakeMode.NewPhone -> send(mapOf("type" to "hello", "role" to "viewer", "pair" to true, "name" to mode.name))
            is HandshakeMode.Trusted -> send(mapOf("type" to "hello", "role" to "viewer", "deviceId" to mode.deviceId))
        }
    }

    /** Feed every text message from the laptop's front desk in here. Returns true if it was part of the handshake. */
    fun onMessage(m: Map<String, Any?>): Boolean {
        if (finished) return false
        when (m.str("type")) {
            "challenge" -> {
                val t = mode as? HandshakeMode.Trusted ?: return true
                val nonce = m.str("nonce") ?: return true
                cnonce = Sas.randomHex(16)
                send(mapOf("type" to "proof", "mac" to Sas.proofFor(t.secret, nonce), "cnonce" to cnonce))
            }
            "ready" -> {
                if (mode is HandshakeMode.Trusted) {
                    val hp = m.str("hostProof")
                    // The other end must prove it is the laptop this phone was added to.
                    if (m.bool("trusted") != true || hp == null || cnonce.isEmpty() || !Sas.safeEqual(hp, Sas.hostProofFor(mode.secret, cnonce))) {
                        finished = true; onFailed("not-the-laptop"); return true
                    }
                }
                finished = true
                onReady(m.bool("trusted") == true)
            }
            "error" -> { finished = true; onFailed(m.str("reason") ?: "unknown") }
            else -> return false
        }
        return true
    }

    companion object {
        /** Plain words for each reason. */
        fun explain(reason: String): String = when (reason) {
            "expired" -> "The laptop is not adding new devices right now. Press Add new device on the laptop and try again."
            "bad-token" -> "The laptop did not accept this phone."
            "locked" -> "Too many wrong tries. Wait a minute and try again."
            "busy" -> "Another phone is already connected to this laptop."
            "unknown-device" -> "The laptop no longer trusts this phone. Add it again from the laptop (Devices, Add new device)."
            "bad-proof" -> "The laptop did not accept this phone. Add it again from the laptop."
            "not-the-laptop" -> "This is not the laptop this phone was added to, so UltraCast stopped."
            "bad-host-key" -> "The laptop app is not set up right."
            else -> "Could not connect to the laptop."
        }
    }
}
