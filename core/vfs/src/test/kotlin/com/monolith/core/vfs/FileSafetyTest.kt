package com.monolith.core.vfs

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileSafetyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `replaceFileAtomically ersetzt bestehende datei sauber`() {
        val dir = tempFolder.newFolder("atomic")
        val dest = File(dir, "ziel.txt").apply { writeText("alt") }
        val tmp = File(dir, ".tmp").apply { writeText("neu") }

        replaceFileAtomically(tmp, dest, overwrite = true)

        assertEquals("neu", dest.readText())
        assertFalse(tmp.exists())
        assertTrue(dir.listFiles().orEmpty().none { it.name.startsWith(".monolith_bak_") })
    }

    @Test(expected = IOException::class)
    fun `replaceFileAtomically verweigert ueberschreiben wenn overwrite false ist`() {
        val dir = tempFolder.newFolder("no_overwrite")
        val dest = File(dir, "ziel.txt").apply { writeText("alt") }
        val tmp = File(dir, ".tmp").apply { writeText("neu") }

        replaceFileAtomically(tmp, dest, overwrite = false)
    }

    @Test
    fun `local copy nutzt bestehenden ordner statt ihn zu duplizieren`() = runBlocking {
        val srcRoot = tempFolder.newFolder("src_copy")
        val dstRoot = tempFolder.newFolder("dst_copy")

        val srcDir = File(srcRoot, "Fotos").apply { mkdirs() }
        File(srcDir, "neu.jpg").writeText("neues bild")
        File(srcDir, "gleich.jpg").writeText("quelle")

        val dstDir = File(dstRoot, "Fotos").apply { mkdirs() }
        File(dstDir, "alt.jpg").writeText("altes bild")
        File(dstDir, "gleich.jpg").writeText("ziel")

        val provider = LocalVfsProvider()
        val result = provider.copy(listOf(srcDir.absolutePath), dstRoot.absolutePath)

        assertTrue(result.isSuccess)
        assertFalse(File(dstRoot, "Fotos (1)").exists())
        assertEquals("altes bild", File(dstDir, "alt.jpg").readText())
        assertEquals("neues bild", File(dstDir, "neu.jpg").readText())
        assertEquals("ziel", File(dstDir, "gleich.jpg").readText())
        assertEquals("quelle", File(dstDir, "gleich (1).jpg").readText())
    }

    @Test
    fun `local move fuehrt bestehende ordner sicher zusammen`() = runBlocking {
        val srcRoot = tempFolder.newFolder("src_move")
        val dstRoot = tempFolder.newFolder("dst_move")

        val srcDir = File(srcRoot, "Dokumente").apply { mkdirs() }
        File(srcDir, "a.txt").writeText("a-neu")
        File(srcDir, "b.txt").writeText("b-neu")

        val dstDir = File(dstRoot, "Dokumente").apply { mkdirs() }
        File(dstDir, "a.txt").writeText("a-alt")

        val provider = LocalVfsProvider()
        val result = provider.move(listOf(srcDir.absolutePath), dstRoot.absolutePath)

        assertTrue(result.isSuccess)
        assertFalse(srcDir.exists())
        assertFalse(File(dstRoot, "Dokumente (1)").exists())
        assertEquals("a-alt", File(dstDir, "a.txt").readText())
        assertEquals("a-neu", File(dstDir, "a (1).txt").readText())
        assertEquals("b-neu", File(dstDir, "b.txt").readText())
    }
}
