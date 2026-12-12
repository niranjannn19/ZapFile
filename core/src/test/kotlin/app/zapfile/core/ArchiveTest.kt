package app.zapfile.core

import app.zapfile.core.archive.ArchiveSafety
import app.zapfile.core.archive.EntryNames
import app.zapfile.core.archive.ExtractionBudget
import app.zapfile.core.archive.UnsafeArchiveException
import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.options.takesManyFiles
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class ArchiveTest {

    private val matrix = ConversionMatrix(AllPlugins)

    @Test
    fun `archive tools exist and take any file`() {
        val zip = matrix.tool("create-zip")!!
        assertTrue(zip.anyFile)
        assertTrue(zip.takesManyFiles)
        assertTrue(matrix.accepts(zip, FileFormat.MP3))
        assertTrue(matrix.accepts(zip, FileFormat.PDF))
        assertNotNull(matrix.tool("create-tar-gz"))
        val extract = matrix.tool("extract-archive")!!
        assertEquals(setOf(FileFormat.ZIP, FileFormat.SEVEN_Z, FileFormat.TAR, FileFormat.TAR_GZ, FileFormat.GZ), extract.inputs)
        assertTrue(matrix.toolsIn(ToolCategory.ARCHIVES).isNotEmpty())
        assertTrue(matrix.toolsFor(FileFormat.SEVEN_Z).any { it.id == "extract-archive" })
    }

    @Test
    fun `archives are recognised from their first bytes`() {
        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        assertEquals(FileFormat.SEVEN_Z, FormatDetector.detect(bytes(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C, 0, 4), null, null))
        val tar = ByteArray(512).also { "ustar".toByteArray().copyInto(it, 257) }
        assertEquals(FileFormat.TAR, FormatDetector.detect(tar, null, null))
        assertEquals(FileFormat.TAR_GZ, FormatDetector.detect(gzip(tar), null, null))
        assertEquals(FileFormat.GZ, FormatDetector.detect(gzip("just some text".toByteArray()), null, null))
        assertEquals(FileFormat.ZIP, FormatDetector.detect("PK".toByteArray() + bytes(3, 4) + "notes.txt".toByteArray(), null, null))
        assertNull("RAR is not supported", FormatDetector.detect("Rar!".toByteArray() + bytes(0x1A, 7, 0), null, "x.rar"))
        assertEquals(FileFormat.TAR_GZ, FormatDetector.detect(null, null, "backup.tar.gz"))
        assertEquals(FileFormat.TAR_GZ, FormatDetector.detect(null, null, "backup.tgz"))
    }

    private fun gzip(data: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    @Test
    fun `names that climb out of the folder are refused`() {
        assertEquals(listOf("photos", "2024", "a.jpg"), ArchiveSafety.safePath("photos/2024/a.jpg"))
        assertEquals(listOf("docs", "b.txt"), ArchiveSafety.safePath("\\docs\\b.txt"))
        assertEquals(listOf("etc", "passwd"), ArchiveSafety.safePath("/etc/passwd")) // made relative, stays inside
        assertEquals(listOf("x.txt"), ArchiveSafety.safePath("C:/x.txt"))
        assertNull(ArchiveSafety.safePath("../../evil.sh"))
        assertNull(ArchiveSafety.safePath("good/../../evil.sh"))
        assertNull(ArchiveSafety.safePath("..\\evil.sh"))
        assertNull(ArchiveSafety.safePath("./"))
        assertEquals(listOf("a_b.txt"), ArchiveSafety.safePath("a:b.txt"))
    }

    @Test
    fun `zip bombs are stopped`() {
        // A 1 MB archive may unpack to 50 MB happily...
        val normal = ExtractionBudget(archiveBytes = 1_000_000)
        normal.countBytes(50_000_000)
        // ...but not to 2 GB (over the floor and over 100 times its size).
        val bomb = ExtractionBudget(archiveBytes = 1_000_000)
        assertThrows(UnsafeArchiveException::class.java) { bomb.countBytes(2_000_000_000) }
        // A big honest archive (5 GB of video) is fine, under the 8 GB limit.
        ExtractionBudget(archiveBytes = 4_000_000_000).countBytes(5_000_000_000)
        val many = ExtractionBudget(archiveBytes = 100, maxEntries = 3)
        repeat(3) { many.countEntry() }
        assertThrows(UnsafeArchiveException::class.java) { many.countEntry() }
    }

    @Test
    fun `files packed together get different names`() {
        val names = EntryNames()
        assertEquals("photo.jpg", names.next("photo.jpg"))
        assertEquals("photo (1).jpg", names.next("photo.jpg"))
        assertEquals("PHOTO (2).jpg", names.next("PHOTO.jpg")) // same name apart from capitals still clashes
        assertEquals("notes", names.next("notes"))
        assertEquals("file", names.next("../evil.sh")) // unsafe names get a plain one
    }

    @Test
    fun `search finds archive tools`() {
        val index = SearchIndex(matrix.tools)
        assertEquals("extract-archive", index.search("unzip").first().id)
        assertTrue(index.search("extract").take(2).any { it.id == "extract-archive" })
        assertEquals("extract-archive", index.search("extract zip").first().id)
        assertTrue(index.search("zip").take(3).any { it.id == "create-zip" })
        assertTrue(index.search("7z").any { it.id == "extract-archive" })
    }
}
