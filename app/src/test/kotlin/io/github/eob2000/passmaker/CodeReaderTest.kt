package io.github.eob2000.passmaker

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import io.github.eob2000.passmaker.model.CodeFormat
import io.github.eob2000.passmaker.pkpass.Barcodes
import io.github.eob2000.passmaker.pkpass.CodeReader
import io.github.eob2000.passmaker.pkpass.ReadCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeReaderTest {
    private val width = 1080
    private val height = 2280

    /** A phone screenshot: a blue page with some text-like marks and a white panel holding the code, low down. */
    private fun screenshot(code: BitMatrix?): ByteArray {
        val luma = ByteArray(width * height) { 80 }
        fun fill(x0: Int, y0: Int, w: Int, h: Int, grey: Int) {
            for (y in y0 until y0 + h) for (x in x0 until x0 + w) luma[y * width + x] = grey.toByte()
        }
        for (i in 0 until 12) fill(100 + i * 40, 300, 14 + i % 3 * 8, 70, 255)
        if (code != null) {
            fill(40, 1240, 1000, 780, 255)
            for (y in 0 until code.height) for (x in 0 until code.width) {
                if (code[x, y]) luma[(1270 + y) * width + 60 + x] = 0
            }
        }
        return luma
    }

    @Test
    fun `every pass format is read back from a screenshot`() {
        CodeFormat.entries.forEach { format ->
            val message = "9790000000000000:36"
            val luma = screenshot(Barcodes.encode(format, message))
            assertEquals(ReadCode(message, format), CodeReader.readPicture(luma, width, height))
        }
    }

    @Test
    fun `a type passes cannot hold is swapped and says so`() {
        val ean = MultiFormatWriter().encode("5000000000005", BarcodeFormat.EAN_13, 900, 300)
        val read = CodeReader.readPicture(screenshot(ean), width, height)
        assertEquals(ReadCode("5000000000005", CodeFormat.Code128, "EAN-13"), read)
    }

    @Test
    fun `a picture with no code gives nothing`() {
        assertNull(CodeReader.readPicture(screenshot(null), width, height))
    }

    @Test
    fun `a sideways barcode is read from a camera frame`() {
        val code = Barcodes.encode(CodeFormat.Code128, "ABC12345")!!
        val w = 1280
        val h = 1100
        val luma = ByteArray(w * h) { -1 }
        for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) luma[(60 + x) * w + 400 + y] = 0
        assertEquals("ABC12345", CodeReader.readFrame(luma, w, h)?.message)
    }
}
