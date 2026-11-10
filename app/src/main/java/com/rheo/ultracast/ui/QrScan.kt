package com.rheo.ultracast.ui

import android.content.Context
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.rheo.ultracast.core.PairInfo
import com.rheo.ultracast.core.PairQr

/**
 * Opens Google's own scanner screen (part of Google Play services, so UltraCast needs no camera permission) and reads the
 * laptop's pairing code. The code only says where the laptop is; the matching number still has to be confirmed on the laptop.
 */
fun scanPairingQr(ctx: Context, onFound: (PairInfo) -> Unit, onProblem: (String) -> Unit) {
    try {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { barcode ->
                val info = PairQr.parse(barcode.rawValue ?: "")
                if (info == null) onProblem("That is not an UltraCast code. Use the code shown under Add new device on the laptop.") else onFound(info)
            }
            .addOnFailureListener { onProblem("The scanner could not open. Update Google Play services, or tap your laptop in the list.") }
    } catch (e: Exception) {
        onProblem("The scanner could not open. Tap your laptop in the list instead.")
    }
}
