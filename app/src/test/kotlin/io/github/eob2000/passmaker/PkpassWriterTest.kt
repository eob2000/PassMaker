package io.github.eob2000.passmaker

import io.github.eob2000.passmaker.model.CodeFormat
import io.github.eob2000.passmaker.model.DraftField
import io.github.eob2000.passmaker.model.FieldAlign
import io.github.eob2000.passmaker.model.FieldKind
import io.github.eob2000.passmaker.model.PassColours
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.model.PassStyle
import io.github.eob2000.passmaker.model.Section
import io.github.eob2000.passmaker.model.TEMPLATES
import io.github.eob2000.passmaker.pkpass.PkpassWriter
import io.github.eob2000.passmaker.pkpass.problems
import java.io.File
import java.security.MessageDigest
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PkpassWriterTest {
    private val london = ZoneId.of("Europe/London")
    private val draft = PassDraft(
        serial = "S1",
        style = PassStyle.EventTicket,
        organisation = "Example Cinema",
        colours = PassColours(0x210B38, 0xFFFFFF, 0x0102FF),
        codeMessage = "89864403330759",
        fields = mapOf(
            Section.Primary to listOf(DraftField(label = "Film", value = "Dune")),
            Section.Secondary to listOf(
                DraftField(label = "When", value = "2027-06-12T19:30", kind = FieldKind.DateTime, align = FieldAlign.Right),
                DraftField(label = "Paid", value = "12.50", kind = FieldKind.Currency),
                DraftField(label = "Skipped", hint = "example only"),
            ),
        ),
    )

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) put((zip.nextEntry ?: break).name, zip.readBytes())
        }
    }

    @Test
    fun `manifest hashes every member and there is no signature`() {
        val members = unzip(PkpassWriter.write(draft, mapOf("icon.png" to byteArrayOf(1, 2, 3)), london))
        assertEquals(setOf("pass.json", "icon.png", "manifest.json"), members.keys)
        val manifest = Json.parseToJsonElement(members.getValue("manifest.json").decodeToString()).jsonObject
        assertEquals(setOf("pass.json", "icon.png"), manifest.keys)
        manifest.forEach { (name, hash) ->
            val actual = MessageDigest.getInstance("SHA-1").digest(members.getValue(name)).joinToString("") { "%02x".format(it) }
            assertEquals(actual, hash.jsonPrimitive.content)
        }
    }

    @Test
    fun `fields are written with their formats and empty ones left out`() {
        val json = PkpassWriter.passJson(draft, london)
        assertEquals("rgb(33, 11, 56)", json["backgroundColor"]!!.jsonPrimitive.content)
        assertEquals("rgb(1, 2, 255)", json["labelColor"]!!.jsonPrimitive.content)
        val row = json["eventTicket"]!!.jsonObject["secondaryFields"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, row.size)
        assertEquals("2027-06-12T19:30:00+01:00", row[0]["value"]!!.jsonPrimitive.content)
        assertEquals("PKTextAlignmentRight", row[0]["textAlignment"]!!.jsonPrimitive.content)
        assertFalse("money is a JSON number", row[1]["value"]!!.jsonPrimitive.isString)
        assertEquals("12.50", row[1]["value"]!!.jsonPrimitive.content)
    }

    @Test
    fun `barcode uses utf-8 only when it has to`() {
        fun encoding(message: String) =
            PkpassWriter.passJson(draft.copy(codeMessage = message))["barcode"]!!.jsonObject["messageEncoding"]!!.jsonPrimitive.content
        assertEquals("iso-8859-1", encoding("café"))
        assertEquals("utf-8", encoding("東京"))
        assertNull(PkpassWriter.passJson(draft.copy(codeFormat = null))["barcode"])
    }

    @Test
    fun `problems are found before export`() {
        assertEquals(emptyList<String>(), draft.problems())
        assertEquals(1, draft.copy(organisation = " ").problems().size)
        assertEquals(1, draft.copy(codeMessage = "").problems().size)
        assertEquals(1, draft.copy(codeFormat = CodeFormat.Code128, codeMessage = "東京").problems().size)
        val bad = DraftField(value = "1.2.3", kind = FieldKind.Currency)
        assertEquals(1, draft.withSection(Section.Header, listOf(bad)).problems().size)
    }

    /** Fills every template in; with `PASS_SAMPLES=<dir>` set the passes are kept, to be read by a real wallet's parser. */
    @Test
    fun `every template exports once filled in`() {
        val out = System.getenv("PASS_SAMPLES")?.let(::File)?.apply { mkdirs() }
        TEMPLATES.forEach { template ->
            val fresh = template.create()
            val filled = fresh.copy(
                organisation = "Example Ltd",
                codeMessage = "M1SMITH/ALEX 12345",
                fields = fresh.fields.mapValues { (_, list) ->
                    list.map {
                        it.copy(
                            value = when {
                                it.kind.isTemporal -> "2027-06-12T19:30"
                                it.kind == FieldKind.Currency -> "25.00"
                                else -> it.hint
                            },
                        )
                    }
                },
            )
            assertEquals(template.name, emptyList<String>(), filled.problems())
            val bytes = PkpassWriter.write(filled, emptyMap(), london)
            assertTrue(bytes.isNotEmpty())
            out?.let { File(it, "${template.name}.pkpass").writeBytes(bytes) }
        }
    }
}
