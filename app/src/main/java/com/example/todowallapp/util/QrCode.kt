package com.example.todowallapp.util

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Encodes [text] as a QR code and returns one row per line of modules, true for a dark module.
 * The grid is square and has no quiet zone, so the screen should draw a light border around it
 * (four modules is the standard) or the code will not scan against a dark page.
 *
 * Throws [com.google.zxing.WriterException] if [text] is empty or too long for a QR code.
 */
fun qrMatrix(text: String): List<BooleanArray> {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 0
    )
    // A requested size of 0 by 0 gives the smallest matrix: one pixel per module.
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    return List(matrix.height) { y -> BooleanArray(matrix.width) { x -> matrix.get(x, y) } }
}
