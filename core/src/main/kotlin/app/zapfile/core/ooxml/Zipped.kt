package app.zapfile.core.ooxml

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Thrown when a file is damaged or not the kind we expected. The message is safe to show. */
class ZippedFileException(message: String) : Exception(message)

/**
 * Shared helpers for files that are ZIPs full of XML: Excel (.xlsx), PowerPoint (.pptx) and EPUB.
 * Everything is read with size limits, and XML is parsed without loading any outside files.
 */
object Zipped {

    /** Any single part bigger than this is skipped, so a strange file cannot fill the memory. */
    const val MAX_PART_BYTES = 40L * 1024 * 1024

    /** All parts whose names pass [wanted], by name (without a leading "/"). */
    fun unzip(input: InputStream, wanted: (String) -> Boolean): Map<String, ByteArray> {
        val parts = HashMap<String, ByteArray>()
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.removePrefix("/")
                    if (!entry.isDirectory && wanted(name)) readLimited(zip)?.let { parts[name] = it }
                }
            }
        } catch (e: ZipException) {
            throw ZippedFileException("This file is damaged")
        } catch (e: IllegalArgumentException) {
            throw ZippedFileException("This file is damaged") // bad names inside the ZIP
        }
        if (parts.isEmpty()) throw ZippedFileException("This file is damaged or empty")
        return parts
    }

    private fun readLimited(stream: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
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
    fun parse(xml: ByteArray): Document = try {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }.newDocumentBuilder().parse(ByteArrayInputStream(xml))
    } catch (e: Exception) {
        throw ZippedFileException("This file is damaged")
    }

    /** Joins a relative link like "../media/image1.png" to the folder of [fromPart]. */
    fun resolve(fromPart: String, target: String): String {
        if (target.startsWith("/")) return target.removePrefix("/")
        val parts = fromPart.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() }.toMutableList()
        for (piece in target.split('/')) {
            when (piece) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += piece
            }
        }
        return parts.joinToString("/")
    }

    /** Reads a ".rels" file: relationship id to target part (already resolved against [ownerPart]). */
    fun relations(xml: ByteArray?, ownerPart: String): Map<String, String> {
        xml ?: return emptyMap()
        val result = HashMap<String, String>()
        val list = parse(xml).documentElement.elements("Relationship")
        for (rel in list) {
            val id = rel.getAttribute("Id")
            val target = rel.getAttribute("Target")
            if (id.isEmpty() || target.isEmpty() || rel.getAttribute("TargetMode") == "External") continue
            result[id] = resolve(ownerPart, target)
        }
        return result
    }
}

/** Child elements, in order. */
fun Element.childElements(): List<Element> {
    val list = ArrayList<Element>()
    var node: Node? = firstChild
    while (node != null) {
        if (node is Element) list += node
        node = node.nextSibling
    }
    return list
}

/** First child with this local name (namespace ignored, which keeps the readers simple and forgiving). */
fun Element.child(name: String): Element? = childElements().firstOrNull { it.localName == name || it.nodeName == name }

/** All descendants with this local name, in document order. */
fun Element.elements(name: String): List<Element> {
    val found = getElementsByTagNameNS("*", name)
    val list = (0 until found.length).map { found.item(it) as Element }
    if (list.isNotEmpty()) return list
    val plain = getElementsByTagName(name)
    return (0 until plain.length).map { plain.item(it) as Element }
}

/** The relationship id of an element (r:id), which points into the part's ".rels" file. */
fun Element.relationId(): String? =
    getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id").ifEmpty { null }

/** An attribute by local name, whatever its namespace prefix; null when missing. */
fun Element.attr(name: String): String? {
    val attributes = attributes
    for (i in 0 until attributes.length) {
        val a = attributes.item(i)
        if (a.localName == name || a.nodeName == name) return a.nodeValue
    }
    return null
}
