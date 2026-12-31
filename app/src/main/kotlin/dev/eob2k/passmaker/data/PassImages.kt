package dev.eob2k.passmaker.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassColours
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.slots
import dev.eob2k.passmaker.pkpass.CodeReader
import dev.eob2k.passmaker.pkpass.CodeStrip
import dev.eob2k.passmaker.pkpass.ReadCode
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_ORIGINAL_SIDE = 1600

/** Any image Android can read, scaled to a sane size, as a mutable-format software bitmap. Null when unreadable. */
fun decodePicked(resolver: ContentResolver, uri: Uri, maxSide: Int = MAX_ORIGINAL_SIDE): Bitmap? =
    decode(ImageDecoder.createSource(resolver, uri), maxSide)

/** As [decodePicked], for an image out of an imported pass. */
fun decodeImported(bytes: ByteArray): Bitmap? = decode(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), MAX_ORIGINAL_SIDE)

private fun decode(source: ImageDecoder.Source, maxSide: Int): Bitmap? =
    runCatching {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    max(1, (info.size.width * scale).roundToInt()),
                    max(1, (info.size.height * scale).roundToInt()),
                )
            }
        }.copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull()

fun Bitmap.toPng(): ByteArray =
    ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

fun loadBitmap(file: File?): Bitmap? = file?.let { BitmapFactory.decodeFile(it.path) }

/** The slot's image as the pass shows it: a logo gets its clean-ups and loses its empty margins. */
fun PassStore.render(draft: PassDraft, slot: ImageSlot): Bitmap? {
    val original = loadBitmap(image(draft, slot)) ?: return null
    if (slot != ImageSlot.Logo) return original
    var logo = original
    // Recolouring a logo that still had its ground would give a solid block.
    if (draft.logoRemoveBackground || draft.logoTint) logo = logo.withoutBackground()
    if (draft.logoTint) logo = logo.tinted(draft.colours.foreground)
    // An imported logo keeps the margins its issuer gave it, unless the user is reshaping it.
    val reshaped = draft.logoRemoveBackground || draft.logoTint || draft.logoRounding > 0f
    if (slot !in draft.asIs || reshaped) logo = logo.trimmed()
    return logo.rounded(draft.logoRounding)
}

/** Every PNG the archive needs, by archive name, at up to three resolutions and never scaled up. */
fun PassStore.exportImages(draft: PassDraft): Map<String, ByteArray> = buildMap {
    draft.style.slots.forEach { slot ->
        if (slot == ImageSlot.Strip && draft.hasStripCode) {
            // Drawn afresh at each size: scaling would blur the bars.
            for (scale in 1..3) {
                stripCode(draft, scale)?.let { put(if (scale == 1) "strip.png" else "strip@${scale}x.png", it.toPng()) }
            }
            return@forEach
        }
        val image = render(draft, slot)
            // PassKit requires an icon, so one is made when the user picked none.
            ?: if (slot == ImageSlot.Icon) makeIcon(draft, render(draft, ImageSlot.Logo)) else null
        if (image != null) {
            val height = slot.heightFor(draft.style)
            val fitted = if (slot.crops && slot !in draft.asIs) image.croppedTo(slot.width.toFloat() / height) else image
            var previousWidth = 0
            for (scale in 1..3) {
                val ratio = min(1f, min(slot.width * scale / fitted.width.toFloat(), height * scale / fitted.height.toFloat()))
                val width = max(1, (fitted.width * ratio).roundToInt())
                if (width == previousWidth) break
                previousWidth = width
                val suffix = if (scale == 1) "" else "@${scale}x"
                put("${slot.fileName}$suffix.png", fitted.scaledTo(width, max(1, (fitted.height * ratio).roundToInt())).toPng())
            }
        }
    }
}

/** The strip that carries the draft's EAN-13 or Code 39, black on white whatever the pass's colours. Null when it isn't valid. */
fun stripCode(draft: PassDraft, scale: Int): Bitmap? {
    val format = draft.codeFormat ?: return null
    val height = ImageSlot.Strip.heightFor(draft.style) * scale
    val code = CodeStrip.of(format, draft.codeMessage, ImageSlot.Strip.width * scale, height, draft.showCodeText) ?: return null
    val strip = Bitmap.createBitmap(code.width, code.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(strip)
    canvas.drawColor(Color.WHITE)
    val paint = Paint().apply { color = Color.BLACK }
    code.bars.forEach { canvas.drawRect(it.first.toFloat(), code.top.toFloat(), it.last + 1f, code.bottom.toFloat(), paint) }
    code.text?.let { text ->
        paint.isAntiAlias = true
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = height * 0.12f
        paint.letterSpacing = 0.2f
        canvas.drawText(text, code.width / 2f, height * 0.91f, paint)
    }
    return strip
}

private fun makeIcon(draft: PassDraft, logo: Bitmap?): Bitmap {
    val side = 114
    val icon = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(icon)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val colours = draft.colours
    paint.color = opaque(if (logo != null) colours.background else tileColour(colours))
    // Rounded like Tutu's own letter tile, since it draws the icon as it comes.
    canvas.drawRoundRect(RectF(0f, 0f, side.toFloat(), side.toFloat()), side * 0.235f, side * 0.235f, paint)
    if (logo != null) {
        val room = side * 0.84f
        val ratio = min(room / logo.width, room / logo.height)
        val scaled = logo.scaledTo(max(1, (logo.width * ratio).roundToInt()), max(1, (logo.height * ratio).roundToInt()))
        canvas.drawBitmap(scaled, (side - scaled.width) / 2f, (side - scaled.height) / 2f, paint)
    } else {
        paint.color = opaque(colours.foreground)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = side * 0.52f
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(tileLetter(draft), side / 2f, side / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return icon
}

fun tileLetter(draft: PassDraft): String =
    draft.organisation.trim().ifEmpty { draft.organisationHint }.let { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()

/** The text colour thinned over the background, as Tutu paints its own letter tile. */
fun tileColour(colours: PassColours): Int = mix(colours.background, colours.foreground, 0.16f)

fun mix(from: Int, to: Int, amount: Float): Int {
    fun channel(shift: Int): Int {
        val a = from shr shift and 0xFF
        val b = to shr shift and 0xFF
        return (a + (b - a) * amount).roundToInt() shl shift
    }
    return channel(16) or channel(8) or channel(0)
}

fun opaque(rgb: Int): Int = rgb or (0xFF shl 24)

fun luminance(rgb: Int): Float =
    (0.2126f * (rgb shr 16 and 0xFF) + 0.7152f * (rgb shr 8 and 0xFF) + 0.0722f * (rgb and 0xFF)) / 255f

/** Reads a code out of a picture, kept large enough for the fine bars of a full screenshot. */
fun readCode(resolver: ContentResolver, uri: Uri): ReadCode? {
    val picture = decodePicked(resolver, uri, maxSide = 3000) ?: return null
    val pixels = picture.pixels()
    val luma = ByteArray(pixels.size) { i ->
        val p = pixels[i]
        // Clear pixels count as white, as they would on a page.
        val grey = ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        val alpha = p ushr 24
        ((grey * alpha + 255 * (255 - alpha)) / 255).toByte()
    }
    return CodeReader.readPicture(luma, picture.width, picture.height)
}

private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

private fun Bitmap.withPixels(pixels: IntArray) = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

private fun distance(a: Int, b: Int): Int =
    max(abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)), max(abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)), abs((a and 0xFF) - (b and 0xFF))))

/** The colour of the image's corners when it is solid there, else null: the image already has a clear ground. */
private fun Bitmap.cornerColour(): Int? {
    val corners = listOf(getPixel(0, 0), getPixel(width - 1, 0), getPixel(0, height - 1), getPixel(width - 1, height - 1))
    val solid = corners.filter { it ushr 24 > 200 }
    // The corner most like the others, so that one odd corner does not decide.
    return if (solid.size < 3) null else solid.minBy { c -> solid.sumOf { distance(c, it) } }
}

/** Fades out whatever is the colour of the corners, with a soft edge. */
private fun Bitmap.withoutBackground(): Bitmap {
    val ground = cornerColour() ?: return this
    val pixels = pixels()
    for (i in pixels.indices) {
        val p = pixels[i]
        val keep = ((distance(p, ground) - 16) / 64f).coerceIn(0f, 1f)
        pixels[i] = (((p ushr 24) * keep).roundToInt() shl 24) or (p and 0xFFFFFF)
    }
    return withPixels(pixels)
}

private fun Bitmap.tinted(rgb: Int): Bitmap {
    val pixels = pixels()
    for (i in pixels.indices) pixels[i] = (pixels[i] and (0xFF shl 24)) or (rgb and 0xFFFFFF)
    return withPixels(pixels)
}

private fun Bitmap.rounded(amount: Float): Bitmap {
    if (amount <= 0f) return this
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val radius = min(width, height) / 2f * amount.coerceAtMost(1f)
    Canvas(out).drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, paint)
    return out
}

private fun Bitmap.trimmed(): Bitmap {
    val pixels = pixels()
    val box = Rect(width, height, -1, -1)
    for (y in 0 until height) for (x in 0 until width) {
        if (pixels[y * width + x] ushr 24 > 12) {
            box.left = min(box.left, x)
            box.top = min(box.top, y)
            box.right = max(box.right, x)
            box.bottom = max(box.bottom, y)
        }
    }
    // Nothing visible at all: leave it alone rather than return an empty bitmap.
    if (box.right < 0) return this
    return Bitmap.createBitmap(this, box.left, box.top, box.right - box.left + 1, box.bottom - box.top + 1)
}

private fun Bitmap.croppedTo(aspect: Float): Bitmap {
    val current = width.toFloat() / height
    return if (current > aspect) {
        val w = max(1, (height * aspect).roundToInt())
        Bitmap.createBitmap(this, (width - w) / 2, 0, w, height)
    } else {
        val h = max(1, (width / aspect).roundToInt()).coerceAtMost(height)
        Bitmap.createBitmap(this, 0, (height - h) / 2, width, h)
    }
}

/** Halves until close, then filters once: a single big reduction would alias thin logo strokes. */
private fun Bitmap.scaledTo(targetWidth: Int, targetHeight: Int): Bitmap {
    var current = this
    while (current.width >= targetWidth * 2 && current.height >= targetHeight * 2) {
        current = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
    }
    if (current.width == targetWidth && current.height == targetHeight) return current
    val out = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(
        current, null, RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat()),
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
    )
    return out
}

/** Colour sets that suit this logo: its own ground first, then its strongest colour, then a dark shade of that. */
fun Bitmap.suggestColours(): List<PassColours> {
    val small = scaledTo(min(width, 96), min(height, 96))
    val counts = HashMap<Int, Int>()
    small.pixels().filter { it ushr 24 > 200 }.forEach { p ->
        val bucket = p and 0xF0F0F0
        // A colourful pixel says more about a brand than a grey one.
        val r = p shr 16 and 0xFF
        val g = p shr 8 and 0xFF
        val b = p and 0xFF
        val colourful = max(r, max(g, b)) - min(r, min(g, b))
        counts[bucket] = (counts[bucket] ?: 0) + 1 + colourful / 8
    }
    val strongest = counts.maxByOrNull { it.value }?.key?.let { it or 0x080808 }
    return listOfNotNull(cornerColour()?.and(0xFFFFFF), strongest, strongest?.let { mix(it, 0x000000, 0.7f) })
        .distinct()
        .map { background ->
            val ink = if (luminance(background) > 0.55f) 0x1A1A1A else 0xFFFFFF
            PassColours(background, ink, mix(ink, background, 0.28f))
        }
}
