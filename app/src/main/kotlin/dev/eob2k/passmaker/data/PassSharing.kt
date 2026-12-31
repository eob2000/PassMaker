package dev.eob2k.passmaker.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.pkpass.PassBundle
import dev.eob2k.passmaker.pkpass.PkpassWriter
import java.io.File
import java.time.LocalDate
import java.util.UUID

private val WALLET_PACKAGES = listOf("is.tutu.app", "is.walt.app")

fun PassDraft.fileName(): String {
    val name = "$organisation $title".takeIf { organisation.isNotBlank() && title != organisation } ?: title
    return name.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(60).ifEmpty { "pass" } + ".pkpass"
}

fun bundleFileName() = "PassMaker-${LocalDate.now()}.pkpasses"

/** A new file in the cache folder that [PassFileProvider] serves. */
private fun exportFile(context: Context, folder: String, name: String): File {
    val dir = File(context.cacheDir, "export")
    // Another app may still be reading a recent export, so only old ones go.
    dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }?.forEach { it.deleteRecursively() }
    return File(File(dir, folder).apply { mkdirs() }, name)
}

fun PassStore.exportForSharing(context: Context, draft: PassDraft): File =
    exportFile(context, draft.id, draft.fileName()).apply { writeBytes(PkpassWriter.write(draft, exportImages(draft))) }

/** Writes all of [drafts] into one `.pkpasses` file. */
fun PassStore.exportBundle(context: Context, drafts: List<PassDraft>): File =
    exportFile(context, UUID.randomUUID().toString(), bundleFileName()).apply {
        PassBundle.write(outputStream().buffered(), drafts.map { it.fileName() }) { PkpassWriter.write(drafts[it], exportImages(drafts[it])) }
    }

fun Context.shareableUri(export: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", export)

private fun viewIntent(uri: Uri) =
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, PkpassWriter.MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

private fun sendIntent(uri: Uri, mime: String = PkpassWriter.MIME) =
    Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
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

fun Context.sharePass(uri: Uri) = startActivity(Intent.createChooser(sendIntent(uri), null))

fun Context.shareBundle(uri: Uri) = startActivity(Intent.createChooser(sendIntent(uri, PassBundle.MIME), null))
