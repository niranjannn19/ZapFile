package app.zapfile.core.docx

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Thrown when a file is not a Word document we can read. */
class DocxException(message: String) : Exception(message)

/**
 * Reads a .docx file. A .docx is a ZIP full of XML files; the text lives in word/document.xml.
 * Reads paragraphs, bold/italic/underline/size/colour, headings, alignment, lists,
 * page breaks, simple tables and pictures. Everything else is quietly skipped.
 */
object DocxReader {

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    private const val PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"

    /** Files bigger than this inside the ZIP are skipped, so a strange file cannot fill the memory. */
    private const val MAX_PART_BYTES = 40L * 1024 * 1024

    private const val TWIPS_PER_POINT = 20f
    private const val EMU_PER_POINT = 12700f

    fun read(input: InputStream): DocxDocument {
        val parts = unzip(input)
        val documentXml = parts["word/document.xml"] ?: throw DocxException("This is not a Word document")
        val reading = Reading(
            parts = parts,
            relations = relations(parts["word/_rels/document.xml.rels"]),
            headingStyles = headingStyles(parts["word/styles.xml"]),
            listFormats = listFormats(parts["word/numbering.xml"]),
        )
        val body = parse(documentXml).documentElement.child(W, "body") ?: return DocxDocument(emptyList())
        val blocks = mutableListOf<DocxBlock>()
        reading.readBlocks(body, blocks)
        val page = body.child(W, "sectPr")?.let { pageSetup(it) } ?: PageSetup()
        return DocxDocument(blocks, page)
    }

    fun read(bytes: ByteArray): DocxDocument = read(ByteArrayInputStream(bytes))

    // ---------- Reading the body ----------

    private class Reading(
        val parts: Map<String, ByteArray>,
        val relations: Map<String, String>,
        val headingStyles: Map<String, Int>,
        /** numId -> level -> true if it is a bullet list. */
        val listFormats: Map<String, Map<Int, Boolean>>,
    ) {
        /** Running numbers for numbered lists: numId -> level -> current number. */
        private val counters = HashMap<String, IntArray>()

        fun readBlocks(container: Element, into: MutableList<DocxBlock>) {
            for (element in container.childElements()) {
                if (element.namespaceURI != W) continue
                when (element.localName) {
                    "p" -> readParagraph(element, into)
                    "tbl" -> into += readTable(element)
                    // Content controls just wrap normal content.
                    "sdt" -> element.child(W, "sdtContent")?.let { readBlocks(it, into) }
                }
            }
        }

        private fun readParagraph(p: Element, into: MutableList<DocxBlock>) {
            val properties = p.child(W, "pPr")
            if (properties?.child(W, "pageBreakBefore")?.isOn() == true) into += DocxPageBreak

            val inlines = mutableListOf<DocxInline>()
            var breakAfter = false
            readInlines(p, inlines) { breakAfter = true }

            // A paragraph that only holds a page break is just the break.
            if (breakAfter && inlines.isEmpty()) {
                into += DocxPageBreak
                return
            }
            val styleId = properties?.child(W, "pStyle")?.wAttr("val")
            val heading = styleId?.let { headingStyles[it] ?: headingFromName(it) } ?: 0
            into += DocxParagraph(
                inlines = inlines.trimLineBreaks(),
                heading = heading,
                alignment = when (properties?.child(W, "jc")?.wAttr("val")) {
                    "center" -> Alignment.CENTER
                    "right", "end" -> Alignment.RIGHT
                    "both", "distribute" -> Alignment.JUSTIFY
                    else -> Alignment.LEFT
                },
                list = properties?.child(W, "numPr")?.let { listMark(it) },
            )
            if (breakAfter) into += DocxPageBreak
        }

        /** Runs can sit inside links, tracked changes and other wrappers, so look inside those too. */
        private fun readInlines(container: Element, into: MutableList<DocxInline>, onPageBreak: () -> Unit) {
            for (element in container.childElements()) {
                if (element.namespaceURI != W) continue
                when (element.localName) {
                    "r" -> readRun(element, into, onPageBreak)
                    "hyperlink", "ins", "smartTag", "fldSimple", "customXml" -> readInlines(element, into, onPageBreak)
                    "sdt" -> element.child(W, "sdtContent")?.let { readInlines(it, into, onPageBreak) }
                }
            }
        }

        private fun readRun(run: Element, into: MutableList<DocxInline>, onPageBreak: () -> Unit) {
            val props = run.child(W, "rPr")
            fun text(value: String) = DocxInline.Text(
                text = value,
                bold = props?.child(W, "b")?.isOn() == true,
                italic = props?.child(W, "i")?.isOn() == true,
                underline = props?.child(W, "u")?.wAttr("val").let { it != null && it != "none" },
                sizePt = props?.child(W, "sz")?.wAttr("val")?.toFloatOrNull()?.div(2f), // stored in half-points
                color = props?.child(W, "color")?.wAttr("val")?.takeIf { it != "auto" }?.toIntOrNull(16),
            )
            for (element in run.childElements()) {
                when (element.localName) {
                    "t" -> element.textContent.takeIf { it.isNotEmpty() }?.let { into += text(it) }
                    "tab" -> into += text("\t")
                    "br" -> if (element.wAttr("type") == "page") onPageBreak() else into += DocxInline.LineBreak
                    "cr" -> into += DocxInline.LineBreak
                    "noBreakHyphen" -> into += text("-")
                    "drawing" -> readPicture(element)?.let { into += it }
                    // Newer Word files wrap pictures in "AlternateContent"; the drawing is inside.
                    "AlternateContent" -> element.descendant(W, "drawing")?.let { readPicture(it) }?.let { into += it }
                }
            }
        }

        /** A picture: find its file through the relationship id, and its size in EMU. */
        private fun readPicture(drawing: Element): DocxInline.Image? {
            val blip = drawing.descendant(A, "blip") ?: return null
            val id = blip.getAttributeNS(R, "embed").ifEmpty { return null }
            val target = relations[id] ?: return null
            val bytes = parts["word/" + target.removePrefix("/word/").removePrefix("./")] ?: parts[target.removePrefix("/")] ?: return null
            val extent = drawing.descendant(WP, "extent")
            val width = extent?.getAttribute("cx")?.toFloatOrNull()?.div(EMU_PER_POINT) ?: 200f
            val height = extent?.getAttribute("cy")?.toFloatOrNull()?.div(EMU_PER_POINT) ?: 150f
            return DocxInline.Image(bytes, width, height)
        }

        private fun readTable(table: Element): DocxTable {
            val rows = table.childElements().filter { it.localName == "tr" }.map { row ->
                row.childElements().filter { it.localName == "tc" }.map { cell ->
                    val blocks = mutableListOf<DocxBlock>()
                    readBlocks(cell, blocks)
                    // Tables inside tables are flattened: their text joins this cell.
                    DocxCell(blocks.flatMap { block ->
                        when (block) {
                            is DocxParagraph -> listOf(block)
                            is DocxTable -> block.rows.flatten().flatMap { it.paragraphs }
                            DocxPageBreak -> emptyList()
                        }
                    })
                }
            }
            return DocxTable(rows.filter { it.isNotEmpty() })
        }

        private fun listMark(numPr: Element): ListMark? {
            val numId = numPr.child(W, "numId")?.wAttr("val") ?: return null
            if (numId == "0") return null // "0" means "not a list"
            val level = numPr.child(W, "ilvl")?.wAttr("val")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
            val bullet = listFormats[numId]?.get(level) ?: true
            if (bullet) return ListMark("•", level)
            val numbers = counters.getOrPut(numId) { IntArray(9) }
            numbers[level]++
            for (deeper in level + 1 until numbers.size) numbers[deeper] = 0 // a new item restarts the sub-lists
            return ListMark("${numbers[level]}.", level)
        }
    }

    // ---------- The other XML files ----------

    /** word/_rels/document.xml.rels: maps ids like "rId5" to files like "media/image1.png". */
    private fun relations(xml: ByteArray?): Map<String, String> {
        if (xml == null) return emptyMap()
        return parse(xml).documentElement.childElements()
            .filter { it.localName == "Relationship" && (it.namespaceURI == PKG_REL || it.namespaceURI == null) }
            .associate { it.getAttribute("Id") to it.getAttribute("Target") }
    }

    /** Style ids that are headings, from word/styles.xml (for example "Heading1" -> 1, "Title" -> 1). */
    private fun headingStyles(xml: ByteArray?): Map<String, Int> {
        if (xml == null) return emptyMap()
        val result = HashMap<String, Int>()
        for (style in parse(xml).documentElement.childElements().filter { it.localName == "style" }) {
            val id = style.wAttr("styleId") ?: continue
            val name = style.child(W, "name")?.wAttr("val") ?: id
            val level = style.child(W, "pPr")?.child(W, "outlineLvl")?.wAttr("val")?.toIntOrNull()?.plus(1)
                ?: headingFromName(name) ?: headingFromName(id)
            if (level != null && level in 1..6) result[id] = level
        }
        return result
    }

    /** "Heading 2", "heading2" -> 2. "Title" -> 1. Anything else -> null. */
    private fun headingFromName(name: String): Int? {
        val clean = name.lowercase().replace(" ", "")
        if (clean == "title") return 1
        if (clean == "subtitle") return 2
        return Regex("^heading([1-6])$").find(clean)?.groupValues?.get(1)?.toInt()
    }

    /** word/numbering.xml: which lists use bullets and which use numbers. */
    private fun listFormats(xml: ByteArray?): Map<String, Map<Int, Boolean>> {
        if (xml == null) return emptyMap()
        val root = parse(xml).documentElement
        val abstract = HashMap<String, Map<Int, Boolean>>()
        for (definition in root.childElements().filter { it.localName == "abstractNum" }) {
            val id = definition.wAttr("abstractNumId") ?: continue
            abstract[id] = definition.childElements().filter { it.localName == "lvl" }.associate { level ->
                val index = level.wAttr("ilvl")?.toIntOrNull() ?: 0
                val format = level.child(W, "numFmt")?.wAttr("val") ?: "bullet"
                index to (format == "bullet" || format == "none")
            }
        }
        return root.childElements().filter { it.localName == "num" }.mapNotNull { num ->
            val id = num.wAttr("numId") ?: return@mapNotNull null
            val abstractId = num.child(W, "abstractNumId")?.wAttr("val") ?: return@mapNotNull null
            abstract[abstractId]?.let { id to it }
        }.toMap()
    }

    /** Page size and margins are stored in twips (1/20 of a point). */
    private fun pageSetup(section: Element): PageSetup {
        val default = PageSetup()
        val size = section.child(W, "pgSz")
        val margins = section.child(W, "pgMar")
        fun twips(element: Element?, name: String, fallback: Float) =
            element?.wAttr(name)?.toFloatOrNull()?.div(TWIPS_PER_POINT)?.takeIf { it > 0 } ?: fallback
        return PageSetup(
            width = twips(size, "w", default.width).coerceIn(144f, 3000f),
            height = twips(size, "h", default.height).coerceIn(144f, 3000f),
            marginTop = twips(margins, "top", default.marginTop).coerceIn(0f, 300f),
            marginRight = twips(margins, "right", default.marginRight).coerceIn(0f, 300f),
            marginBottom = twips(margins, "bottom", default.marginBottom).coerceIn(0f, 300f),
            marginLeft = twips(margins, "left", default.marginLeft).coerceIn(0f, 300f),
        )
    }

    // ---------- Small helpers ----------

    private fun unzip(input: InputStream): Map<String, ByteArray> {
        val parts = HashMap<String, ByteArray>()
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.removePrefix("/")
                    val wanted = name.endsWith(".xml") || name.endsWith(".rels") || name.startsWith("word/media/")
                    if (!entry.isDirectory && wanted) readLimited(zip)?.let { parts[name] = it }
                }
            }
        } catch (e: java.util.zip.ZipException) {
            throw DocxException("This file is damaged or is not a Word document")
        }
        if (parts.isEmpty()) throw DocxException("This file is damaged or is not a Word document")
        return parts
    }

    private fun readLimited(stream: InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_PART_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** Parses XML safely: no outside files or "entities" are ever loaded. */
    private fun parse(xml: ByteArray) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
    }.newDocumentBuilder().parse(ByteArrayInputStream(xml))

    private fun Element.childElements(): List<Element> {
        val list = ArrayList<Element>()
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element) list += node
            node = node.nextSibling
        }
        return list
    }

    private fun Element.child(namespace: String, name: String): Element? =
        childElements().firstOrNull { it.localName == name && it.namespaceURI == namespace }

    private fun Element.descendant(namespace: String, name: String): Element? {
        val found = getElementsByTagNameNS(namespace, name)
        return if (found.length > 0) found.item(0) as Element else null
    }

    private fun Element.wAttr(name: String): String? = getAttributeNS(W, name).ifEmpty { null }

    /** Word writes <w:b/> for "on" and <w:b w:val="0"/> or "false" for "off". */
    private fun Element.isOn(): Boolean = wAttr("val")?.let { it != "0" && it != "false" && it != "none" } ?: true

    private fun List<DocxInline>.trimLineBreaks(): List<DocxInline> =
        dropWhile { it == DocxInline.LineBreak }.dropLastWhile { it == DocxInline.LineBreak }
}
