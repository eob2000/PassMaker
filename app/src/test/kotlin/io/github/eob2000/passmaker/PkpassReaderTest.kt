package io.github.eob2000.passmaker

import io.github.eob2000.passmaker.model.CodeFormat
import io.github.eob2000.passmaker.model.DraftField
import io.github.eob2000.passmaker.model.FieldKind
import io.github.eob2000.passmaker.model.ImageSlot
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.model.PassStyle
import io.github.eob2000.passmaker.model.Section
import io.github.eob2000.passmaker.pkpass.ImportedPass
import io.github.eob2000.passmaker.pkpass.PkpassReader
import io.github.eob2000.passmaker.pkpass.PkpassWriter
import io.github.eob2000.passmaker.pkpass.UnreadablePass
import io.github.eob2000.passmaker.pkpass.problems
import java.io.File
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PkpassReaderTest {
    private val london = ZoneId.of("Europe/London")

    private val ferry = """
        {"description":"DESC","organizationName":"Skerry Ferries","serialNumber":"SK-0042","formatVersion":1,
         "teamIdentifier":"SKERRY0001","passTypeIdentifier":"pass.example.skerry","backgroundColor":"rgb(1, 2,3)",
         "foregroundColor":"#FFFFFF","webServiceURL":"https://example.com/","authenticationToken":"not-a-real-token-1",
         "relevantDate":"2027-06-12T06:00Z","locations":[{"longitude":-1.14,"latitude":60.15}],
         "expirationDate":"2027-06-13T00:00:00+02:00",
         "barcodes":[{"message":"SKÅ 42/7","messageEncoding":"iso-8859-1","format":"PKBarcodeFormatAztec"},
                     {"message":"SKÅ 42/7","messageEncoding":"iso-8859-1","format":"PKBarcodeFormatQR"}],
         "boardingPass":{
           "secondaryFields":[
             {"key":"sails","label":"SAILS","value":"2027-06-12T09:30-04:00","timeStyle":"PKDateStyleShort","dateStyle":"PKDateStyleLong","changeMessage":"Now %@"},
             {"key":"docks","label":"DOCKS","value":"2027-06-12T09:30-04:00","timeStyle":"PKDateStyleShort","ignoresTimeZone":true},
             {"key":"fare","value":12.5,"currencyCode":"USD","textAlignment":"PKTextAlignmentRight"},
             {"key":"spacer","label":"","value":""}],
           "primaryFields":[{"key":"port1","label":"Mainland","value":"ABD"},{"key":"port2","label":"Island","value":"LWK"}],
           "backFields":[{"key":"rules","label":"Rules","value":"Ask aboard","attributedValue":"<a href='https://example.com'>Ask aboard</a>"}],
           "transitType":"PKTransitTypeBoat"}}
    """.trimIndent()

    private fun zip(vararg members: Pair<String, ByteArray>): File =
        File.createTempFile("test", ".pkpass").apply {
            deleteOnExit()
            ZipOutputStream(outputStream()).use { out ->
                members.forEach { (name, bytes) ->
                    out.putNextEntry(ZipEntry(name))
                    out.write(bytes)
                }
            }
        }

    private fun read(vararg members: Pair<String, ByteArray>): ImportedPass = PkpassReader.read(zip(*members), listOf(Locale.UK), london)

    private val signed = read(
        "pass.json" to ferry.toByteArray(),
        "signature" to byteArrayOf(1),
        "logo.png" to byteArrayOf(1),
        "logo@2x.png" to byteArrayOf(2),
        "fr.lproj/pass.strings" to "\"DESC\" = \"Billet\";".toByteArray(),
        "en.lproj/pass.strings" to "/* \"DESC\" = \"no\"; */\n\"DESC\" = \"A \\\"day\\\" ticket\";\nSAILS = \"Sails // at\";".toByteArray(Charsets.UTF_16),
        "en.lproj/icon.png" to byteArrayOf(3),
        "icon@2x.png" to byteArrayOf(4),
    )

    private fun JsonObject.fields(section: String) = this["boardingPass"]!!.jsonObject[section]!!.jsonArray.map { it.jsonObject }

    @Test
    fun `reads what the editor shows`() {
        val draft = signed.draft
        assertTrue(signed.signed && signed.hadUpdates)
        assertEquals("en", signed.language?.language)
        assertEquals(PassStyle.BoardingPass, draft.style)
        assertEquals("SK-0042", draft.serial)
        assertEquals("A \"day\" ticket", draft.description)
        assertEquals(0x010203, draft.colours.background)
        assertEquals(CodeFormat.Aztec, draft.codeFormat)
        assertFalse(draft.showCodeText)
        val (sails, docks, fare) = draft.section(Section.Secondary)
        assertEquals("Sails // at", sails.label)
        assertEquals("shown in the phone's zone", "2027-06-12T14:30", sails.value)
        assertEquals("shown as written", "2027-06-12T09:30", docks.value)
        assertEquals(FieldKind.DateTime to FieldKind.Time, sails.kind to docks.kind)
        assertEquals("12.5" to "USD", fare.value to fare.currency)
        assertArrayEquals(byteArrayOf(2), signed.images[ImageSlot.Logo])
        assertArrayEquals("translated image wins", byteArrayOf(3), signed.images[ImageSlot.Icon])
        assertEquals(emptyList<String>(), draft.problems())
    }

    @Test
    fun `an untouched import goes back out as it was, without signature or updates`() {
        val before = Json.parseToJsonElement(ferry).jsonObject
        // Another zone, because a phone can travel between importing and exporting.
        val after = PkpassWriter.passJson(signed.draft, ZoneId.of("Asia/Tokyo"))
        val changed = setOf("webServiceURL", "authenticationToken", "description", "foregroundColor", "labelColor", "backgroundColor", "boardingPass")
        assertEquals(before - changed, after - changed)
        assertNull(after["webServiceURL"])
        assertNull(after["authenticationToken"])
        assertEquals(before.fields("primaryFields"), after.fields("primaryFields"))
        assertEquals(before.fields("secondaryFields").drop(1), after.fields("secondaryFields").drop(1))
        assertEquals(before.fields("backFields"), after.fields("backFields"))

        val out = File.createTempFile("out", ".pkpass").apply { deleteOnExit() }
        out.writeBytes(PkpassWriter.write(signed.draft, emptyMap(), london))
        assertEquals(setOf("pass.json", "manifest.json"), ZipFile(out).use { z -> z.entries().asSequence().map { it.name }.toSet() })
        assertFalse(PkpassReader.read(out, listOf(Locale.UK), london).signed)
    }

    @Test
    fun `an edit replaces only what it touches`() {
        val draft = signed.draft
        val (sails, docks, fare, spacer) = draft.section(Section.Secondary)
        val rules = draft.section(Section.Back).single()
        val json = PkpassWriter.passJson(
            draft.withSection(
                Section.Secondary,
                listOf(sails.copy(value = "2027-06-12T15:00"), docks.copy(label = "Arrives"), fare.copy(value = "20"), spacer, DraftField(value = "new")),
            ).withSection(Section.Back, listOf(rules.copy(value = "Changed"))),
            london,
        )
        val row = json.fields("secondaryFields")
        assertEquals("2027-06-12T15:00:00+01:00", row[0]["value"]!!.jsonPrimitive.content)
        assertEquals("PKDateStyleLong", row[0]["dateStyle"]!!.jsonPrimitive.content)
        assertEquals("Now %@", row[0]["changeMessage"]!!.jsonPrimitive.content)
        assertEquals("Arrives" to "2027-06-12T09:30-04:00", row[1]["label"]!!.jsonPrimitive.content to row[1]["value"]!!.jsonPrimitive.content)
        assertEquals("20" to "USD", row[2]["value"]!!.jsonPrimitive.content to row[2]["currencyCode"]!!.jsonPrimitive.content)
        assertEquals(listOf("sails", "docks", "fare", "spacer", "secondary5"), row.map { it["key"]!!.jsonPrimitive.content })
        assertNull("the old rich text would hide the edit", json.fields("backFields")[0]["attributedValue"])
        assertEquals(1, PkpassWriter.passJson(draft.copy(codeMessage = "X"), london)["barcodes"]!!.jsonArray.size)
    }

    @Test
    fun `a stored import survives saving`() {
        val text = Json.encodeToString(PassDraft.serializer(), signed.draft)
        assertEquals(signed.draft, Json.decodeFromString(PassDraft.serializer(), text))
    }

    @Test
    fun `other files are refused with a reason`() {
        val text = File.createTempFile("not", ".zip").apply { writeText("hello"); deleteOnExit() }
        assertThrows(UnreadablePass::class.java) { PkpassReader.read(text) }
        assertThrows(UnreadablePass::class.java) { read("a.pkpass" to byteArrayOf(1)) }
        assertThrows(UnreadablePass::class.java) { read("pass.json" to "{oops".toByteArray()) }
        assertThrows(UnreadablePass::class.java) { read("pass.json" to "{}".toByteArray()) }
    }
}
