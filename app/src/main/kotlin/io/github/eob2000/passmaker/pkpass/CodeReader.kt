package io.github.eob2000.passmaker.pkpass

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import io.github.eob2000.passmaker.model.CodeFormat

/** A code that was read. [substitutedFrom] names the original type when a pass cannot hold it. */
data class ReadCode(val message: String, val format: CodeFormat, val substitutedFrom: String? = null)

/** Finds and reads one code in a greyscale picture. Plain JVM code so it can be tested without Android. */
object CodeReader {
    private val matrix = listOf(BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.DATA_MATRIX)
    private val linear = listOf(
        BarcodeFormat.CODE_128, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.CODE_39,
    )

    /** One quick look, for camera frames. */
    fun readFrame(luma: ByteArray, width: Int, height: Int): ReadCode? {
        val side = minOf(width, height)
        val whole = PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false)
        // The Aztec reader looks outwards from the middle, so the middle is tried on its own.
        val middle = whole.crop((width - side) / 2, (height - side) / 2, side, side)
        return decode(middle, matrix) ?: decode(whole, matrix + linear) ?: decode(turned(luma, width, height), linear)
    }

    /** A thorough look, for pictures: the whole, then overlapping windows of falling size. */
    fun readPicture(luma: ByteArray, width: Int, height: Int): ReadCode? {
        val whole = PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false)
        decode(whole, matrix)?.let { return it }
        for (share in listOf(1f, 0.7f, 0.45f)) {
            val side = (minOf(width, height) * share).toInt()
            if (side < 60) continue
            for (y in steps(height, side)) for (x in steps(width, side)) {
                decode(whole.crop(x, y, side, side), matrix)?.let { return it }
            }
        }
        return decode(whole, linear) ?: decode(turned(luma, width, height), linear)
    }

    private fun steps(length: Int, window: Int): List<Int> {
        val last = length - window
        val step = maxOf(1, window / 4)
        return ((0..last step step) + last).distinct()
    }

    private fun turned(luma: ByteArray, width: Int, height: Int): LuminanceSource {
        val out = ByteArray(luma.size)
        for (y in 0 until height) for (x in 0 until width) out[x * height + (height - 1 - y)] = luma[y * width + x]
        return PlanarYUVLuminanceSource(out, height, width, 0, 0, height, width, false)
    }

    private fun decode(source: LuminanceSource, formats: List<BarcodeFormat>): ReadCode? {
        val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to formats)
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            // ZXing also throws unchecked exceptions on odd input.
            val result = runCatching { MultiFormatReader().decode(BinaryBitmap(binarizer), hints) }.getOrNull() ?: continue
            if (result.text.isNullOrEmpty()) continue
            return when (result.barcodeFormat) {
                BarcodeFormat.QR_CODE -> ReadCode(result.text, CodeFormat.Qr)
                BarcodeFormat.AZTEC -> ReadCode(result.text, CodeFormat.Aztec)
                BarcodeFormat.PDF_417 -> ReadCode(result.text, CodeFormat.Pdf417)
                BarcodeFormat.CODE_128 -> ReadCode(result.text, CodeFormat.Code128)
                BarcodeFormat.DATA_MATRIX -> ReadCode(result.text, CodeFormat.Qr, "Data Matrix")
                // Code 39 has no checksum, so very short reads are usually noise.
                BarcodeFormat.CODE_39 -> if (result.text.length < 4) null else ReadCode(result.text, CodeFormat.Code128, "Code 39")
                else -> ReadCode(result.text, CodeFormat.Code128, result.barcodeFormat.name.replace('_', '-'))
            } ?: continue
        }
        return null
    }
}
