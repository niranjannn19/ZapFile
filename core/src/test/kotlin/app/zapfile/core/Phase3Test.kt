package app.zapfile.core

import app.zapfile.core.image.UpscaleMath
import app.zapfile.core.image.Upscaler
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.PageTools
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.UpscaleMethod
import app.zapfile.core.options.makesManyFiles
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.outputFormatFor
import app.zapfile.core.output.OutputNames
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.PageEdit
import app.zapfile.core.options.SplitMode
import app.zapfile.core.pdf.PageChecks
import app.zapfile.core.pdf.PageRanges
import app.zapfile.core.pdf.PageSelection
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Phase3Test {

    private val matrix = ConversionMatrix(AllPlugins)
    private val search = SearchIndex(matrix.tools)

    private fun ok(text: String, pages: Int) = PageRanges.parse(text, pages) as PageSelection.Ok
    private fun problem(text: String, pages: Int) = (PageRanges.parse(text, pages) as PageSelection.Problem).message

    // ---- Page ranges ----

    @Test
    fun `page ranges are read like people write them`() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(5), listOf(8, 9, 10)), ok("1-3, 5, 8-10", 10).groups)
        assertEquals(listOf(1, 2, 3, 5, 8, 9, 10), ok("1-3,5,8-10", 10).pages)
        assertEquals(listOf(listOf(4, 5, 6)), ok(" 4 - 6 ", 6).groups)
        assertEquals(listOf(listOf(8, 9, 10)), ok("8-", 10).groups)
        assertEquals(listOf(listOf(1, 2, 3)), ok("-3", 10).groups)
        assertEquals(listOf(listOf(10)), ok("last", 10).groups)
        assertEquals(listOf(listOf(9, 10)), ok("9-end", 10).groups)
        assertEquals(listOf(listOf(2, 3)), ok("2–3", 5).groups) // an en dash, as phone keyboards type it
        assertEquals(listOf(listOf(1), listOf(2)), ok("1;2", 5).groups)
        // Repeats are kept in groups (split) but not in the flat page list (extract).
        assertEquals(listOf(2, 3), ok("2-3, 3", 5).pages)
    }

    @Test
    fun `wrong page ranges get a friendly message`() {
        assertTrue(problem("", 5).startsWith("Type the pages"))
        assertTrue(problem(" , ", 5).startsWith("Type the pages"))
        assertTrue(problem("abc", 5).contains("isn't a page number"))
        assertTrue(problem("0", 5).contains("start at 1"))
        assertEquals("Page 9 doesn't exist: this PDF has 5 pages", problem("2-9", 5))
        assertEquals("Page 2 doesn't exist: this PDF has 1 page", problem("2", 1))
        assertTrue(problem("7-3", 10).contains("3-7"))
    }

    @Test
    fun `split every n pages and what is left after deleting`() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(10)), PageRanges.every(3, 10))
        assertEquals(listOf(listOf(1), listOf(2)), PageRanges.every(0, 2))
        assertEquals(listOf(1, 4, 5), PageRanges.remaining(listOf(2, 3), 5))
        assertTrue(PageRanges.remaining(listOf(1, 2), 2).isEmpty())
    }

    // ---- The new tools in the matrix ----

    @Test
    fun `pdf page tools exist with the right settings`() {
        val expected = mapOf(
            PageTools.SPLIT to OptionGroup.SPLIT,
            PageTools.EXTRACT to OptionGroup.PAGE_RANGE,
            PageTools.DELETE to OptionGroup.PAGE_RANGE,
            PageTools.ROTATE to OptionGroup.PAGE_ROTATE,
            PageTools.ORGANIZE to OptionGroup.PAGE_ORGANIZER,
        )
        for ((id, group) in expected) {
            val tool = assertNotNull(matrix.tool(id)).let { matrix.tool(id)!! }
            assertEquals(setOf(group), tool.optionGroups)
            assertEquals(setOf(FileFormat.PDF), tool.inputs)
            assertTrue(matrix.accepts(tool, FileFormat.PDF))
        }
        assertTrue(matrix.tool(PageTools.SPLIT)!!.makesManyFiles)
        assertFalse(matrix.tool(PageTools.EXTRACT)!!.makesManyFiles)
    }

    @Test
    fun `pdf can become pictures and text`() {
        assertEquals(setOf(FileFormat.DOCX, FileFormat.JPG, FileFormat.PNG, FileFormat.TXT, FileFormat.XLSX), matrix.outputsFor(FileFormat.PDF).toSet())
        val toJpg = matrix.tool("pdf-to-jpg")!!
        assertTrue(OptionGroup.PDF_EXPORT in toJpg.optionGroups)
        assertTrue(OptionGroup.JPG_QUALITY in toJpg.optionGroups)
        assertTrue(toJpg.makesManyFiles)
        assertEquals(setOf(OptionGroup.PDF_EXPORT), matrix.tool("pdf-to-png")!!.optionGroups)
        assertNotNull(matrix.tool("pdf-to-txt")!!.warning)
        // Image to JPG is still only for pictures.
        assertFalse(FileFormat.PDF in matrix.tool("image-to-jpg")!!.inputs)
    }

    @Test
    fun `enlarge keeps the format like resize does`() {
        val upscale = matrix.tool("upscale-image")!!
        assertEquals(setOf(OptionGroup.UPSCALE), upscale.optionGroups)
        assertEquals(FileFormat.JPG, upscale.outputFormatFor(FileFormat.HEIC))
        assertEquals(FileFormat.PNG, upscale.outputFormatFor(FileFormat.PNG))
        assertNotNull(upscale.warning)
        assertTrue(upscale.warning!!.contains("can invent small details"))
    }

    @Test
    fun `new tools are found with everyday words`() {
        fun ids(query: String) = search.search(query).map { it.id }
        assertEquals(PageTools.SPLIT, ids("cut pdf").first())
        assertEquals(PageTools.SPLIT, ids("split").first())
        assertTrue(PageTools.SPLIT in ids("separate pages").take(3))
        assertEquals("pdf-to-jpg", ids("pdf to jpg").first())
        assertEquals("pdf-to-txt", ids("pdf to text").first())
        assertTrue("upscale-image" in ids("bigger"))
        assertEquals("upscale-image", ids("upscale").first())
        assertTrue(ids("enlarge").containsAll(listOf("upscale-image", "resize-image")))
        assertTrue(PageTools.ORGANIZE in ids("reorder pdf").take(2))
        assertTrue(PageTools.DELETE in ids("remove pages").take(3))
        assertTrue(PageTools.ROTATE in ids("rotate pdf").take(2))
        assertEquals("mute-video", ids("remove video").first())
    }

    @Test
    fun `new tools get friendly file names`() {
        assertEquals("report-part.pdf", OutputNames.forTool(matrix.tool(PageTools.SPLIT)!!, "report.pdf", FileFormat.PDF))
        assertEquals("report-edited.pdf", OutputNames.forTool(matrix.tool(PageTools.DELETE)!!, "report.pdf", FileFormat.PDF))
        assertEquals("cat-enlarged.png", OutputNames.forTool(matrix.tool("upscale-image")!!, "cat.png", FileFormat.PNG))
    }

    // ---- Enlarge ----

    @Test
    fun `enlarging is capped so the phone has enough memory`() {
        assertTrue(UpscaleMath.fits(1000, 800, 4))
        assertFalse(UpscaleMath.fits(4000, 3000, 2)) // 48 million pixels
        assertTrue(UpscaleMath.fits(3000, 2000, 2))
        assertFalse(UpscaleMath.fits(7000, 100, 2)) // side over 12 000
        assertEquals(4, UpscaleMath.largestFactor(1000, 1000))
        assertEquals(2, UpscaleMath.largestFactor(2500, 2500))
        assertEquals(null, UpscaleMath.largestFactor(5000, 5000))
        assertFalse(UpscaleMath.fits(0, 10, 2))
    }

    @Test
    fun `weights always add up to one`() {
        for (method in UpscaleMethod.entries) {
            for ((from, to) in listOf(1 to 4, 7 to 21, 100 to 300, 10 to 3)) {
                val w = Upscaler.weights(from, to, method)
                for (i in 0 until to) {
                    var sum = 0f
                    for (t in 0 until w.taps) sum += w.weight[i * w.taps + t]
                    assertEquals(1f, sum, 1e-4f)
                }
            }
        }
    }

    @Test
    fun `a flat colour stays exactly the same`() {
        val colour = 0xFF3366CC.toInt()
        val pixels = IntArray(5 * 4) { colour }
        for (method in UpscaleMethod.entries) {
            for (sharpen in listOf(0f, Upscaler.GENTLE_SHARPEN)) {
                val out = Upscaler.resizeArray(pixels, 5, 4, 15, 12, method, sharpen)
                assertTrue(out.all { it == colour })
            }
        }
    }

    @Test
    fun `every row is written once, top to bottom`() {
        val rows = mutableListOf<Int>()
        Upscaler.resize(
            3, 3, 9, 9, UpscaleMethod.LANCZOS, Upscaler.GENTLE_SHARPEN,
            readRow = { _, into -> into.fill(0xFF808080.toInt()) },
            writeRow = { y, row -> assertEquals(9, row.size); rows += y },
        )
        assertEquals((0 until 9).toList(), rows)
        // A single row picture works too.
        val one = Upscaler.resizeArray(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 2, 1, 8, 4, UpscaleMethod.BICUBIC, Upscaler.GENTLE_SHARPEN)
        assertEquals(32, one.size)
    }

    @Test
    fun `smooth gradients stay smooth`() {
        val width = 16
        val pixels = IntArray(width * 2) { i -> val v = (i % width) * 16; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val out = Upscaler.resizeArray(pixels, width, 2, width * 3, 6, UpscaleMethod.LANCZOS)
        val row = (0 until width * 3).map { (out[2 * width * 3 + it] shr 8) and 0xFF }
        // Away from the edges the grey keeps rising, without bumps.
        for (x in 6 until width * 3 - 6) assertTrue("dip at $x: $row", row[x] >= row[x - 1])
        // The middle of each 3 x 3 block matches the original pixel.
        for (x in 2 until width - 2) assertTrue(abs(row[x * 3 + 1] - x * 16) <= 1)
    }

    @Test
    fun `see-through pixels don't leak colour`() {
        // Left half: fully see-through, but secretly green. Right half: solid red.
        val pixels = IntArray(8 * 2) { i -> if (i % 8 < 4) 0x0000FF00 else 0xFFFF0000.toInt() }
        val out = Upscaler.resizeArray(pixels, 8, 2, 32, 8, UpscaleMethod.LANCZOS, Upscaler.GENTLE_SHARPEN)
        for (p in out) {
            val alpha = p ushr 24
            if (alpha > 0) assertEquals("green leaked into ${Integer.toHexString(p)}", 0, (p shr 8) and 0xFF)
        }
        assertEquals(0, out[0] ushr 24) // the far left stays see-through
        assertEquals(0xFF, out[31] ushr 24) // the far right stays solid
    }

    @Test
    fun `sharpening makes edges crisper but keeps colours in range`() {
        val pixels = IntArray(8 * 8) { i -> if (i % 8 < 4) 0xFF404040.toInt() else 0xFFC0C0C0.toInt() }
        val soft = Upscaler.resizeArray(pixels, 8, 8, 16, 16, UpscaleMethod.BICUBIC, 0f)
        val sharp = Upscaler.resizeArray(pixels, 8, 8, 16, 16, UpscaleMethod.BICUBIC, Upscaler.GENTLE_SHARPEN)
        fun grey(a: IntArray, x: Int) = a[8 * 16 + x] and 0xFF
        // The step between x = 7 and x = 8 is steeper when sharpened.
        assertTrue(grey(sharp, 8) - grey(sharp, 7) >= grey(soft, 8) - grey(soft, 7))
        assertTrue(sharp.all { it ushr 24 == 0xFF })
    }

    // ---- Checks before starting ----

    @Test
    fun `the start button explains what is missing`() {
        val split = matrix.tool(PageTools.SPLIT)!!
        val delete = matrix.tool(PageTools.DELETE)!!
        val organize = matrix.tool(PageTools.ORGANIZE)!!
        val rotate = matrix.tool(PageTools.ROTATE)!!
        val upscale = matrix.tool("upscale-image")!!
        val none = ConversionOptions()

        assertEquals(null, PageChecks.problem(split, none, 5)) // every page: nothing to type
        assertNotNull(PageChecks.problem(split, none, 1)) // one page: nothing to split
        assertNotNull(PageChecks.problem(split, none.copy(splitMode = SplitMode.RANGES), 5))
        assertEquals(null, PageChecks.problem(split, none.copy(splitMode = SplitMode.RANGES, pageRanges = "1-2, 3-5"), 5))
        assertEquals("Page 9 doesn't exist: this PDF has 5 pages", PageChecks.problem(split, none.copy(splitMode = SplitMode.RANGES, pageRanges = "9"), 5))

        assertTrue(PageChecks.problem(delete, none.copy(pageRanges = "1-3"), 3)!!.contains("every page"))
        assertEquals(null, PageChecks.problem(delete, none.copy(pageRanges = "2"), 3))
        // Page count unknown: typing is still checked, the range is not.
        assertEquals(null, PageChecks.problem(delete, none.copy(pageRanges = "50"), null))
        assertNotNull(PageChecks.problem(delete, none.copy(pageRanges = "x"), null))

        assertEquals(null, PageChecks.problem(rotate, none, 3)) // all pages
        assertNotNull(PageChecks.problem(rotate, none.copy(allPages = false), 3))

        assertNotNull(PageChecks.problem(organize, none, 3))
        assertEquals(null, PageChecks.problem(organize, none.copy(pageEdits = listOf(PageEdit(2), PageEdit(1, 90))), 3))

        assertEquals(null, PageChecks.problem(upscale, none.copy(upscaleFactor = 4), null, 1000, 1000))
        assertTrue(PageChecks.problem(upscale, none.copy(upscaleFactor = 4), null, 2500, 2500)!!.contains("2×"))
        assertTrue(PageChecks.problem(upscale, none.copy(upscaleFactor = 2), null, 6000, 6000)!!.contains("already very large"))
    }

    @Test
    fun `split says how many files it will make`() {
        val none = ConversionOptions()
        assertEquals(7, PageChecks.splitCount(none, 7))
        assertEquals(4, PageChecks.splitCount(none.copy(splitMode = SplitMode.EVERY_N, splitEvery = 2), 7))
        assertEquals(2, PageChecks.splitCount(none.copy(splitMode = SplitMode.RANGES, pageRanges = "1-3, 4-"), 7))
        assertEquals(null, PageChecks.splitCount(none, null))
    }
}
