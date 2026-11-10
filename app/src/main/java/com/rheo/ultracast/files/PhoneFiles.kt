package com.rheo.ultracast.files

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.rheo.ultracast.core.EndResult
import com.rheo.ultracast.core.OfferResult
import com.rheo.ultracast.core.Sink
import com.rheo.ultracast.core.Source
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Cleans a file name sent by the laptop so it can never point to another folder. */
fun safeFileName(raw: String): String {
    var n = raw.substringAfterLast('/').substringAfterLast('\\')
    n = n.filter { it >= ' ' && it !in "<>:\"|?*" }.trim().trim('.')
    if (n.isEmpty()) n = "file"
    if (n.length > 120) {
        val dot = n.lastIndexOf('.')
        n = if (dot in 1..10) n.substring(0, 100) + n.substring(dot) else n.take(120)
    }
    return n
}

/**
 * Saves one incoming file. On Android 10+ it lands in Downloads/UltraCast and only appears there once complete
 * (like the loading dock: the crate is unpacked in the back room and moved to the shelf when it is all there).
 * Older Android saves into the app's own downloads folder.
 */
class PhoneSink(
    private val ctx: Context,
    private val ask: (String, Long) -> Boolean,
    private val saveMode: () -> String = { "folder" },
    private val choosePlace: (String) -> Uri? = { null },    // asks the user where this file goes (Save files to: Ask each time)
    private val sameName: (String) -> String = { "both" }    // a file with this name is already there: "replace", "both" or "skip"
) : Sink {
    private var chosen = false     // true when the file goes to a place the user picked (no "pending" step there)
    private var out: OutputStream? = null
    private var uri: Uri? = null
    private var legacy: File? = null
    private var shown = ""

    override fun offer(name: String, size: Long): OfferResult {
        val clean = safeFileName(name)
        if (!ask(clean, size)) return OfferResult(false, reason = "Declined on the phone")
        abort()
        if (saveMode() == "ask") {
            val place = choosePlace(clean) ?: return OfferResult(false, reason = "No place was chosen on the phone")
            return try {
                val o = ctx.contentResolver.openOutputStream(place) ?: return OfferResult(false, reason = "Could not create the file")
                out = o; uri = place; chosen = true
                shown = "the place you chose"
                OfferResult(true, name = clean)
            } catch (e: Exception) {
                abort()
                OfferResult(false, reason = "Could not create the file")
            }
        }
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val old = existing(clean)
                if (old != null) {
                    when (sameName(clean)) {
                        "skip" -> return OfferResult(false, reason = "Skipped: a file with that name is already saved")
                        "replace" -> try { ctx.contentResolver.delete(old, null, null) } catch (e: Exception) { }
                        else -> {}   // keep both: Android adds " (1)" by itself
                    }
                }
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/UltraCast")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                    ?: return OfferResult(false, reason = "Could not create the file")
                uri = u
                out = ctx.contentResolver.openOutputStream(u)
                    ?: run { ctx.contentResolver.delete(u, null, null); uri = null; return OfferResult(false, reason = "Could not create the file") }
                shown = "Downloads/UltraCast/$clean"
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "UltraCast")
                dir.mkdirs()
                var f = File(dir, clean)
                if (f.exists()) {
                    when (sameName(clean)) {
                        "skip" -> return OfferResult(false, reason = "Skipped: a file with that name is already saved")
                        "replace" -> f.delete()
                        else -> {}
                    }
                }
                var i = 2
                while (f.exists()) {
                    val dot = clean.lastIndexOf('.')
                    f = File(dir, if (dot > 0) clean.substring(0, dot) + " ($i)" + clean.substring(dot) else "$clean ($i)")
                    i++
                }
                legacy = f
                out = FileOutputStream(f)
                shown = f.absolutePath
            }
            OfferResult(true, name = clean)
        } catch (e: Exception) {
            abort()
            OfferResult(false, reason = "Could not create the file")
        }
    }

    /** The file of this name that UltraCast saved earlier in Downloads/UltraCast, if it is still there. */
    private fun existing(name: String): Uri? {
        return try {
            ctx.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                arrayOf(name, Environment.DIRECTORY_DOWNLOADS + "/UltraCast%"), null
            )?.use { c ->
                if (c.moveToFirst()) android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)) else null
            }
        } catch (e: Exception) { null }
    }

    override fun chunk(data: ByteArray) { out?.write(data) }

    override fun end(): EndResult {
        return try {
            out?.flush(); out?.close(); out = null
            if (!chosen) uri?.let { u ->
                val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                ctx.contentResolver.update(u, v, null, null)
            }
            uri = null; legacy = null; chosen = false
            EndResult(true, path = shown)
        } catch (e: Exception) {
            abort()
            EndResult(false, reason = "Could not save the file")
        }
    }

    override fun abort() {
        try { out?.close() } catch (e: Exception) { }
        out = null
        try {
            uri?.let { u ->
                if (chosen) DocumentsContract.deleteDocument(ctx.contentResolver, u) else ctx.contentResolver.delete(u, null, null)
            }
        } catch (e: Exception) { }
        uri = null; chosen = false
        try { legacy?.delete() } catch (e: Exception) { }
        legacy = null
    }
}

/** A file the user picked, read from start to end. */
class UriSource(private val ctx: Context, private val uri: Uri, override val name: String, override val size: Long) : Source {
    private var input: InputStream? = null

    override fun read(buf: ByteArray): Int {
        if (input == null) input = ctx.contentResolver.openInputStream(uri) ?: return -1
        return input!!.read(buf)
    }

    override fun close() {
        try { input?.close() } catch (e: Exception) { }
        input = null
    }

    companion object {
        /** Returns null if the file cannot be read. */
        fun open(ctx: Context, uri: Uri): UriSource? {
            var name = "file"
            var size = -1L
            try {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
            } catch (e: Exception) { return null }
            if (size < 0) return null
            return UriSource(ctx, uri, safeFileName(name), size)
        }
    }
}
