package io.github.eob2000.passmaker.pkpass

import io.github.eob2000.passmaker.model.CodeFormat
import io.github.eob2000.passmaker.model.CodeSource
import io.github.eob2000.passmaker.model.DraftField
import io.github.eob2000.passmaker.model.FieldAlign
import io.github.eob2000.passmaker.model.FieldKind
import io.github.eob2000.passmaker.model.FieldSource
import io.github.eob2000.passmaker.model.ImageSlot
import io.github.eob2000.passmaker.model.PassColours
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.model.PassSource
import io.github.eob2000.passmaker.model.PassStyle
import io.github.eob2000.passmaker.model.Section
import io.github.eob2000.passmaker.model.Transit
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** A pass read from a file and not stored yet. [images] holds each slot's sharpest PNG. */
class ImportedPass(
    val draft: PassDraft,
    val images: Map<ImageSlot, ByteArray>,
    val signed: Boolean,
    /** The issuer could update the original over the internet. The import cannot be. */
    val hadUpdates: Boolean,
    /** The one language kept, when the file had several. */
    val language: Locale?,
)

/** The message is written for the user. */
class UnreadablePass(message: String) : Exception(message)

/**
 * Reads a `.pkpass`, signed or not, into an editable draft. What the editor has no control for is carried along in
 * [PassSource] and [FieldSource], so that a pass comes out again with only the user's changes. Plain JVM code.
 */
object PkpassReader {
    private const val MAX_ENTRIES = 1000
    private const val MAX_TEXT = 2 * 1024 * 1024
    private const val MAX_IMAGE = 12 * 1024 * 1024
    private const val LPROJ = ".lproj/"

    /** What the draft holds itself, or what must not outlive the signature: the link to the issuer's updates. */
    private val NOT_CARRIED = PassStyle.entries.map { it.key } + listOf(
        "formatVersion", "serialNumber", "organizationName", "description", "logoText", "backgroundColor",
        "foregroundColor", "labelColor", "expirationDate", "barcode", "barcodes", "webServiceURL", "authenticationToken",
    )
    private val TRANSLATED =
        setOf("label", "value", "attributedValue", "changeMessage", "logoText", "description", "organizationName", "altText")

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        isLenient = true
        allowTrailingComma = true
    }

    fun read(file: File, languages: List<Locale> = listOf(Locale.getDefault()), zone: ZoneId = ZoneId.systemDefault()): ImportedPass {
        val zip = runCatching { ZipFile(file) }.getOrElse { throw UnreadablePass("That file isn't a pass") }
        return zip.use { read(it, languages, zone) }
    }

    private fun read(zip: ZipFile, languages: List<Locale>, zone: ZoneId): ImportedPass {
        val names = zip.entries().asSequence().take(MAX_ENTRIES).map { it.name }.toSet()
        if ("pass.json" !in names) {
            throw UnreadablePass(
                if (names.any { it.endsWith(".pkpass") }) "That file is a bundle of passes. Unzip it and import them one at a time"
                else "That file isn't a pass",
            )
        }
        val tags = names.filter { LPROJ in it }.map { it.substringBefore(LPROJ) }.distinct()
        val tag = pickLanguage(tags, languages)
        val strings = tag?.let { zip.bytes("$it${LPROJ}pass.strings", MAX_TEXT) }
            ?.let { runCatching { parseStrings(decodeText(it)) }.getOrNull() }.orEmpty()
        val root = runCatching { json.parseToJsonElement(decodeText(zip.bytes("pass.json", MAX_TEXT)!!)) as JsonObject }
            .getOrElse { throw UnreadablePass("That pass is damaged, so it can't be read") }
            .translated(strings)

        val images = buildMap {
            ImageSlot.entries.forEach { slot ->
                // A translated image replaces the plain one at every scale.
                listOfNotNull(tag?.let { it + LPROJ }, "").firstNotNullOfOrNull { folder ->
                    listOf("@3x", "@2x", "").firstNotNullOfOrNull { zip.bytes("$folder${slot.fileName}$it.png", MAX_IMAGE) }
                }?.let { put(slot, it) }
            }
        }
        return ImportedPass(
            draft(root, zone).copy(asIs = images.keys),
            images,
            signed = "signature" in names,
            hadUpdates = root.text("webServiceURL") != null,
            language = tag?.takeIf { tags.size > 1 }?.let { Locale.forLanguageTag(it.replace('_', '-')) },
        )
    }

    private fun draft(root: JsonObject, zone: ZoneId): PassDraft {
        val style = PassStyle.entries.singleOrNull { root[it.key] is JsonObject }
            ?: throw UnreadablePass("That pass has a style this app doesn't know")
        val content = root[style.key] as JsonObject
        val background = colour(root.text("backgroundColor")) ?: 0xFFFFFF
        // Brighter than about half, so dark text suits it.
        val light = (background shr 16 and 0xFF) * 3 + (background shr 8 and 0xFF) * 6 + (background and 0xFF) > 1400
        val foreground = colour(root.text("foregroundColor")) ?: if (light) 0x1A1A1A else 0xFFFFFF
        val expiry = root.text("expirationDate")
        val expires = expiry?.let { moment(it, false, zone) }?.toString()

        val base = PassDraft(
            style = style,
            transit = Transit.entries.find { it.key == content.text("transitType") } ?: Transit.Generic,
            serial = root.text("serialNumber").orEmpty(),
            organisation = root.text("organizationName").orEmpty(),
            logoText = root.text("logoText").orEmpty(),
            description = root.text("description").orEmpty(),
            colours = PassColours(background, foreground, colour(root.text("labelColor")) ?: foreground),
            fields = Section.entries.associateWith { section ->
                (content[section.key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { f -> field(f, zone) } }
            },
            expires = expires,
            codeFormat = null,
        )
        val codes = (root["barcodes"] as? JsonArray).orEmpty() + listOfNotNull(root["barcode"])
        val withCode = codes.firstNotNullOfOrNull { (it as? JsonObject)?.let { code -> base.withCode(code) } } ?: base
        return withCode.copy(
            source = PassSource(
                carried = JsonObject(root - NOT_CARRIED.toSet()),
                style = style,
                carriedStyle = JsonObject(content - Section.entries.map { it.key }.toSet() - "transitType"),
                expires = expires,
                expirationDate = expiry?.takeIf { runCatching { OffsetDateTime.parse(it) }.isSuccess },
                code = withCode.codeFormat?.let {
                    CodeSource(it, withCode.codeMessage, withCode.altText, JsonObject(root.filterKeys { key -> key == "barcode" || key == "barcodes" }))
                },
            ),
        )
    }

    private fun PassDraft.withCode(code: JsonObject): PassDraft? {
        val format = CodeFormat.entries.find { it.key == code.text("format") } ?: return null
        val message = code.text("message")?.takeIf { it.isNotEmpty() } ?: return null
        val caption = code.text("altText").orEmpty()
        return copy(codeFormat = format, codeMessage = message, codeText = caption, showCodeText = caption.isNotBlank())
    }

    private fun field(json: JsonObject, zone: ZoneId): DraftField? {
        val value = (json["value"] as? JsonPrimitive)?.takeIf { it !is JsonNull } ?: return null
        val hasDate = json.text("dateStyle").let { it != null && it != "PKDateStyleNone" }
        val hasTime = json.text("timeStyle").let { it != null && it != "PKDateStyleNone" }
        val ignoresZone = (json["ignoresTimeZone"] as? JsonPrimitive)?.booleanOrNull == true
        val moment = if (hasDate || hasTime) moment(value.content, ignoresZone, zone) else null
        val currency = json.text("currencyCode")?.takeIf(::isCurrency)
        val amount = currency?.let { runCatching { BigDecimal(value.content.trim()).toPlainString() }.getOrNull() }?.takeIf(::isMoney)
        val field = DraftField(
            label = json.text("label").orEmpty(),
            value = moment?.toString() ?: amount ?: value.content,
            kind = when {
                moment != null -> if (hasDate && hasTime) FieldKind.DateTime else if (hasDate) FieldKind.Date else FieldKind.Time
                amount != null -> FieldKind.Currency
                else -> FieldKind.Text
            },
            align = FieldAlign.entries.find { it.key != null && it.key == json.text("textAlignment") } ?: FieldAlign.Natural,
            currency = currency ?: "GBP",
        )
        return field.copy(source = FieldSource(json, field.label, field.value, field.kind, field.align, field.currency))
    }

    /** The clock time a wallet on this phone would show. Issuers are loose with the format, so this is too. */
    private fun moment(text: String, ignoresZone: Boolean, zone: ZoneId): LocalDateTime? {
        val tidy = text.trim().replace(Regex("([+-]\\d{2})(\\d{2})$"), "$1:$2").takeIf { 'T' in it } ?: text.trim()
        val offset = runCatching { OffsetDateTime.parse(tidy) }.getOrNull()
        return when {
            offset != null -> if (ignoresZone) offset.toLocalDateTime() else offset.atZoneSameInstant(zone).toLocalDateTime()
            else -> parseLocal(tidy) ?: runCatching { LocalDate.parse(tidy).atStartOfDay() }.getOrNull()
        }
    }

    private fun colour(text: String?): Int? {
        val value = text?.trim() ?: return null
        Regex("#([0-9a-fA-F]{6})").matchEntire(value)?.let { return it.groupValues[1].toInt(16) }
        val parts = Regex("rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*(,.*)?\\)").matchEntire(value) ?: return null
        val (r, g, b) = parts.groupValues.drop(1).take(3).map { it.toInt().coerceAtMost(255) }
        return (r shl 16) or (g shl 8) or b
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /** Null when missing. Too big is an error, and is judged by what comes out, not by the size the file claims. */
    private fun ZipFile.bytes(name: String, limit: Int): ByteArray? {
        val entry = getEntry(name) ?: return null
        val out = ByteArrayOutputStream()
        getInputStream(entry).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > limit) throw UnreadablePass("That pass is too big to import")
            }
        }
        return out.toByteArray()
    }

    /** `pass.strings` is often UTF-16, and `pass.json` may start with a byte order mark. */
    private fun decodeText(bytes: ByteArray): String {
        val first = bytes.take(2).map { it.toInt() and 0xFF }
        val charset = when {
            first == listOf(0xFF, 0xFE) || first == listOf(0xFE, 0xFF) -> Charsets.UTF_16
            first.size == 2 && first[0] == 0 -> Charsets.UTF_16BE
            first.size == 2 && first[1] == 0 -> Charsets.UTF_16LE
            else -> Charsets.UTF_8
        }
        return bytes.toString(charset).removePrefix("\uFEFF")
    }

    private fun pickLanguage(tags: List<String>, wanted: List<Locale>): String? {
        val locales = tags.associateWith { Locale.forLanguageTag(it.replace('_', '-')) }
        (wanted + Locale.ENGLISH).forEach { locale ->
            locales.entries.find { it.value == locale }?.let { return it.key }
            locales.entries.find { it.value.language == locale.language }?.let { return it.key }
        }
        return tags.firstOrNull()
    }

    // Comments come first so that quotes inside them are not taken for entries.
    private val STRINGS_ENTRY = Regex(
        """/\*.*?\*/|//[^\n]*|(?:"((?:[^"\\]|\\.)*+)"|([\w.\-]+))\s*=\s*"((?:[^"\\]|\\.)*+)"""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val ESCAPE = Regex("""\\(?:[uU]([0-9a-fA-F]{4})|(.))""", RegexOption.DOT_MATCHES_ALL)

    private fun parseStrings(text: String): Map<String, String> =
        STRINGS_ENTRY.findAll(text).filter { it.groups[3] != null }
            .associate { unescape((it.groups[1] ?: it.groups[2]!!).value) to unescape(it.groupValues[3]) }

    private fun unescape(text: String) = ESCAPE.replace(text) {
        val code = it.groupValues[1]
        when {
            code.isNotEmpty() -> code.toInt(16).toChar().toString()
            else -> when (val c = it.groupValues[2]) {
                "n" -> "\n"
                "t" -> "\t"
                "r" -> "\r"
                else -> c
            }
        }
    }

    private fun JsonObject.translated(strings: Map<String, String>): JsonObject {
        if (strings.isEmpty()) return this
        fun walk(element: JsonElement, key: String?): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { (name, child) -> walk(child, name) })
            is JsonArray -> JsonArray(element.map { walk(it, null) })
            is JsonPrimitive ->
                if (element.isString && key in TRANSLATED) strings[element.content]?.let { JsonPrimitive(it) } ?: element else element
        }
        return walk(this, null) as JsonObject
    }
}
