package app.zapfile.core.epub

import app.zapfile.core.ooxml.Zipped
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.ooxml.attr
import app.zapfile.core.ooxml.elements

/** What an EPUB book holds: its title and its chapters (paths inside the ZIP), in reading order. */
data class EpubBook(val title: String?, val chapters: List<String>)

/**
 * Reads the table of contents of an EPUB: META-INF/container.xml points to the "package" file (OPF),
 * whose spine lists the chapters in order. Books with DRM copy protection are refused kindly.
 */
object EpubReader {

    fun read(parts: Map<String, ByteArray>): EpubBook {
        if (isProtected(parts["META-INF/encryption.xml"])) throw ZippedFileException("This eBook is copy-protected (DRM), so it can't be opened")
        val container = parts["META-INF/container.xml"] ?: throw ZippedFileException("This is not an EPUB eBook")
        val opfPath = Zipped.parse(container).documentElement.elements("rootfile").firstOrNull()?.attr("full-path")
            ?.removePrefix("/") ?: throw ZippedFileException("This EPUB is damaged")
        val opf = parts[opfPath] ?: throw ZippedFileException("This EPUB is damaged")
        val root = Zipped.parse(opf).documentElement
        val manifest = root.elements("item").associate { (it.attr("id") ?: "") to (it.attr("href") ?: "") }
        val chapters = root.elements("itemref")
            .filter { it.attr("linear") != "no" }
            .mapNotNull { manifest[it.attr("idref")] }
            .map { Zipped.resolve(opfPath, decode(it.substringBefore('#'))) }
            .filter { it in parts }
            .distinct()
        if (chapters.isEmpty()) throw ZippedFileException("This EPUB has no chapters")
        val title = root.elements("title").firstOrNull()?.textContent?.trim()?.ifEmpty { null }
        return EpubBook(title, chapters)
    }

    /** Fonts are often "obfuscated", which is harmless; anything else encrypted means DRM. */
    fun isProtected(encryption: ByteArray?): Boolean {
        encryption ?: return false
        val references = Zipped.parse(encryption).documentElement.elements("CipherReference").mapNotNull { it.attr("URI") }
        val methods = Zipped.parse(encryption).documentElement.elements("EncryptionMethod").mapNotNull { it.attr("Algorithm") }
        val fontOnly = methods.all { it.contains("obfuscation") || it.contains("font") || it.contains("embedding") } &&
            references.all { it.lowercase().let { r -> r.endsWith(".ttf") || r.endsWith(".otf") || r.endsWith(".woff") || r.endsWith(".woff2") } }
        return references.isNotEmpty() && !fontOnly
    }

    /** "Chapter%201.xhtml" -> "Chapter 1.xhtml" */
    private fun decode(href: String): String = runCatching { java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
}
