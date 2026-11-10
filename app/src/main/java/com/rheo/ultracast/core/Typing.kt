package com.rheo.ultracast.core

/**
 * Turns what the phone keyboard types into key messages for the laptop.
 * The keyboard only talks to a text box, so we keep a hidden box that always holds one invisible character
 * (SENT). If that character disappears, the user pressed Backspace on an empty box.
 */
class Typing(private val out: (Map<String, Any?>) -> Unit) {
    companion object { const val SENT = "​" }

    private var comp = ""   // text of the word still being composed (already sent)

    /** The text to put in the hidden box to start fresh. */
    fun fresh(): String { comp = ""; return SENT }

    /**
     * The hidden box changed. composing = the keyboard is still forming a word.
     * Returns true if the caller must put the box back to fresh().
     */
    fun onChanged(text: String, composing: Boolean): Boolean {
        val cur = text.replace(SENT, "")
        if (composing) { diff(cur); return false }
        if (comp.isNotEmpty()) { diff(cur); comp = ""; return true }  // the word was just finished
        if (!text.contains(SENT) && cur.isEmpty()) { out(mapOf("t" to "key", "k" to "Backspace")); return true }
        if (cur.isNotEmpty()) out(mapOf("t" to "k", "s" to cur))
        return true
    }

    fun enter() { comp = ""; out(mapOf("t" to "key", "k" to "Enter")) }

    private fun diff(cur: String) {
        var i = 0
        while (i < comp.length && i < cur.length && comp[i] == cur[i]) i++
        for (n in comp.length - i downTo 1) out(mapOf("t" to "key", "k" to "Backspace"))
        if (cur.length > i) out(mapOf("t" to "k", "s" to cur.substring(i)))
        comp = cur
    }
}
