package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.caverock.androidsvg.SVG
import android.graphics.Matrix
import android.os.Build
import androidx.heifwriter.HeifWriter
import app.zapfile.core.image.BmpWriter
import app.zapfile.core.image.UpscaleMath
import app.zapfile.core.image.Upscaler
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.ImageMath
import app.zapfile.core.options.PixelSize
import app.zapfile.core.options.outputFormatFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pictures: change format (JPG, PNG, WebP, BMP, HEIC), Compress Image, Resize Image, Rotate or Flip,
 * and Enlarge Picture.
 * Reads JPG, PNG, HEIC, WebP, BMP, GIF (first frame) and AVIF with the picture tools built into Android.
 */
class ImageEngine : ConversionEngine {
    override val pluginId = "image"

    override fun canRun(tool: Tool): Boolean = when (tool.kind) {
        ToolKind.CONVERT -> tool.output?.family == FormatFamily.IMAGE || tool.id == "image-to-sticker"
        ToolKind.COMPRESS, ToolKind.RESIZE, ToolKind.ROTATE, ToolKind.UPSCALE -> true
        ToolKind.MERGE, ToolKind.MUTE, ToolKind.ARCHIVE, ToolKind.EXTRACT, ToolKind.PAGES -> false
    }

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val tool = request.tool
        val options = request.options
        val input = request.inputs.single()
        val inputFormat = input.format ?: throw ConversionException(FailureReason.UNREADABLE)
        val budget = BitmapLoader.pixelBudget()
        onProgress(0.05f)
        if (tool.id == "image-to-sticker") {
            val bitmap = BitmapLoader.load(context, input.uri) { width, height ->
                ImageMath.sampleSizeForPixels(width, height, budget)
            }
            onProgress(0.5f)
            val sticker = toStickerBitmap(bitmap)
            if (bitmap !== sticker) bitmap.recycle()
            onProgress(0.8f)
            val output = File(workDir, "output.webp")
            output.outputStream().buffered().use { out ->
                val format = webpFormat(true)
                val ok = sticker.compress(format, 100, out)
                if (!ok) {
                    val lossy = webpFormat(false)
                    sticker.compress(lossy, 90, out)
                }
            }
            sticker.recycle()
            onProgress(0.98f)
            return EngineOutput(output, FileFormat.WEBP)
        }
        val outputFormat = tool.outputFormatFor(inputFormat)
        if (tool.kind == ToolKind.UPSCALE) return upscale(context, input, outputFormat, options, workDir, onProgress)
        if (inputFormat == FileFormat.SVG) return svg(context, input, outputFormat, options, workDir)

        // 1. Load the picture, already a bit smaller if we will shrink it anyway.
        var original = PixelSize(0, 0)
        var bitmap = BitmapLoader.load(context, input.uri) { width, height ->
            original = PixelSize(width, height)
            val forMemory = ImageMath.sampleSizeForPixels(width, height, budget)
            val forTarget = when (tool.kind) {
                ToolKind.COMPRESS -> ImageMath.sampleSizeForLongestSide(width, height, options.imageCompression.maxLongestSide)
                ToolKind.RESIZE -> ImageMath.sampleSizeForLongestSide(
                    width, height, ImageMath.resizeTarget(PixelSize(width, height), options, budget).longest,
                )
                else -> 1
            }
            maxOf(forMemory, forTarget)
        }
        onProgress(0.5f)

        // 2. Make it the size (and the way round) it should be.
        val loaded = PixelSize(bitmap.width, bitmap.height)
        val target = when (tool.kind) {
            ToolKind.COMPRESS -> ImageMath.fitWithin(loaded, options.imageCompression.maxLongestSide)
            ToolKind.RESIZE -> {
                // The photo may have been turned while loading, so swap width and height if needed.
                val turned = (loaded.width > loaded.height) != (original.width > original.height)
                val upright = if (turned) PixelSize(original.height, original.width) else original
                ImageMath.resizeTarget(upright, options, budget)
            }
            else -> loaded
        }
        bitmap = BitmapLoader.scaleTo(bitmap, target)
        if (tool.kind == ToolKind.ROTATE) bitmap = rotateAndFlip(bitmap, options)
        onProgress(0.7f)

        // 3. Save it in the new format.
        val quality = when (tool.kind) {
            ToolKind.COMPRESS -> options.imageCompression.jpgQuality
            ToolKind.RESIZE, ToolKind.ROTATE -> 92
            else -> options.jpgQuality
        }
        val output = File(workDir, "output.${outputFormat.extensions.first()}")
        try {
            write(bitmap, outputFormat, quality, options, output)
        } finally {
            bitmap.recycle()
        }
        onProgress(0.95f)

        // Shrinking a small, well-made file can make it bigger. Then we keep the original.
        val sameFormat = outputFormat == inputFormat
        if (tool.kind == ToolKind.COMPRESS && sameFormat && input.size > 0 && output.length() >= input.size) {
            copyInto(context, input, output)
            return EngineOutput(output, outputFormat, alreadySmall = true)
        }
        return EngineOutput(output, outputFormat)
    }

    /**
     * Enlarge Picture: Lanczos or bicubic, row by row (see Upscaler in core), with optional gentle sharpening.
     * The picture is never shrunk while loading, and results over the size limit are refused kindly.
     */
    private suspend fun upscale(
        context: Context,
        input: InputFile,
        outputFormat: FileFormat,
        options: ConversionOptions,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val factor = options.upscaleFactor.coerceIn(2, 4)
        var fits = true
        val source = BitmapLoader.load(context, input.uri) { width, height ->
            fits = UpscaleMath.fits(width, height, factor)
            // Too big: load a tiny copy only, so the refusal below costs no memory.
            if (fits) 1 else 64
        }
        if (!fits || !UpscaleMath.fits(source.width, source.height, factor)) {
            source.recycle()
            throw ConversionException(FailureReason.UPSCALE_TOO_BIG)
        }
        onProgress(0.15f)
        val (outWidth, outHeight) = UpscaleMath.target(source.width, source.height, factor)
        val result = try {
            Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            source.recycle()
            throw ConversionException(FailureReason.UPSCALE_TOO_BIG, e)
        }
        result.setHasAlpha(source.hasAlpha())
        try {
            if (options.upscaleAi) {
                AiUpscaler.enlarge(context, source, result, factor) { onProgress(0.15f + 0.65f * it) }
                currentCoroutineContext().ensureActive()
            } else fastEnlarge(source, result, outWidth, outHeight, options, onProgress)
        } catch (e: Throwable) {
            result.recycle()
            throw e
        } finally {
            source.recycle()
        }
        onProgress(0.8f)
        val output = File(workDir, "output.${outputFormat.extensions.first()}")
        try {
            write(result, outputFormat, UPSCALE_QUALITY, options, output)
        } catch (e: OutOfMemoryError) {
            throw ConversionException(FailureReason.UPSCALE_TOO_BIG, e)
        } finally {
            result.recycle()
        }
        onProgress(0.97f)
        return EngineOutput(output, outputFormat)
    }

    /** SVG drawings: drawn sharp at the chosen width; see-through stays see-through in PNG, white in JPG. */
    private fun svg(context: Context, input: InputFile, outputFormat: FileFormat, options: ConversionOptions, workDir: File): EngineOutput {
        val bytes = readAllBytes(context, input, MAX_SVG_FILE)
        val drawing = try {
            SVG.getFromInputStream(bytes.inputStream())
        } catch (e: Exception) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        // The drawing's own shape: from its viewBox, else its width and height, else a square.
        val box = drawing.documentViewBox
        val ratio = when {
            box != null && box.width() > 0 && box.height() > 0 -> box.height() / box.width()
            drawing.documentWidth > 0 && drawing.documentHeight > 0 -> drawing.documentHeight / drawing.documentWidth
            else -> 1f
        }
        val width = options.svgWidth.coerceIn(16, MAX_SVG_SIDE)
        val height = (width * ratio).toInt().coerceIn(1, MAX_SVG_SIDE)
        if (box == null && drawing.documentWidth > 0 && drawing.documentHeight > 0) {
            drawing.setDocumentViewBox(0f, 0f, drawing.documentWidth, drawing.documentHeight)
        }
        drawing.setDocumentWidth("100%")
        drawing.setDocumentHeight("100%")
        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            throw ConversionException(FailureReason.TOO_BIG, e)
        }
        try {
            drawing.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, width.toFloat(), height.toFloat()))
            val output = File(workDir, "output.${outputFormat.extensions.first()}")
            write(bitmap, outputFormat, options.jpgQuality, options, output)
            return EngineOutput(output, outputFormat)
        } finally {
            bitmap.recycle()
        }
    }

    /** The fast enlarger: Lanczos or bicubic in plain Kotlin, row by row. */
    private suspend fun fastEnlarge(
        source: Bitmap,
        result: Bitmap,
        outWidth: Int,
        outHeight: Int,
        options: ConversionOptions,
        onProgress: suspend (Float) -> Unit,
    ) {
        val job = currentCoroutineContext()[Job]
        val done = AtomicInteger(0) // in thousandths
        coroutineScope {
            val reporter = launch {
                while (isActive) {
                    onProgress(0.15f + 0.65f * done.get() / 1000f)
                    delay(300)
                }
            }
            withContext(Dispatchers.Default) {
                Upscaler.resize(
                    source.width, source.height, outWidth, outHeight,
                    method = options.upscaleMethod,
                    sharpen = if (options.upscaleSharpen) Upscaler.GENTLE_SHARPEN else 0f,
                    readRow = { y, into -> source.getPixels(into, 0, source.width, 0, y, source.width, 1) },
                    writeRow = { y, row -> result.setPixels(row, 0, outWidth, 0, y, outWidth, 1) },
                    onProgress = { done.set((it * 1000).toInt()) },
                    isCancelled = { job?.isActive == false },
                )
            }
            reporter.cancel()
        }
        currentCoroutineContext().ensureActive()
    }

    private fun rotateAndFlip(bitmap: Bitmap, options: ConversionOptions): Bitmap {
        val matrix = Matrix().apply {
            postScale(if (options.flipHorizontal) -1f else 1f, if (options.flipVertical) -1f else 1f)
            postRotate(options.rotateDegrees.toFloat())
        }
        if (matrix.isIdentity) return bitmap
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    private fun write(bitmap: Bitmap, format: FileFormat, quality: Int, options: ConversionOptions, file: File) {
        when (format) {
            FileFormat.BMP -> writeBmp(bitmap, file)
            FileFormat.HEIC -> writeHeic(bitmap, quality, file)
            else -> {
                val ok = file.outputStream().buffered().use { out ->
                    when (format) {
                        FileFormat.PNG -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        FileFormat.WEBP -> bitmap.compress(webpFormat(options.webpLossless), if (options.webpLossless) 100 else quality, out)
                        else -> BitmapLoader.onWhite(bitmap).let { flat ->
                            flat.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out).also {
                                if (flat !== bitmap) flat.recycle()
                            }
                        }
                    }
                }
                if (!ok) throw ConversionException(FailureReason.UNKNOWN)
            }
        }
    }

    /** Android 11+ has separate lossy and lossless WebP; older phones use the old WebP setting. */
    private fun webpFormat(lossless: Boolean): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    /** BMP is written row by row, from the bottom of the picture to the top, so memory stays small. */
    private fun writeBmp(bitmap: Bitmap, file: File) {
        val row = IntArray(bitmap.width)
        file.outputStream().buffered().use { out ->
            val writer = BmpWriter(bitmap.width, bitmap.height, out)
            writer.writeHeader()
            for (y in bitmap.height - 1 downTo 0) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                writer.writeRow(row)
            }
        }
    }

    /** HEIC needs Android 10+ and an HEVC encoder chip; the matrix only offers it on phones that have both. */
    private fun writeHeic(bitmap: Bitmap, quality: Int, file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw ConversionException(FailureReason.NOT_SUPPORTED)
        // HEIC wants an even width and height.
        val even = BitmapLoader.scaleTo(
            bitmap.copy(Bitmap.Config.ARGB_8888, false),
            PixelSize((bitmap.width and 1.inv()).coerceAtLeast(2), (bitmap.height and 1.inv()).coerceAtLeast(2)),
        )
        try {
            val writer = HeifWriter.Builder(file.path, even.width, even.height, HeifWriter.INPUT_MODE_BITMAP)
                .setQuality(quality.coerceIn(1, 100))
                .build()
            writer.use {
                it.start()
                it.addBitmap(even)
                it.stop(HEIC_TIMEOUT_MS)
            }
        } catch (e: ConversionException) {
            throw e
        } catch (e: Exception) {
            throw ConversionException(FailureReason.NOT_SUPPORTED, e)
        } finally {
            even.recycle()
        }
    }

    private fun copyInto(context: Context, input: InputFile, target: File) {
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        stream.use { from -> target.outputStream().use { to -> from.copyTo(to) } }
    }

    private fun toStickerBitmap(source: Bitmap): Bitmap {
        val stickerSize = 512
        val result = Bitmap.createBitmap(stickerSize, stickerSize, Bitmap.Config.ARGB_8888)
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

    private companion object {
        const val HEIC_TIMEOUT_MS = 30_000L
        /** Enlarged JPG and WebP pictures are saved at high quality, so the new detail isn't lost again. */
        const val UPSCALE_QUALITY = 93
        const val MAX_SVG_FILE = 20L * 1024 * 1024
        const val MAX_SVG_SIDE = 8192
    }
}
