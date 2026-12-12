package app.zapfile.core.options

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A width and a height, in pixels. */
data class PixelSize(val width: Int, val height: Int) {
    val longest: Int get() = max(width, height)
    val pixels: Long get() = width.toLong() * height
}

/** Small sums for working with picture sizes. No Android code, so they are easy to test. */
object ImageMath {

    /**
     * How much to shrink while loading so the picture fits in memory.
     * Android can only shrink by 1, 2, 4, 8... while loading, so this returns one of those.
     */
    fun sampleSizeForPixels(width: Int, height: Int, maxPixels: Long): Int {
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > maxPixels) sample *= 2
        return sample
    }

    /** The biggest shrink while loading that still leaves the longest side at least [minLongestSide]. */
    fun sampleSizeForLongestSide(width: Int, height: Int, minLongestSide: Int): Int {
        if (minLongestSide <= 0) return 1
        var sample = 1
        while (max(width, height) / (sample * 2) >= minLongestSide) sample *= 2
        return sample
    }

    /** Makes a picture smaller so its longest side is at most [maxLongestSide]. Never makes it bigger. */
    fun fitWithin(size: PixelSize, maxLongestSide: Int): PixelSize {
        if (size.longest <= maxLongestSide || maxLongestSide <= 0) return size
        return scale(size, maxLongestSide.toDouble() / size.longest)
    }

    /** The new size for the Resize tool. The result never has more than [maxPixels] pixels. */
    fun resizeTarget(size: PixelSize, options: ConversionOptions, maxPixels: Long): PixelSize {
        val factor = when (options.resizeMode) {
            ResizeMode.LONGEST_SIDE -> options.resizeLongestSide.toDouble() / size.longest
            ResizeMode.PERCENT -> options.resizePercent / 100.0
        }
        val target = scale(size, factor)
        if (target.pixels <= maxPixels) return target
        // Round down here, so the result is never even one pixel over the limit.
        val shrink = sqrt(maxPixels.toDouble() / target.pixels)
        return PixelSize(max(1, (target.width * shrink).toInt()), max(1, (target.height * shrink).toInt()))
    }

    private fun scale(size: PixelSize, factor: Double) = PixelSize(
        width = max(1, (size.width * factor).roundToInt()),
        height = max(1, (size.height * factor).roundToInt()),
    )
}
