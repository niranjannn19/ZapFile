package app.zapfile.core

import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.VideoMath
import app.zapfile.core.options.VideoQuality
import app.zapfile.core.options.optionGroups
import app.zapfile.core.options.outputFormatFor
import app.zapfile.core.output.OutputNames
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoFormatsTest {

    private val matrix = ConversionMatrix(AllPlugins)

    @Test
    fun `videos convert to mp4, and compress and mute exist`() {
        for (id in listOf("mov-to-mp4", "mkv-to-mp4", "webm-to-mp4", "3gp-to-mp4", "avi-to-mp4", "video-to-mp4", "compress-video", "mute-video")) {
            assertNotNull("missing $id", matrix.tool(id))
        }
        assertNull("WebM output is not offered", matrix.tool("mp4-to-webm"))
        assertTrue(matrix.tool("mkv-to-mp4")!!.warning!!.contains("Subtitles"))
        assertTrue(matrix.toolsIn(ToolCategory.VIDEO).any { it.id == "mute-video" })
    }

    @Test
    fun `compress video has size and quality choices, and always makes mp4`() {
        val compress = matrix.tool("compress-video")!!
        assertEquals(setOf(OptionGroup.VIDEO_COMPRESSION), compress.optionGroups)
        assertEquals(FileFormat.MP4, compress.outputFormatFor(FileFormat.MKV))
        assertTrue(matrix.tool("mute-video")!!.optionGroups.isEmpty())
        assertEquals("trip-muted.mp4", OutputNames.forTool(matrix.tool("mute-video")!!, "trip.mov", FileFormat.MP4))
    }

    @Test
    fun `bitrates are sensible and never make a video bigger than it is`() {
        assertEquals(8_000_000, VideoMath.bitrateFor(1080, VideoQuality.HIGH))
        assertTrue(VideoMath.bitrateFor(720, VideoQuality.MEDIUM) in 2_000_000..2_500_000)
        assertTrue(VideoMath.bitrateFor(480, VideoQuality.LOW) >= 300_000)
        assertEquals(720, VideoMath.targetHeight(720, 1080))
        assertEquals(480, VideoMath.targetHeight(720, 480)) // already small: keep it
        assertEquals(1080, VideoMath.targetHeight(0, 1080)) // 0 = keep the size
    }

    @Test
    fun `search finds video tools`() {
        val index = SearchIndex(matrix.tools)
        assertEquals("mov-to-mp4", index.search("mov to mp4").first().id)
        assertEquals("mute-video", index.search("mute").first().id)
        assertEquals("mute-video", index.search("silent video").first().id)
        assertTrue(index.search("compress video").first().id == "compress-video")
    }
}
