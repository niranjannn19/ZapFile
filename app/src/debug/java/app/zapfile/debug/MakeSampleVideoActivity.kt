package app.zapfile.debug

import android.app.Activity
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Bundle
import android.widget.TextView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * DEBUG BUILDS ONLY. Makes "sample-video.mp4" (60 seconds, a changing colour picture and a tune)
 * in the app's own folder, so Video to MP3 can be tested without recording anything.
 * Start it with: adb shell am start -n app.zapfile/.debug.MakeSampleVideoActivity
 */
class MakeSampleVideoActivity : Activity() {

    private class Sample(val data: ByteArray, val timeUs: Long, val flags: Int)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { text = "Making sample video…"; textSize = 20f; setPadding(48, 96, 48, 48) }
        setContentView(status)
        // "--ez silent true" makes a video with no sound, to test the "this video has no sound" message.
        val silent = intent.getBooleanExtra("silent", false)
        // "--ei width 1280 --ei height 720 --es name big.3gp" makes another size or a 3GP file.
        val width = intent.getIntExtra("width", 320)
        val height = intent.getIntExtra("height", 240)
        val name = intent.getStringExtra("name") ?: if (silent) "sample-silent.mp4" else "sample-video.mp4"
        thread {
            val message = runCatching {
                val file = File(getExternalFilesDir(null), name)
                make(file, silent, width, height, threeGp = name.endsWith(".3gp"))
                "Done: ${file.absolutePath} (${file.length()} bytes)"
            }.getOrElse { "Failed: $it" }
            runOnUiThread { status.text = message }
        }
    }

    private fun make(file: File, silent: Boolean, width: Int, height: Int, threeGp: Boolean) {
        // A name ending in .webm makes a WebM video: VP8 picture and Opus sound.
        val webm = file.name.endsWith(".webm")
        val (videoFormat, video) = encodeVideo(width, height, if (webm) MediaFormat.MIMETYPE_VIDEO_VP8 else MediaFormat.MIMETYPE_VIDEO_AVC)
        val sound = if (silent) null else encodeAudio(if (webm) MediaFormat.MIMETYPE_AUDIO_OPUS else MediaFormat.MIMETYPE_AUDIO_AAC)
        val container = when {
            webm -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            threeGp -> MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP
            else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }
        val muxer = MediaMuxer(file.path, container)
        val videoTrack = muxer.addTrack(videoFormat)
        val audioTrack = sound?.let { muxer.addTrack(it.first) } ?: -1
        muxer.start()
        val info = MediaCodec.BufferInfo()
        // Write both tracks in time order, the way real videos are stored.
        val all = video.map { videoTrack to it } + sound?.second.orEmpty().map { audioTrack to it }
        for ((track, sample) in all.sortedBy { it.second.timeUs }) {
            info.set(0, sample.data.size, sample.timeUs, sample.flags)
            muxer.writeSampleData(track, ByteBuffer.wrap(sample.data), info)
        }
        muxer.stop()
        muxer.release()
    }

    /** 5 frames per second of a slowly changing colour. */
    private fun encodeVideo(width: Int, height: Int, mime: String): Pair<MediaFormat, List<Sample>> {
        val fps = 5
        val format = MediaFormat.createVideoFormat(mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 4)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val frames = SECONDS * fps
        var frame = 0
        return drain(codec) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index < 0) return@drain
            if (frame == frames) {
                codec.queueInputBuffer(index, 0, 0, frame * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                frame++
                return@drain
            }
            if (frame > frames) return@drain
            val image = codec.getInputImage(index)!!
            val shade = (frame * 255 / frames)
            for ((plane, value) in image.planes.zip(listOf(80 + shade / 2, shade, 255 - shade))) {
                val buffer = plane.buffer
                while (buffer.hasRemaining()) buffer.put(value.toByte())
            }
            codec.queueInputBuffer(index, 0, width * height * 3 / 2, frame * 1_000_000L / fps, 0)
            frame++
        }
    }

    /** A gentle stereo tune: a different note every second. AAC, 44.1 kHz. */
    private fun encodeAudio(mime: String): Pair<MediaFormat, List<Sample>> {
        val rate = if (mime == MediaFormat.MIMETYPE_AUDIO_OPUS) 48_000 else 44_100
        val format = MediaFormat.createAudioFormat(mime, rate, 2).apply {
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val notes = doubleArrayOf(261.6, 293.7, 329.6, 349.2, 392.0, 440.0, 493.9, 523.3)
        val total = SECONDS.toLong() * rate
        var written = 0L
        var ended = false
        return drain(codec) {
            if (ended) return@drain
            val index = codec.dequeueInputBuffer(10_000)
            if (index < 0) return@drain
            val buffer = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
            val frames = minOf((buffer.capacity() / 4).toLong(), total - written).toInt()
            if (frames <= 0) {
                codec.queueInputBuffer(index, 0, 0, written * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                ended = true
                return@drain
            }
            for (i in 0 until frames) {
                val t = (written + i).toDouble() / rate
                val note = notes[(t.toInt()) % notes.size]
                val value = (sin(2 * PI * note * t) * 8000).toInt().toShort()
                buffer.putShort(value)
                buffer.putShort((value * 0.7).toInt().toShort())
            }
            codec.queueInputBuffer(index, 0, frames * 4, written * 1_000_000 / rate, 0)
            written += frames
        }
    }

    /** Runs an encoder until it signals the end, collecting every compressed piece. */
    private fun drain(codec: MediaCodec, feed: () -> Unit): Pair<MediaFormat, List<Sample>> {
        val samples = mutableListOf<Sample>()
        val info = MediaCodec.BufferInfo()
        var format: MediaFormat? = null
        while (true) {
            feed()
            val index = codec.dequeueOutputBuffer(info, 10_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
            if (index >= 0) {
                val buffer = codec.getOutputBuffer(index)!!
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val data = ByteArray(info.size)
                    buffer.position(info.offset)
                    buffer.get(data)
                    samples += Sample(data, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.stop()
        codec.release()
        return requireNotNull(format) to samples
    }

    private companion object {
        const val SECONDS = 60
    }
}
