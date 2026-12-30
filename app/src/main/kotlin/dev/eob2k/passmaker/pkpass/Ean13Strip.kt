package dev.eob2k.passmaker.pkpass

import com.google.zxing.oned.EAN13Writer
import dev.eob2k.passmaker.model.CodeFormat

/**
 * Where an EAN-13 code goes in a strip image of [width] by [height] pixels. No pass can hold one as a barcode, so it
 * is drawn as a picture. Plain JVM code, so that tests can read the result back.
 */
class Ean13Strip private constructor(message: String, val width: Int, val height: Int, showDigits: Boolean) {
    /** The pixel columns of each black bar. Whole pixels per module, so that the edges are sharp. */
    val bars: List<IntRange>
    val top = height * 8 / 100
    val bottom = height * (if (showDigits) 78 else 92) / 100
    val digits = message.takeIf { showDigits }

    init {
        val modules = EAN13Writer().encode(message)
        val module = (width * SAFE_SHARE / (modules.size + QUIET)).toInt().coerceAtLeast(1)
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
        /** The blank modules the standard asks for, left and right together. */
        private const val QUIET = 18

        /** Wallets fill the strip's box and crop the rest, so on a narrow phone only about this much of it shows. */
        private const val SAFE_SHARE = 0.81f

        /** Null when [message] is not a valid EAN-13. */
        fun of(message: String, width: Int, height: Int, showDigits: Boolean): Ean13Strip? =
            if (Barcodes.encode(CodeFormat.Ean13, message) == null) null else Ean13Strip(message, width, height, showDigits)

        /** What is wrong with [message] as an EAN-13, or null when nothing is. */
        fun problem(message: String): String? = when {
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
