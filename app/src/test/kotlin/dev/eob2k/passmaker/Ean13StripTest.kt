package dev.eob2k.passmaker

import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.DraftField
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.PassStyle
import dev.eob2k.passmaker.model.Section
import dev.eob2k.passmaker.pkpass.CodeReader
import dev.eob2k.passmaker.pkpass.Ean13Strip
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

class Ean13StripTest {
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
    private fun shown(code: Ean13Strip, cardWidth: Int, slotHeight: Int): ByteArray {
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

    @Test
    fun `it scans at every size, on narrow and wide phones`() {
        for (style in listOf(PassStyle.StoreCard, PassStyle.EventTicket)) for (scale in 1..3) for (digits in listOf(true, false)) {
            val height = ImageSlot.Strip.heightFor(style)
            val code = Ean13Strip.of(number, ImageSlot.Strip.width * scale, height * scale, digits)!!
            for (card in listOf(288, 328, 379, 400, 568)) for (density in listOf(2f, 2.625f, 3.5f)) {
                val width = (card * density).toInt()
                val slot = (height * density).toInt()
                val read = CodeReader.readPicture(shown(code, width, slot), width, slot)
                assertEquals("$style @${scale}x digits=$digits card=$card density=$density", number, read?.message)
                assertEquals("EAN-13", read?.substitutedFrom)
            }
        }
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
        assertNull(Ean13Strip.problem(number))
        assertTrue(Ean13Strip.problem("5000000000006")!!.contains("should be 5"))
        assertTrue(Ean13Strip.problem("500000000000")!!.contains("it's 5"))
        assertTrue(Ean13Strip.problem("036000291452")!!.contains("UPC"))
        for (bad in listOf("", "123", "50000000000O5", "٥٠٠٠٠٠٠٠٠٠٠٠٥")) assertNotNull(bad, Ean13Strip.problem(bad))
        assertNull(Ean13Strip.of("5000000000006", 375, 144, true))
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
