// SPDX-License-Identifier: Apache-2.0
//
// Written for PassMaker, but modelled closely on the pass layout in Tutu's passes-ui, which is Apache-2.0:
// https://github.com/tutu-wallet/passes-android.

package dev.eob2k.passmaker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.google.zxing.common.BitMatrix
import dev.eob2k.passmaker.data.PassStore
import dev.eob2k.passmaker.data.opaque
import dev.eob2k.passmaker.data.render
import dev.eob2k.passmaker.data.stripCode
import dev.eob2k.passmaker.data.tileColour
import dev.eob2k.passmaker.data.tileLetter
import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.DraftField
import dev.eob2k.passmaker.model.FieldAlign
import dev.eob2k.passmaker.model.FieldKind
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.PassStyle
import dev.eob2k.passmaker.model.Section
import dev.eob2k.passmaker.model.Transit
import dev.eob2k.passmaker.model.maxFields
import dev.eob2k.passmaker.model.slots
import dev.eob2k.passmaker.pkpass.Barcodes
import dev.eob2k.passmaker.pkpass.isCurrency
import dev.eob2k.passmaker.pkpass.isMoney
import dev.eob2k.passmaker.pkpass.parseLocal
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/** The colour of example text: there to show the layout, not part of the pass. */
private const val HINT_ALPHA = 0.45f
private val PADDING = 18.dp

fun rgbColor(rgb: Int) = Color(opaque(rgb))

@Composable
fun rememberSlotImage(store: PassStore, draft: PassDraft, slot: ImageSlot): ImageBitmap? {
    val name = draft.images[slot]
    // Only a logo's look depends on anything but its file.
    val tint = if (slot == ImageSlot.Logo && draft.logoTint) draft.colours.foreground else null
    val clear = slot == ImageSlot.Logo && draft.logoRemoveBackground
    val rounding = if (slot == ImageSlot.Logo) draft.logoRounding else 0f
    val image by produceState<ImageBitmap?>(null, name, tint, clear, rounding) {
        value = if (name == null) null else withContext(Dispatchers.IO) { store.render(draft, slot)?.asImageBitmap() }
    }
    return image.takeIf { name != null }
}

/** What was tapped on the preview, so that the editor can go to it. */
sealed interface PreviewPart {
    data object Logo : PreviewPart

    data object Organisation : PreviewPart

    data object Code : PreviewPart

    data class Field(val id: String) : PreviewPart
}

private val LocalTap = staticCompositionLocalOf<((PreviewPart) -> Unit)?> { null }

@Composable
private fun Modifier.taps(part: PreviewPart): Modifier {
    val onTap = LocalTap.current ?: return this
    // Not clipped to a neater shape: that would cut the corners off the logo as well.
    return clickable(onClickLabel = "Edit") { onTap(part) }
}

/**
 * The front of the pass laid out as Tutu's `PassFront` lays it out: same order, sizes and rules for which image each
 * style draws. Fields still empty show their example text faintly. [showCode] is off in lists.
 */
@Composable
fun PassPreview(store: PassStore, draft: PassDraft, modifier: Modifier = Modifier, showCode: Boolean = true, onTap: ((PreviewPart) -> Unit)? = null) {
    CompositionLocalProvider(LocalTap provides onTap) { Face(store, draft.arranged(), modifier, showCode) }
}

@Composable
private fun Face(store: PassStore, draft: PassDraft, modifier: Modifier, showCode: Boolean) {
    val ink = rgbColor(draft.colours.foreground)
    val label = rgbColor(draft.colours.label)
    val inset = Modifier.padding(horizontal = PADDING)
    val images = draft.style.slots.associateWith { rememberSlotImage(store, draft, it) }
    val hasStrip = ImageSlot.Strip in draft.style.slots && (ImageSlot.Strip in draft.images || draft.hasStripCode)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = rgbColor(draft.colours.background),
        contentColor = ink,
        border = BorderStroke(1.dp, ink.copy(alpha = 0.16f)),
    ) {
        Box {
            images[ImageSlot.Background]?.takeIf { !hasStrip }?.let { picture ->
                // Scaled up from a few pixels, which is how Tutu blurs it.
                val soft = remember(picture) { picture.tiny() }
                Image(soft, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
            }
            Column(Modifier.padding(top = 16.dp, bottom = PADDING), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Header(draft, images[ImageSlot.Logo] ?: images[ImageSlot.Icon], ink, label, inset)
                Text(
                    draft.organisation.ifBlank { draft.organisationHint },
                    inset.taps(PreviewPart.Organisation),
                    color = if (draft.organisation.isBlank()) label.copy(alpha = HINT_ALPHA) else label,
                    style = MaterialTheme.typography.labelLarge,
                )
                if (draft.hasStripCode) {
                    StripCode(draft)
                } else if (hasStrip) {
                    StripPrimary(draft, images[ImageSlot.Strip], ink, label)
                } else if (draft.style == PassStyle.BoardingPass) {
                    Route(draft, ink, label, inset)
                } else {
                    PrimaryWithThumbnail(draft, images[ImageSlot.Thumbnail], ink, label, inset)
                }
                FieldRow(draft, Section.Secondary, ink, label, inset)
                FieldRow(draft, Section.Auxiliary, ink, label, inset)
                images[ImageSlot.Footer]?.let { Image(it, null, inset.fillMaxWidth().height(15.dp)) }
                if (showCode && !draft.hasStripCode) CodePanel(draft, inset.padding(top = 4.dp))
            }
        }
    }
}

private fun ImageBitmap.tiny(): ImageBitmap =
    Bitmap.createScaledBitmap(asAndroidBitmap(), 18, 22, true).asImageBitmap()

@Composable
private fun Header(draft: PassDraft, logo: ImageBitmap?, ink: Color, label: Color, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (logo != null) {
            val width = (34.dp * (logo.width.toFloat() / logo.height)).coerceIn(17.dp, 109.dp)
            Image(logo, null, Modifier.size(width, 34.dp).taps(PreviewPart.Logo), alignment = Alignment.CenterStart)
        } else {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(rgbColor(tileColour(draft.colours))).taps(PreviewPart.Logo),
                contentAlignment = Alignment.Center,
            ) {
                Text(tileLetter(draft), color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
        // Tutu leaves out a logo text that only repeats the name on the line below.
        val logoText = draft.logoText.takeIf { it.isNotBlank() && !it.trim().equals(draft.organisation.trim(), true) }
        Text(
            logoText.orEmpty(),
            Modifier.weight(1f).padding(horizontal = 10.dp),
            color = ink,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            draft.visible(Section.Header).forEach {
                FieldCell(it, ink, label, MaterialTheme.typography.titleMedium, it.align.or(TextAlign.End), maxLines = 1)
            }
        }
    }
}

@Composable
private fun PrimaryWithThumbnail(draft: PassDraft, thumbnail: ImageBitmap?, ink: Color, label: Color, modifier: Modifier) {
    val field = draft.visible(Section.Primary).firstOrNull()
    if (field == null && thumbnail == null) return
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
        Box(Modifier.weight(1f)) {
            if (field != null) DisplayField(field, ink, label, if (draft.style == PassStyle.Generic) 32 else 36)
        }
        if (thumbnail != null) {
            val shape = (thumbnail.width.toFloat() / thumbnail.height).coerceIn(2f / 3, 3f / 2)
            val width = minOf(80.dp, 100.dp * shape)
            Image(
                thumbnail, null,
                Modifier.size(width, width / shape).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun StripPrimary(draft: PassDraft, strip: ImageBitmap?, ink: Color, label: Color) {
    val height = ImageSlot.Strip.heightFor(draft.style).dp
    Box(Modifier.fillMaxWidth().heightIn(min = height)) {
        if (strip != null) Image(strip, null, Modifier.fillMaxWidth().height(height), contentScale = ContentScale.Crop)
        draft.visible(Section.Primary).firstOrNull()?.let {
            Box(Modifier.align(Alignment.BottomStart).padding(horizontal = PADDING, vertical = 10.dp)) {
                DisplayField(it, ink, label, 36)
            }
        }
    }
}

/** The strip with an EAN-13 or Code 39 in it, cropped as a wallet crops it. */
@Composable
private fun StripCode(draft: PassDraft) {
    val format = draft.codeFormat ?: return
    val strip = remember(format, draft.codeMessage, draft.showCodeText, draft.style) { stripCode(draft, 3)?.asImageBitmap() }
    Box(
        Modifier.fillMaxWidth().height(ImageSlot.Strip.heightFor(draft.style).dp).background(Color.White).taps(PreviewPart.Code),
        contentAlignment = Alignment.Center,
    ) {
        if (strip != null) {
            Image(strip, "${format.label} code", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            CodeNote(if (draft.codeMessage.isBlank()) "Your ${format.label} code goes here" else "This isn't a valid ${format.label} code")
        }
    }
}

@Composable
private fun CodeNote(text: String) =
    Text(text, color = Color(0xFF6B6B6B), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)

@Composable
private fun DisplayField(field: DraftField, ink: Color, label: Color, largest: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = largestOnOneLine(listOf(field.shown()), maxWidth, largest)
        FieldCell(field, ink, label, displayStyle(size), TextAlign.Start)
    }
}

/** Origin and destination at one size, with the transit symbol between them. */
@Composable
private fun Route(draft: PassDraft, ink: Color, label: Color, modifier: Modifier) {
    val ends = draft.visible(Section.Primary)
    if (ends.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val half = (maxWidth - 44.dp) / 2
        val style = displayStyle(largestOnOneLine(ends.map { it.shown() }, half, 57))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            FieldCell(ends[0], ink, label, style, TextAlign.Start, Modifier.widthIn(max = half))
            if (ends.size > 1) {
                RouteLine(draft.transit, label, Modifier.weight(1f))
                FieldCell(ends[1], ink, label, style, TextAlign.End, Modifier.widthIn(max = half))
            }
        }
    }
}

@Composable
private fun RouteLine(transit: Transit, color: Color, modifier: Modifier) {
    Row(
        modifier.padding(horizontal = 12.dp).height(32.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(2.dp).background(color))
        val icon = when (transit) {
            Transit.Air -> Icons.Filled.Flight
            Transit.Train -> Icons.Filled.Train
            Transit.Bus -> Icons.Filled.DirectionsBus
            Transit.Boat -> Icons.Filled.DirectionsBoat
            Transit.Generic -> Icons.AutoMirrored.Filled.ArrowForward
        }
        Icon(icon, null, Modifier.size(20.dp).rotate(if (transit == Transit.Air) 90f else 0f), tint = color)
        Box(Modifier.weight(1f).height(2.dp).background(color))
    }
}

@Composable
private fun FieldRow(draft: PassDraft, section: Section, ink: Color, label: Color, modifier: Modifier) {
    val fields = draft.visible(section)
    if (fields.isEmpty()) return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        fields.forEach {
            FieldCell(it, ink, label, MaterialTheme.typography.bodyMedium, it.align.or(TextAlign.Start), Modifier.weight(1f))
        }
    }
}

@Composable
private fun FieldCell(
    field: DraftField,
    ink: Color,
    label: Color,
    style: TextStyle,
    align: TextAlign,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    val side = when (align) {
        TextAlign.End, TextAlign.Right -> Alignment.End
        TextAlign.Center -> Alignment.CenterHorizontally
        else -> Alignment.Start
    }
    Column(modifier.taps(PreviewPart.Field(field.id)), horizontalAlignment = side) {
        if (field.label.isNotBlank()) {
            Text(field.label, color = label, style = MaterialTheme.typography.labelSmall, textAlign = align, maxLines = maxLines)
        }
        val color = if (field.value.isBlank()) ink.copy(alpha = HINT_ALPHA) else ink
        Text(field.shown(), color = color, style = style, textAlign = align, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CodePanel(draft: PassDraft, modifier: Modifier) {
    val format = draft.codeFormat ?: return
    val symbol = remember(format, draft.codeMessage) {
        if (format.isPicture) null else Barcodes.encode(format, draft.codeMessage)?.toImage()
    }
    val square = format == CodeFormat.Qr || format == CodeFormat.Aztec
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).taps(PreviewPart.Code).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val slot = if (square) Modifier.width(240.dp).aspectRatio(1f) else Modifier.width(320.dp).aspectRatio(320f / 96)
        if (symbol != null) {
            Image(symbol, "${format.label} code", slot, filterQuality = FilterQuality.None)
        } else {
            Box(slot, contentAlignment = Alignment.Center) {
                CodeNote(
                    when {
                        format.isPicture -> "This pass style has nowhere to put this type of code"
                        draft.codeMessage.isBlank() -> "Your ${format.label} code goes here"
                        else -> "These contents don't fit a ${format.label} code"
                    },
                )
            }
        }
        draft.altText?.takeIf { !format.isPicture }?.let {
            Text(it, Modifier.padding(horizontal = 12.dp), Color.Black, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}

private fun BitMatrix.toImage(): ImageBitmap {
    val pixels = IntArray(width * height) { if (get(it % width, it / width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
private fun displayStyle(size: TextUnit) =
    TextStyle(fontSize = size, lineHeight = 1.15.em, fontWeight = FontWeight.Bold, letterSpacing = (-0.03).em)

/** The largest of the type scale's sizes at which every text sits on one line; the smallest wraps instead. */
@Composable
private fun largestOnOneLine(texts: List<String>, width: Dp, largest: Int): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sizes = listOf(57, 45, 36, 32, 28, 24).filter { it <= largest }
    val styles = sizes.map { displayStyle(it.sp) }
    val room = with(density) { width.roundToPx() }.coerceAtLeast(0)
    return styles.firstOrNull { style ->
        texts.all { measurer.measure(it, style, constraints = Constraints(maxWidth = room)).lineCount <= 1 }
    }?.fontSize ?: sizes.last().sp
}

private fun FieldAlign.or(natural: TextAlign) = when (this) {
    FieldAlign.Natural -> natural
    FieldAlign.Left -> TextAlign.Left
    FieldAlign.Center -> TextAlign.Center
    FieldAlign.Right -> TextAlign.Right
}

private fun PassDraft.visible(section: Section): List<DraftField> =
    section(section).filter { it.isFilled || it.hint.isNotBlank() }.take(style.maxFields(section))

@Composable
private fun DraftField.shown(): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(this, locale) { if (value.isBlank()) hint else formatted(locale) }
}

private fun DraftField.importedStyle(key: String): FormatStyle? =
    source?.takeIf { it.kind == kind }?.json?.get(key)?.let { it as? JsonPrimitive }?.let { style ->
        FormatStyle.entries.find { "PKDateStyle${it.name}".equals(style.content, true) }
    }

/** The value as a wallet prints it. */
fun DraftField.formatted(locale: Locale = Locale.getDefault()): String {
    val time = if (kind.isTemporal) parseLocal(value) else null
    return when {
        time != null -> {
            val date = importedStyle("dateStyle") ?: FormatStyle.MEDIUM
            // Android cannot print the longer time styles without a time zone.
            val clock = importedStyle("timeStyle")?.takeIf { it == FormatStyle.MEDIUM } ?: FormatStyle.SHORT
            val format = when (kind) {
                FieldKind.Date -> DateTimeFormatter.ofLocalizedDate(date)
                FieldKind.Time -> DateTimeFormatter.ofLocalizedTime(clock)
                else -> DateTimeFormatter.ofLocalizedDateTime(date, clock)
            }
            time.format(format.withLocale(locale))
        }
        kind == FieldKind.Currency && isMoney(value) && isCurrency(currency) ->
            NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance(this@formatted.currency) }
                .format(BigDecimal(value))
        else -> value
    }
}
