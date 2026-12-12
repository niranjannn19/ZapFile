package app.zapfile.core

import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.epub.EpubReader
import app.zapfile.core.gif.GifReader
import app.zapfile.core.gif.GifWriter
import app.zapfile.core.gif.Lzw
import app.zapfile.core.gif.Palette
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.ToolKind
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.options.GifMath
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.TableLayout
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.supportsBatch
import app.zapfile.core.pdftext.PageWord
import app.zapfile.core.pdftext.TableBuilder
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.pptx.Align
import app.zapfile.core.pptx.PptxReader
import app.zapfile.core.pptx.SlidePicture
import app.zapfile.core.pptx.SlideShape
import app.zapfile.core.search.SearchIndex
import app.zapfile.core.sheet.Cell
import app.zapfile.core.sheet.CellType
import app.zapfile.core.sheet.Csv
import app.zapfile.core.sheet.Dates
import app.zapfile.core.sheet.Numbers
import app.zapfile.core.sheet.Sheet
import app.zapfile.core.sheet.TablePlan
import app.zapfile.core.sheet.Workbook
import app.zapfile.core.sheet.XlsxReader
import app.zapfile.core.sheet.XlsxWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class Phase4Test {

    private val matrix = ConversionMatrix(AllPlugins)
    private val search = SearchIndex(matrix.tools)

    private fun zip(vararg entries: Pair<String, String>, binary: Map<String, ByteArray> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in entries) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            for ((name, bytes) in binary) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
        return out.toByteArray()
    }

    // ---------------- GIF ----------------

    @Test
    fun `lzw gives back exactly what went in`() {
        val random = Random(7)
        for (size in listOf(1, 2, 100, 5000, 70_000)) {
            for (colors in listOf(2, 16, 256)) {
                val data = ByteArray(size) { (random.nextInt(colors)).toByte() }
                val out = ByteArrayOutputStream()
                Lzw.encode(data, 8, out)
                // Undo the 255-byte blocks.
                val blocks = out.toByteArray()
                val joined = ByteArrayOutputStream()
                var i = 0
                while (blocks[i].toInt() != 0) { val n = blocks[i].toInt() and 0xFF; joined.write(blocks, i + 1, n); i += n + 1 }
                val back = ByteArray(size)
                Lzw.decode(joined.toByteArray(), 8, back)
                assertArrayEquals("size $size colours $colors", data, back)
            }
        }
    }

    @Test
    fun `a gif with few colours comes back exactly, with its timing`() {
        val w = 40
        val h = 30
        val colors = intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt())
        val frames = (0 until 3).map { f -> IntArray(w * h) { i -> colors[(i / w + i % w + f) % colors.size] } }
        val out = ByteArrayOutputStream()
        val writer = GifWriter(out, w, h, loop = true)
        frames.forEach { writer.addFrame(it, delayCs = 7, dither = false) }
        writer.finish()
        val read = ArrayList<Pair<IntArray, Int>>()
        val info = GifReader.read(ByteArrayInputStream(out.toByteArray())) { px, ms -> read += px to ms }
        assertEquals(3, info.frames)
        assertEquals(w, info.width)
        assertEquals(h, info.height)
        read.forEachIndexed { i, (px, ms) ->
            assertArrayEquals("frame $i", frames[i], px)
            assertEquals(70, ms)
        }
        assertEquals(210L, info.totalMs)
    }

    @Test
    fun `photos get a sensible palette and dithering keeps the average colour`() {
        val w = 64
        val h = 64
        // A smooth gradient with far more than 256 colours.
        val px = IntArray(w * h) { i -> val x = i % w; val y = i / w; (0xFF shl 24) or ((x * 4) shl 16) or ((y * 4) shl 8) or 128 }
        val palette = Palette.of(px)
        assertTrue(palette.colors.size in 200..256)
        val out = ByteArrayOutputStream()
        GifWriter(out, w, h, loop = false).apply { addFrame(px, 10, dither = true); finish() }
        var decoded: IntArray? = null
        GifReader.read(ByteArrayInputStream(out.toByteArray())) { p, _ -> decoded = p }
        val avgIn = px.sumOf { (it shr 16) and 0xFF } / px.size.toDouble()
        val avgOut = decoded!!.sumOf { (it shr 16) and 0xFF } / px.size.toDouble()
        assertEquals(avgIn, avgOut, 2.0)
    }

    @Test
    fun `gif timing and clip limits`() {
        assertEquals(listOf(0L, 100L, 200L), GifMath.frameTimesMs(0.0, 0.3, 10))
        assertEquals(50, GifMath.delaysCs(50, 10).size)
        assertEquals(100, GifMath.delaysCs(15, 15).sum())
        assertEquals(500, GifMath.delaysCs(100, 20).sum())
        val (start, length) = GifMath.clip(55.0, 30.0, 60.0)
        assertEquals(55.0, start, 0.001)
        assertEquals(5.0, length, 0.001)
        assertEquals(30.0, GifMath.clip(0.0, 99.0, 600.0).second, 0.001)
        assertEquals(2, GifReader.interlacedRow(1, 8).let { GifReader.interlacedRow(2, 8) })
        assertThrows(Exception::class.java) { GifReader.read(ByteArrayInputStream("not a gif".toByteArray())) { _, _ -> } }
    }

    // ---------------- CSV and Excel ----------------

    @Test
    fun `csv separators, quotes and line breaks are understood`() {
        assertEquals(',', Csv.detectDelimiter("a,b,c\n1,2,3"))
        assertEquals(';', Csv.detectDelimiter("name;price\nTea;1,50\nCake;2,00"))
        assertEquals('\t', Csv.detectDelimiter("a\tb\n1\t2"))
        val rows = Csv.parse("﻿name,note\r\n\"Smith, Ann\",\"said \"\"hi\"\"\nthen left\"\n,\n")
        assertEquals(listOf("name", "note"), rows[0])
        assertEquals(listOf("Smith, Ann", "said \"hi\"\nthen left"), rows[1])
        assertEquals(listOf("", ""), rows[2])
    }

    @Test
    fun `csv writing quotes only when needed`() {
        val sheet = Sheet("S", listOf(listOf(Cell("a,b"), Cell("plain"), Cell("say \"x\""))))
        val out = ByteArrayOutputStream()
        Csv.write(sheet, out)
        assertEquals("﻿\"a,b\",plain,\"say \"\"x\"\"\"\r\n", out.toString("UTF-8"))
    }

    @Test
    fun `numbers are read carefully`() {
        assertEquals(12.0, Numbers.parse("12")!!, 0.0)
        assertEquals(-3.5, Numbers.parse("-3.5")!!, 0.0)
        assertEquals(1234.5, Numbers.parse("1,234.50")!!, 0.0)
        assertEquals(null, Numbers.parse("007")) // keeps its zeros as text
        assertEquals(null, Numbers.parse("4111111111111111111")) // card or phone number
        assertEquals(null, Numbers.parse("12 apples"))
        assertEquals("3", Numbers.show(3.0))
        assertEquals("0.1", Numbers.show(0.1))
        assertEquals("1234.56", Numbers.show(1234.56))
    }

    @Test
    fun `excel round trip keeps text, numbers, dates and several sheets`() {
        val book = Workbook(
            listOf(
                Sheet("Prices", listOf(listOf(Cell("Item"), Cell("Price")), listOf(Cell("Tea & <cake>"), Cell.number(2.5)), listOf(Cell("தமிழ் हिन्दी"), Cell.number(10.0)))),
                Sheet("Dates", listOf(listOf(Cell("2024-02-29", CellType.DATE, 45351.0), Cell("TRUE", CellType.BOOLEAN)))),
            ),
        )
        val out = ByteArrayOutputStream()
        XlsxWriter.write(book, out)
        val back = XlsxReader.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(listOf("Prices", "Dates"), back.sheets.map { it.name })
        assertEquals("Tea & <cake>", back.sheets[0].rows[1][0].text)
        assertEquals(CellType.NUMBER, back.sheets[0].rows[1][1].type)
        assertEquals(2.5, back.sheets[0].rows[1][1].number!!, 0.0)
        assertEquals("தமிழ் हिन्दी", back.sheets[0].rows[2][0].text)
        assertEquals("2024-02-29", back.sheets[1].rows[0][0].text)
        assertEquals(CellType.DATE, back.sheets[1].rows[0][0].type)
        assertEquals("TRUE", back.sheets[1].rows[0][1].text)
        assertEquals(listOf("Prices", "Dates"), XlsxReader.sheetNames(ByteArrayInputStream(out.toByteArray())))
    }

    @Test
    fun `excel files from other apps are read with shared strings, gaps and formulas`() {
        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val bytes = zip(
            "xl/workbook.xml" to """<workbook xmlns="$ns" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Data" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="x/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst xmlns="$ns"><si><t>Name</t></si><si><r><t>Rich </t></r><r><t>text</t></r></si></sst>""",
            "xl/styles.xml" to """<styleSheet xmlns="$ns"><numFmts><numFmt numFmtId="164" formatCode="dd/mm/yyyy"/></numFmts><cellXfs><xf numFmtId="0"/><xf numFmtId="164"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<worksheet xmlns="$ns"><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
                <row r="3"><c r="A3"><f>1+1</f><v>2</v></c><c r="B3" s="1"><v>45000</v></c><c r="C3" t="str"><f>A1</f><v>Name</v></c></row>
            </sheetData></worksheet>""",
        )
        val sheet = XlsxReader.read(ByteArrayInputStream(bytes)).sheets.single()
        assertEquals(listOf("Name", "", "Rich text"), sheet.rows[0].map { it.text })
        assertTrue(sheet.rows[1].isEmpty())
        assertEquals("2", sheet.rows[2][0].text)
        assertEquals("2023-03-15", sheet.rows[2][1].text)
        assertEquals("Name", sheet.rows[2][2].text)
        assertEquals(2, XlsxReader.columnIndex("C3"))
        assertEquals(27, XlsxReader.columnIndex("AB10"))
        assertEquals("AB", XlsxWriter.columnName(27))
    }

    @Test
    fun `dates and sheet names`() {
        assertEquals("2023-03-15", Dates.show(45000.0))
        assertEquals("2024-01-01 12:30", Dates.show(45292.520833333336))
        assertTrue(Dates.isDateFormat("dd/mm/yyyy"))
        assertTrue(Dates.isDateFormat("h:mm AM/PM"))
        assertFalse(Dates.isDateFormat("0.00"))
        assertFalse(Dates.isDateFormat("\"days\" 0"))
        assertEquals(listOf("A", "a (2)", "Sheet3", "x y"), XlsxWriter.uniqueNames(listOf("A", "a", "", "x/y")))
        assertEquals(31, XlsxWriter.uniqueNames(listOf("x".repeat(40))).single().length)
    }

    @Test
    fun `tables fit the page`() {
        val narrow = TablePlan.plan(listOf(listOf("Name", "Age"), listOf("Ann", "31")), TableLayout.FIT_WIDTH)
        assertFalse(narrow.landscape)
        assertEquals(TablePlan.NORMAL_FONT, narrow.fontSize)
        val wide = TablePlan.plan(listOf(List(30) { "a long column title" }), TableLayout.FIT_WIDTH)
        assertTrue(wide.landscape)
        assertTrue(wide.fontSize >= TablePlan.SMALLEST_FONT && wide.fontSize < TablePlan.NORMAL_FONT)
        assertTrue(wide.columnWidths.sum() <= wide.pageWidth - 2 * wide.margin + 0.5f)
        assertEquals(1, wide.columnGroups.size)
        val split = TablePlan.plan(listOf(List(30) { "a long column title" }), TableLayout.PORTRAIT)
        assertTrue(split.columnGroups.size > 1)
        assertEquals((0 until 30).toList(), split.columnGroups.flatten())
    }

    // ---------------- PDF to Excel ----------------

    @Test
    fun `words on a page become rows and columns`() {
        fun w(text: String, x: Float, y: Float) = PageWord(text, x, x + text.length * 5f, y, y + 10f)
        val words = listOf(
            w("Item", 50f, 100f), w("Price", 200f, 100f),
            w("Green", 50f, 120f), w("tea", 82f, 120.5f), w("2.50", 200f, 121f),
            w("Cake", 50f, 140f), w("3.00", 200f, 139.5f),
        )
        assertEquals(
            listOf(listOf("Item", "Price"), listOf("Green tea", "2.50"), listOf("Cake", "3.00")),
            TableBuilder.build(words),
        )
        assertTrue(TableBuilder.build(emptyList()).isEmpty())
    }

    // ---------------- EPUB ----------------

    @Test
    fun `epub chapters come out in reading order`() {
        val parts = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
            "OEBPS/content.opf" to """<package xmlns:dc="http://purl.org/dc/elements/1.1/"><metadata><dc:title>My Book</dc:title></metadata>
                <manifest><item id="c2" href="text/two.xhtml"/><item id="c1" href="text/one%20a.xhtml"/><item id="n" href="nav.xhtml"/></manifest>
                <spine><itemref idref="c1"/><itemref idref="c2"/><itemref idref="n" linear="no"/></spine></package>""",
            "OEBPS/text/one a.xhtml" to "<html/>",
            "OEBPS/text/two.xhtml" to "<html/>",
        ).mapValues { it.value.toByteArray() }
        val book = EpubReader.read(parts)
        assertEquals("My Book", book.title)
        assertEquals(listOf("OEBPS/text/one a.xhtml", "OEBPS/text/two.xhtml"), book.chapters)
        val drm = parts + ("META-INF/encryption.xml" to """<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/><CipherData><CipherReference URI="OEBPS/text/one.xhtml"/></CipherData></EncryptedData></encryption>""".toByteArray())
        assertThrows(ZippedFileException::class.java) { EpubReader.read(drm) }
        val fonts = parts + ("META-INF/encryption.xml" to """<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/><CipherData><CipherReference URI="OEBPS/fonts/a.otf"/></CipherData></EncryptedData></encryption>""".toByteArray())
        assertEquals(2, EpubReader.read(fonts).chapters.size)
    }

    // ---------------- PowerPoint ----------------

    @Test
    fun `slides are read with text, sizes, bullets, pictures and backgrounds`() {
        val p = "http://schemas.openxmlformats.org/presentationml/2006/main"
        val a = "http://schemas.openxmlformats.org/drawingml/2006/main"
        val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val rels = "http://schemas.openxmlformats.org/package/2006/relationships"
        val picture = byteArrayOf(1, 2, 3)
        val bytes = zip(
            "ppt/presentation.xml" to """<p:presentation xmlns:p="$p" xmlns:r="$r"><p:sldIdLst><p:sldId id="256" r:id="rId2"/></p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships xmlns="$rels"><Relationship Id="rId2" Type="x/slide" Target="slides/slide1.xml"/></Relationships>""",
            "ppt/slides/_rels/slide1.xml.rels" to """<Relationships xmlns="$rels"><Relationship Id="rId1" Type="x/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rId5" Type="x/image" Target="../media/image1.png"/></Relationships>""",
            "ppt/slideLayouts/slideLayout1.xml" to """<p:sldLayout xmlns:p="$p" xmlns:a="$a"><p:cSld><p:spTree>
                <p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x="127000" y="254000"/><a:ext cx="1270000" cy="635000"/></a:xfrm></p:spPr></p:sp>
            </p:spTree></p:cSld></p:sldLayout>""",
            "ppt/slides/slide1.xml" to """<p:sld xmlns:p="$p" xmlns:a="$a" xmlns:r="$r"><p:cSld>
                <p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFEEDD"/></a:solidFill></p:bgPr></p:bg>
                <p:spTree>
                <p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:spPr/><p:txBody><a:p><a:r><a:rPr b="1"/><a:t>Hello</a:t></a:r></a:p></p:txBody></p:sp>
                <p:sp><p:nvSpPr><p:nvPr><p:ph idx="1"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x="0" y="1270000"/><a:ext cx="2540000" cy="2540000"/></a:xfrm></p:spPr>
                  <p:txBody><a:p><a:r><a:rPr sz="2000"><a:solidFill><a:srgbClr val="FF0000"/></a:solidFill></a:rPr><a:t>Point one</a:t></a:r></a:p><a:p><a:pPr algn="ctr"><a:buNone/></a:pPr><a:r><a:t>No bullet</a:t></a:r></a:p></p:txBody></p:sp>
                <p:pic><p:blipFill><a:blip r:embed="rId5"/></p:blipFill><p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="127000" cy="127000"/></a:xfrm></p:spPr></p:pic>
                </p:spTree></p:cSld></p:sld>""",
            binary = mapOf("ppt/media/image1.png" to picture),
        )
        val deck = PptxReader.read(ByteArrayInputStream(bytes))
        assertEquals(960f, deck.widthPt, 0.5f)
        assertEquals(540f, deck.heightPt, 0.5f)
        val slide = deck.slides.single()
        assertEquals(0xFFFFEEDD.toInt(), slide.background)
        val shapes = slide.items.filterIsInstance<SlideShape>()
        val title = shapes.first { it.paragraphs.firstOrNull()?.text == "Hello" }
        assertEquals(10f, title.box.x, 0.01f) // position from the layout
        assertEquals(20f, title.box.y, 0.01f)
        assertTrue(title.paragraphs[0].runs[0].bold)
        assertEquals(null, title.paragraphs[0].bullet)
        val body = shapes.first { it.paragraphs.size == 2 }
        assertEquals("•", body.paragraphs[0].bullet)
        assertEquals(20f, body.paragraphs[0].runs[0].sizePt, 0.01f)
        assertEquals(0xFFFF0000.toInt(), body.paragraphs[0].runs[0].color)
        assertEquals(null, body.paragraphs[1].bullet)
        assertEquals(Align.CENTER, body.paragraphs[1].align)
        assertArrayEquals(picture, slide.items.filterIsInstance<SlidePicture>().single().bytes)
    }

    // ---------------- Many files at once ----------------

    @Test
    fun `tools that work one file at a time can take many files`() {
        fun batch(id: String) = matrix.tool(id)!!.supportsBatch
        for (id in listOf("jpg-to-png", "image-to-jpg", "compress-image", "compress-pdf", "resize-image", "rotate-image",
            "heic-to-jpg", "video-to-mp3", "compress-video", "mute-video", "upscale-image", "docx-to-pdf", "pdf-to-docx", "csv-to-xlsx")) {
            assertTrue("$id should take many files", batch(id))
        }
        for (id in listOf("merge-pdf", "image-to-pdf", "create-zip", "extract-archive", "split-pdf", "extract-pages",
            "organize-pages", "pdf-to-jpg", "video-to-gif", "xlsx-to-csv")) {
            assertFalse("$id should not", batch(id))
        }
    }

    // ---------------- Matrix, detection, search ----------------

    @Test
    fun `the popular conversions exist with the right settings`() {
        val expected = mapOf(
            "video-to-gif" to OptionGroup.GIF,
            "mp4-to-gif" to OptionGroup.GIF,
            "xlsx-to-pdf" to OptionGroup.TABLE_PDF,
            "spreadsheet-to-pdf" to OptionGroup.TABLE_PDF,
            "xlsx-to-csv" to OptionGroup.SHEET_PICK,
            "txt-to-pdf" to OptionGroup.TEXT_PDF,
            "svg-to-png" to OptionGroup.SVG_SIZE,
            "pdf-to-xlsx" to OptionGroup.PDF_TO_EXCEL,
        )
        for ((id, group) in expected) assertTrue("$id should show $group", group in assertNotNull(matrix.tool(id)).let { matrix.tool(id)!!.optionGroups })
        for (id in listOf("gif-to-mp4", "csv-to-xlsx", "html-to-pdf", "epub-to-pdf", "pptx-to-pdf", "svg-to-jpg", "document-to-pdf")) {
            assertNotNull("missing $id", matrix.tool(id))
        }
        assertEquals(ToolKind.CONVERT, matrix.tool("gif-to-mp4")!!.kind)
        assertTrue(matrix.tool("pptx-to-pdf")!!.warning!!.contains("Simple slides"))
        assertNotNull(matrix.tool("pdf-to-xlsx")!!.warning)
    }

    @Test
    fun `group tools never mix plugins`() {
        // A group tool is run by one engine, so all its formats must belong to the same plugin.
        val owner = HashMap<Pair<FileFormat, FileFormat>, String>()
        for (plugin in AllPlugins) for (route in plugin.routes) owner[route.from to route.to] = plugin.id
        for (tool in matrix.tools.filter { it.kind == ToolKind.CONVERT && it.inputs.size > 1 }) {
            val plugins = tool.inputs.map { owner[it to tool.output!!] }.toSet()
            assertEquals("${tool.id} mixes $plugins", 1, plugins.size)
        }
    }

    @Test
    fun `new file types are recognised`() {
        fun zipStart(vararg names: String) = zip(*names.map { it to "x" }.toTypedArray())
        assertEquals(FileFormat.XLSX, FormatDetector.detect(zipStart("[Content_Types].xml", "xl/workbook.xml"), null, "a.zip"))
        assertEquals(FileFormat.PPTX, FormatDetector.detect(zipStart("[Content_Types].xml", "ppt/presentation.xml"), null, null))
        val epub = ByteArrayOutputStream().also { o ->
            ZipOutputStream(o).use { z ->
                val e = ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = 20; compressedSize = 20; crc = java.util.zip.CRC32().apply { update("application/epub+zip".toByteArray()) }.value }
                z.putNextEntry(e); z.write("application/epub+zip".toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals(FileFormat.EPUB, FormatDetector.detect(epub, null, "book"))
        assertEquals(FileFormat.SVG, FormatDetector.detect("<?xml version=\"1.0\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray(), null, null))
        assertEquals(FileFormat.HTML, FormatDetector.detect("  <!DOCTYPE html><html></html>".toByteArray(), null, null))
        assertEquals(FileFormat.CSV, FormatDetector.detect("a,b\n1,2".toByteArray(), null, "data.csv"))
        assertEquals(FileFormat.TXT, FormatDetector.detect("hello".toByteArray(), "text/plain", null))
    }

    @Test
    fun `people find the new tools with everyday words`() {
        fun first(q: String) = search.search(q).firstOrNull()?.id
        fun top(q: String, n: Int = 3) = search.search(q).take(n).map { it.id }
        assertTrue("video-to-gif" in top("gif maker", 5) || "mp4-to-gif" in top("gif maker", 5))
        assertEquals("xlsx-to-pdf", first("xls to pdf"))
        assertEquals("xlsx-to-pdf", first("excel to pdf"))
        assertEquals("pptx-to-pdf", first("ppt to pdf"))
        assertEquals("epub-to-pdf", first("ebook to pdf"))
        assertEquals("svg-to-png", first("svg to png"))
        assertEquals("gif-to-mp4", first("gif to mp4"))
        assertEquals("pdf-to-xlsx", first("pdf to excel"))
        assertEquals("csv-to-xlsx", first("csv to excel"))
        assertEquals("txt-to-pdf", first("text to pdf"))
        assertEquals("html-to-pdf", first("html to pdf"))
    }
}
