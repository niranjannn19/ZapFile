package app.zapfile.core

import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.image.BmpWriter
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.matrix.DeviceSupport
import app.zapfile.core.model.FileFormat
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.outputFormatFor
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ImageFormatsTest {

    private val matrix = ConversionMatrix(AllPlugins)

    @Test
    fun `every picture format converts to every other one it can write`() {
        for (id in listOf("webp-to-jpg", "bmp-to-png", "gif-to-webp", "avif-to-jpg", "jpg-to-webp", "png-to-bmp", "jpg-to-heic", "gif-to-pdf")) {
            assertNotNull("missing $id", matrix.tool(id))
        }
        assertNull("the app cannot write GIF", matrix.tool("png-to-gif"))
        assertNotNull(matrix.tool("image-to-webp"))
        assertNotNull(matrix.tool("rotate-image"))
    }

    @Test
    fun `newer formats only show on phones that can handle them`() {
        assertFalse(matrix.accepts(matrix.tool("avif-to-jpg")!!, FileFormat.AVIF, sdkInt = 30))
        assertTrue(matrix.accepts(matrix.tool("avif-to-jpg")!!, FileFormat.AVIF, sdkInt = 31))
        assertFalse(FileFormat.HEIC in matrix.outputsFor(FileFormat.JPG, sdkInt = 28))
        assertTrue(FileFormat.HEIC in matrix.outputsFor(FileFormat.JPG, sdkInt = 29))
    }

    @Test
    fun `a phone without an HEIC encoder never offers HEIC output`() {
        val noHeic = object : DeviceSupport {
            override fun canWrite(format: FileFormat) = format != FileFormat.HEIC
        }
        val phone = ConversionMatrix(AllPlugins, noHeic)
        assertNull(phone.tool("jpg-to-heic"))
        assertNull(phone.tool("image-to-heic"))
        assertNotNull(phone.tool("heic-to-jpg"))
        val noRotate = object : DeviceSupport {
            override fun canRun(operationId: String) = operationId != "rotate-image"
        }
        assertNull(ConversionMatrix(AllPlugins, noRotate).tool("rotate-image"))
    }

    @Test
    fun `honest notes on conversions that change something`() {
        assertTrue(matrix.tool("gif-to-png")!!.warning!!.contains("first picture"))
        assertTrue(matrix.tool("webp-to-jpg")!!.warning!!.contains("transparency"))
        assertTrue(matrix.tool("jpg-to-bmp")!!.warning!!.contains("bigger"))
        assertNull(matrix.tool("jpg-to-png")!!.warning)
    }

    @Test
    fun `the right settings for each new tool`() {
        assertEquals(setOf(OptionGroup.JPG_QUALITY, OptionGroup.WEBP_MODE), matrix.tool("png-to-webp")!!.optionGroups)
        assertEquals(setOf(OptionGroup.JPG_QUALITY), matrix.tool("jpg-to-heic")!!.optionGroups)
        assertEquals(setOf(OptionGroup.ROTATE), matrix.tool("rotate-image")!!.optionGroups)
        assertTrue(matrix.tool("jpg-to-bmp")!!.optionGroups.isEmpty())
    }

    @Test
    fun `formats the app cannot write are saved as the closest one`() {
        val rotate = matrix.tool("rotate-image")!!
        assertEquals(FileFormat.PNG, rotate.outputFormatFor(FileFormat.GIF))
        assertEquals(FileFormat.JPG, rotate.outputFormatFor(FileFormat.AVIF))
        assertEquals(FileFormat.WEBP, rotate.outputFormatFor(FileFormat.WEBP))
        assertEquals(FileFormat.BMP, rotate.outputFormatFor(FileFormat.BMP))
    }

    @Test
    fun `new formats are recognised from their bytes`() {
        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        val webp = "RIFF".toByteArray() + bytes(0, 0, 0, 0) + "WEBPVP8 ".toByteArray()
        assertEquals(FileFormat.WEBP, FormatDetector.detect(webp, null, null))
        assertEquals(FileFormat.GIF, FormatDetector.detect("GIF89a".toByteArray(), null, null))
        val avif = bytes(0, 0, 0, 0x1C) + "ftypavif".toByteArray() + bytes(0, 0, 0, 0) + "avifmif1miaf".toByteArray()
        assertEquals(FileFormat.AVIF, FormatDetector.detect(avif, null, null))
        val bmp = "BM".toByteArray() + ByteArray(12) + bytes(40, 0, 0, 0)
        assertEquals(FileFormat.BMP, FormatDetector.detect(bmp, null, null))
        // Plain text that happens to start with "BM" is not a BMP.
        assertNull(FormatDetector.detect("BM is not a picture at all".toByteArray(), null, null))
    }

    @Test
    fun `search knows the new words`() {
        val index = SearchIndex(matrix.tools)
        assertEquals("webp-to-jpg", index.search("webp to jpg").first().id)
        assertEquals("rotate-image", index.search("flip").first().id)
        assertEquals("rotate-image", index.search("rotate photo").first().id)
        assertTrue(index.search("bitmap").any { it.id == "bmp-to-png" })
        assertEquals("image-to-webp", index.search("picture to webp").first().id)
    }

    @Test
    fun `bmp files have the right header and padded rows`() {
        val out = ByteArrayOutputStream()
        val writer = BmpWriter(width = 3, height = 2, out = out)
        writer.writeHeader()
        writer.writeRow(intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt())) // bottom row
        writer.writeRow(intArrayOf(0x00000000, 0xFFFFFFFF.toInt(), 0x80000000.toInt())) // top row
        val bytes = out.toByteArray()
        assertEquals(writer.fileSize, bytes.size.toLong())
        assertEquals(54 + 12 * 2, bytes.size) // 3 pixels x 3 bytes = 9, padded to 12
        assertEquals('B'.code.toByte(), bytes[0])
        assertEquals(FileFormat.BMP, FormatDetector.detect(bytes, null, null))
        // First pixel of the bottom row is red, stored as blue, green, red.
        assertEquals(listOf(0, 0, 255), (54..56).map { bytes[it].toInt() and 0xFF })
        // A fully see-through pixel becomes white; half see-through black becomes grey.
        assertEquals(listOf(255, 255, 255), (66..68).map { bytes[it].toInt() and 0xFF })
        assertEquals(127, bytes[72].toInt() and 0xFF)
    }
}
