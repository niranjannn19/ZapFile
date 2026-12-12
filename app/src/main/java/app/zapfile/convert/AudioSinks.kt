package app.zapfile.convert

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import app.zapfile.core.audio.Resampler
import app.zapfile.core.audio.WavWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteOrder

/** Something that takes plain sound samples and writes them in a file format. */
interface PcmSink {
    /** Called once, before the first samples, with the real sample rate and 1 or 2 channels. */
    fun start(sampleRate: Int, channels: Int)

    /** [frames] frames of interleaved 16-bit samples. */
    fun write(samples: ShortArray, frames: Int)

    /** Writes whatever is still waiting. Only called when everything went well. */
    fun finish()

    /** Always called at the end, also after an error or Cancel. */
    fun release()
}

/** MP3, with the pure-Java LAME encoder. */
class Mp3Sink(private val file: File, private val bitrateKbps: Int) : PcmSink {
    private var out: OutputStream? = null
    private var encoder: Mp3Encoder? = null
    private var channels = 2
    private var left = IntArray(0)
    private var right = IntArray(0)

    override fun start(sampleRate: Int, channels: Int) {
        this.channels = channels
        val stream = file.outputStream().buffered()
        out = stream
        encoder = Mp3Encoder(sampleRate, channels, bitrateKbps, stream)
    }

    override fun write(samples: ShortArray, frames: Int) {
        if (left.size < frames) { left = IntArray(frames); right = IntArray(frames) }
        for (i in 0 until frames) {
            left[i] = samples[i * channels].toInt()
            right[i] = if (channels == 2) samples[i * 2 + 1].toInt() else left[i]
        }
        encoder?.encode(left, right, frames)
    }

    override fun finish() {
        encoder?.finish()
    }

    override fun release() {
        runCatching { out?.close() }
    }
}

/** WAV: plain samples with a small header. */
class WavSink(private val file: File) : PcmSink {
    private var raf: RandomAccessFile? = null
    private var writer: WavWriter? = null

    override fun start(sampleRate: Int, channels: Int) {
        val handle = RandomAccessFile(file, "rw")
        raf = handle
        writer = WavWriter(handle, sampleRate, channels)
    }

    override fun write(samples: ShortArray, frames: Int) {
        writer?.write(samples, frames)
    }

    override fun finish() {
        writer?.finish()
    }

    override fun release() {
        runCatching { raf?.close() }
    }
}

/**
 * M4A (AAC), FLAC and Opus, with the encoders built into Android.
 * AAC goes into an MP4 file, Opus into an OGG file, and FLAC is written as a plain FLAC stream.
 */
class CodecSink(
    private val file: File,
    private val mime: String,
    private val container: Container,
    private val bitrateKbps: Int,
) : PcmSink {

    enum class Container { MP4, OGG, RAW }

    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var raw: FileOutputStream? = null
    private var track = -1
    private var muxerStarted = false
    private var resampler: Resampler? = null
    private var channels = 2
    private var rate = 44_100
    private var framesQueued = 0L
    private val info = MediaCodec.BufferInfo()

    override fun start(sampleRate: Int, channels: Int) {
        this.channels = channels
        // Opus only works at 48,000 samples a second; AAC encoders handle up to 48,000.
        rate = when {
            mime == MediaFormat.MIMETYPE_AUDIO_OPUS -> 48_000
            mime == MediaFormat.MIMETYPE_AUDIO_AAC && sampleRate > 48_000 -> 48_000
            else -> sampleRate
        }
        if (rate != sampleRate) resampler = Resampler(sampleRate, rate, channels)

        val format = MediaFormat.createAudioFormat(mime, rate, channels).apply {
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK_FRAMES * 2 * 2)
            when (mime) {
                MediaFormat.MIMETYPE_AUDIO_AAC -> {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, minOf(bitrateKbps, 256) * 1000)
                }
                MediaFormat.MIMETYPE_AUDIO_OPUS -> setInteger(MediaFormat.KEY_BIT_RATE, minOf(bitrateKbps, 256) * 1000)
                MediaFormat.MIMETYPE_AUDIO_FLAC -> setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            }
        }
        val encoder = try {
            MediaCodec.createEncoderByType(mime).apply { configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
        } catch (e: Exception) {
            throw ConversionException(FailureReason.NOT_SUPPORTED, e)
        }
        codec = encoder
        encoder.start()
        when (container) {
            Container.MP4 -> muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            Container.OGG -> muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
            Container.RAW -> raw = FileOutputStream(file)
        }
    }

    override fun write(samples: ShortArray, frames: Int) {
        val pcm = resampler?.process(samples, frames) ?: samples
        val total = if (resampler != null) pcm.size / channels else frames
        var done = 0
        while (done < total) {
            val encoder = codec ?: return
            val index = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (index >= 0) {
                val buffer = encoder.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
                buffer.clear()
                val count = minOf(total - done, buffer.capacity() / (2 * channels), CHUNK_FRAMES)
                buffer.asShortBuffer().put(pcm, done * channels, count * channels)
                encoder.queueInputBuffer(index, 0, count * 2 * channels, framesQueued * 1_000_000 / rate, 0)
                framesQueued += count
                done += count
            }
            drain(endOfStream = false)
        }
    }

    override fun finish() {
        val encoder = codec ?: return
        // Tell the encoder the sound has ended, then collect everything it still has.
        while (true) {
            val index = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (index >= 0) {
                encoder.queueInputBuffer(index, 0, 0, framesQueued * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(endOfStream = false)
        }
        drain(endOfStream = true)
        if (muxerStarted) muxer?.stop()
    }

    /** Takes the encoder's finished pieces and writes them to the file. */
    private fun drain(endOfStream: Boolean) {
        val encoder = codec ?: return
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US * 10 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> muxer?.let {
                    track = it.addTrack(encoder.outputFormat)
                    it.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = encoder.getOutputBuffer(index)!!
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        when {
                            raw != null -> {
                                // A FLAC stream is its header ("fLaC" + stream info) followed by the frames.
                                val bytes = ByteArray(info.size)
                                buffer.get(bytes)
                                raw?.write(bytes)
                            }
                            !isConfig && muxerStarted -> muxer?.writeSampleData(track, buffer, info)
                        }
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    override fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { muxer?.release() }
        runCatching { raw?.close() }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val CHUNK_FRAMES = 4096
    }
}
