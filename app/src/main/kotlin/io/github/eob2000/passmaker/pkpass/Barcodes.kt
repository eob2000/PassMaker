package io.github.eob2000.passmaker.pkpass

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import io.github.eob2000.passmaker.model.CodeFormat

object Barcodes {
    private val latin1 = Charsets.ISO_8859_1

    /** Apple's usual `iso-8859-1`, or `utf-8` when the message has characters outside it. */
    fun encodingFor(message: String): String = if (latin1.newEncoder().canEncode(message)) "iso-8859-1" else "utf-8"

    /** The symbol as Tutu draws it, or null when [message] cannot be carried by [format]. */
    fun encode(format: CodeFormat, message: String): BitMatrix? {
        if (message.isEmpty()) return null
        val zxing = when (format) {
            CodeFormat.Qr -> BarcodeFormat.QR_CODE
            CodeFormat.Aztec -> BarcodeFormat.AZTEC
            CodeFormat.Pdf417 -> BarcodeFormat.PDF_417
            CodeFormat.Code128 -> BarcodeFormat.CODE_128
        }
        val square = format == CodeFormat.Qr || format == CodeFormat.Aztec
        val hints = if (encodingFor(message) == "utf-8" && format != CodeFormat.Code128) {
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
        } else {
            null
        }
        val width = if (square) 720 else 960
        val height = if (square) 720 else 288
        return runCatching { MultiFormatWriter().encode(message, zxing, width, height, hints) }
            .getOrNull()
            // Tutu refuses to draw a symbol above this many pixels.
            ?.takeIf { it.width.toLong() * it.height <= 1L shl 20 }
    }
}
