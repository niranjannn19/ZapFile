package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import app.zapfile.core.gif.GifException
import app.zapfile.core.gif.GifReader
import app.zapfile.core.gif.GifWriter
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.options.GifMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.math.roundToInt

/**
 * Video to GIF (frames taken with Android's video frame reader, GIF made by our own encoder in core)
 * and GIF to MP4 (frames from our GIF reader, H.264 made by the phone's video chip).
 */
class GifEngine : ConversionEngine {
    override val pluginId = "gif"

    override fun canRun(tool: Tool): Boolean = tool.kind == ToolKind.CONVERT && (tool.output == FileFormat.GIF || tool.output == FileFormat.MP4 || tool.id == "gif-to-sticker")

    override suspend fun run(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput =
        when {
            request.tool.output == FileFormat.GIF -> videoToGif(context, request, workDir, onProgress)
            request.tool.id == "gif-to-sticker" -> gifToSticker(context, request.inputs.single(), workDir, onProgress)
            else -> gifToMp4(context, request.inputs.single(), workDir, onProgress)
        }

    // ---------- Video to GIF ----------

    private suspend fun videoToGif(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val options = request.options
        val retriever = MediaMetadataRetriever()
        try {
            try {
                retriever.setDataSource(context, request.inputs.single().uri)
            } catch (e: Exception) {
                throw ConversionException(FailureReason.UNREADABLE, e)
            }
            fun meta(key: Int) = retriever.extractMetadata(key)?.toLongOrNull()
            val durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION) ?: throw ConversionException(FailureReason.UNREADABLE)
            var videoW = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: throw ConversionException(FailureReason.UNREADABLE)
            var videoH = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: throw ConversionException(FailureReason.UNREADABLE)
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            if (rotation == 90 || rotation == 270) videoW = videoH.also { videoH = videoW }

            val (start, length) = GifMath.clip(options.gifStartSeconds, options.gifLengthSeconds, durationMs / 1000.0)
            val fps = options.gifFps.coerceIn(1, 30)
            val width = minOf(options.gifWidth, videoW).coerceAtLeast(16)
            val height = (width.toDouble() * videoH / videoW).roundToInt().coerceAtLeast(16)
            val times = GifMath.frameTimesMs(start, length, fps)
            val delays = GifMath.delaysCs(times.size, fps)
            onProgress(0.03f)

            val output = File(workDir, "output.gif")
            val pixels = IntArray(width * height)
            var previous: Bitmap? = null
            output.outputStream().buffered(256 * 1024).use { out ->
                val writer = GifWriter(out, width, height, options.gifLoop)
                times.forEachIndexed { i, ms ->
                    currentCoroutineContext().ensureActive()
                    val frame = frameAt(retriever, ms * 1000, width, height) ?: previous ?: throw ConversionException(FailureReason.UNREADABLE)
                    frame.getPixels(pixels, 0, width, 0, 0, width, height)
                    if (previous !== frame) previous?.recycle()
                    previous = frame
                    writer.addFrame(pixels, delays[i], options.gifDither)
                    onProgress(0.03f + 0.95f * (i + 1) / times.size)
                }
                writer.finish()
            }
            previous?.recycle()
            return EngineOutput(output, FileFormat.GIF)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** One video frame at exactly this time, scaled to [width] x [height]. */
    private fun frameAt(retriever: MediaMetadataRetriever, timeUs: Long, width: Int, height: Int): Bitmap? {
        val raw = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, width, height)
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "No frame at $timeUs", e)
            null
        } ?: return null
        if (raw.width == width && raw.height == height && raw.config == Bitmap.Config.ARGB_8888) return raw
        val sized = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(sized).drawBitmap(raw, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        raw.recycle()
        return sized
    }

    // ---------- GIF to MP4 ----------

    private suspend fun gifToMp4(context: Context, input: InputFile, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        if (input.size > MAX_GIF_BYTES) throw ConversionException(FailureReason.TOO_BIG)
        val bytes = context.contentResolver.openInputStream(input.uri)?.use { it.readBytes() } ?: throw ConversionException(FailureReason.UNREADABLE)
        if (bytes.size < 10) throw ConversionException(FailureReason.UNREADABLE)
        val gifW = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
        val gifH = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
        if (gifW !in 1..GifReader.MAX_SIDE || gifH !in 1..GifReader.MAX_SIDE) throw ConversionException(FailureReason.TOO_BIG)

        // Video chips want even sizes, and some refuse very small ones: grow tiny GIFs, shrink huge ones.
        val grow = maxOf(1.0, MIN_SIDE.toDouble() / minOf(gifW, gifH))
        val shrink = minOf(1.0, MAX_SIDE.toDouble() / maxOf(gifW * grow, gifH * grow))
        val outW = ((gifW * grow * shrink).roundToInt() / 2 * 2).coerceAtLeast(2)
        val outH = ((gifH * grow * shrink).roundToInt() / 2 * 2).coerceAtLeast(2)

        val output = File(workDir, "output.mp4")
        val job = currentCoroutineContext()[Job]
        val encoder = Mp4Writer(output, outW, outH)
        val frameBitmap = Bitmap.createBitmap(gifW, gifH, Bitmap.Config.ARGB_8888)
        val scaled = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scaled)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val target = Rect(0, 0, outW, outH)
        val argb = IntArray(outW * outH)
        try {
            var timeMs = 0L
            try {
                GifReader.read(bytes.inputStream()) { pixels, delayMs ->
                    if (job?.isActive == false) throw CancellationException("Cancelled")
                    frameBitmap.setPixels(pixels, 0, gifW, 0, 0, gifW, gifH)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(frameBitmap, null, target, paint)
                    scaled.getPixels(argb, 0, outW, 0, 0, outW, outH)
                    encoder.addFrame(argb, timeMs * 1000)
                    timeMs += delayMs
                }
            } catch (e: GifException) {
                throw ConversionException(FailureReason.UNREADABLE, e)
            }
            // Show the last picture for its full time too.
            encoder.addFrame(argb, timeMs * 1000)
            encoder.finish()
            onProgress(0.98f)
        } catch (e: Throwable) {
            encoder.abandon()
            throw e
        } finally {
            frameBitmap.recycle()
            scaled.recycle()
        }
        return EngineOutput(output, FileFormat.MP4)
    }

    /**
     * Encodes pictures into an H.264 MP4 with the phone's video encoder.
     * Pictures go in as YUV 4:2:0, converted here from ARGB, each with its own time, so GIF timing is kept.
     */
    private class Mp4Writer(file: File, private val width: Int, private val height: Int) {
        private val codec: MediaCodec = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        } catch (e: Exception) {
            throw ConversionException(FailureReason.NOT_SUPPORTED, e)
        }
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private var track = -1
        private var started = false
        private val info = MediaCodec.BufferInfo()
        private var lastTimeUs = -1L

        init {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 4).coerceIn(500_000, 8_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                muxer.release()
                throw ConversionException(FailureReason.NOT_SUPPORTED, e)
            }
        }

        fun addFrame(argb: IntArray, timeUs: Long) {
            // Timestamps must always go up.
            val time = if (timeUs <= lastTimeUs) lastTimeUs + 1000 else timeUs
            lastTimeUs = time
            while (true) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val image = codec.getInputImage(index) ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
                    fillYuv(image, argb)
                    codec.queueInputBuffer(index, 0, width * height * 3 / 2, time, 0)
                    break
                }
                drain(false)
            }
            drain(false)
        }

        fun finish() {
            while (true) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, lastTimeUs + 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drain(false)
            }
            drain(true)
            codec.stop()
            codec.release()
            if (started) muxer.stop()
            muxer.release()
        }

        fun abandon() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { if (started) muxer.stop() }
            runCatching { muxer.release() }
        }

        private fun drain(untilEnd: Boolean) {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (untilEnd) TIMEOUT_US else 0)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEnd) return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 && started && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        /** ARGB to YUV 4:2:0 (BT.601, limited range), written through the plane strides the chip asks for. */
        private fun fillYuv(image: android.media.Image, argb: IntArray) {
            val planes = image.planes
            val y = planes[0]
            val u = planes[1]
            val v = planes[2]
            val yBuf = y.buffer
            val uBuf = u.buffer
            val vBuf = v.buffer
            for (row in 0 until height) {
                val yRow = row * y.rowStride
                for (col in 0 until width) {
                    val p = argb[row * width + col]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    yBuf.put(yRow + col * y.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
                }
            }
            for (row in 0 until height / 2) {
                for (col in 0 until width / 2) {
                    // Average the 2 x 2 block for the colour.
                    var r = 0; var g = 0; var b = 0
                    for (dy in 0..1) for (dx in 0..1) {
                        val p = argb[(row * 2 + dy) * width + col * 2 + dx]
                        r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                    }
                    r /= 4; g /= 4; b /= 4
                    val cb = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val cr = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uBuf.put(row * u.rowStride + col * u.pixelStride, cb.coerceIn(0, 255).toByte())
                    vBuf.put(row * v.rowStride + col * v.pixelStride, cr.coerceIn(0, 255).toByte())
                }
            }
        }

        companion object {
            const val TIMEOUT_US = 10_000L
        }
    }

    private companion object {
        const val LOG_TAG = "ZapFile"
        const val MAX_GIF_BYTES = 100L * 1024 * 1024
        const val MIN_SIDE = 128
        const val MAX_SIDE = 1920
    }

    private suspend fun gifToSticker(context: Context, input: InputFile, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        if (input.size > MAX_GIF_BYTES) throw ConversionException(FailureReason.TOO_BIG)
        val bytes = context.contentResolver.openInputStream(input.uri)?.use { it.readBytes() } ?: throw ConversionException(FailureReason.UNREADABLE)
        if (bytes.size < 10) throw ConversionException(FailureReason.UNREADABLE)
        val gifW = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
        val gifH = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
        val output = File(workDir, "output.webp")
        val frameBitmap = Bitmap.createBitmap(gifW, gifH, Bitmap.Config.ARGB_8888)
        var extracted: Bitmap? = null
        try {
            GifReader.read(bytes.inputStream()) { pixels, _ ->
                if (extracted == null) {
                    frameBitmap.setPixels(pixels, 0, gifW, 0, 0, gifW, gifH)
                    extracted = frameBitmap.copy(Bitmap.Config.ARGB_8888, false)
                }
            }
        } catch (e: GifException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        } finally {
            frameBitmap.recycle()
        }
        val frame = extracted ?: throw ConversionException(FailureReason.UNREADABLE)
        val sticker = toStickerBitmap(frame)
        if (frame !== sticker) frame.recycle()
        output.outputStream().buffered().use { out ->
            val format = webpFormat(true)
            val ok = sticker.compress(format, 100, out)
            if (!ok) {
                val lossy = webpFormat(false)
                sticker.compress(lossy, 90, out)
            }
        }
        sticker.recycle()
        onProgress(1f)
        return EngineOutput(output, FileFormat.WEBP)
    }

    private fun webpFormat(lossless: Boolean): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    private fun toStickerBitmap(source: Bitmap): Bitmap {
        val stickerSize = 512
        val result = Bitmap.createBitmap(stickerSize, stickerSize, Bitmap.Config.ARGB_8888)
        result.setHasAlpha(true)
        val canvas = Canvas(result)
        canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)

        val srcW = source.width.toFloat()
        val srcH = source.height.toFloat()
        val scale = minOf(stickerSize / srcW, stickerSize / srcH)
        val targetW = (srcW * scale).toInt()
        val targetH = (srcH * scale).toInt()
        val left = (stickerSize - targetW) / 2f
        val top = (stickerSize - targetH) / 2f

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(source, null, RectF(left, top, left + targetW, top + targetH), paint)
        return result
    }
}
