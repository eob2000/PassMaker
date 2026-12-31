package dev.eob2k.passmaker

import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.DraftField
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.PassStyle
import dev.eob2k.passmaker.model.Section
import dev.eob2k.passmaker.pkpass.CodeReader
import dev.eob2k.passmaker.pkpass.CodeStrip
import dev.eob2k.passmaker.pkpass.PkpassWriter
import dev.eob2k.passmaker.pkpass.problems
import kotlin.math.max
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeStripTest {
    private val number = "5000000000005"
    private val draft = PassDraft(
        style = PassStyle.StoreCard,
        organisation = "Example Shop",
        codeFormat = CodeFormat.Ean13,
        codeMessage = number,
        fields = mapOf(
            Section.Primary to listOf(DraftField(value = "Rewards Card")),
            Section.Secondary to listOf(DraftField(label = "Name", value = "Alex Smith")),
        ),
    )

    /** The strip as a wallet shows it: scaled to fill a card [cardWidth] pixels wide, cropped evenly, and smoothed. */
    private fun shown(code: CodeStrip, cardWidth: Int, slotHeight: Int): ByteArray {
        val scale = max(cardWidth.toFloat() / code.width, slotHeight.toFloat() / code.height)
        val left = (code.width - cardWidth / scale) / 2
        val top = (code.height - slotHeight / scale) / 2
        val dark = BooleanArray(code.width).also { row -> code.bars.forEach { bar -> bar.forEach { row[it] = true } } }
        val samples = 8
        val columns = IntArray(cardWidth) { x ->
            val black = (0 until samples).count { dark[(left + (x + (it + 0.5f) / samples) / scale).toInt().coerceIn(0, code.width - 1)] }
            255 - 255 * black / samples
        }
        return ByteArray(cardWidth * slotHeight) { i ->
            val y = top + (i / cardWidth) / scale
            (if (y >= code.top && y < code.bottom) columns[i % cardWidth] else 255).toByte()
        }
    }

    /** Checks that [message] reads back from the strip on cards of many widths, on a screen of [density]. */
    private fun assertScans(format: CodeFormat, message: String, density: Float, scales: IntRange) {
        val cases = listOf(PassStyle.StoreCard, PassStyle.EventTicket).flatMap { style ->
            scales.flatMap { scale -> listOf(true, false).flatMap { text -> listOf(288, 328, 379, 400, 568).map { listOf(style, scale, text, it) } } }
        }
        cases.parallelStream().forEach { case ->
            val (style, scale, text, card) = case
            val height = ImageSlot.Strip.heightFor(style as PassStyle)
            val code = CodeStrip.of(format, message, ImageSlot.Strip.width * (scale as Int), height * scale, text as Boolean)!!
            val width = (card as Int * density).toInt()
            val slot = (height * density).toInt()
            val read = CodeReader.readPicture(shown(code, width, slot), width, slot)
            assertEquals("$message $case density=$density", message, read?.message)
            assertEquals(format.label, read?.substitutedFrom)
        }
    }

    @Test
    fun `EAN-13 scans at every size, on narrow and wide phones`() {
        for (density in listOf(2f, 2.625f, 3.5f)) assertScans(CodeFormat.Ean13, number, density, 1..3)
    }

    @Test
    fun `Code 39 scans at the size a wallet picks for the screen`() {
        for (message in listOf("A-12", "12345678", "AB 12.\$/+%9X")) {
            assertScans(CodeFormat.Code39, message, 2f, 2..3)
            for (density in listOf(2.625f, 3.5f)) assertScans(CodeFormat.Code39, message, density, 3..3)
        }
        // The longest needs a sharper screen, which the editor warns about.
        for (density in listOf(2.625f, 3.5f)) assertScans(CodeFormat.Code39, "MEMBER-012345678", density, 3..3)
    }

    @Test
    fun `mistakes in a Code 39 are explained`() {
        fun problem(message: String) = CodeStrip.problem(CodeFormat.Code39, message)
        assertNull(problem("A" + "1".repeat(15)))
        assertTrue(problem("abc123")!!.contains("capitals"))
        assertTrue(problem("*ABC*")!!.contains("Leave out"))
        assertTrue(problem("1".repeat(17))!!.contains("16"))
        for (bad in listOf("", "A_B", "É1", "٥٥")) assertNotNull(bad, problem(bad))
        assertEquals(emptyList<String>(), draft.copy(codeFormat = CodeFormat.Code39, codeMessage = "ABC-123").problems())
        assertEquals(1, draft.copy(codeFormat = CodeFormat.Code39, codeMessage = "abc").problems().size)
    }

    @Test
    fun `it is exported as a picture with the big text moved out of its way`() {
        val json = PkpassWriter.passJson(draft)
        assertNull(json["barcode"])
        assertNull(json["barcodes"])
        val card = json["storeCard"]!!.jsonObject
        assertNull(card["primaryFields"])
        assertEquals(
            listOf("Rewards Card", "Alex Smith"),
            card["secondaryFields"]!!.jsonArray.map { it.jsonObject["value"]!!.jsonPrimitive.content },
        )
        assertEquals(draft.copy(codeFormat = CodeFormat.Qr), draft.copy(codeFormat = CodeFormat.Qr).arranged())
    }

    @Test
    fun `mistakes in the number are explained`() {
        assertNull(CodeStrip.problem(CodeFormat.Ean13, number))
        assertTrue(CodeStrip.problem(CodeFormat.Ean13, "5000000000006")!!.contains("should be 5"))
        assertTrue(CodeStrip.problem(CodeFormat.Ean13, "500000000000")!!.contains("it's 5"))
        assertTrue(CodeStrip.problem(CodeFormat.Ean13, "036000291452")!!.contains("UPC"))
        for (bad in listOf("", "123", "50000000000O5", "٥٠٠٠٠٠٠٠٠٠٠٠٥")) assertNotNull(bad, CodeStrip.problem(CodeFormat.Ean13, bad))
        assertNull(CodeStrip.of(CodeFormat.Ean13, "5000000000006", 375, 144, true))
    }

    @Test
    fun `what would hide the code stops the export`() {
        assertEquals(emptyList<String>(), draft.problems())
        assertEquals(1, draft.copy(codeMessage = "123").problems().size)
        assertEquals(1, draft.copy(style = PassStyle.Generic).problems().size)
        val full = List(4) { DraftField(label = "Row", value = "$it") }
        assertEquals(1, draft.withSection(Section.Secondary, full).problems().size)
        assertEquals(emptyList<String>(), draft.copy(codeFormat = CodeFormat.Code128).withSection(Section.Secondary, full).problems())
    }
}
