package dev.eob2k.passmaker.pkpass

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Apple's `.pkpasses`: a zip with nothing but `.pkpass` files at its top level. Plain JVM code. */
object PassBundle {
    const val MIME = "application/vnd.apple.pkpasses"

    /** The most passes in one file, as in Tutu's reader. Apple's own limit is 10. */
    const val LIMIT = 200

    /** The most one pass may take up, zipped. */
    const val MAX_PASS = 32 * 1024 * 1024

    /** The most all of the passes in one file may take up, as in Tutu's reader. */
    const val MAX_TOTAL = 256L * 1024 * 1024

    /** Writes the passes one at a time, so that they are never all in memory. A repeated file name gets a number. */
    fun write(out: OutputStream, fileNames: List<String>, pass: (Int) -> ByteArray) = ZipOutputStream(out).use { zip ->
        val used = mutableSetOf<String>()
        var total = 0L
        fileNames.forEachIndexed { index, name ->
            val stem = name.removeSuffix(SUFFIX)
            val unique = generateSequence(1) { it + 1 }.map { if (it == 1) stem else "$stem-$it" }.first { used.add(it.lowercase()) }
            val bytes = pass(index)
            total += bytes.size
            // Leaves room for the zip's own records, so that whatever is exported can be imported again.
            if (total > MAX_TOTAL - 1024 * 1024) throw BundleTooBig()
            zip.putNextEntry(ZipEntry(unique + SUFFIX))
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    /** Unpacks the passes in [file] into [folder], or returns null when it isn't a bundle. A damaged one is left cut short. */
    fun unpack(file: File, folder: File): List<File>? {
        val zip = runCatching { ZipFile(file) }.getOrNull() ?: return null
        return zip.use {
            val entries = zip.entries().asSequence().filter { isPass(it.name) }.take(LIMIT + 1).toList()
            if (entries.isEmpty() || zip.getEntry("pass.json") != null) return null
            if (entries.size > LIMIT) throw UnreadablePass("That file has more than $LIMIT passes, which is too many to import at once")
            var total = 0L
            entries.mapIndexed { index, entry ->
                // Never named after the entry, which could point outside the folder.
                File(folder, "$index$SUFFIX").also { target ->
                    target.outputStream().use { output ->
                        try {
                            zip.getInputStream(entry).use { input ->
                                total += input.copyAtMost(output, minOf(MAX_PASS.toLong(), MAX_TOTAL - total))
                            }
                        } catch (_: ZipException) {
                        }
                    }
                }
            }
        }
    }

    /** macOS adds a `__MACOSX` folder of `._` files that only look like passes. */
    private fun isPass(name: String) =
        name.endsWith(SUFFIX, ignoreCase = true) && !name.startsWith("__MACOSX/") && !name.substringAfterLast('/').startsWith("._")

    private const val SUFFIX = ".pkpass"
}

class BundleTooBig : Exception("Those passes are too big for one file. Select fewer")

/** Copies up to [limit] bytes and returns how many there were. More is an error, whatever size the file claimed. */
fun InputStream.copyAtMost(out: OutputStream, limit: Long): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return total
        total += count
        if (total > limit) throw UnreadablePass("That file is too big to import")
        out.write(buffer, 0, count)
    }
}
