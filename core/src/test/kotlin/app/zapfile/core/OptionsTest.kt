package app.zapfile.core

import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.ImageMath
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.PageMargin
import app.zapfile.core.options.PageOrientation
import app.zapfile.core.options.PageSize
import app.zapfile.core.options.PdfLayout
import app.zapfile.core.options.PixelSize
import app.zapfile.core.options.ResizeMode
import app.zapfile.core.options.minFiles
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.outputFormatFor
import app.zapfile.core.options.takesManyFiles
import app.zapfile.core.output.OutputNames
import app.zapfile.core.plugins.AllPlugins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionsTest {

    private val matrix = ConversionMatrix(AllPlugins)
    private fun tool(id: String) = matrix.tool(id)!!

    @Test
    fun `each tool shows only the settings that matter`() {
        assertEquals(setOf(OptionGroup.JPG_QUALITY), tool("png-to-jpg").optionGroups)
        assertEquals(setOf(OptionGroup.JPG_QUALITY), tool("heic-to-jpg").optionGroups)
        assertTrue(tool("jpg-to-png").optionGroups.isEmpty())
        assertEquals(setOf(OptionGroup.RESIZE), tool("resize-image").optionGroups)
        assertEquals(setOf(OptionGroup.IMAGE_COMPRESSION), tool("compress-image").optionGroups)
        assertEquals(setOf(OptionGroup.PDF_COMPRESSION), tool("compress-pdf").optionGroups)
        assertEquals(setOf(OptionGroup.PDF_PAGES), tool("image-to-pdf").optionGroups)
        assertEquals(setOf(OptionGroup.PDF_PAGES), tool("jpg-to-pdf").optionGroups)
        assertTrue(tool("merge-pdf").optionGroups.isEmpty())
        assertEquals(setOf(OptionGroup.MP3_BITRATE), tool("video-to-mp3").optionGroups)
        assertEquals(setOf(OptionGroup.MP3_BITRATE), tool("mov-to-mp3").optionGroups)
        assertEquals(setOf(OptionGroup.WORD_LAYOUT), tool("pdf-to-docx").optionGroups)
        assertTrue(tool("docx-to-pdf").optionGroups.isEmpty())
    }

    @Test
    fun `only pdf makers and merge take several files`() {
        assertTrue(tool("image-to-pdf").takesManyFiles)
        assertTrue(tool("merge-pdf").takesManyFiles)
        assertFalse(tool("jpg-to-png").takesManyFiles)
        assertFalse(tool("compress-pdf").takesManyFiles)
        assertEquals(2, tool("merge-pdf").minFiles)
        assertEquals(1, tool("image-to-pdf").minFiles)
    }

    @Test
    fun `compress and resize keep the format, but heic becomes jpg`() {
        assertEquals(FileFormat.PNG, tool("compress-image").outputFormatFor(FileFormat.PNG))
        assertEquals(FileFormat.JPG, tool("compress-image").outputFormatFor(FileFormat.HEIC))
        assertEquals(FileFormat.JPG, tool("resize-image").outputFormatFor(FileFormat.HEIC))
        assertEquals(FileFormat.PNG, tool("heic-to-png").outputFormatFor(FileFormat.HEIC))
    }

    @Test
    fun `heic is refused on Android 8 even by compress`() {
        assertFalse(matrix.accepts(tool("compress-image"), FileFormat.HEIC, sdkInt = 27))
        assertTrue(matrix.accepts(tool("compress-image"), FileFormat.HEIC, sdkInt = 28))
        assertFalse(matrix.accepts(tool("jpg-to-png"), FileFormat.PNG))
        assertTrue(matrix.accepts(tool("image-to-pdf"), FileFormat.PNG, sdkInt = 26))
    }

    @Test
    fun `big pictures are shrunk while loading so they fit in memory`() {
        assertEquals(1, ImageMath.sampleSizeForPixels(4000, 3000, 16_000_000))
        assertEquals(2, ImageMath.sampleSizeForPixels(8000, 6000, 16_000_000))
        assertEquals(4, ImageMath.sampleSizeForPixels(16000, 12000, 16_000_000))
        assertEquals(1, ImageMath.sampleSizeForLongestSide(4000, 3000, 2560))
        assertEquals(2, ImageMath.sampleSizeForLongestSide(8000, 6000, 2560))
        assertEquals(1, ImageMath.sampleSizeForLongestSide(800, 600, 2560))
    }

    @Test
    fun `fit within only ever shrinks`() {
        assertEquals(PixelSize(2560, 1920), ImageMath.fitWithin(PixelSize(4000, 3000), 2560))
        assertEquals(PixelSize(800, 600), ImageMath.fitWithin(PixelSize(800, 600), 2560))
        assertEquals(PixelSize(1, 1600), ImageMath.fitWithin(PixelSize(1, 4000), 1600))
    }

    @Test
    fun `resize by longest side or percent, with a safe upper limit`() {
        val photo = PixelSize(4000, 3000)
        val bySide = ConversionOptions(resizeMode = ResizeMode.LONGEST_SIDE, resizeLongestSide = 1920)
        assertEquals(PixelSize(1920, 1440), ImageMath.resizeTarget(photo, bySide, 16_000_000))
        val byPercent = ConversionOptions(resizeMode = ResizeMode.PERCENT, resizePercent = 25)
        assertEquals(PixelSize(1000, 750), ImageMath.resizeTarget(photo, byPercent, 16_000_000))
        val huge = ConversionOptions(resizeMode = ResizeMode.PERCENT, resizePercent = 200)
        assertTrue(ImageMath.resizeTarget(photo, huge, 16_000_000).pixels <= 16_000_000)
    }

    @Test
    fun `a4 pages turn to match the picture unless told otherwise`() {
        val auto = ConversionOptions(pageSize = PageSize.A4, pageMargin = PageMargin.NONE)
        val wide = PdfLayout.place(4000, 3000, auto)
        assertEquals(842f, wide.pageWidth, 0.01f)
        assertEquals(595f, wide.pageHeight, 0.01f)
        val tall = PdfLayout.place(3000, 4000, auto)
        assertEquals(595f, tall.pageWidth, 0.01f)
        val portrait = PdfLayout.place(4000, 3000, auto.copy(pageOrientation = PageOrientation.PORTRAIT))
        assertEquals(595f, portrait.pageWidth, 0.01f)
        // The picture is centred and fits inside the page.
        assertEquals(595f, portrait.width, 0.01f)
        assertEquals((842f - portrait.height) / 2, portrait.y, 0.01f)
    }

    @Test
    fun `margins leave space around the picture`() {
        val options = ConversionOptions(pageSize = PageSize.A4, pageMargin = PageMargin.LARGE)
        val placed = PdfLayout.place(1000, 1000, options)
        assertEquals(595f - 72f, placed.width, 0.01f)
        assertEquals(36f, placed.x, 0.01f)
    }

    @Test
    fun `fit to picture gives a page the picture's shape`() {
        val options = ConversionOptions(pageSize = PageSize.FIT_IMAGE, pageMargin = PageMargin.NONE)
        val placed = PdfLayout.place(2000, 1000, options)
        assertEquals(842f, placed.pageWidth, 0.01f)
        assertEquals(421f, placed.pageHeight, 0.01f)
        assertEquals(0f, placed.x, 0.01f)
    }

    @Test
    fun `output names are friendly and never overwrite`() {
        assertEquals("holiday.png", OutputNames.forTool(tool("jpg-to-png"), "holiday.jpg", FileFormat.PNG))
        assertEquals("report-compressed.pdf", OutputNames.forTool(tool("compress-pdf"), "report.pdf", FileFormat.PDF))
        assertEquals("IMG_1-resized.jpg", OutputNames.forTool(tool("resize-image"), "IMG_1.HEIC", FileFormat.JPG))
        assertEquals("a-merged.pdf", OutputNames.forTool(tool("merge-pdf"), "a.pdf", FileFormat.PDF))
        assertEquals("bad_name_.jpg", OutputNames.forTool(tool("png-to-jpg"), "bad:name?.png", FileFormat.JPG))
        assertEquals("file", OutputNames.baseName(".png"))

        val taken = setOf("photo.png", "photo (1).png")
        assertEquals("photo (2).png", OutputNames.unique("photo.png") { it in taken })
        assertEquals("new.png", OutputNames.unique("new.png") { it in taken })
    }
}
