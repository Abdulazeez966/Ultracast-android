package com.rheo.ultracast

import android.app.Activity
import android.os.Bundle

/**
 * An invisible screen opened from the notification's "Send clipboard" button.
 * Android only lets an app read the clipboard while one of its screens is in front, so this blink of a screen is how
 * text copied in ANOTHER app reaches the laptop. It sends the clipboard and closes itself.
 */
class ClipSendActivity : Activity() {
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !done) {
            done = true
            (application as UltraApplication).session.sendClipboardNow()
            finish()
            overridePendingTransition(0, 0)
        }
    }
}
