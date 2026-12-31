package dev.eob2k.passmaker.pkpass

import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.FieldKind
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.Section
import dev.eob2k.passmaker.model.isOverfilled
import dev.eob2k.passmaker.model.maxFields
import java.time.LocalDateTime
import java.util.Currency

// Tutu's parser limits: a pass over any of them is rejected on import.
private const val MAX_NAME = 256
private const val MAX_VALUE = 8 * 1024

private val DECIMAL = Regex("""-?\d{1,15}(\.\d{1,6})?""")

fun isMoney(value: String) = DECIMAL.matches(value)

fun isCurrency(code: String) = runCatching { Currency.getInstance(code) }.isSuccess

fun parseLocal(value: String?): LocalDateTime? = value?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

/** What stops this pass from exporting, in the order the editor shows its sections. Empty when it is ready. */
fun PassDraft.problems(): List<String> = buildList {
    if (organisation.isBlank()) add("Add the organisation name")
    if (serial.isBlank()) add("Add a serial number")
    if (listOf(organisation, serial, description, logoText).any { it.length > MAX_NAME }) {
        add("Names and descriptions can be at most $MAX_NAME characters")
    }
    Section.entries.forEach { section ->
        val filled = section(section).filter { it.isFilled }
        if (isOverfilled(section)) {
            add("${style.label} passes take at most ${style.maxFields(section)} ${section.label.lowercase()} field(s)")
        }
        filled.forEach { field ->
            val name = field.label.ifBlank { "${section.label} field" }
            when {
                field.label.length > MAX_NAME || field.value.length > MAX_VALUE -> add("$name is too long")
                field.kind == FieldKind.Currency && !isMoney(field.value) -> add("$name needs a number, like 12.50")
                field.kind == FieldKind.Currency && !isCurrency(field.currency) -> add("$name needs a currency code, like GBP")
                field.kind.isTemporal && parseLocal(field.value) == null -> add("Pick a date or time for $name")
            }
        }
    }
    val format = codeFormat
    if (format != null) {
        when {
            codeMessage.isBlank() -> add("Enter the barcode contents, or set the type to None")
            format.isPicture -> {
                CodeStrip.problem(format, codeMessage)?.let(::add)
                if (!hasStripCode) add("${format.label} needs the Store card, Coupon or Event ticket style")
                if (arranged().isOverfilled(Section.Secondary) && !isOverfilled(Section.Secondary)) {
                    add("The big text moves to the secondary row to make way for the ${format.label} code, but that row is full. Remove a field from it")
                }
            }
            codeMessage.length > MAX_VALUE || Barcodes.encode(format, codeMessage) == null ->
                add("These contents don't fit a ${format.label} code")
            (altText?.length ?: 0) > MAX_NAME -> add("The text under the code is too long")
        }
    }
}
