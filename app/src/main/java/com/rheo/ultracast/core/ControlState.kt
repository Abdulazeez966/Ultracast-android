package com.rheo.ultracast.core

/** Asking the laptop for control: off -> asking -> on, and back. Mirrors the phone web page. */
class ControlState(
    private val send: (Map<String, Any?>) -> Unit,
    private val laneOpen: () -> Boolean,
    private val onChange: (state: String, note: String) -> Unit
) {
    var state: String = "off"
        private set
    private var askUntil = 0L

    private fun set(s: String, note: String) { state = s; onChange(s, note) }

    /** The Take control / Release button. */
    fun toggle(now: Long) {
        when (state) {
            "on" -> { send(mapOf("t" to "rel")); set("off", "") }
            "asking" -> {}
            else -> {
                if (!laneOpen()) { onChange("off", "The control link is not ready yet. Try again in a moment."); return }
                set("asking", "")
                askUntil = now + 60_000
                send(mapOf("t" to "req"))
            }
        }
    }

    fun onHost(m: Map<String, Any?>) {
        when (m.str("t")) {
            "grant" -> if (state == "asking") set("on", "") else send(mapOf("t" to "rel"))  // we gave up waiting: tell the laptop to let go
            "deny" -> set("off", "The laptop said no.")
            "revoked" -> if (state != "off") set("off", "Control was stopped on the laptop.")
        }
    }

    fun tick(now: Long) { if (state == "asking" && now >= askUntil) set("off", "The laptop did not answer.") }

    /** The phone went to the background: give control back at once. */
    fun pause() { if (state == "on") { send(mapOf("t" to "rel")) }; if (state != "off") set("off", "") }

    /** The link is gone. */
    fun linkDown() { if (state != "off") set("off", "") }
}
