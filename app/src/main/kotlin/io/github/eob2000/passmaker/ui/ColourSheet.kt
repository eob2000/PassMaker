package io.github.eob2000.passmaker.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.eob2000.passmaker.data.opaque
import io.github.eob2000.passmaker.model.PassColours

fun hex(rgb: Int) = "%06X".format(rgb and 0xFFFFFF)

/** Picks one colour by hue, shade or hex code, or by touching one of the pass's [images]. [sample] shows the change against the pass's other colours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColourSheet(
    title: String,
    initial: Int,
    images: Map<String, Bitmap>,
    sample: (Int) -> PassColours,
    onChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val start = remember { FloatArray(3).also { AndroidColor.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    var text by remember { mutableStateOf(hex(initial)) }
    var fromImage by remember { mutableStateOf(false) }
    var colour by remember { mutableStateOf(initial and 0xFFFFFF) }

    fun set(rgb: Int) {
        colour = rgb and 0xFFFFFF
        onChange(colour)
    }

    // From a hex code or a picture: the sliders follow.
    fun setExact(rgb: Int) {
        set(rgb)
        val hsv = FloatArray(3).also { AndroidColor.colorToHSV(opaque(rgb), it) }
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
    }

    fun fromSliders() {
        set(AndroidColor.HSVToColor(floatArrayOf(hue, saturation, brightness)))
        text = hex(colour)
    }

    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).imePadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            val shown = sample(colour)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(rgbColor(shown.background)).padding(16.dp),
            ) {
                Text("Label", color = rgbColor(shown.label), style = MaterialTheme.typography.labelMedium)
                Text("Text on the pass", color = rgbColor(shown.foreground), style = MaterialTheme.typography.headlineSmall)
            }
            if (images.isNotEmpty()) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Palette", "From image").forEachIndexed { index, name ->
                        SegmentedButton(fromImage == (index == 1), { fromImage = index == 1 }, SegmentedButtonDefaults.itemShape(index, 2)) {
                            Text(name)
                        }
                    }
                }
            }
            if (fromImage && images.isNotEmpty()) {
                ImageColours(images) { rgb ->
                    setExact(rgb)
                    text = hex(rgb)
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp))
                        .semantics { contentDescription = "Shade" }
                        .picks { x, y ->
                            saturation = x
                            brightness = 1 - y
                            fromSliders()
                        }
                        .drawBehind {
                            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f))))
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                            knob(Offset(saturation * size.width, (1 - brightness) * size.height))
                        },
                )
                Box(
                    Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(16.dp))
                        .semantics { contentDescription = "Hue" }
                        .picks { x, _ ->
                            hue = x * 360
                            fromSliders()
                        }
                        .drawBehind {
                            drawRect(Brush.horizontalGradient(List(7) { Color.hsv(it * 60f, 1f, 1f) }))
                            knob(Offset(hue / 360 * size.width, size.height / 2))
                        },
                )
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                OutlinedTextField(
                    text,
                    { typed ->
                        text = typed.filter { it.isDigit() || it.uppercaseChar() in 'A'..'F' }.take(6).uppercase()
                        if (text.length == 6) {
                            setExact(text.toInt(16))
                        }
                    },
                    Modifier.width(150.dp),
                    label = { Text("Hex") },
                    prefix = { Text("#") },
                    isError = text.length != 6,
                    singleLine = true,
                )
                Button(onDismiss) { Text("Done") }
            }
        }
    }
}

/** One of the pass's pictures, to touch or drag over; the ring is filled with the colour under it. */
@Composable
private fun ImageColours(images: Map<String, Bitmap>, onPick: (Int) -> Unit) {
    var name by remember { mutableStateOf(images.keys.first()) }
    val picture = images[name] ?: images.values.first()
    var at by remember(picture) { mutableStateOf<Offset?>(null) }
    var picked by remember(picture) { mutableStateOf(Color.Transparent) }
    if (images.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            images.keys.forEach { FilterChip(it == name, { name = it }, { Text(it) }) }
        }
    }
    Text(
        "Touch the image, or drag for a precise spot",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            remember(picture) { picture.asImageBitmap() }, "$name, touch to pick a colour",
            // The box takes the picture's own shape, so a touch maps straight to a pixel. Very wide logos get a minimum height.
            Modifier.heightIn(max = 260.dp).aspectRatio((picture.width.toFloat() / picture.height).coerceIn(0.4f, 5f))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .picks { x, y ->
                    val pixel = picture.getPixel(
                        (x * picture.width).toInt().coerceAtMost(picture.width - 1),
                        (y * picture.height).toInt().coerceAtMost(picture.height - 1),
                    )
                    // A clear pixel has no colour to give.
                    if (pixel ushr 24 >= 128) {
                        at = Offset(x, y)
                        picked = rgbColor(pixel)
                        onPick(pixel and 0xFFFFFF)
                    }
                }
                .drawWithContent {
                    drawContent()
                    at?.let {
                        val centre = Offset(it.x * size.width, it.y * size.height)
                        drawCircle(picked, 14.dp.toPx(), centre)
                        drawCircle(Color.Black.copy(alpha = 0.4f), 14.dp.toPx(), centre, style = Stroke(5.dp.toPx()))
                        drawCircle(Color.White, 14.dp.toPx(), centre, style = Stroke(3.dp.toPx()))
                    }
                },
            contentScale = ContentScale.FillBounds,
        )
    }
}

private fun DrawScope.knob(at: Offset) {
    val radius = 10.dp.toPx()
    val inside = Offset(at.x.coerceIn(radius, size.width - radius), at.y.coerceIn(radius, size.height - radius))
    drawCircle(Color.Black.copy(alpha = 0.4f), radius, inside, style = Stroke(5.dp.toPx()))
    drawCircle(Color.White, radius, inside, style = Stroke(3.dp.toPx()))
}

/** Reports touches as fractions of the box, and keeps the sheet from taking the drag. */
@Composable
private fun Modifier.picks(onPick: (Float, Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(onPick)
    return pointerInput(Unit) {
        fun report(at: Offset) = latest((at.x / size.width).coerceIn(0f, 1f), (at.y / size.height).coerceIn(0f, 1f))
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            report(down.position)
            drag(down.id) {
                it.consume()
                report(it.position)
            }
        }
    }
}
