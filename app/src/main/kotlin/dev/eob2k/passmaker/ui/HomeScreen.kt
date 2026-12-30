package dev.eob2k.passmaker.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.eob2k.passmaker.BuildConfig
import dev.eob2k.passmaker.PassViewModel
import dev.eob2k.passmaker.R
import dev.eob2k.passmaker.model.TEMPLATES
import dev.eob2k.passmaker.model.Template
import dev.eob2k.passmaker.pkpass.ImportedPass
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(model: PassViewModel, snackbar: SnackbarHostState, onNew: () -> Unit) {
    // Any type, because few apps label a pkpass file correctly.
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.import(uri)
    }
    model.signedImport?.let { SignedImportDialog(it, model::answerSignedImport) }
    var about by rememberSaveable { mutableStateOf(false) }
    if (about) AboutDialog({ model.message = it }) { about = false }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton({ importer.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Outlined.FileOpen, null, Modifier.padding(end = 8.dp).size(18.dp))
                        Text("Import")
                    }
                    IconButton({ about = true }) { Icon(Icons.Outlined.Info, "About") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text("New pass") },
                icon = { Icon(Icons.Filled.Add, "New pass") },
                onClick = onNew,
            )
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
                    "Pick a template, add your details and barcode, then send the pass to Tutu. Or import a pkpass file to change it.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(model.passes, key = { it.id }) { pass ->
                PassPreview(
                    model.store, pass, showCode = false,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Edit") { model.open(pass) },
                )
            }
        }
    }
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
private fun SignedImportDialog(pass: ImportedPass, onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text("Remove the signature?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(
                    "This pass is signed by its issuer. Any change breaks the signature, so the copy you edit won't have one. " +
                        "Your original file isn't changed.",
                )
                Text("•  Apple Wallet won't accept the copy, and Tutu may label it unsigned.")
                if (pass.hadUpdates) Text("•  The copy won't get live updates from the issuer.")
                pass.language?.let { Text("•  Only the ${it.getDisplayLanguage(Locale.getDefault())} text is kept.") }
                Text("•  Adding the copy to Tutu replaces the original if it's there. To keep both, duplicate the copy and add that instead.")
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
