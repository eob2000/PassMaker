package dev.eob2k.passmaker.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.eob2k.passmaker.PassViewModel
import dev.eob2k.passmaker.data.fileName
import dev.eob2k.passmaker.data.loadBitmap
import dev.eob2k.passmaker.data.openInWallet
import dev.eob2k.passmaker.data.sharePass
import dev.eob2k.passmaker.data.suggestColours
import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.FieldKind
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassColours
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.PassStyle
import dev.eob2k.passmaker.model.Section
import dev.eob2k.passmaker.model.TEMPLATES
import dev.eob2k.passmaker.model.Transit
import dev.eob2k.passmaker.model.slots
import dev.eob2k.passmaker.pkpass.Barcodes
import dev.eob2k.passmaker.pkpass.CodeStrip
import dev.eob2k.passmaker.pkpass.PkpassWriter
import dev.eob2k.passmaker.pkpass.parseLocal
import dev.eob2k.passmaker.pkpass.problems
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ORGANISATION = "organisation"
private const val CONTENTS = "contents"
private val TABS = listOf("Design", "Fields", "Code", "Details")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EditorScreen(model: PassViewModel, draft: PassDraft, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The input a tap on the preview is heading for: a field's id, or one of the names above.
    var focus by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var problems by remember { mutableStateOf(emptyList<String>()) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PkpassWriter.MIME)) { uri ->
        if (uri != null) model.saveTo(uri)
    }

    fun whenReady(action: () -> Unit) {
        problems = draft.problems()
        if (problems.isEmpty()) action()
    }

    fun goTo(part: PreviewPart) {
        tab = when (part) {
            PreviewPart.Logo, PreviewPart.Organisation -> 0
            is PreviewPart.Field -> 1
            PreviewPart.Code -> 2
        }
        scope.launch {
            // The tab's inputs only exist once they are on screen, so scroll first.
            list.animateScrollToItem(1)
            focus = when (part) {
                PreviewPart.Logo -> null
                PreviewPart.Organisation -> ORGANISATION
                PreviewPart.Code -> CONTENTS
                is PreviewPart.Field -> part.id
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(draft.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton({ model.close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton({ whenReady { model.export { context.sharePass(it) } } }) { Icon(Icons.Outlined.Share, "Share") }
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Save to file") }, {
                            menu = false
                            whenReady { saver.launch(draft.fileName()) }
                        })
                        DropdownMenuItem({ Text("Duplicate") }, {
                            menu = false
                            model.duplicate()
                        })
                        DropdownMenuItem({ Text("Delete pass") }, {
                            menu = false
                            deleting = true
                        })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Button(
                    {
                        whenReady {
                            model.export { uri: Uri ->
                                if (!context.openInWallet(uri)) model.message = "Tutu isn't installed. Use Share or Save to file"
                            }
                        }
                    },
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                ) { Text("Add to Tutu") }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), list) {
            item { PassPreview(model.store, draft, Modifier.padding(16.dp), onTap = ::goTo) }
            stickyHeader {
                PrimaryTabRow(tab) {
                    TABS.forEachIndexed { index, name -> Tab(tab == index, { tab = index }, text = { Text(name) }) }
                }
            }
            item(tab) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(20.dp)) {
                    when (tab) {
                        0 -> DesignTab(model, draft, focus) { focus = null }
                        1 -> Section.entries.forEach { section ->
                            SectionEditor(draft, section, focus, { focus = null }) { list -> model.edit { it.withSection(section, list) } }
                        }
                        2 -> CodeTab(model, draft, focus) { focus = null }
                        else -> DetailsTab(draft, model::edit)
                    }
                }
            }
        }
    }

    if (problems.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { problems = emptyList() },
            title = { Text("Almost there") },
            text = { Text(problems.joinToString("\n") { "•  $it" }) },
            confirmButton = { TextButton({ problems = emptyList() }) { Text("OK") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this pass?") },
            text = { Text("It is removed from PassMaker. A copy already in Tutu stays there.") },
            confirmButton = {
                TextButton({
                    deleting = false
                    model.delete(draft)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun TextInput(
    label: String,
    value: String,
    help: String? = null,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    capitalize: Boolean = true,
    isError: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        supportingText = help?.let { { Text(it) } },
        isError = isError,
        maxLines = 6,
        keyboardOptions = KeyboardOptions(
            capitalization = if (capitalize) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            autoCorrectEnabled = capitalize,
        ),
    )
}

@Composable
private fun SwitchRow(title: String, help: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (help != null) {
                Text(help, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        Switch(checked, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: T, name: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(it == selected, { onPick(it) }, { Text(name(it)) }) }
    }
}

private enum class ColourPart(val label: String) { Background("Background"), Foreground("Text"), Label("Labels and name") }

private fun PassColours.get(part: ColourPart) = when (part) {
    ColourPart.Background -> background
    ColourPart.Foreground -> foreground
    ColourPart.Label -> label
}

private fun PassColours.with(part: ColourPart, rgb: Int) = when (part) {
    ColourPart.Background -> copy(background = rgb)
    ColourPart.Foreground -> copy(foreground = rgb)
    ColourPart.Label -> copy(label = rgb)
}

@Composable
private fun DesignTab(model: PassViewModel, draft: PassDraft, focus: String?, onFocused: () -> Unit) {
    TextInput("Organisation", draft.organisation, "Shown on the pass and in Tutu's list",
        placeholder = draft.organisationHint,
        modifier = Modifier.focusWhen(focus == ORGANISATION, onFocused),
    ) { text ->
        model.edit { it.copy(organisation = text) }
    }

    Heading("Images")
    // Saved, because Android may drop the screen while the picker is open.
    var picking by rememberSaveable { mutableStateOf(ImageSlot.Logo) }
    // The document picker rather than the photo picker: logos are usually in Downloads or Drive.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.setImage(picking, uri)
    }
    draft.style.slots.forEach { slot ->
        ImageRow(
            model, draft, slot,
            onPick = {
                picking = slot
                picker.launch(arrayOf("image/*"))
            },
        )
        if (slot == ImageSlot.Logo && slot in draft.images) {
            SwitchRow("Remove logo background", "Clears the colour in the corners", draft.logoRemoveBackground) { on ->
                model.edit { it.copy(logoRemoveBackground = on) }
            }
            SwitchRow("Recolour logo", "One flat colour, matching the text", draft.logoTint) { on ->
                model.edit { it.copy(logoTint = on) }
            }
            Column {
                Text("Round logo corners")
                Slider(
                    draft.logoRounding, { value -> model.edit { it.copy(logoRounding = value) } },
                    Modifier.semantics { contentDescription = "Round logo corners" },
                )
            }
        }
    }
    if (draft.hasStripCode) {
        Text(
            "The ${draft.codeFormat?.label} code is drawn in the strip, so a strip image, thumbnail or background won't show.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    } else if (draft.style == PassStyle.EventTicket && ImageSlot.Strip in draft.images) {
        Text(
            "A strip replaces the thumbnail and background.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }

    Heading("Colours")
    ColourSection(model, draft)
}

@Composable
private fun ColourSection(model: PassViewModel, draft: PassDraft) {
    var editing by remember { mutableStateOf<ColourPart?>(null) }
    // The originals, so that a colour can be taken from a background that the pass itself clears.
    val pictures by produceState(emptyMap<String, Bitmap>(), draft.images, draft.style) {
        value = withContext(Dispatchers.IO) {
            draft.style.slots.mapNotNull { slot -> loadBitmap(model.store.image(draft, slot))?.let { slot.label to it } }.toMap()
        }
    }
    val logo = draft.images[ImageSlot.Logo]
    val fromLogo by produceState(emptyList<PassColours>(), logo) {
        value = withContext(Dispatchers.Default) {
            runCatching { loadBitmap(model.store.image(draft, ImageSlot.Logo))?.suggestColours() }.getOrNull().orEmpty()
        }
    }
    if (fromLogo.isNotEmpty()) {
        Text("From your logo", style = MaterialTheme.typography.labelLarge)
        Swatches(fromLogo, draft.colours) { set -> model.edit { it.copy(colours = set) } }
        Text("Presets", style = MaterialTheme.typography.labelLarge)
    }
    Swatches(PRESETS, draft.colours) { set -> model.edit { it.copy(colours = set) } }
    Column {
        ColourPart.entries.forEach { part ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { editing = part }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(32.dp).background(rgbColor(draft.colours.get(part)), CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                )
                Text(part.label, Modifier.weight(1f))
                Text("#${hex(draft.colours.get(part))}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    editing?.let { part ->
        ColourSheet(
            part.label, draft.colours.get(part),
            images = pictures,
            sample = { draft.colours.with(part, it) },
            onChange = { rgb -> model.edit { it.copy(colours = it.colours.with(part, rgb)) } },
            onDismiss = { editing = null },
        )
    }
}

private val PRESETS: List<PassColours> = TEMPLATES.map { it.colours } + PassColours(0xFFFFFF, 0x1A1A1A, 0x6B6B6B)

@Composable
private fun Swatches(sets: List<PassColours>, selected: PassColours, onPick: (PassColours) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        sets.forEach { set ->
            val chosen = set == selected
            Surface(
                onClick = { onPick(set) },
                modifier = Modifier.size(52.dp).semantics { contentDescription = "Colours #${hex(set.background)}" },
                shape = RoundedCornerShape(14.dp),
                color = rgbColor(set.background),
                border = BorderStroke(
                    if (chosen) 3.dp else 1.dp,
                    if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(Modifier.padding(10.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                    Box(Modifier.size(16.dp, 4.dp).background(rgbColor(set.label), CircleShape))
                    Box(Modifier.size(28.dp, 7.dp).background(rgbColor(set.foreground), CircleShape))
                }
            }
        }
    }
}

@Composable
private fun ImageRow(model: PassViewModel, draft: PassDraft, slot: ImageSlot, onPick: () -> Unit) {
    val image = rememberSlotImage(model.store, draft, slot)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Choose image", onClick = onPick),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            Modifier.size(72.dp, 48.dp), RoundedCornerShape(12.dp),
            color = if (image != null) rgbColor(draft.colours.background) else MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            if (image != null) {
                Image(image, null, Modifier.padding(4.dp))
            } else {
                Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.padding(12.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(slot.label)
            Text(slot.help, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (slot in draft.images) {
            IconButton({ model.removeImage(slot) }) { Icon(Icons.Outlined.Close, "Remove ${slot.label.lowercase()}") }
        }
    }
}

@Composable
private fun CodeTab(model: PassViewModel, draft: PassDraft, focus: String?, onFocused: () -> Unit) {
    val edit = model::edit
    var scanning by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.readCodeFrom(uri)
    }
    Heading("Copy an existing code")
    Text(
        "Reads the type and exact contents, which can differ from the number printed underneath.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ scanning = true }, Modifier.weight(1f)) {
            Icon(Icons.Outlined.QrCodeScanner, null, Modifier.padding(end = 8.dp).size(18.dp))
            Text("Scan code")
        }
        FilledTonalButton({ picker.launch(arrayOf("image/*")) }, Modifier.weight(1f)) {
            Icon(Icons.Outlined.Image, null, Modifier.padding(end = 8.dp).size(18.dp))
            Text("From image")
        }
    }
    if (scanning) {
        ScannerDialog(
            onRead = {
                scanning = false
                model.useCode(it)
            },
            onDismiss = { scanning = false },
        )
    }

    Heading("Type")
    Chips(listOf(null) + CodeFormat.entries, draft.codeFormat, { it?.label ?: "None" }) { format ->
        edit { it.copy(codeFormat = format) }
    }
    val format = draft.codeFormat ?: return
    if (format.isPicture) PictureCodeWarning(format, draft) { edit { it.copy(style = PassStyle.StoreCard) } }
    val fits = remember(format, draft.codeMessage) { draft.codeMessage.isEmpty() || Barcodes.encode(format, draft.codeMessage) != null }
    TextInput(
        "Contents", draft.codeMessage,
        help = when {
            fits && format == CodeFormat.Ean13 -> "All 13 digits, including the small ones at each end"
            fits && format == CodeFormat.Code39 && draft.codeMessage.length > 12 -> "This is long, so the bars are thin and may be hard to scan"
            fits && format == CodeFormat.Code39 -> "Capitals, digits, spaces and - . $ / + %"
            fits -> "Exactly what a scanner should read"
            format.isPicture -> CodeStrip.problem(format, draft.codeMessage)
            else -> "These contents don't fit a ${format.label} code"
        },
        capitalize = false,
        isError = !fits,
        modifier = Modifier.focusWhen(focus == CONTENTS, onFocused),
    ) { text -> edit { it.copy(codeMessage = text) } }
    SwitchRow(if (format.isPicture) "Show the contents under the bars" else "Show text under the code", null, draft.showCodeText) { on -> edit { it.copy(showCodeText = on) } }
    if (draft.showCodeText && !format.isPicture) {
        TextInput(
            "Text", draft.codeText, "Leave empty to show the contents, if they are short",
            placeholder = draft.codeMessage.take(64), capitalize = false,
        ) { text -> edit { it.copy(codeText = text) } }
    }
}

/** What the user gives up by choosing a type that no pass can hold. */
@Composable
private fun PictureCodeWarning(format: CodeFormat, draft: PassDraft, onChangeStyle: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Added as a picture", style = MaterialTheme.typography.titleSmall)
            Text(
                "Passes can't hold ${format.label} codes, so this one is drawn into the strip. Try it at a till before you rely on it, " +
                    "and keep the original card to hand.",
                style = MaterialTheme.typography.bodyMedium,
            )
            listOf(
                "Wallets treat it as decoration. They may crop, shrink or fade it, and won't know the pass has a barcode.",
                "It replaces any strip image, and the big text moves to the row below.",
                "Importing the pass again gives you the picture, not a code you can edit.",
                "If your shop can scan Code 128, use that with the same contents instead.",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodySmall) }
            if (!draft.hasStripCode) {
                Text("${draft.style.label} passes have no strip, so this needs another style.", style = MaterialTheme.typography.bodyMedium)
                Button(onChangeStyle) { Text("Change to Store card") }
            }
        }
    }
}

@Composable
private fun DetailsTab(draft: PassDraft, edit: ((PassDraft) -> PassDraft) -> Unit) {
    Heading("Pass style")
    Chips(PassStyle.entries, draft.style, { it.label }) { style -> edit { it.copy(style = style) } }
    if (draft.style == PassStyle.BoardingPass) {
        Heading("Travel by")
        Chips(Transit.entries, draft.transit, { it.label }) { transit -> edit { it.copy(transit = transit) } }
    }
    TextInput("Logo text", draft.logoText, "Optional, beside the logo") { text -> edit { it.copy(logoText = text) } }
    TextInput("Description", draft.description, "Optional, read out by screen readers") { text -> edit { it.copy(description = text) } }

    SwitchRow("Expires", "Tutu greys the pass out after this", draft.expires != null) { on ->
        edit { it.copy(expires = if (on) LocalDateTime.now().plusYears(1).withHour(23).withMinute(59).withSecond(0).withNano(0).toString() else null) }
    }
    draft.expires?.let { expires ->
        val past = parseLocal(expires)?.isBefore(LocalDateTime.now()) == true
        MomentInput("Expiry", expires, FieldKind.DateTime, "") { value -> edit { it.copy(expires = value) } }
        if (past) Text("This is in the past, so the pass will show as expired.", color = MaterialTheme.colorScheme.error)
    }
    TextInput(
        "Serial number", draft.serial,
        "Tutu replaces a pass that has the same serial, style and organisation. Change it to add a second copy",
        capitalize = false,
    ) { text -> edit { it.copy(serial = text) } }
}
