package dev.eob2k.passmaker.pkpass

import com.google.zxing.oned.Code39Writer
import com.google.zxing.oned.EAN13Writer
import dev.eob2k.passmaker.model.CodeFormat

/**
 * Where an EAN-13 or Code 39 goes in a strip image of [width] by [height] pixels. No pass can hold one as a barcode, so
 * it is drawn as a picture. Plain JVM code, so that tests can read the result back.
 */
class CodeStrip private constructor(format: CodeFormat, message: String, val width: Int, val height: Int, showText: Boolean) {
    /** The pixel columns of each black bar. Whole pixels per module, so that the edges are sharp. */
    val bars: List<IntRange>
    val top = height * 8 / 100
    val bottom = height * (if (showText) 78 else 92) / 100
    val text = message.takeIf { showText }

    init {
        val modules = if (format == CodeFormat.Code39) Code39Writer().encode(message) else EAN13Writer().encode(message)
        // The blank modules each standard asks for, left and right together.
        val quiet = if (format == CodeFormat.Code39) 20 else 18
        val module = (width * SAFE_SHARE / (modules.size + quiet)).toInt().coerceAtLeast(1)
        val left = (width - modules.size * module) / 2
        bars = buildList {
            var start = 0
            while (start < modules.size) {
                val end = (start until modules.size).firstOrNull { modules[it] != modules[start] } ?: modules.size
                if (modules[start]) add(left + start * module until left + end * module)
                start = end
            }
        }
    }

    companion object {
        /** A longer Code 39 would need bars too thin for a phone screen. */
        private const val MAX_CODE_39 = 16

        private const val CODE_39_SYMBOLS = "-. $/+%"

        /** Wallets fill the strip's box and crop the rest, so on a narrow phone only about this much of it shows. */
        private const val SAFE_SHARE = 0.81f

        /** Null when [format] can't carry [message], or isn't drawn as a picture. */
        fun of(format: CodeFormat, message: String, width: Int, height: Int, showText: Boolean): CodeStrip? =
            if (!format.isPicture || problem(format, message) != null) null else CodeStrip(format, message, width, height, showText)

        /** What is wrong with [message] for a [format] that is drawn as a picture, or null when nothing is. */
        fun problem(format: CodeFormat, message: String): String? = when (format) {
            CodeFormat.Ean13 -> ean13Problem(message)
            CodeFormat.Code39 -> code39Problem(message)
            else -> null
        }

        private fun code39Problem(message: String): String? = when {
            message.isEmpty() -> "Enter the contents of the code"
            '*' in message -> "Leave out the * at each end. It's added for you"
            message.any { it in 'a'..'z' } -> "Code 39 has no small letters. Use capitals"
            message.any { it !in 'A'..'Z' && it !in '0'..'9' && it !in CODE_39_SYMBOLS } ->
                "Code 39 only has capitals, digits, spaces and - . $ / + %"
            message.length > MAX_CODE_39 -> "Too long: only $MAX_CODE_39 characters of Code 39 fit across a pass"
            else -> null
        }

        private fun ean13Problem(message: String): String? = when {
            message.length !in 12..13 || message.any { it !in '0'..'9' } -> "An EAN-13 code is exactly 13 digits"
            message.length == 13 ->
                checkDigit(message).let { if (it == message.last()) null else "The last digit should be $it. Check for a typo" }
            checkDigit("0$message") == message.last() -> "This is a UPC code. Put a 0 in front to make it an EAN-13"
            else -> "An EAN-13 code is 13 digits. If only the last is missing, it's ${checkDigit(message)}"
        }

        /** The thirteenth digit that belongs after the first twelve of [digits]. */
        private fun checkDigit(digits: String): Char {
            val sum = digits.take(12).mapIndexed { index, digit -> (digit - '0') * if (index % 2 == 0) 1 else 3 }.sum()
            return '0' + (10 - sum % 10) % 10
        }
    }
}
