package dev.eob2k.passmaker

import dev.eob2k.passmaker.model.PassDraft
import dev.eob2k.passmaker.pkpass.PassBundle
import dev.eob2k.passmaker.pkpass.PkpassReader
import dev.eob2k.passmaker.pkpass.PkpassWriter
import dev.eob2k.passmaker.pkpass.UnreadablePass
import dev.eob2k.passmaker.pkpass.copyAtMost
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PassBundleTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun pass(name: String) = PkpassWriter.write(PassDraft(organisation = name), emptyMap())

    private fun zip(vararg members: Pair<String, ByteArray>): File = temp.newFile().apply {
        ZipOutputStream(outputStream()).use { out ->
            members.forEach { (name, bytes) ->
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
            }
        }
    }

    private fun unpack(file: File) = PassBundle.unpack(file, temp.newFolder())

    private fun organisations(files: List<File>?) = files!!.map { PkpassReader.read(it).draft.organisation }

    @Test
    fun `passes go out and come back in the same order`() {
        val shops = listOf("Shop", "shop", "Café", "Shop")
        val file = temp.newFile()
        PassBundle.write(file.outputStream(), shops.map { "$it.pkpass" }) { pass(shops[it]) }
        val names = ZipFile(file).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
        assertEquals(listOf("Shop.pkpass", "shop-2.pkpass", "Café.pkpass", "Shop-3.pkpass"), names)
        assertEquals(shops, organisations(unpack(file)))
    }

    @Test
    fun `only passes are unpacked, and never outside the folder`() {
        val folder = temp.newFolder()
        val file = zip(
            "__MACOSX/._a.pkpass" to byteArrayOf(1),
            "._b.pkpass" to byteArrayOf(1),
            "notes.txt" to byteArrayOf(1),
            "inner/A.PKPASS" to pass("A"),
            "inner/../b.pkpass" to pass("B"),
        )
        val files = PassBundle.unpack(file, folder)!!
        assertEquals(listOf("A", "B"), organisations(files))
        assertEquals(files.toSet(), folder.listFiles()!!.toSet())
    }

    @Test
    fun `a single pass or another file is not a bundle`() {
        assertNull(unpack(temp.newFile().apply { writeBytes(pass("A")) }))
        assertNull(unpack(zip("notes.txt" to byteArrayOf(1))))
        assertNull(unpack(temp.newFile().apply { writeText("not a zip") }))
    }

    @Test
    fun `a damaged pass does not stop the others`() {
        val files = unpack(zip("a.pkpass" to pass("A"), "b.pkpass" to byteArrayOf(1, 2, 3)))!!
        assertEquals("A", PkpassReader.read(files[0]).draft.organisation)
        assertThrows(UnreadablePass::class.java) { PkpassReader.read(files[1]) }
    }

    @Test
    fun `limits hold`() {
        val many = Array(PassBundle.LIMIT + 1) { "$it.pkpass" to byteArrayOf(1) }
        assertThrows(UnreadablePass::class.java) { unpack(zip(*many)) }
        assertEquals(PassBundle.LIMIT, unpack(zip(*many.drop(1).toTypedArray()))!!.size)
        // Zips to almost nothing, but unpacks to more than a pass may hold.
        assertThrows(UnreadablePass::class.java) { unpack(zip("big.pkpass" to ByteArray(PassBundle.MAX_PASS + 1))) }
        assertEquals(3L, ByteArrayInputStream(ByteArray(3)).copyAtMostTo(3))
        assertThrows(UnreadablePass::class.java) { ByteArrayInputStream(ByteArray(4)).copyAtMostTo(3) }
    }

    private fun ByteArrayInputStream.copyAtMostTo(limit: Long) = copyAtMost(ByteArrayOutputStream(), limit)
}
