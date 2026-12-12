package app.zapfile.core

import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import app.zapfile.core.search.TextDistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIndexTest {

    private val matrix = ConversionMatrix(AllPlugins)
    private val index = SearchIndex(matrix.tools)

    private fun ids(query: String) = index.search(query).map { it.id }

    @Test
    fun `pdf shows every tool that reads or makes a pdf`() {
        val found = ids("pdf")
        assertTrue(found.containsAll(listOf("pdf-to-docx", "docx-to-pdf", "compress-pdf", "merge-pdf", "image-to-pdf", "jpg-to-pdf")))
        assertTrue("video tools do not belong here", found.none { it.endsWith("to-mp3") })
        // Things you can do WITH a pdf come before things that MAKE a pdf.
        assertTrue(found.indexOf("pdf-to-docx") < found.indexOf("docx-to-pdf"))
    }

    @Test
    fun `pdf to word jumps straight to it`() {
        assertEquals(listOf("pdf-to-docx"), ids("pdf to word"))
        assertEquals(listOf("pdf-to-docx"), ids("PDF  to   DOCX"))
        // "Document to PDF" (Word, text, web pages, slides) comes second.
        assertEquals("docx-to-pdf", ids("word to pdf").first())
        assertEquals("docx-to-pdf", ids("convert my doc into a pdf").first())
    }

    @Test
    fun `heic shows everything heic can become`() {
        val found = index.search("heic")
        assertEquals(
            setOf(FileFormat.JPG, FileFormat.PNG, FileFormat.PDF, FileFormat.WEBP, FileFormat.BMP, FileFormat.HEIC),
            found.mapNotNull { it.output }.toSet(),
        )
        assertEquals("heic-to-jpg", found.first().id)
        // Everything found reads or makes HEIC, and what HEIC can become comes first.
        assertTrue(found.all { FileFormat.HEIC in it.inputs || it.output == FileFormat.HEIC })
        val firstMaker = found.indexOfFirst { it.output == FileFormat.HEIC }
        assertTrue(found.take(firstMaker).all { FileFormat.HEIC in it.inputs })
    }

    @Test
    fun `synonyms are understood`() {
        assertEquals("heic-to-jpg", ids("iphone to jpeg").first())
        assertEquals(setOf("compress-image", "compress-pdf", "compress-video"), ids("shrink").toSet())
        assertEquals(listOf("compress-image"), ids("shrink photo"))
        assertTrue(ids("enlarge").containsAll(listOf("upscale-image", "resize-image")))
        assertEquals(listOf("merge-pdf"), ids("combine pdf"))
        assertEquals("video-to-mp3", ids("video to mp3").first())
        assertTrue("mov-to-mp3" in ids("movie to music"))
        assertEquals("image-to-pdf", ids("picture to pdf").first())
    }

    @Test
    fun `typos are forgiven`() {
        assertEquals(listOf("pdf-to-docx"), ids("pfd to wrod"))
        assertEquals(setOf("compress-image", "compress-pdf", "compress-video"), ids("compres").toSet())
        assertEquals(listOf("compress-image"), ids("shrnik phtoo"))
        assertEquals("heic-to-jpg", ids("hiec").first())
    }

    @Test
    fun `typing the start of a word already works`() {
        assertEquals(setOf("compress-image", "compress-pdf", "compress-video"), ids("comp").toSet())
        assertTrue("pdf-to-docx" in ids("pd"))
        assertEquals("mov-to-mp3", ids("mov to m").first())
    }

    @Test
    fun `nonsense and empty searches return nothing`() {
        assertTrue(ids("").isEmpty())
        assertTrue(ids("   ").isEmpty())
        assertTrue(ids("to").isEmpty())
        assertTrue(ids("qqqqzzzz").isEmpty())
        assertTrue(ids("mp3 to pdf").isEmpty())
    }

    @Test
    fun `edit distance counts swaps as one typo`() {
        assertEquals(0, TextDistance.editDistance("pdf", "pdf"))
        assertEquals(1, TextDistance.editDistance("pfd", "pdf"))
        assertEquals(1, TextDistance.editDistance("wrod", "word"))
        assertEquals(1, TextDistance.editDistance("compres", "compress"))
        assertEquals(3, TextDistance.editDistance("kitten", "sitting"))
        assertEquals(4, TextDistance.editDistance("", "heic"))
    }
}
