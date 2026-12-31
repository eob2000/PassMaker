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
import dev.eob2k.passmaker.data.exportForSharing
import dev.eob2k.passmaker.data.exportImages
import dev.eob2k.passmaker.data.readCode
import dev.eob2k.passmaker.data.toPng
import dev.eob2k.passmaker.model.CodeFormat
import dev.eob2k.passmaker.model.ImageSlot
import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.model.Template
import dev.eob2k.passmaker.pkpass.CodeStrip
import dev.eob2k.passmaker.pkpass.ImportedPass
import dev.eob2k.passmaker.pkpass.PkpassReader
import dev.eob2k.passmaker.pkpass.PkpassWriter
import dev.eob2k.passmaker.pkpass.ReadCode
import dev.eob2k.passmaker.pkpass.UnreadablePass
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PassViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val store = PassStore(app)

    var passes by mutableStateOf(store.loadAll())
        private set

    /** The pass open in the editor. A new one is only stored once it is changed. */
    var current by mutableStateOf(saved.get<String>(OPEN)?.let { id -> passes.find { it.id == id } })
        private set

    var message by mutableStateOf<String?>(null)

    /** A signed pass waiting for the user to agree to lose its signature. Nothing of it is stored yet. */
    var signedImport by mutableStateOf<ImportedPass?>(null)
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
        storeNew(copy, "Couldn't duplicate the pass", "Duplicated. You're now editing the copy") {
            store.copyImages(original, copy)
            copy
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { read(uri) } }
                .onSuccess { if (it.signed) signedImport = it else storeImport(it) }
                .onFailure { message = (it as? UnreadablePass)?.message ?: "Couldn't read that file" }
        }
    }

    fun answerSignedImport(proceed: Boolean) {
        val pass = signedImport ?: return
        signedImport = null
        if (proceed) storeImport(pass)
    }

    private fun read(uri: Uri): ImportedPass {
        val app = getApplication<Application>()
        // A file rather than the stream: some issuers' zips can only be read from their index.
        val copy = File.createTempFile("import", ".pkpass", app.cacheDir)
        try {
            app.contentResolver.openInputStream(uri)!!.use { input ->
                copy.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMPORT) throw UnreadablePass("That file is too big to be a pass")
                        output.write(buffer, 0, count)
                    }
                }
            }
            val locales = app.resources.configuration.locales
            return PkpassReader.read(copy, List(locales.size()) { locales[it] })
        } finally {
            copy.delete()
        }
    }

    private fun storeImport(pass: ImportedPass) = storeNew(pass.draft, "Couldn't import the pass", "Imported") {
        val names = pass.images.mapNotNull { (slot, bytes) ->
            decodeImported(bytes)?.let { slot to store.addImage(pass.draft, slot, it.toPng()) }
        }
        pass.draft.copy(images = names.toMap())
    }

    private fun storeNew(draft: PassDraft, failed: String, done: String, prepare: () -> PassDraft) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { prepare().copy(updatedAt = System.currentTimeMillis()).also(store::save) }
                    .onFailure { store.delete(draft.id) }
            }.onSuccess {
                flush()
                passes = listOf(it) + passes
                open(it)
                message = done
            }.onFailure { message = failed }
        }
    }

    fun setImage(slot: ImageSlot, uri: Uri) {
        val target = current ?: return
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    decodePicked(getApplication<Application>().contentResolver, uri)?.let { store.addImage(target, slot, it.toPng()) }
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
                runCatching { readCode(getApplication<Application>().contentResolver, uri) }.getOrNull()
            }
            when {
                code == null -> message = "No code found in that image. Try cropping it closer to the code"
                current?.id == id -> useCode(code)
            }
        }
    }

    fun useCode(code: ReadCode) {
        edit { it.copy(codeFormat = code.format, codeMessage = code.message) }
        val picture = CodeFormat.entries.find { it.isPicture && it.label == code.substitutedFrom && CodeStrip.problem(it, code.message) == null }
        message = when {
            code.substitutedFrom == null -> "${code.format.label} code read"
            picture != null -> "Passes can't hold ${picture.label}, so this uses Code 128. If that won't scan, try the ${picture.label} type"
            else -> "Passes can't hold ${code.substitutedFrom}, so this uses ${code.format.label}. Check that it scans"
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
            withContext(Dispatchers.IO) { runCatching { store.exportForSharing(getApplication(), draft) } }
                .onSuccess(onReady)
                .onFailure { message = "Couldn't create the pass file" }
        }
    }

    fun saveTo(uri: Uri) {
        val draft = current ?: return
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = PkpassWriter.write(draft, store.exportImages(draft))
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                }.isSuccess
            }
            message = if (done) "Saved" else "Couldn't save the file"
        }
    }

    private companion object {
        const val OPEN = "open"
        const val MAX_IMPORT = 32 * 1024 * 1024
    }
}
