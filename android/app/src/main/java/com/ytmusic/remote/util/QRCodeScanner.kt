package com.ytmusic.remote.util

import com.journeyapps.barcodescanner.ScanOptions

/**
 * CameraX/ML Kit are not in the version catalog; `zxing-android-embedded` is,
 * and its bundled capture activity needs no model download. This exposes the
 * options used by the Pairing screen's `ScanContract` launcher.
 */
object QRCodeScanner {

    fun options(): ScanOptions = ScanOptions()
        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt("Scan the pairing QR code")
        .setBeepEnabled(false)
        .setOrientationLocked(false)
}
