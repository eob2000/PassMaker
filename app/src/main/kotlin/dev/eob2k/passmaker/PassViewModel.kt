package dev.eob2k.passmaker

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.eob2k.passmaker.data.PassStore
import dev.eob2k.passmaker.data.decodeImported
import dev.eob2k.passmaker.data.decodePicked
import dev.eob2k.passmaker.data.exportBundle
import dev.eob2k.passmaker.data.exportForSharing
import dev.eob2k.passmaker.data.exportImages
import dev.eob2k.passmaker.data.readCode
import dev.eob2k.passmaker.data.shareableUri
import dev.eob2k.passmaker.data.toPng
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.Template
import dev.eob2k.passmaker.pkpass.BundleTooBig
import dev.eob2k.passmaker.pkpass.ImportedPass
import dev.eob2k.passmaker.pkpass.PassBundle
import dev.eob2k.passmaker.pkpass.PkpassReader
import dev.eob2k.passmaker.pkpass.PkpassWriter
import dev.eob2k.passmaker.pkpass.ReadCode
import dev.eob2k.passmaker.pkpass.UnreadablePass
import dev.eob2k.passmaker.pkpass.copyAtMost
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pass files copied into [folder] and found readable, to be stored once the user agrees to any warning. */
class StagedImport(
    private val folder: File,
    val files: List<File>,
    val isBundle: Boolean,
    /** How many passes in the bundle can't be read. */
    val unreadable: Int,
    val signed: Int,
    val hadUpdates: Boolean,
    /** The one language kept, when a pass had several. */
    val language: Locale?,
) {
    fun discard() {
        folder.deleteRecursively()
    }
}

class PassViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val app get() = getApplication<Application>()
    val store = PassStore(app)

    var passes by mutableStateOf(store.loadAll())
        private set

    /** The pass open in the editor. A new one is only stored once it is changed. */
    var current by mutableStateOf(saved.get<String>(OPEN)?.let { id -> passes.find { it.id == id } })
        private set

    var message by mutableStateOf<String?>(null)

    /** Signed passes waiting for the user to agree to lose their signatures. Nothing of them is stored yet. */
    var signedImport by mutableStateOf<StagedImport?>(null)
        private set

    /** Several passes are being read or written, which can take a while. */
    var busy by mutableStateOf(false)
        private set

    private var pendingSave: Job? = null

    fun open(draft: PassDraft) {
        current = draft
        saved[OPEN] = draft.id
    }

    fun create(template: Template) = open(template.create())

    fun close() {
        flush()
        current = null
        saved[OPEN] = null
    }

    fun edit(change: (PassDraft) -> PassDraft) {
        val before = current ?: return
        val after = change(before)
        if (after == before) return
        current = after.copy(updatedAt = System.currentTimeMillis())
        pendingSave?.cancel()
        pendingSave = viewModelScope.launch {
            delay(500)
            flush()
        }
    }

    /** Saves now if anything is waiting to be. */
    fun flush() {
        val draft = current ?: return
        pendingSave?.cancel()
        pendingSave = null
        if (draft.updatedAt == 0L || passes.find { it.id == draft.id } == draft) return
        runCatching { store.save(draft) }
            .onSuccess { passes = (listOf(draft) + passes.filter { it.id != draft.id }).sortedByDescending { it.updatedAt } }
            .onFailure { message = "Couldn't save the pass" }
    }

    fun delete(draft: PassDraft) {
        pendingSave?.cancel()
        if (current?.id == draft.id) {
            current = null
            saved[OPEN] = null
        }
        store.delete(draft.id)
        passes = passes.filter { it.id != draft.id }
    }

    /** Opens a copy that differs only in its ids, so that Tutu keeps both. */
    fun duplicate() {
        flush()
        val original = current ?: return
        val copy = original.copy(id = UUID.randomUUID().toString(), serial = UUID.randomUUID().toString())
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    store.copyImages(original, copy)
                    copy.copy(updatedAt = System.currentTimeMillis()).also(store::save)
                }.onFailure { store.delete(copy.id) }
            }.onSuccess {
                flush()
                passes = listOf(it) + passes
                open(it)
                message = "Duplicated. You're now editing the copy"
            }.onFailure { message = "Couldn't duplicate the pass" }
        }
    }

    fun import(uri: Uri) = whileBusy {
        withContext(Dispatchers.IO) { runCatching { stage(uri) } }
            .onSuccess { if (it.signed > 0) signedImport = it else storeImport(it) }
            .onFailure { message = (it as? UnreadablePass)?.message ?: "Couldn't read that file" }
    }

    fun answerSignedImport(proceed: Boolean) {
        val staged = signedImport ?: return
        signedImport = null
        if (proceed) whileBusy { storeImport(staged) } else staged.discard()
    }

    private fun stage(uri: Uri): StagedImport {
        // Any that a closed app left behind.
        app.cacheDir.listFiles()?.filter { it.name.startsWith("import") }?.forEach { it.deleteRecursively() }
        val folder = File(app.cacheDir, "import-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            // A file rather than the stream: some issuers' zips can only be read from their index.
            val picked = File(folder, "picked")
            app.contentResolver.openInputStream(uri)!!.use { input ->
                picked.outputStream().use { input.copyAtMost(it, PassBundle.MAX_TOTAL) }
            }
            val unpacked = PassBundle.unpack(picked, folder)
            if (unpacked != null) picked.delete()
            else if (picked.length() > PassBundle.MAX_PASS) throw UnreadablePass("That file is too big to be a pass")

            // Each is read again to be stored, so that a big bundle's images are never all in memory.
            var signed = 0
            var hadUpdates = false
            var language: Locale? = null
            val readable = (unpacked ?: listOf(picked)).filter { file ->
                val pass = try {
                    readPass(file)
                } catch (e: UnreadablePass) {
                    if (unpacked == null) throw e
                    return@filter false
                }
                if (pass.signed) {
                    signed++
                    hadUpdates = hadUpdates || pass.hadUpdates
                    language = language ?: pass.language
                }
                true
            }
            if (readable.isEmpty()) throw UnreadablePass("None of the passes in that file can be read")
            return StagedImport(folder, readable, unpacked != null, (unpacked?.size ?: 1) - readable.size, signed, hadUpdates, language)
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    private fun readPass(file: File): ImportedPass {
        val locales = app.resources.configuration.locales
        return PkpassReader.read(file, List(locales.size()) { locales[it] })
    }

    private suspend fun storeImport(staged: StagedImport) {
        val now = System.currentTimeMillis()
        val stored = withContext(Dispatchers.IO) {
            // Dated a moment apart, so that the list keeps the file's order.
            staged.files.mapIndexedNotNull { index, file -> runCatching { storePass(readPass(file), now - index) }.getOrNull() }
                .also { staged.discard() }
        }
        flush()
        passes = stored + passes
        val failed = staged.unreadable + staged.files.size - stored.size
        when {
            !staged.isBundle && stored.isEmpty() -> message = "Couldn't import the pass"
            !staged.isBundle -> {
                open(stored.single())
                message = "Imported"
            }
            failed == 0 -> message = "Imported ${passCount(stored.size)}"
            else -> message = "Imported ${passCount(stored.size)}. $failed couldn't be read"
        }
    }

    private fun storePass(pass: ImportedPass, updatedAt: Long): PassDraft =
        try {
            val names = pass.images.mapNotNull { (slot, bytes) ->
                decodeImported(bytes)?.let { slot to store.addImage(pass.draft, slot, it.toPng()) }
            }
            pass.draft.copy(images = names.toMap(), updatedAt = updatedAt).also(store::save)
        } catch (e: Throwable) {
            store.delete(pass.draft.id)
            throw e
        }

    fun setImage(slot: ImageSlot, uri: Uri) {
        val target = current ?: return
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    decodePicked(app.contentResolver, uri)?.let { store.addImage(target, slot, it.toPng()) }
                }.getOrNull()
            }
            when {
                name == null -> message = "Couldn't read that image"
                current?.id == target.id -> replaceImage(slot, name)
            }
        }
    }

    fun readCodeFrom(uri: Uri) {
        val id = current?.id
        viewModelScope.launch {
            val code = withContext(Dispatchers.Default) {
                runCatching { readCode(app.contentResolver, uri) }.getOrNull()
            }
            when {
                code == null -> message = "No code found in that image. Try cropping it closer to the code"
                current?.id == id -> useCode(code)
            }
        }
    }

    fun useCode(code: ReadCode) {
        edit { it.copy(codeFormat = code.format, codeMessage = code.message) }
        message = if (code.substitutedFrom == null) {
            "${code.format.label} code read"
        } else {
            "Passes can't hold ${code.substitutedFrom}, so this uses ${code.format.label}. Check that it scans"
        }
    }

    fun removeImage(slot: ImageSlot) = replaceImage(slot, null)

    private fun replaceImage(slot: ImageSlot, name: String?) {
        val before = current ?: return
        edit { it.copy(images = if (name == null) it.images - slot else it.images + (slot to name), asIs = it.asIs - slot) }
        // Stored before the old file goes, so the saved pass never names a missing one.
        flush()
        store.deleteImage(before, slot)
    }

    fun export(onReady: (Uri) -> Unit) {
        val draft = current ?: return
        flush()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { store.exportForSharing(app, draft).let(app::shareableUri) } }
                .onSuccess(onReady)
                .onFailure { message = "Couldn't create the pass file" }
        }
    }

    fun exportBundle(drafts: List<PassDraft>, onReady: (Uri) -> Unit) = whileBusy {
        withContext(Dispatchers.IO) { runCatching { store.exportBundle(app, drafts).let(app::shareableUri) } }
            .onSuccess(onReady)
            .onFailure { message = (it as? BundleTooBig)?.message ?: "Couldn't create the file" }
    }

    fun saveBundleTo(uri: Uri, drafts: List<PassDraft>) = whileBusy {
        withContext(Dispatchers.IO) {
            runCatching {
                val file = store.exportBundle(app, drafts)
                app.contentResolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            }
        }
            .onSuccess { message = "Saved ${passCount(drafts.size)}" }
            .onFailure { message = (it as? BundleTooBig)?.message ?: "Couldn't save the file" }
    }

    private fun whileBusy(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                work()
            } finally {
                busy = false
            }
        }
    }

    fun saveTo(uri: Uri) {
        val draft = current ?: return
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = PkpassWriter.write(draft, store.exportImages(draft))
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                }.isSuccess
            }
            message = if (done) "Saved" else "Couldn't save the file"
        }
    }

    private companion object {
        const val OPEN = "open"
    }
}

fun passCount(count: Int) = if (count == 1) "1 pass" else "$count passes"
