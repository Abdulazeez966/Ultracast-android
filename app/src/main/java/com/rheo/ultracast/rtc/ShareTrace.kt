package com.rheo.ultracast.rtc

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short diary of every step of "the laptop looks at / controls this phone": what was asked, what Android answered,
 * which step failed and Android's own words about why. Settings > Advanced > Screen sharing log shows it and copies it.
 * Nothing leaves the phone. Only steps and error names are written, never screen contents.
 */
object ShareTrace {
    private val lines = ArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized fun add(text: String) {
        lines.add(fmt.format(Date()) + "  " + text)
        while (lines.size > 200) lines.removeAt(0)
    }

    @Synchronized fun err(step: String, e: Throwable) {
        add("FAILED  " + step + ": " + e.javaClass.simpleName + " " + (e.message ?: "").take(300))
    }

    @Synchronized fun text(): String = if (lines.isEmpty()) "Nothing yet. Ask the laptop to show this phone, then come back." else lines.joinToString("\n")

    @Synchronized fun clear() { lines.clear() }
}
