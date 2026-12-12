package app.zapfile.core

import app.zapfile.core.audio.Resampler
import app.zapfile.core.audio.WavHeader
import app.zapfile.core.audio.WavWriter
import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.matrix.DeviceSupport
import app.zapfile.core.model.Fidelity
import app.zapfile.core.model.FileFormat
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.optionGroups
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

class AudioFormatsTest {

    private val matrix = ConversionMatrix(AllPlugins)

    @Test
    fun `any sound converts to the sound formats the app can write`() {
        for (id in listOf("wav-to-mp3", "flac-to-m4a", "ogg-to-wav", "amr-to-mp3", "aac-to-flac", "mp3-to-opus", "m4a-to-wav", "mp4-to-m4a", "mov-to-wav")) {
            assertNotNull("missing $id", matrix.tool(id))
        }
        assertNull("the app cannot write OGG Vorbis", matrix.tool("mp3-to-ogg"))
        assertNotNull(matrix.tool("audio-to-mp3"))
        assertNotNull(matrix.tool("video-to-m4a"))
    }

    @Test
    fun `lossless to lossless is perfect, and wav warns about size`() {
        assertEquals(Fidelity.PERFECT, matrix.tool("flac-to-wav")!!.fidelity)
        assertEquals(Fidelity.GOOD, matrix.tool("mp3-to-flac")!!.fidelity)
        assertTrue(matrix.tool("mp3-to-wav")!!.warning!!.contains("10 MB"))
    }

    @Test
    fun `opus output needs android 10 and an encoder`() {
        assertFalse(FileFormat.OPUS in matrix.outputsFor(FileFormat.MP3, sdkInt = 28))
        assertTrue(FileFormat.OPUS in matrix.outputsFor(FileFormat.MP3, sdkInt = 29))
        val noOpus = ConversionMatrix(AllPlugins, object : DeviceSupport {
            override fun canWrite(format: FileFormat) = format != FileFormat.OPUS
        })
        assertNull(noOpus.tool("mp3-to-opus"))
    }

    @Test
    fun `quality choice only for formats that drop detail`() {
        assertEquals(setOf(OptionGroup.MP3_BITRATE), matrix.tool("wav-to-m4a")!!.optionGroups)
        assertEquals(setOf(OptionGroup.MP3_BITRATE), matrix.tool("flac-to-opus")!!.optionGroups)
        assertTrue(matrix.tool("mp3-to-wav")!!.optionGroups.isEmpty())
        assertTrue(matrix.tool("wav-to-flac")!!.optionGroups.isEmpty())
    }

    @Test
    fun `search finds sound tools`() {
        val index = SearchIndex(matrix.tools)
        assertEquals("flac-to-mp3", index.search("flac to mp3").first().id)
        assertEquals("audio-to-mp3", index.search("music to mp3").first().id)
        assertEquals("video-to-mp3", index.search("video to mp3").first().id)
        assertTrue(index.search("voice to mp3").any { it.id == "amr-to-mp3" })
    }

    @Test
    fun `an mp4 with only sound is treated as m4a when its type or name says so`() {
        val mp42 = byteArrayOf(0, 0, 0, 0x18) + "ftypmp42".toByteArray() + ByteArray(4) + "isommp42".toByteArray()
        assertEquals(FileFormat.MP4, FormatDetector.detect(mp42, "video/mp4", "clip.mp4"))
        assertEquals(FileFormat.M4A, FormatDetector.detect(mp42, "audio/mp4", "song.mp4"))
        assertEquals(FileFormat.M4A, FormatDetector.detect(mp42, null, "song.m4a"))
    }

    @Test
    fun `wav header is correct`() {
        val header = WavHeader.build(sampleRate = 44_100, channels = 2, dataSize = 1000)
        assertEquals("RIFF", String(header, 0, 4))
        assertEquals("WAVE", String(header, 8, 4))
        assertEquals(1036, (0 until 4).sumOf { (header[4 + it].toInt() and 0xFF) shl (8 * it) })
        assertEquals(176_400, (0 until 4).sumOf { (header[28 + it].toInt() and 0xFF) shl (8 * it) }) // bytes per second
        assertEquals(FileFormat.WAV, FormatDetector.detect(header, null, null))
    }

    @Test
    fun `wav writer fills in the size at the end`() {
        val file = File.createTempFile("test", ".wav")
        try {
            RandomAccessFile(file, "rw").use { raf ->
                val writer = WavWriter(raf, 8000, 1)
                writer.write(shortArrayOf(1, -1, 300, -300), 4)
                writer.write(shortArrayOf(5, 6), 2)
                writer.finish()
            }
            val bytes = file.readBytes()
            assertEquals(44 + 12, bytes.size)
            assertEquals(12, (0 until 4).sumOf { (bytes[40 + it].toInt() and 0xFF) shl (8 * it) })
            assertEquals(300, (bytes[48].toInt() and 0xFF) or (bytes[49].toInt() shl 8))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `resampling keeps the length and the shape of the sound`() {
        val resampler = Resampler(fromRate = 44_100, toRate = 48_000, channels = 1)
        // One second of a slow wave, fed in uneven chunks like a real decoder would.
        val wave = ShortArray(44_100) { (kotlin.math.sin(it / 44_100.0 * 2 * Math.PI * 5) * 10_000).toInt().toShort() }
        var produced = 0
        var offset = 0
        val output = ArrayList<Short>()
        for (chunk in listOf(1000, 7000, 22050, 14050)) {
            val out = resampler.process(wave.copyOfRange(offset, offset + chunk), chunk)
            produced += out.size
            out.forEach { output += it }
            offset += chunk
        }
        assertTrue("about 48000 samples, got $produced", abs(produced - 48_000) < 10)
        // The middle of the output matches the wave at the same moment in time.
        val t = 24_000
        val expected = kotlin.math.sin(t / 48_000.0 * 2 * Math.PI * 5) * 10_000
        assertTrue(abs(output[t] - expected) < 50)
        assertFalse(Resampler(48_000, 48_000, 2).isNeeded)
    }
}
