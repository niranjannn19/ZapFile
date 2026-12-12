package app.zapfile.core.docx

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a small, valid .docx that Word, Google Docs and phone viewers can open.
 * Supports what PDF to Word produces: paragraphs, headings, bold/italic text, pictures and page breaks.
 */
object DocxWriter {

    /** One picture file stored inside the .docx, in the word/media folder. */
    private class Media(val id: String, val fileName: String, val bytes: ByteArray)

    fun write(document: DocxDocument, out: OutputStream) {
        val media = mutableListOf<Media>()
        val body = documentXml(document, media)
        ZipOutputStream(out).use { zip ->
            zip.add("[Content_Types].xml", CONTENT_TYPES)
            zip.add("_rels/.rels", ROOT_RELATIONS)
            zip.add("word/_rels/document.xml.rels", documentRelations(media))
            zip.add("word/styles.xml", STYLES)
            zip.add("word/document.xml", body)
            for (picture in media) {
                zip.putNextEntry(ZipEntry("word/media/${picture.fileName}"))
                zip.write(picture.bytes)
                zip.closeEntry()
            }
        }
    }

    private fun documentXml(document: DocxDocument, media: MutableList<Media>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<w:document xmlns:w="$W" xmlns:r="$R" xmlns:wp="$WP" xmlns:a="$A" xmlns:pic="$PIC"><w:body>""")
        for (block in document.blocks) {
            when (block) {
                is DocxParagraph -> paragraph(block, media)
                DocxPageBreak -> append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                is DocxTable -> block.rows.flatten().flatMap { it.paragraphs }.forEach { paragraph(it, media) } // not needed yet
            }
        }
        val page = document.page
        append("<w:sectPr>")
        append("""<w:pgSz w:w="${twips(page.width)}" w:h="${twips(page.height)}"/>""")
        append(
            """<w:pgMar w:top="${twips(page.marginTop)}" w:right="${twips(page.marginRight)}" """ +
                """w:bottom="${twips(page.marginBottom)}" w:left="${twips(page.marginLeft)}" """ +
                """w:header="720" w:footer="720" w:gutter="0"/>""",
        )
        append("</w:sectPr></w:body></w:document>")
    }

    private fun StringBuilder.paragraph(paragraph: DocxParagraph, media: MutableList<Media>) {
        append("<w:p>")
        val style = if (paragraph.heading in 1..6) "Heading${paragraph.heading}" else null
        val align = when (paragraph.alignment) {
            Alignment.LEFT -> null
            Alignment.CENTER -> "center"
            Alignment.RIGHT -> "right"
            Alignment.JUSTIFY -> "both"
        }
        if (style != null || align != null) {
            append("<w:pPr>")
            style?.let { append("""<w:pStyle w:val="$it"/>""") }
            align?.let { append("""<w:jc w:val="$it"/>""") }
            append("</w:pPr>")
        }
        for (inline in paragraph.inlines) {
            when (inline) {
                is DocxInline.Text -> run(inline)
                DocxInline.LineBreak -> append("<w:r><w:br/></w:r>")
                is DocxInline.Image -> picture(inline, media)
            }
        }
        append("</w:p>")
    }

    /** A picture sitting in the text ("inline"), the way Word stores it. Sizes are in EMU: 12700 per point. */
    private fun StringBuilder.picture(image: DocxInline.Image, media: MutableList<Media>) {
        val number = media.size + 1
        val png = image.bytes.size > 4 && image.bytes[0] == 0x89.toByte() && image.bytes[1] == 0x50.toByte()
        val file = Media("rIdImg$number", "image$number.${if (png) "png" else "jpg"}", image.bytes)
        media += file
        val cx = (image.widthPt.coerceAtLeast(1f) * EMU_PER_POINT).toLong()
        val cy = (image.heightPt.coerceAtLeast(1f) * EMU_PER_POINT).toLong()
        append("<w:r><w:drawing>")
        append("""<wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/>""")
        append("""<wp:docPr id="$number" name="Picture $number"/>""")
        append("""<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic>""")
        append("""<pic:nvPicPr><pic:cNvPr id="$number" name="${file.fileName}"/><pic:cNvPicPr/></pic:nvPicPr>""")
        append("""<pic:blipFill><a:blip r:embed="${file.id}"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""")
        append("""<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""")
        append("</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>")
    }

    private fun documentRelations(media: List<Media>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        append("""<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        for (picture in media) {
            append("""<Relationship Id="${picture.id}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/${picture.fileName}"/>""")
        }
        append("</Relationships>")
    }

    private fun StringBuilder.run(text: DocxInline.Text) {
        append("<w:r>")
        val props = buildString {
            if (text.bold) append("<w:b/>")
            if (text.italic) append("<w:i/>")
            if (text.underline) append("""<w:u w:val="single"/>""")
            text.color?.let { append("""<w:color w:val="${"%06X".format(it and 0xFFFFFF)}"/>""") }
            text.sizePt?.let { append("""<w:sz w:val="${(it * 2).toInt()}"/>""") }
        }
        if (props.isNotEmpty()) append("<w:rPr>").append(props).append("</w:rPr>")
        // Tabs are their own element in Word; everything else is text.
        text.text.split('\t').forEachIndexed { index, piece ->
            if (index > 0) append("<w:tab/>")
            if (piece.isNotEmpty()) append("""<w:t xml:space="preserve">""").append(escape(piece)).append("</w:t>")
        }
        append("</w:r>")
    }

    /** Makes text safe inside XML, and drops characters XML does not allow at all. */
    internal fun escape(value: String): String = buildString(value.length) {
        for (char in value) {
            when {
                char == '&' -> append("&amp;")
                char == '<' -> append("&lt;")
                char == '>' -> append("&gt;")
                char == '"' -> append("&quot;")
                char == '\n' || char == '\r' || char == '\t' -> append(' ')
                char < ' ' || char == '￾' || char == '￿' -> Unit
                else -> append(char)
            }
        }
    }

    private fun twips(points: Float) = (points * 20).toInt()

    private fun ZipOutputStream.add(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="png" ContentType="image/png"/>
<Default Extension="jpg" ContentType="image/jpeg"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>"""

    private const val ROOT_RELATIONS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"
    private const val EMU_PER_POINT = 12700f

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val="22"/></w:rPr></w:rPrDefault>
<w:pPrDefault><w:pPr><w:spacing w:after="160" w:line="259" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:sz w:val="36"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="200" w:after="100"/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/><w:sz w:val="28"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:outlineLvl w:val="2"/></w:pPr><w:rPr><w:b/><w:sz w:val="24"/></w:rPr></w:style>
</w:styles>"""
}
