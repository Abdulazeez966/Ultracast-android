package com.rheo.ultracast.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build

/**
 * Catches the sound this phone is playing (music, videos, games, social apps) so it can be sent to the laptop.
 * Android calls this "audio playback capture" (Android 10 and up). It needs the "Microphone" permission for the capture to
 * start, but it never records the microphone: only what other apps play. Apps that forbid being captured (many streaming and
 * calling apps) come out silent. Sound is cut into 20 ms pieces: [version 1][2-byte counter][960 stereo samples, 16 bit, 48000 Hz].
 */
class PhoneAudio(private val ctx: Context, private val sendChunk: (ByteArray) -> Boolean) {
    @Volatile var running = false
        private set
    private var rec: AudioRecord? = null
    private var thread: Thread? = null

    /** Returns null when sound capture started, otherwise the reason in plain words. */
    fun start(projection: MediaProjection): String? {
        if (Build.VERSION.SDK_INT < 29) return "Sending this phone's sound needs Android 10 or newer."
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return "Allow \"Microphone\" for UltraCast to send this phone's sound. UltraCast never records the microphone, only what apps play."
        }
        stop()
        return try {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val fmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord.Builder()
                .setAudioFormat(fmt)
                .setAudioPlaybackCaptureConfig(cfg)
                .setBufferSizeInBytes(Math.max(min, CHUNK * 8))
                .build()
            if (r.state != AudioRecord.STATE_INITIALIZED) { try { r.release() } catch (e: Exception) { }; return "Android would not start sound capture." }
            rec = r
            r.startRecording()
            running = true
            val t = Thread({ loop(r) }, "uc-phone-audio")
            t.isDaemon = true
            thread = t
            t.start()
            null
        } catch (e: Exception) {
            running = false
            "Android would not start sound capture."
        }
    }

    private fun loop(r: AudioRecord) {
        val buf = ByteArray(CHUNK)
        var seq = 0
        while (running) {
            val n = try { r.read(buf, 0, CHUNK) } catch (e: Exception) { -1 }
            if (n <= 0) { if (!running) break; try { Thread.sleep(10) } catch (e: Exception) { }; continue }
            val len = n - (n % 4)
            if (len <= 0) continue
            val out = ByteArray(3 + len)
            out[0] = 1
            out[1] = ((seq shr 8) and 0xff).toByte()
            out[2] = (seq and 0xff).toByte()
            System.arraycopy(buf, 0, out, 3, len)
            seq = (seq + 1) and 0xffff
            sendChunk(out)       // a chunk that cannot be sent right now is simply dropped; sound must never run behind
        }
    }

    fun stop() {
        running = false
        val r = rec
        rec = null
        try { r?.stop() } catch (e: Exception) { }
        try { thread?.join(200) } catch (e: Exception) { }
        thread = null
        try { r?.release() } catch (e: Exception) { }
    }

    companion object {
        const val RATE = 48000
        const val CHUNK = 960 * 4
    }
}
