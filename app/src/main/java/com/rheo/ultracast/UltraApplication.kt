package com.rheo.ultracast

import android.app.Application
import com.rheo.ultracast.rtc.UltraSessionImpl

/** Lives as long as the app does; holds the one connection to the laptop so turning the phone does not drop it. */
class UltraApplication : Application() {
    lateinit var session: UltraSessionImpl
        private set

    override fun onCreate() {
        super.onCreate()
        session = UltraSessionImpl(this)
    }
}
