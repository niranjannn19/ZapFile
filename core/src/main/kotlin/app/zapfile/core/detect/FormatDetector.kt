package app.zapfile.core.detect

import app.zapfile.core.model.FileFormat

/**
 * Works out what a file really is by looking at its first bytes ("magic bytes").
 * A file called "photo.jpg" that is really a PNG is still recognised as a PNG.
 *
 * If the bytes say nothing useful, it falls back to the type Android reports (MIME type),
 * and then to the file ending.
 */
object FormatDetector {

    /** How many bytes from the start of a file to read before calling [detect]. */
    const val HEADER_SIZE = 8192

    /** What the first bytes told us. */
    sealed interface Sniff {
        /** The bytes clearly show this format. */
        data class Known(val format: FileFormat) : Sniff
        /** The bytes clearly show a format the app does not handle (for example GIF). Do not guess. */
        data object Other : Sniff
        /** The bytes do not tell us anything. Fall back to the MIME type and the name. */
        data object Unknown : Sniff
    }

    /** The best guess for a file, or null if it is not a format the app knows. */
    fun detect(header: ByteArray?, mimeType: String?, fileName: String?): FileFormat? {
        val sniff = header?.let { sniff(it) } ?: Sniff.Unknown
        return when (sniff) {
            // MP4 files with only sound often carry the same label as videos. If the type or the name
            // says "sound" (audio/mp4, .m4a), believe that.
            is Sniff.Known -> if (sniff.format == FileFormat.MP4 && soundOnly(mimeType, fileName)) FileFormat.M4A else sniff.format
            Sniff.Other -> null
            Sniff.Unknown -> mimeType?.let { FileFormat.fromMimeType(it) }
                ?: fileName?.let { name ->
                    if (name.lowercase().endsWith(".tar.gz")) FileFormat.TAR_GZ
                    else name.substringAfterLast('.', missingDelimiterValue = "").takeIf { it.isNotEmpty() }?.let { FileFormat.fromExtension(it) }
                }
        }
    }

    private fun soundOnly(mimeType: String?, fileName: String?): Boolean {
        val ending = fileName?.substringAfterLast('.', "")?.lowercase()
        return mimeType?.lowercase()?.startsWith("audio/") == true || ending == "m4a" || ending == "m4b"
    }

    fun sniff(bytes: ByteArray): Sniff {
        fun at(offset: Int, vararg expected: Int) =
            bytes.size >= offset + expected.size && expected.indices.all { (bytes[offset + it].toInt() and 0xFF) == expected[it] }
        fun text(offset: Int, value: String) = at(offset, *value.map { it.code }.toIntArray())

        return when {
            at(0, 0xFF, 0xD8, 0xFF) -> Sniff.Known(FileFormat.JPG)
            at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> Sniff.Known(FileFormat.PNG)
            // Some PDFs have a little junk before "%PDF-", so look in the first kilobyte.
            contains(bytes, "%PDF-", limit = 1024) -> Sniff.Known(FileFormat.PDF)
            text(4, "ftyp") -> sniffFtyp(bytes)
            at(0, 0x1A, 0x45, 0xDF, 0xA3) -> // Matroska family: MKV and WebM
                if (contains(bytes, "webm", limit = 128)) Sniff.Known(FileFormat.WEBM) else Sniff.Known(FileFormat.MKV)
            text(0, "RIFF") -> when {
                text(8, "AVI ") -> Sniff.Known(FileFormat.AVI)
                text(8, "WEBP") -> Sniff.Known(FileFormat.WEBP)
                text(8, "WAVE") -> Sniff.Known(FileFormat.WAV)
                else -> Sniff.Other
            }
            text(0, "fLaC") -> Sniff.Known(FileFormat.FLAC)
            text(0, "#!AMR") -> Sniff.Known(FileFormat.AMR)
            // OGG holds either Opus or Vorbis sound; the first page says which.
            text(0, "OggS") -> if (contains(bytes, "OpusHead", limit = 200)) Sniff.Known(FileFormat.OPUS) else Sniff.Known(FileFormat.OGG)
            text(0, "GIF8") -> Sniff.Known(FileFormat.GIF)
            isBmp(bytes) -> Sniff.Known(FileFormat.BMP)
            text(0, "ID3") -> Sniff.Known(FileFormat.MP3)
            isMp3Frame(bytes) -> Sniff.Known(FileFormat.MP3)
            isAdtsFrame(bytes) -> Sniff.Known(FileFormat.AAC)
            text(0, "PK") && at(2, 0x03, 0x04) -> sniffZip(bytes)
            isLegacyOffice(bytes) -> Sniff.Other
            at(0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> Sniff.Known(FileFormat.SEVEN_Z)
            text(257, "ustar") -> Sniff.Known(FileFormat.TAR)
            at(0, 0x1F, 0x8B) -> sniffGzip(bytes)
            text(0, "Rar!") -> Sniff.Other // RAR cannot be opened by the app
            else -> sniffText(bytes)
        }
    }

    /** SVG drawings and web pages are text; their first tags give them away. */
    private fun sniffText(bytes: ByteArray): Sniff {
        val start = String(bytes, 0, minOf(bytes.size, 2048), Charsets.UTF_8).trimStart().removePrefix("\uFEFF").trimStart().lowercase()
        return when {
            start.startsWith("<svg") || (start.startsWith("<?xml") && "<svg" in start) -> Sniff.Known(FileFormat.SVG)
            start.startsWith("<!doctype html") || start.startsWith("<html") -> Sniff.Known(FileFormat.HTML)
            else -> Sniff.Unknown
        }
    }

    private fun text(bytes: ByteArray, offset: Int, value: String) =
        bytes.size >= offset + value.length && value.indices.all { bytes[offset + it] == value[it].code.toByte() }

    /**
     * BMP files start with "BM", but so does plain text sometimes. A real BMP also says how big
     * its info header is (bytes 14 to 17), and that is always one of a few known sizes.
     */
    private fun isBmp(bytes: ByteArray): Boolean {
        if (bytes.size < 18 || bytes[0] != 'B'.code.toByte() || bytes[1] != 'M'.code.toByte()) return false
        val infoSize = (0 until 4).fold(0) { acc, i -> acc or ((bytes[14 + i].toInt() and 0xFF) shl (8 * i)) }
        return infoSize in setOf(12, 40, 52, 56, 64, 108, 124)
    }

    /** Old Office files (.doc, .xls, .ppt from before 2007) start with these 8 bytes. */
    fun isLegacyOffice(bytes: ByteArray?): Boolean {
        val magic = intArrayOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)
        return bytes != null && bytes.size >= magic.size && magic.indices.all { (bytes[it].toInt() and 0xFF) == magic[it] }
    }

    /** MP4, MOV, 3GP and HEIC all start with an "ftyp" box that lists "brands". */
    private fun sniffFtyp(bytes: ByteArray): Sniff {
        val major = brand(bytes, 8) ?: return Sniff.Unknown
        val boxSize = readInt(bytes, 0).coerceIn(16, 256)
        val brands = buildList {
            add(major)
            var offset = 16
            while (offset + 4 <= boxSize) {
                brand(bytes, offset)?.let { add(it) }
                offset += 4
            }
        }
        return when {
            brands.any { it == "avif" || it == "avis" } -> Sniff.Known(FileFormat.AVIF)
            brands.any { it in HEIC_BRANDS } -> Sniff.Known(FileFormat.HEIC)
            major == "qt  " -> Sniff.Known(FileFormat.MOV)
            major.startsWith("3gp") || major.startsWith("3g2") -> Sniff.Known(FileFormat.THREE_GP)
            major.startsWith("M4A") || major.startsWith("M4B") -> Sniff.Known(FileFormat.M4A) // sound only
            brands.any { it in MP4_BRANDS || it.startsWith("iso") } -> Sniff.Known(FileFormat.MP4)
            else -> Sniff.Unknown
        }
    }

    /**
     * Word, Excel, PowerPoint and EPUB files are all ZIPs inside. Their folders say which:
     * "word/", "xl/" or "ppt/"; an EPUB starts with a "mimetype" file saying application/epub+zip.
     */
    private fun sniffZip(bytes: ByteArray): Sniff = when {
        text(bytes, 30, "mimetype") && contains(bytes, "application/epub+zip", limit = 200) -> Sniff.Known(FileFormat.EPUB)
        contains(bytes, "word/") -> Sniff.Known(FileFormat.DOCX)
        contains(bytes, "xl/") -> Sniff.Known(FileFormat.XLSX)
        contains(bytes, "ppt/") -> Sniff.Known(FileFormat.PPTX)
        // The "word/" folder can come later in the file. Let the name decide.
        contains(bytes, "[Content_Types].xml") -> Sniff.Unknown
        else -> Sniff.Known(FileFormat.ZIP) // an ordinary ZIP of files
    }

    /**
     * A .gz file is one squeezed file. If the file inside is a TAR (many files), it is a .tar.gz.
     * We unsqueeze just the start to look for the TAR mark.
     */
    private fun sniffGzip(bytes: ByteArray): Sniff {
        val start = runCatching {
            java.util.zip.GZIPInputStream(bytes.inputStream()).use { stream ->
                val buffer = ByteArray(512)
                var filled = 0
                while (filled < buffer.size) {
                    val read = stream.read(buffer, filled, buffer.size - filled)
                    if (read < 0) break
                    filled += read
                }
                buffer.copyOf(filled)
            }
        }.getOrNull()
        val isTar = start != null && start.size >= 262 && String(start, 257, 5, Charsets.ISO_8859_1) == "ustar"
        return Sniff.Known(if (isTar) FileFormat.TAR_GZ else FileFormat.GZ)
    }

    /** An MP3 without tags starts straight with an audio frame: 11 bits set, and a layer that is not AAC. */
    private fun isMp3Frame(bytes: ByteArray): Boolean {
        if (bytes.size < 2) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val layer = (b1 shr 1) and 0x3
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0 && layer != 0
    }

    /** A raw AAC file (ADTS) starts with 12 bits set and the "layer" bits at zero. */
    private fun isAdtsFrame(bytes: ByteArray): Boolean {
        if (bytes.size < 2) return false
        return (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xF6) == 0xF0
    }

    private fun brand(bytes: ByteArray, offset: Int): String? {
        if (offset + 4 > bytes.size) return null
        return String(CharArray(4) { (bytes[offset + it].toInt() and 0xFF).toChar() })
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return (0 until 4).fold(0) { acc, i -> (acc shl 8) or (bytes[offset + i].toInt() and 0xFF) }
    }

    private fun contains(bytes: ByteArray, value: String, limit: Int = bytes.size): Boolean {
        val needle = value.toByteArray(Charsets.ISO_8859_1)
        val end = minOf(bytes.size, limit) - needle.size
        for (start in 0..end) {
            if (needle.indices.all { bytes[start + it] == needle[it] }) return true
        }
        return false
    }

    private val HEIC_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "hevm", "hevs", "mif1", "msf1")
    private val MP4_BRANDS = setOf("mp41", "mp42", "avc1", "M4V ", "M4VH", "M4VP", "dash", "mmp4", "f4v ", "MSNV")
}
