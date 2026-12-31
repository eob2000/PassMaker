package dev.eob2k.passmaker.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eob2k.passmaker.BuildConfig
import dev.eob2k.passmaker.PassViewModel
import dev.eob2k.passmaker.R
import dev.eob2k.passmaker.StagedImport
import dev.eob2k.passmaker.data.bundleFileName
import dev.eob2k.passmaker.data.shareBundle
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.TEMPLATES
import dev.eob2k.passmaker.model.Template
import dev.eob2k.passmaker.passCount
import dev.eob2k.passmaker.pkpass.PassBundle
import dev.eob2k.passmaker.pkpass.problems
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: PassViewModel, snackbar: SnackbarHostState, onNew: () -> Unit) {
    val context = LocalContext.current
    // Any type, because few apps label a pkpass file correctly.
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.import(uri)
    }
    model.signedImport?.let { SignedImportDialog(it, model::answerSignedImport) }
    var about by rememberSaveable { mutableStateOf(false) }
    if (about) AboutDialog({ model.message = it }) { about = false }

    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selected = model.passes.filter { it.id in selectedIds }
    val ready = remember(selected) { selected.filter { it.problems().isEmpty() } }
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun stopSelecting() {
        selecting = false
        selectedIds = emptyList()
    }
    fun toggle(pass: PassDraft) {
        selectedIds = if (pass.id in selectedIds) selectedIds - pass.id else selectedIds + pass.id
    }
    BackHandler(selecting) { stopSelecting() }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PassBundle.MIME)) { uri ->
        if (uri != null) {
            model.saveBundleTo(uri, ready)
            stopSelecting()
        }
    }
    fun export(action: () -> Unit) {
        if (ready.size == selected.size && ready.size <= PassBundle.LIMIT) action() else asking = action
    }
    asking?.let { action ->
        BundleDialog(selected, ready, { asking = null }) {
            asking = null
            action()
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                val canExport = selected.isNotEmpty() && !model.busy
                TopAppBar(
                    title = { Text(if (selected.isEmpty()) "Select passes" else "${selected.size} selected") },
                    navigationIcon = { IconButton(::stopSelecting) { Icon(Icons.Filled.Close, "Stop selecting") } },
                    actions = {
                        val all = selected.size == model.passes.size
                        IconButton({ selectedIds = if (all) emptyList() else model.passes.map { it.id } }) {
                            Icon(if (all) Icons.Outlined.Deselect else Icons.Outlined.SelectAll, if (all) "Select none" else "Select all")
                        }
                        IconButton({ export { model.exportBundle(ready) { context.shareBundle(it) } } }, enabled = canExport) {
                            Icon(Icons.Outlined.Share, "Share")
                        }
                        IconButton({ export { saver.launch(bundleFileName()) } }, enabled = canExport) {
                            Icon(Icons.Outlined.Save, "Save to file")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    actions = {
                        TextButton({ importer.launch(arrayOf("*/*")) }, enabled = !model.busy) {
                            Icon(Icons.Outlined.FileOpen, null, Modifier.padding(end = 8.dp).size(18.dp))
                            Text("Import")
                        }
                        if (model.passes.isNotEmpty()) {
                            IconButton({ selecting = true }) { Icon(Icons.Outlined.Checklist, "Select passes") }
                        }
                        IconButton({ about = true }) { Icon(Icons.Outlined.Info, "About") }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!selecting) {
                ExtendedFloatingActionButton(
                    text = { Text("New pass") },
                    icon = { Icon(Icons.Filled.Add, "New pass") },
                    onClick = onNew,
                )
            }
        },
    ) { padding ->
        if (model.passes.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.Wallet, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No passes yet", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Pick a template, add your details and barcode, then send the pass to Tutu. Or import a pkpass or pkpasses file.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val list = rememberLazyListState()
            val newest = model.passes.first().id
            var shown by rememberSaveable { mutableStateOf(newest) }
            LaunchedEffect(newest) {
                // The list would otherwise stay where it was, with what was just imported out of sight above.
                if (newest != shown) list.scrollToItem(0)
                shown = newest
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                list,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(model.passes, key = { it.id }) { pass ->
                    val card = Modifier.clip(RoundedCornerShape(20.dp))
                    if (selecting) {
                        val checked = pass.id in selectedIds
                        Row(
                            card.toggleable(checked, role = Role.Checkbox) { toggle(pass) },
                            Arrangement.spacedBy(12.dp),
                            Alignment.CenterVertically,
                        ) {
                            Checkbox(checked, null)
                            PassPreview(model.store, pass, showCode = false)
                        }
                    } else {
                        PassPreview(
                            model.store, pass, showCode = false,
                            modifier = card.combinedClickable(
                                onClickLabel = "Edit",
                                onLongClickLabel = "Select",
                                onLongClick = {
                                    selecting = true
                                    selectedIds = listOf(pass.id)
                                },
                            ) { model.open(pass) },
                        )
                    }
                }
            }
        }
        if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = padding.calculateTopPadding()))
    }
}

/** Says what will be missing from a `.pkpasses` file, or that there is too much for one. */
@Composable
private fun BundleDialog(selected: List<PassDraft>, ready: List<PassDraft>, onCancel: () -> Unit, onExport: () -> Unit) {
    val unready = selected - ready.toSet()
    val tooMany = ready.size > PassBundle.LIMIT
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (unready.isEmpty()) "Too many for one file" else "Some passes aren't ready") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                unready.forEach { Text("•  ${it.title}: ${it.problems().first()}") }
                if (unready.isNotEmpty() && ready.isNotEmpty() && !tooMany) Text("Open them to fix this, or carry on without them.")
                if (tooMany) Text("One file can hold ${PassBundle.LIMIT} passes. Select fewer and export them in batches.")
            }
        },
        confirmButton = {
            if (ready.isEmpty() || tooMany) TextButton(onCancel) { Text("OK") }
            else TextButton(onExport) { Text("Export ${passCount(ready.size)}") }
        },
        dismissButton = { if (ready.isNotEmpty() && !tooMany) TextButton(onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun AboutDialog(onMessage: (String) -> Unit, onClose: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.app_name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Version ${BuildConfig.VERSION_NAME}")
                Text("Makes, imports and edits unsigned wallet passes. The source code, privacy details and licences are on GitHub.")
            }
        },
        confirmButton = {
            TextButton({
                onClose()
                runCatching { links.openUri(GITHUB) }.onFailure { onMessage("No app on this phone can open $GITHUB") }
            }) { Text("View on GitHub") }
        },
        dismissButton = { TextButton(onClose) { Text("Close") } },
    )
}

private const val GITHUB = "https://github.com/eob2000/PassMaker"

@Composable
private fun SignedImportDialog(staged: StagedImport, onAnswer: (Boolean) -> Unit) {
    val one = staged.files.size == 1
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(if (staged.signed == 1) "Remove the signature?" else "Remove the signatures?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(
                    if (one) {
                        "This pass is signed by its issuer. Any change breaks the signature, so the copy you edit won't have one. " +
                            "Your original file isn't changed."
                    } else {
                        "${staged.signed} of these ${staged.files.size} passes are signed by their issuers. Any change breaks a signature, " +
                            "so the copies you edit won't have one. Your original file isn't changed."
                    },
                )
                Text("•  Apple Wallet won't accept ${if (one) "the copy, and Tutu may label it" else "the copies, and Tutu may label them"} unsigned.")
                if (staged.hadUpdates) Text("•  ${if (one) "The copy" else "Copies"} won't get live updates from the issuer.")
                staged.language?.let {
                    Text(if (one) "•  Only the ${it.getDisplayLanguage(Locale.getDefault())} text is kept." else "•  Only one language is kept in each.")
                }
                Text(
                    if (one) "•  Adding the copy to Tutu replaces the original if it's there. To keep both, duplicate the copy and add that instead."
                    else "•  Adding a copy to Tutu replaces the original if it's there. To keep both, duplicate the copy and add that instead.",
                )
            }
        },
        confirmButton = { TextButton({ onAnswer(true) }) { Text("Remove and import") } },
        dismissButton = { TextButton({ onAnswer(false) }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateScreen(onBack: () -> Unit, onPick: (Template) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Choose a template") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(TEMPLATES) { template ->
                ListItem(
                    headlineContent = { Text(template.name) },
                    supportingContent = { Text(template.summary) },
                    leadingContent = {
                        Surface(
                            Modifier.size(48.dp),
                            RoundedCornerShape(12.dp),
                            rgbColor(template.colours.background),
                            rgbColor(template.colours.label),
                        ) { Icon(template.icon, null, Modifier.padding(12.dp)) }
                    },
                    colors = ListItemDefaults.colors(),
                    modifier = Modifier.clickable { onPick(template) }.padding(vertical = 2.dp),
                )
            }
        }
    }
}
