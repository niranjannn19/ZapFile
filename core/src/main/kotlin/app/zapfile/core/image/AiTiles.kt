package app.zapfile.core.image

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * How AI Enlarge cuts a picture into small squares ("tiles") the model can handle.
 *
 * The model always takes a [size] x [size] square and gives back one 4 times bigger. Each tile also
 * reads [pad] pixels of its neighbours around it, so the model sees what is next to it; only the
 * middle part is kept. The kept parts fit together exactly, without seams and without gaps.
 * Pixels outside the picture (for pictures smaller than one tile) are copies of the nearest edge pixel.
 */
object AiTiles {

    /** One tile. All values are in source pixels. */
    data class Tile(
        /** Top-left of the square the model reads. May reach outside the picture only if the picture is smaller than a tile. */
        val readX: Int,
        val readY: Int,
        /** The part of the picture this tile is responsible for. */
        val keepX: Int,
        val keepY: Int,
        val keepWidth: Int,
        val keepHeight: Int,
    ) {
        /** Where the kept part starts inside the model's square. */
        val offsetX: Int get() = keepX - readX
        val offsetY: Int get() = keepY - readY
    }

    const val MODEL_SIZE = 128
    const val PAD = 16
    const val MODEL_SCALE = 4

    fun plan(width: Int, height: Int, size: Int = MODEL_SIZE, pad: Int = PAD): List<Tile> {
        require(width > 0 && height > 0 && size > 2 * pad)
        val core = size - 2 * pad
        val tiles = ArrayList<Tile>()
        for (keepY in starts(height, core)) {
            val keepHeight = min(core, height - keepY)
            val readY = readStart(keepY, height, size, pad)
            for (keepX in starts(width, core)) {
                val keepWidth = min(core, width - keepX)
                tiles += Tile(readStart(keepX, width, size, pad), readY, keepX, keepY, keepWidth, keepHeight)
            }
        }
        return tiles
    }

    /** How many tiles a picture needs; used for the time estimate. */
    fun count(width: Int, height: Int, size: Int = MODEL_SIZE, pad: Int = PAD): Int {
        val core = size - 2 * pad
        return ceil(width / core.toDouble()).toInt() * ceil(height / core.toDouble()).toInt()
    }

    private fun starts(length: Int, core: Int) = (0 until length step core).toList()

    /**
     * Where to start reading: [pad] pixels before the kept part, moved back inside the picture
     * when that would reach past an edge. Pictures smaller than a tile start at 0 and are padded.
     */
    private fun readStart(keep: Int, length: Int, size: Int, pad: Int): Int {
        if (length <= size) return 0
        return (keep - pad).coerceIn(0, length - size)
    }

    /** Clamps a coordinate to the picture: pixels outside copy the nearest edge. */
    fun clamp(value: Int, length: Int) = value.coerceIn(0, length - 1)
}

/**
 * Shrinks a picture by exact area averaging: each new pixel is the average of the old pixels it covers,
 * counting partly covered pixels by how much is covered. Used to turn the AI's 4x result into 2x or 3x.
 * Because whole tiles always map to whole pixels, tiles shrunk on their own still fit together exactly.
 *
 * Works on separate float channels (values 0..1 or 0..255, anything), [channels] values per pixel.
 */
object AreaResample {

    fun shrink(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int, channels: Int): FloatArray {
        require(dw in 1..sw && dh in 1..sh)
        val xs = spans(sw, dw)
        val ys = spans(sh, dh)
        val out = FloatArray(dw * dh * channels)
        val row = FloatArray(dw * channels)
        for (y in 0 until dh) {
            java.util.Arrays.fill(row, 0f)
            val ySpan = ys[y]
            for ((sy, wy) in ySpan) {
                val base = sy * sw * channels
                for (x in 0 until dw) {
                    for ((sx, wx) in xs[x]) {
                        val w = wx * wy
                        val s = base + sx * channels
                        for (c in 0 until channels) row[x * channels + c] += src[s + c] * w
                    }
                }
            }
            System.arraycopy(row, 0, out, y * dw * channels, row.size)
        }
        return out
    }

    /** For each new pixel: the old pixels it covers and how much of each, adding up to 1. */
    fun spans(from: Int, to: Int): List<List<Pair<Int, Float>>> {
        val ratio = from.toDouble() / to
        return (0 until to).map { i ->
            val start = i * ratio
            val end = (i + 1) * ratio
            val parts = ArrayList<Pair<Int, Float>>()
            var p = floor(start).toInt()
            while (p < end - 1e-9 && p < from) {
                val cover = min(end, p + 1.0) - max(start, p.toDouble())
                if (cover > 1e-9) parts += p to (cover / ratio).toFloat()
                p++
            }
            parts
        }
    }
}
