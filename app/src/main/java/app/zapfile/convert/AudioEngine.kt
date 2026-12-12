package app.zapfile.convert

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.plugins.WritableAudio
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Sound: any sound file (or the sound of any video) to MP3, M4A, WAV, FLAC or Opus.
 * Android's own decoder turns the sound into plain samples, a little at a time, and a "sink"
 * writes them in the new format. The whole file is never held in memory.
 */
class AudioEngine : ConversionEngine {
    override val pluginId = "media"

    override fun canRun(tool: Tool): Boolean = tool.kind == ToolKind.CONVERT && tool.output in WritableAudio

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val format = request.tool.output ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        val output = File(workDir, "output.${format.extensions.first()}")
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(context, request.inputs.single().uri, null)
            } catch (e: IOException) {
                throw ConversionException(FailureReason.UNREADABLE, e)
            }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: throw ConversionException(FailureReason.NO_AUDIO)
            extractor.selectTrack(track)
            val trackFormat = extractor.getTrackFormat(track)
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) trackFormat.getLong(MediaFormat.KEY_DURATION) else 0L

            val decoder = try {
                MediaCodec.createDecoderByType(trackFormat.getString(MediaFormat.KEY_MIME)!!).apply { configure(trackFormat, null, null, 0) }
            } catch (e: Exception) {
                throw ConversionException(FailureReason.AUDIO_NOT_SUPPORTED, e)
            }
            val sink = sinkFor(format, output, request.options.mp3Bitrate)
            try {
                decoder.start()
                decode(extractor, decoder, trackFormat, durationUs, sink, onProgress)
                sink.finish()
            } finally {
                sink.release()
                runCatching { decoder.stop() }
                decoder.release()
            }
        } finally {
            extractor.release()
        }
        if (output.length() == 0L) throw ConversionException(FailureReason.NO_AUDIO)
        return EngineOutput(output, format)
    }

    private fun sinkFor(format: FileFormat, file: File, bitrateKbps: Int): PcmSink = when (format) {
        FileFormat.MP3 -> Mp3Sink(file, bitrateKbps)
        FileFormat.WAV -> WavSink(file)
        FileFormat.M4A -> CodecSink(file, MediaFormat.MIMETYPE_AUDIO_AAC, CodecSink.Container.MP4, bitrateKbps)
        FileFormat.FLAC -> CodecSink(file, MediaFormat.MIMETYPE_AUDIO_FLAC, CodecSink.Container.RAW, bitrateKbps)
        FileFormat.OPUS -> CodecSink(file, MediaFormat.MIMETYPE_AUDIO_OPUS, CodecSink.Container.OGG, bitrateKbps)
        else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
    }

    /** The decode loop: feed the decoder compressed sound, take plain samples out, hand them to the sink. */
    private suspend fun decode(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        inputFormat: MediaFormat,
        durationUs: Long,
        sink: PcmSink,
        onProgress: suspend (Float) -> Unit,
    ) {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var started = false
        var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var floatSamples = false
        var samples = ShortArray(0)
        var lastReported = -1

        while (true) {
            currentCoroutineContext().ensureActive() // stops quickly when Cancel is pressed

            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                if (inIndex >= 0) {
                    val inBuffer = decoder.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(inBuffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }

            val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    // The real sound layout is only known now (for example some AAC doubles its sample rate).
                    val real = decoder.outputFormat
                    channels = real.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    sampleRate = real.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatSamples = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        real.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        real.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                outIndex >= 0 -> {
                    val buffer = decoder.getOutputBuffer(outIndex)!!
                    if (info.size > 0) {
                        val outChannels = minOf(channels, 2)
                        if (!started) {
                            sink.start(sampleRate, outChannels)
                            started = true
                        }
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        val bytesPerSample = if (floatSamples) 4 else 2
                        val frames = info.size / (bytesPerSample * channels)
                        if (samples.size < frames * outChannels) samples = ShortArray(frames * outChannels)
                        downmix(buffer, frames, channels, floatSamples, samples)
                        sink.write(samples, frames)
                    }
                    decoder.releaseOutputBuffer(outIndex, false)

                    if (durationUs > 0) {
                        val percent = (100 * info.presentationTimeUs / durationUs).toInt().coerceIn(0, 99)
                        if (percent != lastReported) {
                            lastReported = percent
                            onProgress(percent / 100f)
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
    }

    /**
     * Turns the decoder's samples into 16-bit samples, 1 or 2 channels, interleaved (L R L R...).
     * Surround sound (more than 2 channels) is mixed down to stereo.
     */
    private fun downmix(buffer: ByteBuffer, frames: Int, channels: Int, float: Boolean, out: ShortArray) {
        fun next(): Int = if (float) (buffer.float * 32767f).toInt().coerceIn(-32768, 32767) else buffer.short.toInt()
        for (i in 0 until frames) {
            when (channels) {
                1 -> out[i] = next().toShort()
                2 -> { out[i * 2] = next().toShort(); out[i * 2 + 1] = next().toShort() }
                else -> {
                    // Surround: first channel left, second right, the rest shared by both.
                    val l = next()
                    val r = next()
                    var shared = 0
                    repeat(channels - 2) { shared += next() }
                    shared /= (channels - 2)
                    out[i * 2] = ((l + shared) / 2).toShort()
                    out[i * 2 + 1] = ((r + shared) / 2).toShort()
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
