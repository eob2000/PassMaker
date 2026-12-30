package io.github.eob2000.passmaker.data

import android.content.Context
import io.github.eob2000.passmaker.model.ImageSlot
import io.github.eob2000.passmaker.model.PassDraft
import java.io.File
import java.io.FileOutputStream
import kotlinx.serialization.json.Json

/** Passes as `files/passes/<id>/draft.json`, each with its original images beside it. */
class PassStore(context: Context) {
    private val root = File(context.filesDir, "passes")
    private val json = Json { ignoreUnknownKeys = true }

    fun loadAll(): List<PassDraft> =
        root.listFiles().orEmpty()
            .mapNotNull { dir -> runCatching { json.decodeFromString<PassDraft>(File(dir, DRAFT).readText()) }.getOrNull() }
            .sortedByDescending { it.updatedAt }

    @Synchronized
    fun save(draft: PassDraft) {
        val dir = folder(draft.id).apply { mkdirs() }
        // Written aside and renamed, so a kill part-way never leaves half a file.
        val temp = File(dir, "$DRAFT.tmp")
        temp.writeSynced(json.encodeToString(PassDraft.serializer(), draft).toByteArray())
        temp.renameTo(File(dir, DRAFT))
    }

    fun delete(id: String) {
        folder(id).deleteRecursively()
    }

    fun image(draft: PassDraft, slot: ImageSlot): File? =
        draft.images[slot]?.let { File(folder(draft.id), it) }?.takeIf { it.isFile }

    /** Stores a new original and returns its name, new each time so that nothing cached is reused. */
    fun addImage(draft: PassDraft, slot: ImageSlot, png: ByteArray): String {
        val name = "${slot.fileName}-${System.currentTimeMillis()}.png"
        File(folder(draft.id).apply { mkdirs() }, name).writeSynced(png)
        return name
    }

    fun deleteImage(draft: PassDraft, slot: ImageSlot) {
        image(draft, slot)?.delete()
    }

    fun copyImages(from: PassDraft, to: PassDraft) = from.images.values.toSet().forEach { name ->
        val original = File(folder(from.id), name)
        if (original.isFile) File(folder(to.id).apply { mkdirs() }, name).writeSynced(original.readBytes())
    }

    /** On disk before it returns: a flat battery must not leave a pass pointing at an empty image. */
    private fun File.writeSynced(bytes: ByteArray) = FileOutputStream(this).use {
        it.write(bytes)
        it.fd.sync()
    }

    private fun folder(id: String) = File(root, id)

    private companion object {
        const val DRAFT = "draft.json"
    }
}
