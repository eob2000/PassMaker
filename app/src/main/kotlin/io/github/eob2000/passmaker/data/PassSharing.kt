package io.github.eob2000.passmaker.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.pkpass.PkpassWriter
import java.io.File

private val WALLET_PACKAGES = listOf("is.tutu.app", "is.walt.app")

fun PassDraft.fileName(): String {
    val name = "$organisation $title".takeIf { organisation.isNotBlank() && title != organisation } ?: title
    return name.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(60).ifEmpty { "pass" } + ".pkpass"
}

/** Writes the pass into the cache folder that [PassFileProvider] serves. */
fun PassStore.exportForSharing(context: Context, draft: PassDraft): Uri {
    val dir = File(context.cacheDir, "export")
    // Another app may still be reading a recent export, so only old ones go.
    dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }?.forEach { it.deleteRecursively() }
    val file = File(File(dir, draft.id).apply { mkdirs() }, draft.fileName())
    file.writeBytes(PkpassWriter.write(draft, exportImages(draft)))
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

private fun viewIntent(uri: Uri) =
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, PkpassWriter.MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

private fun sendIntent(uri: Uri) =
    Intent(Intent.ACTION_SEND).setType(PkpassWriter.MIME).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(null, uri) }

private fun Context.tryStart(intent: Intent): Boolean =
    try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

/** Opens the pass in Tutu, else in any wallet that takes the type. False when the phone has neither. */
fun Context.openInWallet(uri: Uri): Boolean =
    WALLET_PACKAGES.any { tryStart(viewIntent(uri).setPackage(it)) || tryStart(sendIntent(uri).setPackage(it)) } ||
        tryStart(viewIntent(uri))

fun Context.sharePass(uri: Uri) {
    startActivity(Intent.createChooser(sendIntent(uri), null))
}
