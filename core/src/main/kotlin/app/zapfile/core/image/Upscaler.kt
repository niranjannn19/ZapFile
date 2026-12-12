package app.zapfile.core.image

import app.zapfile.core.options.UpscaleFactors
import app.zapfile.core.options.UpscaleMethod
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sin

/** Size limits for Enlarge Picture, so the phone never runs out of memory. */
object UpscaleMath {
    /** About 36 million pixels: a 6000 x 6000 picture uses about 144 MB while it is made. */
    const val MAX_OUTPUT_PIXELS = 36_000_000L

    /** Longest side allowed. WebP can't go past 16383, and very long sides are slow to save. */
    const val MAX_SIDE = 12_000

    fun target(width: Int, height: Int, factor: Int): Pair<Int, Int> = width * factor to height * factor

    /** True if the picture can be made [factor] times bigger within the limits. */
    fun fits(width: Int, height: Int, factor: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val (w, h) = target(width, height, factor)
        return w <= MAX_SIDE && h <= MAX_SIDE && w.toLong() * h <= MAX_OUTPUT_PIXELS
    }

    /** The biggest choice that fits, or null if even 2x is too big. */
    fun largestFactor(width: Int, height: Int): Int? = UpscaleFactors.filter { fits(width, height, it) }.maxOrNull()
}

/**
 * Makes pictures bigger with Lanczos or bicubic resampling, in plain Kotlin.
 *
 * It works one row at a time: it reads only the few source rows it needs and hands each finished row
 * straight back, so besides the picture itself it uses very little memory, even for large results.
 * See-through pixels are handled with premultiplied colours, so no dark or coloured fringes appear.
 *
 * Pixels are ARGB ints (0xAARRGGBB, not premultiplied), the same as Android's Bitmap.getPixels.
 */
object Upscaler {

    /** How much gentle sharpening adds back (an "unsharp mask" with a small 3 x 3 blur). */
    const val GENTLE_SHARPEN = 0.35f

    /** For each output position: the first source index and the weight of each tap. */
    class Weights(val taps: Int, val index: IntArray, val weight: FloatArray)

    private fun kernel(method: UpscaleMethod, x: Double): Double = when (method) {
        UpscaleMethod.LANCZOS -> {
            val a = 3.0
            val ax = abs(x)
            when {
                ax < 1e-8 -> 1.0
                ax >= a -> 0.0
                else -> {
                    val px = PI * x
                    a * sin(px) * sin(px / a) / (px * px)
                }
            }
        }
        UpscaleMethod.BICUBIC -> {
            // Keys cubic with a = -0.5 (also called Catmull-Rom): sharp but without much ringing.
            val a = -0.5
            val ax = abs(x)
            when {
                ax <= 1 -> (a + 2) * ax * ax * ax - (a + 3) * ax * ax + 1
                ax < 2 -> a * ax * ax * ax - 5 * a * ax * ax + 8 * a * ax - 4 * a
                else -> 0.0
            }
        }
    }

    private fun radius(method: UpscaleMethod) = when (method) {
        UpscaleMethod.LANCZOS -> 3.0
        UpscaleMethod.BICUBIC -> 2.0
    }

    /** Works out which source pixels (and how much of each) make every output pixel along one side. */
    fun weights(inSize: Int, outSize: Int, method: UpscaleMethod): Weights {
        require(inSize > 0 && outSize > 0)
        val scale = outSize.toDouble() / inSize
        val filterScale = max(1.0, 1.0 / scale) // when shrinking, the filter widens
        val support = radius(method) * filterScale
        val taps = ceil(support * 2).toInt() + 1
        val index = IntArray(outSize * taps)
        val weight = FloatArray(outSize * taps)
        for (i in 0 until outSize) {
            val center = (i + 0.5) / scale - 0.5
            val left = ceil(center - support).toInt()
            var sum = 0.0
            val values = DoubleArray(taps)
            for (t in 0 until taps) {
                val j = left + t
                val w = if (abs(j - center) <= support) kernel(method, (j - center) / filterScale) else 0.0
                values[t] = w
                sum += w
            }
            for (t in 0 until taps) {
                index[i * taps + t] = (left + t).coerceIn(0, inSize - 1)
                weight[i * taps + t] = (if (sum != 0.0) values[t] / sum else if (t == 0) 1.0 else 0.0).toFloat()
            }
        }
        return Weights(taps, index, weight)
    }

    /**
     * Resizes a [srcWidth] x [srcHeight] picture to [outWidth] x [outHeight].
     * [readRow] fills an IntArray of srcWidth pixels for source row y; [writeRow] receives each finished
     * row in order, top to bottom (the array is reused, so copy it if you keep it).
     * [sharpen] is 0 for none, or for example [GENTLE_SHARPEN].
     */
    fun resize(
        srcWidth: Int,
        srcHeight: Int,
        outWidth: Int,
        outHeight: Int,
        method: UpscaleMethod,
        sharpen: Float,
        readRow: (y: Int, into: IntArray) -> Unit,
        writeRow: (y: Int, row: IntArray) -> Unit,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ) {
        val xw = weights(srcWidth, outWidth, method)
        val yw = weights(srcHeight, outHeight, method)
        val channels = outWidth * 4

        // Source rows already stretched sideways, kept in a small ring.
        val ringSize = yw.taps + 2
        val ringRow = IntArray(ringSize) { -1 }
        val ringData = Array(ringSize) { FloatArray(channels) }
        val source = IntArray(srcWidth)
        val premultiplied = FloatArray(srcWidth * 4)

        fun stretchedRow(y: Int): FloatArray {
            val slot = y % ringSize
            if (ringRow[slot] == y) return ringData[slot]
            readRow(y, source)
            for (x in 0 until srcWidth) {
                val p = source[x]
                val a = (p ushr 24).toFloat()
                val f = a / 255f
                premultiplied[x * 4] = a
                premultiplied[x * 4 + 1] = ((p shr 16) and 0xFF) * f
                premultiplied[x * 4 + 2] = ((p shr 8) and 0xFF) * f
                premultiplied[x * 4 + 3] = (p and 0xFF) * f
            }
            val out = ringData[slot]
            val taps = xw.taps
            for (x in 0 until outWidth) {
                var a = 0f; var r = 0f; var g = 0f; var b = 0f
                val base = x * taps
                for (t in 0 until taps) {
                    val w = xw.weight[base + t]
                    if (w == 0f) continue
                    val s = xw.index[base + t] * 4
                    a += premultiplied[s] * w
                    r += premultiplied[s + 1] * w
                    g += premultiplied[s + 2] * w
                    b += premultiplied[s + 3] * w
                }
                out[x * 4] = a; out[x * 4 + 1] = r; out[x * 4 + 2] = g; out[x * 4 + 3] = b
            }
            ringRow[slot] = y
            return out
        }

        val pixels = IntArray(outWidth)

        fun emit(y: Int, line: FloatArray) {
            for (x in 0 until outWidth) {
                val a = line[x * 4].coerceIn(0f, 255f)
                val alpha = (a + 0.5f).toInt()
                if (alpha == 0) { pixels[x] = 0; continue }
                val k = 255f / a
                val r = (line[x * 4 + 1] * k + 0.5f).toInt().coerceIn(0, 255)
                val g = (line[x * 4 + 2] * k + 0.5f).toInt().coerceIn(0, 255)
                val b = (line[x * 4 + 3] * k + 0.5f).toInt().coerceIn(0, 255)
                pixels[x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
            }
            writeRow(y, pixels)
        }

        // Three finished (but not yet sharpened) rows, for the 3 x 3 sharpening.
        val lines = Array(if (sharpen > 0f) 3 else 1) { FloatArray(channels) }
        val sharpened = FloatArray(channels)

        fun sharpenAndEmit(y: Int, above: FloatArray, middle: FloatArray, below: FloatArray) {
            for (x in 0 until outWidth) {
                val l = (if (x > 0) x - 1 else x) * 4
                val c = x * 4
                val r = (if (x < outWidth - 1) x + 1 else x) * 4
                for (ch in 0 until 4) {
                    // Blur weights 1 2 1 / 2 4 2 / 1 2 1, divided by 16.
                    val blur = (above[l + ch] + 2 * above[c + ch] + above[r + ch] +
                        2 * middle[l + ch] + 4 * middle[c + ch] + 2 * middle[r + ch] +
                        below[l + ch] + 2 * below[c + ch] + below[r + ch]) / 16f
                    sharpened[c + ch] = middle[c + ch] + sharpen * (middle[c + ch] - blur)
                }
                // Keep colours inside what the alpha allows, so premultiplied values stay valid.
                val a = sharpened[c].coerceIn(0f, 255f)
                sharpened[c] = a
                for (ch in 1 until 4) sharpened[c + ch] = sharpened[c + ch].coerceIn(0f, a)
            }
            emit(y, sharpened)
        }

        for (y in 0 until outHeight) {
            if (isCancelled()) return
            val line = lines[if (sharpen > 0f) y % 3 else 0]
            java.util.Arrays.fill(line, 0f)
            val base = y * yw.taps
            for (t in 0 until yw.taps) {
                val w = yw.weight[base + t]
                if (w == 0f) continue
                val row = stretchedRow(yw.index[base + t])
                for (i in 0 until channels) line[i] += row[i] * w
            }
            if (sharpen > 0f) {
                // Row y-1 can be finished now that the row below it exists.
                if (y >= 1) {
                    val above = lines[if (y >= 2) (y - 2) % 3 else (y - 1) % 3]
                    sharpenAndEmit(y - 1, above, lines[(y - 1) % 3], line)
                }
                if (y == outHeight - 1) {
                    val above = lines[if (y >= 1) (y - 1) % 3 else y % 3]
                    sharpenAndEmit(y, above, line, line)
                }
            } else {
                emit(y, line)
            }
            if (y % 64 == 0) onProgress(y.toFloat() / outHeight)
        }
        onProgress(1f)
    }

    /** Helper for tests and small pictures: resizes a whole pixel array in memory. */
    fun resizeArray(
        pixels: IntArray, width: Int, height: Int, outWidth: Int, outHeight: Int,
        method: UpscaleMethod, sharpen: Float = 0f,
    ): IntArray {
        val out = IntArray(outWidth * outHeight)
        resize(
            width, height, outWidth, outHeight, method, sharpen,
            readRow = { y, into -> System.arraycopy(pixels, y * width, into, 0, width) },
            writeRow = { y, row -> System.arraycopy(row, 0, out, y * outWidth, outWidth) },
        )
        return out
    }
}
