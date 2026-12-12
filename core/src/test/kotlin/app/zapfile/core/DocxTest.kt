package app.zapfile.core

import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.docx.Alignment
import app.zapfile.core.docx.DocxDocument
import app.zapfile.core.docx.DocxException
import app.zapfile.core.docx.DocxInline
import app.zapfile.core.docx.DocxPageBreak
import app.zapfile.core.docx.DocxParagraph
import app.zapfile.core.docx.DocxReader
import app.zapfile.core.docx.DocxTable
import app.zapfile.core.docx.DocxWriter
import app.zapfile.core.docx.ListMark
import app.zapfile.core.docx.PageSetup
import app.zapfile.core.model.FileFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DocxTest {

    private val w = """xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main""""

    /** Builds a .docx in memory from a few XML parts, like Word would save it. */
    private fun docx(document: String, vararg extra: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml")); zip.write(document.toByteArray()); zip.closeEntry()
            extra.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
        return out.toByteArray()
    }

    private fun body(xml: String) = """<?xml version="1.0" encoding="UTF-8"?><w:document $w><w:body>$xml</w:body></w:document>"""

    @Test
    fun `text, bold, italic, underline, size and colour are read`() {
        val doc = DocxReader.read(
            docx(
                body(
                    """<w:p><w:r><w:t xml:space="preserve">Hello </w:t></w:r>""" +
                        """<w:r><w:rPr><w:b/><w:i/><w:u w:val="single"/><w:sz w:val="32"/><w:color w:val="FF0000"/></w:rPr><w:t>world</w:t></w:r>""" +
                        """<w:r><w:rPr><w:b w:val="0"/></w:rPr><w:t>!</w:t></w:r></w:p>""",
                ),
            ),
        )
        val paragraph = doc.blocks.single() as DocxParagraph
        assertEquals("Hello world!", paragraph.text)
        val world = paragraph.inlines[1] as DocxInline.Text
        assertTrue(world.bold && world.italic && world.underline)
        assertEquals(16f, world.sizePt)
        assertEquals(0xFF0000, world.color)
        assertFalse((paragraph.inlines[2] as DocxInline.Text).bold)
    }

    @Test
    fun `headings, alignment and page breaks`() {
        val styles = """<w:styles $w><w:style w:type="paragraph" w:styleId="MyTitle"><w:name w:val="Title"/></w:style>""" +
            """<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/></w:style></w:styles>"""
        val doc = DocxReader.read(
            docx(
                body(
                    """<w:p><w:pPr><w:pStyle w:val="MyTitle"/><w:jc w:val="center"/></w:pPr><w:r><w:t>Title</w:t></w:r></w:p>""" +
                        """<w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Part</w:t><w:br w:type="page"/></w:r></w:p>""" +
                        """<w:p><w:pPr><w:jc w:val="both"/></w:pPr><w:r><w:t>Body</w:t></w:r></w:p>""",
                ),
                "word/styles.xml" to styles.toByteArray(),
            ),
        )
        val blocks = doc.blocks
        assertEquals(1, (blocks[0] as DocxParagraph).heading)
        assertEquals(Alignment.CENTER, (blocks[0] as DocxParagraph).alignment)
        assertEquals(2, (blocks[1] as DocxParagraph).heading)
        assertEquals(DocxPageBreak, blocks[2])
        assertEquals(Alignment.JUSTIFY, (blocks[3] as DocxParagraph).alignment)
    }

    @Test
    fun `bullets and numbered lists`() {
        val numbering = """<w:numbering $w>""" +
            """<w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/></w:lvl></w:abstractNum>""" +
            """<w:abstractNum w:abstractNumId="2"><w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/></w:lvl></w:abstractNum>""" +
            """<w:num w:numId="5"><w:abstractNumId w:val="1"/></w:num><w:num w:numId="6"><w:abstractNumId w:val="2"/></w:num></w:numbering>"""
        fun item(numId: Int, text: String) =
            """<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="$numId"/></w:numPr></w:pPr><w:r><w:t>$text</w:t></w:r></w:p>"""
        val doc = DocxReader.read(
            docx(body(item(5, "Milk") + item(6, "First") + item(6, "Second")), "word/numbering.xml" to numbering.toByteArray()),
        )
        val marks = doc.blocks.map { (it as DocxParagraph).list }
        assertEquals(listOf(ListMark("•", 0), ListMark("1.", 0), ListMark("2.", 0)), marks)
    }

    @Test
    fun `tables, links and pictures`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val rels = """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId7" Type="image" Target="media/image1.png"/></Relationships>"""
        val picture = """<w:r><w:drawing><wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">""" +
            """<wp:extent cx="1270000" cy="635000"/><a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">""" +
            """<a:graphicData><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rId7"/>""" +
            """</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"""
        val doc = DocxReader.read(
            docx(
                body(
                    """<w:tbl><w:tr><w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr>""" +
                        """<w:tr><w:tc><w:p><w:hyperlink><w:r><w:t>link</w:t></w:r></w:hyperlink></w:p></w:tc><w:tc><w:p/></w:tc></w:tr></w:tbl>""" +
                        """<w:p>$picture</w:p>""",
                ),
                "word/_rels/document.xml.rels" to rels.toByteArray(),
                "word/media/image1.png" to png,
            ),
        )
        val table = doc.blocks[0] as DocxTable
        assertEquals(2, table.rows.size)
        assertEquals("B1", table.rows[0][1].paragraphs.single().text)
        assertEquals("link", table.rows[1][0].paragraphs.single().text)
        val image = (doc.blocks[1] as DocxParagraph).inlines.single() as DocxInline.Image
        assertArrayEquals(png, image.bytes)
        assertEquals(100f, image.widthPt, 0.01f)
        assertEquals(50f, image.heightPt, 0.01f)
    }

    @Test
    fun `page size and margins come from the document`() {
        val doc = DocxReader.read(
            docx(body("""<w:p/><w:sectPr><w:pgSz w:w="12240" w:h="15840"/><w:pgMar w:top="1440" w:right="720" w:bottom="1440" w:left="720"/></w:sectPr>""")),
        )
        assertEquals(612f, doc.page.width, 0.01f) // US Letter
        assertEquals(792f, doc.page.height, 0.01f)
        assertEquals(36f, doc.page.marginLeft, 0.01f)
    }

    @Test
    fun `unknown parts are skipped and hindi and tamil text survive`() {
        val doc = DocxReader.read(
            docx(
                body(
                    """<w:p><w:r><w:t>नमस्ते दुनिया</w:t></w:r><w:r><w:fancyThing/></w:r></w:p>""" +
                        """<w:sdt><w:sdtContent><w:p><w:r><w:t>வணக்கம்</w:t></w:r></w:p></w:sdtContent></w:sdt>""" +
                        """<w:somethingNew><w:p/></w:somethingNew>""",
                ),
            ),
        )
        assertEquals(listOf("नमस्ते दुनिया", "வணக்கம்"), doc.blocks.map { (it as DocxParagraph).text })
    }

    @Test
    fun `broken files give a clear error`() {
        assertThrows(DocxException::class.java) { DocxReader.read("not a zip at all".toByteArray()) }
        assertThrows(DocxException::class.java) { DocxReader.read(docx(body("")).let { zipWithout(it) }) }
    }

    private fun zipWithout(@Suppress("UNUSED_PARAMETER") bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> zip.putNextEntry(ZipEntry("other.xml")); zip.write("<x/>".toByteArray()); zip.closeEntry() }
        return out.toByteArray()
    }

    @Test
    fun `old doc files are recognised so the app can explain`() {
        val oldDoc = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(), 0, 0)
        assertTrue(FormatDetector.isLegacyOffice(oldDoc))
        assertNull(FormatDetector.detect(oldDoc, "application/msword", "letter.docx"))
        assertFalse(FormatDetector.isLegacyOffice("PK".toByteArray()))
    }

    @Test
    fun `what the writer writes, the reader reads back`() {
        val original = DocxDocument(
            blocks = listOf(
                DocxParagraph(listOf(DocxInline.Text("Report & summary <2026>")), heading = 1),
                DocxParagraph(
                    listOf(
                        DocxInline.Text("Plain, "),
                        DocxInline.Text("bold", bold = true),
                        DocxInline.Text(" and "),
                        DocxInline.Text("italic", italic = true),
                        DocxInline.Text("\ttabbed"),
                    ),
                    alignment = Alignment.CENTER,
                ),
                DocxPageBreak,
                DocxParagraph(listOf(DocxInline.Text("Page two: हिन्दी தமிழ்"))),
            ),
            page = PageSetup(marginLeft = 50f),
        )
        val bytes = ByteArrayOutputStream().also { DocxWriter.write(original, it) }.toByteArray()
        val back = DocxReader.read(bytes)

        assertEquals("Report & summary <2026>", (back.blocks[0] as DocxParagraph).text)
        assertEquals(1, (back.blocks[0] as DocxParagraph).heading)
        val second = back.blocks[1] as DocxParagraph
        assertEquals("Plain, bold and italic\ttabbed", second.text)
        assertEquals(Alignment.CENTER, second.alignment)
        assertTrue(second.inlines.filterIsInstance<DocxInline.Text>().first { it.text == "bold" }.bold)
        assertEquals(DocxPageBreak, back.blocks[2])
        assertEquals("Page two: हिन्दी தமிழ்", (back.blocks[3] as DocxParagraph).text)
        assertEquals(50f, back.page.marginLeft, 0.01f)
    }

    @Test
    fun `the written file has every part word needs and is detected as word`() {
        val bytes = ByteArrayOutputStream().also {
            DocxWriter.write(DocxDocument(listOf(DocxParagraph(listOf(DocxInline.Text("x"))))), it)
        }.toByteArray()
        val names = buildList {
            ZipInputStream(bytes.inputStream()).use { zip -> while (true) add((zip.nextEntry ?: break).name) }
        }
        assertTrue(names.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml")))
        assertEquals(FileFormat.DOCX, FormatDetector.detect(bytes.copyOf(minOf(bytes.size, FormatDetector.HEADER_SIZE)), null, null))
    }

    @Test
    fun `pictures are written and read back with their size`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 9)
        val original = DocxDocument(
            listOf(
                DocxParagraph(listOf(DocxInline.Text("Before"))),
                DocxParagraph(listOf(DocxInline.Image(png, 200f, 100f))),
                DocxParagraph(listOf(DocxInline.Text("Between"))),
                DocxParagraph(listOf(DocxInline.Image(jpg, 300f, 150f))),
            ),
        )
        val bytes = ByteArrayOutputStream().also { DocxWriter.write(original, it) }.toByteArray()
        val names = buildList { ZipInputStream(bytes.inputStream()).use { zip -> while (true) add((zip.nextEntry ?: break).name) } }
        assertTrue(names.containsAll(listOf("word/media/image1.png", "word/media/image2.jpg")))

        val back = DocxReader.read(bytes)
        assertEquals(listOf("Before", "", "Between", ""), back.blocks.map { (it as DocxParagraph).text })
        val first = (back.blocks[1] as DocxParagraph).inlines.single() as DocxInline.Image
        val second = (back.blocks[3] as DocxParagraph).inlines.single() as DocxInline.Image
        assertArrayEquals(png, first.bytes)
        assertArrayEquals(jpg, second.bytes)
        assertEquals(200f, first.widthPt, 0.01f)
        assertEquals(150f, second.heightPt, 0.01f)
    }

    @Test
    fun `characters xml cannot hold are removed`() {
        assertEquals("a&amp;b&lt;c x", DocxWriter.escape("a&b<c\u0001\nx"))
    }
}
