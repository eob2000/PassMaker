package io.github.eob2000.passmaker.pkpass

import io.github.eob2000.passmaker.model.DraftField
import io.github.eob2000.passmaker.model.FieldKind
import io.github.eob2000.passmaker.model.FieldSource
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.model.PassStyle
import io.github.eob2000.passmaker.model.Section
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Writes an unsigned `.pkpass`: `pass.json`, the images, and a `manifest.json` of SHA-1 hashes, with no `signature`.
 * Plain JVM code so it can be tested without Android.
 */
object PkpassWriter {
    const val MIME = "application/vnd.apple.pkpass"

    // Apple requires both identifiers. They only mean something on a signed pass, so these are placeholders.
    private const val PASS_TYPE_ID = "pass.io.github.eob2000.passmaker"
    private const val TEAM_ID = "0000000000"

    private val json = Json { prettyPrint = true }

    /** [images] maps archive names, such as `logo@2x.png`, to PNG bytes. */
    fun write(draft: PassDraft, images: Map<String, ByteArray>, zone: ZoneId = ZoneId.systemDefault()): ByteArray {
        val members = linkedMapOf("pass.json" to encode(passJson(draft, zone)))
        members.putAll(images)
        val manifest = buildJsonObject { members.forEach { (name, bytes) -> put(name, sha1(bytes)) } }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            (members + ("manifest.json" to encode(manifest))).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun passJson(draft: PassDraft, zone: ZoneId = ZoneId.systemDefault()): JsonObject = buildJsonObject {
        val organisation = draft.organisation.trim()
        put("passTypeIdentifier", PASS_TYPE_ID)
        put("teamIdentifier", TEAM_ID)
        draft.source?.carried?.forEach { (key, value) -> put(key, value) }
        put("formatVersion", 1)
        put("serialNumber", draft.serial.trim())
        put("organizationName", organisation)
        put("description", draft.description.trim().ifEmpty { "$organisation ${draft.style.label.lowercase()}" }.take(256))
        if (draft.logoText.isNotBlank()) put("logoText", draft.logoText.trim())
        put("backgroundColor", rgb(draft.colours.background))
        put("foregroundColor", rgb(draft.colours.foreground))
        put("labelColor", rgb(draft.colours.label))
        parseLocal(draft.expires)?.let {
            val original = draft.source?.takeIf { source -> source.expires == draft.expires }?.expirationDate
            put("expirationDate", original ?: iso(it, zone))
        }

        val format = draft.codeFormat
        val original = draft.source?.code
        if (original != null && original.format == format && original.message == draft.codeMessage && original.altText == draft.altText) {
            original.json.forEach { (key, value) -> put(key, value) }
        } else if (format != null && draft.codeMessage.isNotBlank()) {
            val code = buildJsonObject {
                put("format", format.key)
                put("message", draft.codeMessage)
                put("messageEncoding", Barcodes.encodingFor(draft.codeMessage))
                draft.altText?.let { put("altText", it) }
            }
            putJsonArray("barcodes") { add(code) }
            // The pre-iOS 9 key, which older readers still look for.
            put("barcode", code)
        }

        val taken = draft.fields.values.flatten().mapNotNull { it.source?.key }.toMutableSet()
        val used = mutableSetOf<String>()
        putJsonObject(draft.style.key) {
            draft.source?.takeIf { it.style == draft.style }?.carriedStyle?.forEach { (key, value) -> put(key, value) }
            if (draft.style == PassStyle.BoardingPass) put("transitType", draft.transit.key)
            Section.entries.forEach { section ->
                val filled = draft.section(section).filter { it.isFilled }
                if (filled.isNotEmpty()) {
                    putJsonArray(section.key) {
                        filled.forEachIndexed { index, field ->
                            // Keys must be unique in a pass, and an imported field keeps its own.
                            val key = field.source?.key?.takeIf(used::add)
                                ?: generateSequence(index + 1) { it + 1 }.map { "${section.name.lowercase()}$it" }.first { it !in taken && used.add(it) }
                            addJsonObject { putField(key, field, section, zone) }
                        }
                    }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putField(key: String, field: DraftField, section: Section, zone: ZoneId) {
        val source = field.source
        if (source != null) {
            val replaced = when {
                field.isUntouched -> emptySet()
                field.keepsValue -> setOf("label", "textAlignment")
                field.kind == source.kind -> REPLACED_WITH_VALUE
                else -> REPLACED_WITH_VALUE + REPLACED_WITH_KIND
            }
            source.json.forEach { (name, value) -> if (name !in replaced) put(name, value) }
        }
        put("key", key)
        if (field.isUntouched) return
        if (field.label.isNotBlank()) put("label", field.label.trim())
        val local = if (field.kind.isTemporal) parseLocal(field.value) else null
        val sameKind = source?.kind == field.kind
        when {
            field.keepsValue -> Unit
            local != null -> {
                put("value", iso(local, zone))
                if (field.kind != FieldKind.Time && !sameKind) put("dateStyle", "PKDateStyleMedium")
                if (field.kind != FieldKind.Date && !sameKind) put("timeStyle", "PKDateStyleShort")
                // A ticket's time is the time at the venue, wherever the phone is.
                put("ignoresTimeZone", true)
            }
            field.kind == FieldKind.Currency && isMoney(field.value) -> {
                put("value", BigDecimal(field.value))
                put("currencyCode", field.currency)
            }
            else -> put("value", field.value.trim())
        }
        // PassKit does not allow an alignment on primary or back fields.
        if (section != Section.Primary && section != Section.Back) field.align.key?.let { put("textAlignment", it) }
    }

    private val FieldSource.key get() = (json["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.ifEmpty { null }

    private val REPLACED_WITH_VALUE =
        setOf("label", "textAlignment", "value", "attributedValue", "ignoresTimeZone", "isRelative", "numberStyle", "semantics")
    private val REPLACED_WITH_KIND = setOf("dateStyle", "timeStyle", "currencyCode")

    private fun iso(local: java.time.LocalDateTime, zone: ZoneId): String =
        local.withNano(0).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx"))

    private fun rgb(colour: Int) = "rgb(${colour shr 16 and 0xFF}, ${colour shr 8 and 0xFF}, ${colour and 0xFF})"

    private fun encode(value: JsonObject) = json.encodeToString(JsonObject.serializer(), value).toByteArray()

    private fun sha1(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
}
