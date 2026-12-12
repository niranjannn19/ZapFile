package app.zapfile.core

import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.model.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatDetectorTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    /** Builds the start of an MP4-style file: a box size, "ftyp", a major brand, a version and more brands. */
    private fun ftyp(major: String, vararg compatible: String): ByteArray {
        val size = 16 + 4 * compatible.size
        return bytes(0, 0, 0, size) + ascii("ftyp$major") + bytes(0, 0, 0, 0) + ascii(compatible.joinToString(""))
    }

    private fun detect(header: ByteArray) = FormatDetector.detect(header, mimeType = null, fileName = null)

    @Test
    fun `pictures are recognised from their first bytes`() {
        assertEquals(FileFormat.JPG, detect(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10)))
        assertEquals(FileFormat.PNG, detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)))
        assertEquals(FileFormat.HEIC, detect(ftyp("heic", "mif1", "heic")))
        assertEquals(FileFormat.HEIC, detect(ftyp("mif1", "mif1", "heic")))
    }

    @Test
    fun `avif and gif are recognised even when named wrongly`() {
        assertEquals(FileFormat.AVIF, detect(ftyp("avif", "mif1", "miaf")))
        assertEquals(FileFormat.GIF, FormatDetector.detect(ascii("GIF89a....."), "image/jpeg", "really-a-gif.jpg"))
    }

    @Test
    fun `pdf is found even after a little junk`() {
        assertEquals(FileFormat.PDF, detect(ascii("%PDF-1.7\n")))
        assertEquals(FileFormat.PDF, detect(ascii("\r\n  %PDF-1.4")))
    }

    @Test
    fun `videos and audio are recognised`() {
        assertEquals(FileFormat.MP4, detect(ftyp("isom", "isom", "iso2", "avc1", "mp41")))
        assertEquals(FileFormat.MP4, detect(ftyp("mp42", "mp42", "isom")))
        assertEquals(FileFormat.MOV, detect(ftyp("qt  ", "qt  ")))
        assertEquals(FileFormat.THREE_GP, detect(ftyp("3gp4", "isom", "3gp4")))
        assertEquals(FileFormat.M4A, detect(ftyp("M4A ", "M4A ", "mp42", "isom")))
        assertEquals(FileFormat.WEBM, detect(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x9F, 0x42, 0x82, 0x84) + ascii("webm")))
        assertEquals(FileFormat.MKV, detect(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x9F, 0x42, 0x82, 0x88) + ascii("matroska")))
        assertEquals(FileFormat.AVI, detect(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("AVI LIST")))
        assertEquals(FileFormat.WEBP, detect(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("WEBPVP8 ")))
        assertEquals(FileFormat.WAV, detect(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("WAVEfmt ")))
        assertEquals(FileFormat.FLAC, detect(ascii("fLaC") + bytes(0, 0, 0, 34)))
        assertEquals(FileFormat.AMR, detect(ascii("#!AMR\n")))
        assertEquals(FileFormat.OPUS, detect(ascii("OggS") + ByteArray(24) + ascii("OpusHead")))
        assertEquals(FileFormat.OGG, detect(ascii("OggS") + ByteArray(24) + bytes(1) + ascii("vorbis")))
        assertEquals(FileFormat.MP3, detect(ascii("ID3") + bytes(4, 0, 0)))
        assertEquals(FileFormat.MP3, detect(bytes(0xFF, 0xFB, 0x90, 0x64)))
        assertEquals(FileFormat.AAC, FormatDetector.detect(bytes(0xFF, 0xF1, 0x50, 0x80), null, null)) // AAC, not MP3
    }

    @Test
    fun `word files are zips with a word folder`() {
        val zipStart = ascii("PK") + bytes(0x03, 0x04)
        assertEquals(FileFormat.DOCX, detect(zipStart + ascii("....[Content_Types].xml....word/document.xml")))
        assertEquals(FileFormat.XLSX, FormatDetector.detect(zipStart + ascii("....xl/workbook.xml"), null, "sheet.docx"))
        assertEquals(FileFormat.ZIP, FormatDetector.detect(zipStart + ascii("....photos/a.jpg"), null, "archive.docx"))
        // Only the content list was seen: the name decides.
        assertEquals(FileFormat.DOCX, FormatDetector.detect(zipStart + ascii("[Content_Types].xml"), null, "letter.docx"))
    }

    @Test
    fun `when the bytes say nothing, the type and then the name are used`() {
        val nothing = ascii("hello there")
        assertEquals(FileFormat.PNG, FormatDetector.detect(nothing, "image/png", "x.jpg"))
        assertEquals(FileFormat.JPG, FormatDetector.detect(nothing, null, "holiday.JPEG"))
        assertEquals(FileFormat.HEIC, FormatDetector.detect(null, null, "IMG_0001.heic"))
        assertNull(FormatDetector.detect(nothing, "application/octet-stream", "notes.xyz"))
        assertEquals(FileFormat.TXT, FormatDetector.detect(nothing, null, "notes.txt"))
        assertNull(FormatDetector.detect(nothing, null, "no-ending"))
        assertNull(FormatDetector.detect(ByteArray(0), null, null))
    }

    @Test
    fun `a renamed file is judged by its content`() {
        val png = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(FileFormat.PNG, FormatDetector.detect(png, "image/jpeg", "photo.jpg"))
    }

    @Test
    fun `tiny or broken headers do not crash`() {
        assertNull(detect(bytes(0xFF)))
        assertNull(detect(bytes(0, 0, 0, 8) + ascii("ftyp")))
        assertNull(detect(bytes(0, 0, 0, 0x7F) + ascii("ftypzzzz")))
    }
}
