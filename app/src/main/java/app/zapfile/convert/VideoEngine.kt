package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.createBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.VideoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * Video: any video to MP4 (H.264 picture, AAC sound), Compress Video and Mute Video.
 * Uses Media3 Transformer, which drives the phone's own video chips. When a video is already
 * in the right format, it is just repacked, which is very fast and loses nothing.
 */
@UnstableApi
class VideoEngine : ConversionEngine {
    override val pluginId = "video"

    override fun canRun(tool: Tool): Boolean = when (tool.kind) {
        ToolKind.CONVERT -> (tool.output == FileFormat.MP4) || (tool.id == "video-to-sticker")
        ToolKind.COMPRESS, ToolKind.MUTE -> true
        else -> false
    }

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val input = request.inputs.single()
        if (request.tool.id == "video-to-sticker") {
            val stickerFile = File(workDir, "output.webp")
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, input.uri)
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1000L
                    val timeUs = (durationMs / 2) * 1000L
                    val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.getFrameAtTime(0)
                    ?: throw ConversionException(FailureReason.UNREADABLE)
                    val sticker = toStickerBitmap(frame)
                    if (frame !== sticker) frame.recycle()
                    stickerFile.outputStream().buffered().use { out ->
                        val format = webpFormat(lossless = true)
                        val ok = sticker.compress(format, 100, out)
                        if (!ok) {
                            val lossy = webpFormat(lossless = false)
                            sticker.compress(lossy, 90, out)
                        }
                    }
                    sticker.recycle()
                } catch (e: Exception) {
                    throw (e as? ConversionException ?: ConversionException(FailureReason.UNREADABLE, e))
                } finally {
                    runCatching { retriever.release() }
                }
            }
            onProgress(1f)
            return EngineOutput(stickerFile, FileFormat.WEBP)
        }
        val output = File(workDir, "output.mp4")
        val kind = request.tool.kind

        val plan = if (kind == ToolKind.COMPRESS) compressPlan(context, input, request.options) else null
        val item = EditedMediaItem.Builder(MediaItem.fromUri(input.uri))
            .setRemoveAudio(kind == ToolKind.MUTE)
            .setEffects(Effects(emptyList(), plan?.effects.orEmpty()))
            .build()

        // Transformer must be started and watched from the main thread.
        withContext(Dispatchers.Main) {
            val builder = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
            if (plan != null) {
                val bitrate = VideoMath.bitrateFor(plan.shortSide, request.options.videoQuality)
                builder.setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .build(),
                )
            }
            export(builder, item, output, onProgress)
        }
        return EngineOutput(output, FileFormat.MP4)
    }

/** Compress Video's plan: the picture-size change (if any), and the short side used to pick the bitrate. */
    private class CompressPlan(val effects: List<Presentation>, val shortSide: Int)

    /** Compress Video: a smaller picture size, keeping its shape. No size change if the video is already small enough. */
    private fun compressPlan(context: Context, input: InputFile, options: ConversionOptions): CompressPlan {
        val (width, height) = displaySize(context, input) ?: return CompressPlan(emptyList(), 720)
        val shortSide = minOf(width, height)
        val target = VideoMath.targetHeight(options.videoHeight, shortSide)
        if (target >= shortSide) return CompressPlan(emptyList(), shortSide)
        // Presentation sets the height; for a standing (portrait) video the height is the long side.
        val scale = target.toDouble() / shortSide
        val newHeight = ((height * scale) / 2).roundToInt() * 2 // video sizes must be even
        return CompressPlan(listOf(Presentation.createForHeight(newHeight)), target)
    }

    /** The video's size as it is shown, after turning it the right way round. */
    private fun displaySize(context: Context, input: InputFile): Pair<Int, Int>? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, input.uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) height to width else width to height
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Runs the export, reporting progress twice a second. Cancel stops Transformer straight away. */
    private suspend fun export(builder: Transformer.Builder, item: EditedMediaItem, output: File, onProgress: suspend (Float) -> Unit) =
        coroutineScope {
            var transformer: Transformer? = null
            val watcher = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    delay(500.milliseconds)
                    if (transformer?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                }
            }
            try {
                suspendCancellableCoroutine { continuation ->
                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(ConversionException(reasonFor(exportException), exportException))
                        }
                    }
                    val built = builder.addListener(listener).build()
                    transformer = built
                    // Cancel can arrive on any thread, but Transformer only accepts calls on the main thread.
                    continuation.invokeOnCancellation { mainThread.post { runCatching { built.cancel() } } }
                    built.start(item, output.path)
                }
            } finally {
                watcher.cancel()
            }
        }

    private val mainThread = Handler(Looper.getMainLooper())

    private fun reasonFor(error: ExportException): FailureReason = when (error.errorCode) {
        ExportException.ERROR_CODE_DECODER_INIT_FAILED,
        ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
        ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED,
        -> FailureReason.NOT_SUPPORTED
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
        ExportException.ERROR_CODE_IO_NO_PERMISSION,
        ExportException.ERROR_CODE_IO_UNSPECIFIED,
        -> FailureReason.UNREADABLE
        else -> FailureReason.UNKNOWN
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
        val result = createBitmap(stickerSize, stickerSize)
        result.setHasAlpha(true)
        val canvas = Canvas(result)
        canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)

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
