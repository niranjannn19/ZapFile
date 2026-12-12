package app.zapfile.core

import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.matrix.ConverterPlugin
import app.zapfile.core.model.Fidelity
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Route
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.plugins.AllPlugins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversionMatrixTest {

    private val matrix = ConversionMatrix(AllPlugins)

    @Test
    fun `the ten popular tools all exist`() {
        val popular = listOf(
            "pdf-to-docx", "docx-to-pdf", "jpg-to-png", "heic-to-jpg", "image-to-pdf",
            "compress-pdf", "compress-image", "video-to-mp3", "merge-pdf", "resize-image",
        )
        popular.forEach { id -> assertNotNull("missing tool $id", matrix.tool(id)) }
    }

    @Test
    fun `valid outputs for a format come from the routes`() {
        assertEquals(setOf(FileFormat.PNG, FileFormat.PDF, FileFormat.WEBP, FileFormat.BMP, FileFormat.HEIC), matrix.outputsFor(FileFormat.JPG).toSet())
        assertEquals(setOf(FileFormat.DOCX, FileFormat.JPG, FileFormat.PNG, FileFormat.TXT, FileFormat.XLSX), matrix.outputsFor(FileFormat.PDF).toSet())
        assertEquals(listOf(FileFormat.MP3, FileFormat.M4A, FileFormat.WAV, FileFormat.FLAC, FileFormat.OPUS, FileFormat.MP4, FileFormat.GIF), matrix.outputsFor(FileFormat.MOV))
        assertFalse(FileFormat.MP3 in matrix.outputsFor(FileFormat.MP3))
    }

    @Test
    fun `heic is hidden on Android 8 and offered on Android 9`() {
        assertTrue(matrix.outputsFor(FileFormat.HEIC, sdkInt = 26).isEmpty())
        assertEquals(
            setOf(FileFormat.JPG, FileFormat.PNG, FileFormat.PDF, FileFormat.WEBP, FileFormat.BMP),
            matrix.outputsFor(FileFormat.HEIC, sdkInt = 28).toSet(),
        )
        assertFalse(matrix.toolsFor(FileFormat.HEIC, sdkInt = 26).any { it.id == "image-to-pdf" })
        assertTrue(matrix.toolsFor(FileFormat.HEIC, sdkInt = 28).any { it.id == "image-to-pdf" })
        // Compressing a HEIC still needs to read it, but the tool itself is listed for images.
        assertTrue(matrix.toolsFor(FileFormat.JPG, sdkInt = 26).any { it.id == "compress-image" })
    }

    @Test
    fun `group tools are created when a family shares an output`() {
        val imageToPdf = matrix.tool("image-to-pdf")!!
        assertEquals("Image to PDF", imageToPdf.title)
        assertEquals(setOf(FileFormat.JPG, FileFormat.PNG, FileFormat.HEIC, FileFormat.WEBP, FileFormat.BMP, FileFormat.GIF, FileFormat.AVIF), imageToPdf.inputs)

        val videoToMp3 = matrix.tool("video-to-mp3")!!
        assertEquals(6, videoToMp3.inputs.size)

        // Only one document format becomes Word, so there is no "Document to Word" group.
        assertNull(matrix.tool("document-to-docx"))
    }

    @Test
    fun `imperfect conversions carry a warning`() {
        val pdfToWord = matrix.tool("pdf-to-docx")!!
        assertEquals("PDF to Word", pdfToWord.title)
        assertEquals(Fidelity.APPROXIMATE, pdfToWord.fidelity)
        assertNotNull(pdfToWord.warning)
        matrix.tools.filter { it.fidelity >= Fidelity.APPROXIMATE }.forEach {
            assertNotNull("${it.id} needs a warning", it.warning)
        }
    }

    @Test
    fun `tools land in the right categories`() {
        val pdfTools = matrix.toolsIn(ToolCategory.PDF_TOOLS).map { it.id }
        assertTrue(pdfTools.containsAll(listOf("compress-pdf", "merge-pdf", "image-to-pdf", "pdf-to-docx")))
        assertTrue(matrix.toolsIn(ToolCategory.VIDEO).any { it.id == "video-to-mp3" })
        assertTrue(matrix.toolsIn(ToolCategory.AUDIO).any { it.id == "video-to-mp3" })
        assertTrue(matrix.toolsIn(ToolCategory.EBOOKS).any { it.id == "epub-to-pdf" })
        assertTrue(matrix.toolsIn(ToolCategory.DATA).any { it.id == "csv-to-xlsx" })
    }

    @Test
    fun `a new plugin appears everywhere without other changes`() {
        val extra = object : ConverterPlugin {
            override val id = "extra"
            override val routes = listOf(Route(FileFormat.MP4, FileFormat.MOV, Fidelity.GOOD))
        }
        val bigger = ConversionMatrix(AllPlugins + extra)
        assertNotNull(bigger.tool("mp4-to-mov"))
        assertTrue(FileFormat.MOV in bigger.outputsFor(FileFormat.MP4))
        assertEquals(matrix.tools.size + 1, bigger.tools.size)
    }

    @Test
    fun `registering the same route twice is an error`() {
        val clash = object : ConverterPlugin {
            override val id = "clash"
            override val routes = listOf(Route(FileFormat.JPG, FileFormat.PNG, Fidelity.PERFECT))
        }
        assertThrows(IllegalArgumentException::class.java) { ConversionMatrix(AllPlugins + clash) }
    }

    @Test
    fun `formats are found by extension and mime type`() {
        assertEquals(FileFormat.JPG, FileFormat.fromExtension(".JPEG"))
        assertEquals(FileFormat.HEIC, FileFormat.fromExtension("heif"))
        assertEquals(FileFormat.DOCX, FileFormat.fromMimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertNull(FileFormat.fromExtension("xyz"))
    }

    @Test
    fun `every tool id and extension is unique`() {
        assertEquals(matrix.tools.size, matrix.tools.map { it.id }.toSet().size)
        val extensions = FileFormat.entries.flatMap { it.extensions }
        assertEquals(extensions.size, extensions.toSet().size)
    }
}
