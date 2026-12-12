package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.zapfile.core.image.AiTiles
import app.zapfile.core.image.AreaResample
import app.zapfile.core.image.Upscaler
import app.zapfile.core.options.UpscaleMethod
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * AI Enlarge: the Real-ESRGAN "general x4v3" model (BSD 3-Clause, by Xintao Wang), run on the phone with
 * Google's LiteRT. It uses the graphics chip when it can and the main processor otherwise.
 * Nothing is downloaded and nothing leaves the phone: the model file ships inside the app.
 *
 * The model turns a 128 x 128 square into a 512 x 512 one. Pictures are cut into such squares with some
 * overlap (see AiTiles in core) and put back together; 2x and 3x are made by shrinking each 4x square
 * with exact area averaging, which keeps the squares seamless.
 */
class AiUpscaler private constructor(
    private val environment: Environment,
    private val model: CompiledModel,
    private val input: TensorBuffer,
    private val output: TensorBuffer,
    /** True when the graphics chip does the work. */
    val usesGpu: Boolean,
) : Closeable {

    /** Runs the model on one 128 x 128 square of RGB values from 0 to 1. Returns 512 x 512 RGB. */
    fun run(rgb: FloatArray): FloatArray {
        input.writeFloat(rgb)
        model.run(listOf(input), listOf(output))
        return output.readFloat()
    }

    override fun close() {
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { model.close() }
        runCatching { environment.close() }
    }

    companion object {
        const val ASSET = "models/real_esrgan_general_x4v3.tflite"
        private const val LOG_TAG = "ZapFile"
        private const val PREFS = "ai_enlarge"
        private const val KEY_MS_PER_TILE = "ms_per_tile"
        /** A careful guess for phones that have not run the AI yet. */
        private const val DEFAULT_MS_PER_TILE = 120L

        /** Loads the model, trying the graphics chip first. Throws if neither works. */
        fun open(context: Context): AiUpscaler {
            val environment = Environment.create(context.applicationContext)
            for (accelerator in listOf(Accelerator.GPU, Accelerator.CPU)) {
                val model = try {
                    CompiledModel.create(context.assets, ASSET, CompiledModel.Options(accelerator), environment)
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "AI Enlarge: $accelerator not available", e)
                    continue
                }
                try {
                    val input = model.createInputBuffers().single()
                    val output = model.createOutputBuffers().single()
                    Log.i(LOG_TAG, "AI Enlarge runs on $accelerator")
                    return AiUpscaler(environment, model, input, output, usesGpu = accelerator == Accelerator.GPU)
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "AI Enlarge: could not prepare $accelerator", e)
                    runCatching { model.close() }
                }
            }
            runCatching { environment.close() }
            throw ConversionException(FailureReason.AI_NOT_AVAILABLE)
        }

        /** How long one square took last time on this phone, for the time estimate. */
        fun msPerTile(context: Context): Long =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_MS_PER_TILE, DEFAULT_MS_PER_TILE)

        private fun rememberSpeed(context: Context, msPerTile: Long) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_MS_PER_TILE, msPerTile.coerceAtLeast(1)).apply()
        }

        /**
         * Enlarges [source] by [factor] (2, 3 or 4) into [result], which must already be the right size.
         * See-through parts are enlarged with the fast Lanczos enlarger, because the model only knows colours.
         * Returns whether the graphics chip was used.
         */
        suspend fun enlarge(
            context: Context,
            source: Bitmap,
            result: Bitmap,
            factor: Int,
            onProgress: suspend (Float) -> Unit,
        ): Boolean {
            val width = source.width
            val height = source.height
            val tiles = AiTiles.plan(width, height)
            val size = AiTiles.MODEL_SIZE
            val scale = AiTiles.MODEL_SCALE
            // LiteRT likes to be used from one thread, so the whole job stays on its own.
            val thread = Executors.newSingleThreadExecutor { Thread(it, "ai-enlarge") }.asCoroutineDispatcher()
            try {
                val usedGpu = withContext(thread) {
                    open(context).use { ai ->
                        val rgb = FloatArray(size * size * 3)
                        val patch = IntArray(size * size)
                        val started = System.nanoTime()
                        tiles.forEachIndexed { index, tile ->
                            currentCoroutineContext().ensureActive()
                            // 1. Read the square (edges are copied when the picture is smaller than a square).
                            val inW = minOf(size, width - tile.readX.coerceAtLeast(0))
                            val inH = minOf(size, height - tile.readY.coerceAtLeast(0))
                            source.getPixels(patch, 0, inW, tile.readX, tile.readY, inW, inH)
                            for (y in 0 until size) {
                                val sy = AiTiles.clamp(y, inH)
                                for (x in 0 until size) {
                                    val p = patch[sy * inW + AiTiles.clamp(x, inW)]
                                    val i = (y * size + x) * 3
                                    rgb[i] = ((p shr 16) and 0xFF) / 255f
                                    rgb[i + 1] = ((p shr 8) and 0xFF) / 255f
                                    rgb[i + 2] = (p and 0xFF) / 255f
                                }
                            }
                            // 2. Let the model make it 4 times bigger.
                            val big = ai.run(rgb)
                            // 3. Keep the middle part, shrunk to the wanted size if that is not 4x.
                            val keepW = tile.keepWidth * scale
                            val keepH = tile.keepHeight * scale
                            val bigWidth = size * scale
                            var part = FloatArray(keepW * keepH * 3)
                            for (y in 0 until keepH) {
                                System.arraycopy(big, ((tile.offsetY * scale + y) * bigWidth + tile.offsetX * scale) * 3, part, y * keepW * 3, keepW * 3)
                            }
                            val outW = tile.keepWidth * factor
                            val outH = tile.keepHeight * factor
                            if (factor != scale) part = AreaResample.shrink(part, keepW, keepH, outW, outH, 3)
                            val pixels = IntArray(outW * outH)
                            for (i in pixels.indices) {
                                val r = (part[i * 3] * 255f + 0.5f).toInt().coerceIn(0, 255)
                                val g = (part[i * 3 + 1] * 255f + 0.5f).toInt().coerceIn(0, 255)
                                val b = (part[i * 3 + 2] * 255f + 0.5f).toInt().coerceIn(0, 255)
                                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                            }
                            result.setPixels(pixels, 0, outW, tile.keepX * factor, tile.keepY * factor, outW, outH)
                            onProgress((index + 1f) / tiles.size)
                        }
                        val ms = (System.nanoTime() - started) / 1_000_000 / tiles.size.coerceAtLeast(1)
                        rememberSpeed(context, ms)
                        Log.i(LOG_TAG, "AI Enlarge: ${tiles.size} squares, $ms ms each, gpu=${ai.usesGpu}")
                        ai.usesGpu
                    }
                }
                if (source.hasAlpha()) enlargeAlpha(source, result)
                return usedGpu
            } finally {
                thread.close()
            }
        }

        /** Puts the see-through parts back, enlarged with Lanczos, row by row. */
        private fun enlargeAlpha(source: Bitmap, result: Bitmap) {
            val srcRow = IntArray(source.width)
            val outRow = IntArray(result.width)
            Upscaler.resize(
                source.width, source.height, result.width, result.height, UpscaleMethod.LANCZOS, 0f,
                readRow = { y, into ->
                    source.getPixels(srcRow, 0, source.width, 0, y, source.width, 1)
                    for (x in srcRow.indices) {
                        val a = srcRow[x] ushr 24
                        into[x] = (0xFF shl 24) or (a shl 16) or (a shl 8) or a // alpha as a grey picture
                    }
                },
                writeRow = { y, row ->
                    result.getPixels(outRow, 0, result.width, 0, y, result.width, 1)
                    for (x in outRow.indices) outRow[x] = ((row[x] and 0xFF) shl 24) or (outRow[x] and 0xFFFFFF)
                    result.setPixels(outRow, 0, result.width, 0, y, result.width, 1)
                },
            )
        }
    }
}
