package app.zapfile.core.gif

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/*
 * GIF in plain Kotlin: an encoder (for Video to GIF) and a decoder (for GIF to MP4).
 * Pixels are ARGB ints (0xAARRGGBB), like Android's Bitmap.getPixels.
 */

/** Picks up to 256 colours for one picture (median cut) and finds the closest one for any colour. */
class Palette private constructor(val colors: IntArray) {

    /** For each 5-bits-per-channel colour box: the closest palette entry. */
    private val lookup = IntArray(32 * 32 * 32) { -1 }

    fun indexOf(r: Int, g: Int, b: Int): Int {
        val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
        val cached = lookup[key]
        if (cached >= 0) return cached
        var best = 0
        var bestDistance = Int.MAX_VALUE
        // Compare with the middle of the box, so every colour in the box gets the same answer.
        val cr = (r and 0xF8) + 4
        val cg = (g and 0xF8) + 4
        val cb = (b and 0xF8) + 4
        for (i in colors.indices) {
            val c = colors[i]
            val dr = ((c shr 16) and 0xFF) - cr
            val dg = ((c shr 8) and 0xFF) - cg
            val db = (c and 0xFF) - cb
            // Weighted a little like the eye: green matters most, blue least.
            val distance = 3 * dr * dr + 4 * dg * dg + 2 * db * db
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        lookup[key] = best
        return best
    }

    companion object {
        /** Median cut over a 32 x 32 x 32 colour histogram. Gives at most [maxColors] colours. */
        fun of(pixels: IntArray, maxColors: Int = 256): Palette {
            val histogram = IntArray(32 * 32 * 32)
            val step = maxOf(1, pixels.size / 200_000) // a sample is enough for big pictures
            var i = 0
            while (i < pixels.size) {
                val p = pixels[i]
                histogram[(((p shr 19) and 31) shl 10) or (((p shr 11) and 31) shl 5) or ((p shr 3) and 31)]++
                i += step
            }
            val used = histogram.indices.filter { histogram[it] > 0 }.toIntArray()
            if (used.size <= maxColors) {
                // Few colours: use them as they are (box middles would shift them, so take real averages).
                return Palette(exactColors(pixels, used, maxColors))
            }
            val boxes = ArrayList<IntArray>()
            boxes += used
            while (boxes.size < maxColors) {
                // Split the box with the most pixels in it along its widest colour channel.
                val index = boxes.indices.filter { boxes[it].size > 1 }.maxByOrNull { weight(boxes[it], histogram) } ?: break
                val box = boxes.removeAt(index)
                val channel = widestChannel(box)
                val sorted = box.sortedBy { channelOf(it, channel) }
                var half = weight(box, histogram) / 2
                var cut = 0
                while (cut < sorted.size - 1 && half > 0) {
                    half -= histogram[sorted[cut]]
                    cut++
                }
                cut = cut.coerceIn(1, sorted.size - 1)
                boxes += sorted.subList(0, cut).toIntArray()
                boxes += sorted.subList(cut, sorted.size).toIntArray()
            }
            val colors = IntArray(boxes.size) { b ->
                var r = 0L; var g = 0L; var bl = 0L; var n = 0L
                for (key in boxes[b]) {
                    val w = histogram[key].toLong()
                    r += (((key shr 10) and 31) * 8 + 4) * w
                    g += (((key shr 5) and 31) * 8 + 4) * w
                    bl += ((key and 31) * 8 + 4) * w
                    n += w
                }
                if (n == 0L) 0 else (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt()
            }
            return Palette(colors)
        }

        private fun exactColors(pixels: IntArray, used: IntArray, maxColors: Int): IntArray {
            val sums = HashMap<Int, LongArray>()
            for (p in pixels) {
                val key = (((p shr 19) and 31) shl 10) or (((p shr 11) and 31) shl 5) or ((p shr 3) and 31)
                val s = sums.getOrPut(key) { LongArray(4) }
                s[0] += ((p shr 16) and 0xFF).toLong(); s[1] += ((p shr 8) and 0xFF).toLong(); s[2] += (p and 0xFF).toLong(); s[3]++
            }
            return used.take(maxColors).map { key ->
                val s = sums[key] ?: return@map 0xFF000000.toInt()
                (0xFF shl 24) or ((s[0] / s[3]).toInt() shl 16) or ((s[1] / s[3]).toInt() shl 8) or (s[2] / s[3]).toInt()
            }.toIntArray()
        }

        private fun channelOf(key: Int, channel: Int) = when (channel) {
            0 -> (key shr 10) and 31
            1 -> (key shr 5) and 31
            else -> key and 31
        }

        private fun widestChannel(box: IntArray): Int = (0..2).maxBy { ch ->
            var lo = 31; var hi = 0
            for (k in box) { val v = channelOf(k, ch); if (v < lo) lo = v; if (v > hi) hi = v }
            hi - lo
        }

        private fun weight(box: IntArray, histogram: IntArray): Long = box.sumOf { histogram[it].toLong() }
    }
}

/** Turns colours into palette numbers, optionally with Floyd-Steinberg dithering. */
object Quantize {
    fun indices(pixels: IntArray, width: Int, height: Int, palette: Palette, dither: Boolean): ByteArray {
        val out = ByteArray(pixels.size)
        if (!dither) {
            for (i in pixels.indices) {
                val p = pixels[i]
                out[i] = palette.indexOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF).toByte()
            }
            return out
        }
        // Errors for this row and the next, 3 channels each, with one spare pixel at each end.
        var current = IntArray((width + 2) * 3)
        var next = IntArray((width + 2) * 3)
        for (y in 0 until height) {
            java.util.Arrays.fill(next, 0)
            for (x in 0 until width) {
                val p = pixels[y * width + x]
                val e = (x + 1) * 3
                val r = (((p shr 16) and 0xFF) + current[e] / 16).coerceIn(0, 255)
                val g = (((p shr 8) and 0xFF) + current[e + 1] / 16).coerceIn(0, 255)
                val b = ((p and 0xFF) + current[e + 2] / 16).coerceIn(0, 255)
                val index = palette.indexOf(r, g, b)
                out[y * width + x] = index.toByte()
                val c = palette.colors[index]
                val er = r - ((c shr 16) and 0xFF)
                val eg = g - ((c shr 8) and 0xFF)
                val eb = b - (c and 0xFF)
                // 7/16 right, 3/16 down-left, 5/16 down, 1/16 down-right (kept in sixteenths).
                current[e + 3] += er * 7; current[e + 4] += eg * 7; current[e + 5] += eb * 7
                next[e - 3] += er * 3; next[e - 2] += eg * 3; next[e - 1] += eb * 3
                next[e] += er * 5; next[e + 1] += eg * 5; next[e + 2] += eb * 5
                next[e + 3] += er; next[e + 4] += eg; next[e + 5] += eb
            }
            val swap = current; current = next; next = swap
        }
        return out
    }
}

/** GIF's LZW compression and decompression. */
object Lzw {

    fun encode(indices: ByteArray, minCodeSize: Int, out: OutputStream) {
        val clear = 1 shl minCodeSize
        val end = clear + 1
        val blocks = SubBlockWriter(out)
        var bitBuffer = 0L
        var bitCount = 0
        var codeSize = minCodeSize + 1
        fun write(code: Int) {
            bitBuffer = bitBuffer or (code.toLong() shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                blocks.write((bitBuffer and 0xFF).toInt())
                bitBuffer = bitBuffer ushr 8
                bitCount -= 8
            }
        }
        // Dictionary: (prefix code << 8 | next byte) -> code.
        val table = HashMap<Int, Int>(8192)
        var nextCode = end + 1
        write(clear)
        if (indices.isEmpty()) {
            write(end)
        } else {
            var prefix = indices[0].toInt() and 0xFF
            for (i in 1 until indices.size) {
                val k = indices[i].toInt() and 0xFF
                val key = (prefix shl 8) or k
                val found = table[key]
                if (found != null) {
                    prefix = found
                    continue
                }
                write(prefix)
                if (nextCode < 4096) {
                    table[key] = nextCode
                    if (nextCode == (1 shl codeSize) && codeSize < 12) codeSize++
                    nextCode++
                } else {
                    // The table is full: start again.
                    write(clear)
                    table.clear()
                    nextCode = end + 1
                    codeSize = minCodeSize + 1
                }
                prefix = k
            }
            write(prefix)
            write(end)
        }
        if (bitCount > 0) blocks.write((bitBuffer and 0xFF).toInt())
        blocks.finish()
    }

    /** Decodes into [out] (the number of pixels expected). Missing data at the end is left as 0. */
    fun decode(data: ByteArray, minCodeSize: Int, out: ByteArray) {
        if (minCodeSize !in 1..11) return
        val clear = 1 shl minCodeSize
        val end = clear + 1
        val prefix = IntArray(4096)
        val suffix = ByteArray(4096)
        val stack = ByteArray(4097)
        var codeSize = minCodeSize + 1
        var nextCode = end + 1
        var old = -1
        var first = 0
        var bitBuffer = 0L
        var bitCount = 0
        var written = 0
        for (i in 0 until clear) suffix[i] = i.toByte()
        var dataIndex = 0
        while (written < out.size) {
            while (bitCount < codeSize && dataIndex < data.size) {
                bitBuffer = bitBuffer or ((data[dataIndex++].toLong() and 0xFF) shl bitCount)
                bitCount += 8
            }
            if (bitCount < codeSize) break
            val code = (bitBuffer and ((1L shl codeSize) - 1)).toInt()
            bitBuffer = bitBuffer ushr codeSize
            bitCount -= codeSize
            if (code == clear) {
                codeSize = minCodeSize + 1
                nextCode = end + 1
                old = -1
                continue
            }
            if (code == end) break
            if (old == -1) {
                if (code >= clear) break // damaged
                out[written++] = code.toByte()
                old = code
                first = code
                continue
            }
            var current = code
            var top = 0
            if (code >= nextCode) {
                if (code > nextCode) break // damaged
                stack[top++] = first.toByte()
                current = old
            }
            while (current >= clear) {
                if (top >= stack.size) return
                stack[top++] = suffix[current]
                current = prefix[current]
            }
            first = current
            stack[top++] = current.toByte()
            if (nextCode < 4096) {
                prefix[nextCode] = old
                suffix[nextCode] = first.toByte()
                nextCode++
                if (nextCode == (1 shl codeSize) && codeSize < 12) codeSize++
            }
            old = code
            while (top > 0 && written < out.size) out[written++] = stack[--top]
        }
    }

    /** GIF data is written in blocks of at most 255 bytes, each led by its length, ended by a 0. */
    private class SubBlockWriter(private val out: OutputStream) {
        private val block = ByteArray(255)
        private var size = 0
        fun write(b: Int) {
            block[size++] = b.toByte()
            if (size == 255) flush()
        }
        private fun flush() {
            if (size == 0) return
            out.write(size)
            out.write(block, 0, size)
            size = 0
        }
        fun finish() {
            flush()
            out.write(0)
        }
    }
}

/**
 * Writes an animated GIF frame by frame. Each frame gets its own best 256 colours,
 * which looks much better for video than one palette for the whole clip.
 */
class GifWriter(private val out: OutputStream, private val width: Int, private val height: Int, loop: Boolean) {
    init {
        require(width in 1..65535 && height in 1..65535)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        short(width); short(height)
        out.write(0x70) // no global colour table, 8 bits of colour resolution
        out.write(0) // background
        out.write(0) // square pixels
        if (loop) {
            out.write(byteArrayOf(0x21, 0xFF.toByte(), 11))
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(byteArrayOf(3, 1, 0, 0, 0)) // loop forever
        }
    }

    /** Adds one frame. [delayCs] is how long it shows, in hundredths of a second. */
    fun addFrame(pixels: IntArray, delayCs: Int, dither: Boolean) {
        require(pixels.size == width * height)
        val palette = Palette.of(pixels)
        val indices = Quantize.indices(pixels, width, height, palette, dither)
        // Graphic control: delay, no transparency, leave the frame in place.
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04))
        short(delayCs.coerceIn(2, 65535))
        out.write(0); out.write(0)
        // Image descriptor with a 256-entry local colour table.
        out.write(0x2C)
        short(0); short(0); short(width); short(height)
        out.write(0x87)
        for (i in 0 until 256) {
            val c = if (i < palette.colors.size) palette.colors[i] else 0
            out.write((c shr 16) and 0xFF); out.write((c shr 8) and 0xFF); out.write(c and 0xFF)
        }
        out.write(8)
        Lzw.encode(indices, 8, out)
    }

    fun finish() {
        out.write(0x3B)
        out.flush()
    }

    private fun short(value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }
}

/** Thrown when a GIF is damaged or too big to handle safely. */
class GifException(message: String) : Exception(message)

/**
 * Reads an animated GIF one frame at a time, handing back the whole picture as it looks at that
 * moment (frames are often only small changes on top of the previous one).
 */
object GifReader {
    const val MAX_SIDE = 4096
    const val MAX_FRAMES = 3000

    class Info(val width: Int, val height: Int, val frames: Int, val totalMs: Long)

    /** Calls [onFrame] with each full picture and how long it shows (milliseconds). Returns the size. */
    fun read(input: InputStream, onFrame: (pixels: IntArray, delayMs: Int) -> Unit): Info {
        val data = input.readBytes()
        var pos = 0
        fun u8(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else throw GifException("This GIF is cut short")
        fun u16(): Int = u8() or (u8() shl 8)
        fun table(size: Int): IntArray = IntArray(size) { (0xFF shl 24) or (u8() shl 16) or (u8() shl 8) or u8() }
        fun blocks(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val n = u8()
                if (n == 0) break
                if (pos + n > data.size) throw GifException("This GIF is cut short")
                out.write(data, pos, n)
                pos += n
            }
            return out.toByteArray()
        }

        val signature = String(data, 0, minOf(6, data.size), Charsets.US_ASCII)
        if (signature != "GIF87a" && signature != "GIF89a") throw GifException("This is not a GIF")
        pos = 6
        val width = u16()
        val height = u16()
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) throw GifException("This GIF is too big")
        val flags = u8()
        val background = u8()
        u8()
        val global = if (flags and 0x80 != 0) table(2 shl (flags and 7)) else null

        val canvas = IntArray(width * height)
        var saved: IntArray? = null
        var delayCs = 10
        var transparent = -1
        var disposal = 0
        var frames = 0
        var totalMs = 0L

        loop@ while (pos < data.size) {
            when (u8()) {
                0x21 -> {
                    val label = u8()
                    if (label == 0xF9) {
                        val body = blocks()
                        if (body.size >= 4) {
                            val packed = body[0].toInt() and 0xFF
                            disposal = (packed shr 2) and 7
                            delayCs = (body[1].toInt() and 0xFF) or ((body[2].toInt() and 0xFF) shl 8)
                            transparent = if (packed and 1 != 0) body[3].toInt() and 0xFF else -1
                        }
                    } else {
                        blocks()
                    }
                }
                0x2C -> {
                    val left = u16(); val top = u16(); val w = u16(); val h = u16()
                    val packed = u8()
                    val local = if (packed and 0x80 != 0) table(2 shl (packed and 7)) else null
                    val interlaced = packed and 0x40 != 0
                    val colors = local ?: global ?: IntArray(256) { (0xFF shl 24) or (it * 0x010101) }
                    val minCode = u8()
                    val compressed = blocks()
                    if (w <= 0 || h <= 0) continue@loop
                    if (disposal == 3) saved = canvas.copyOf()
                    val indices = ByteArray(w * h)
                    Lzw.decode(compressed, minCode, indices)
                    for (row in 0 until h) {
                        val y = top + (if (interlaced) interlacedRow(row, h) else row)
                        if (y !in 0 until height) continue
                        for (x in 0 until w) {
                            val cx = left + x
                            if (cx !in 0 until width) continue
                            val index = indices[row * w + x].toInt() and 0xFF
                            if (index == transparent || index >= colors.size) continue
                            canvas[y * width + cx] = colors[index]
                        }
                    }
                    // Browsers show 0 and 1 hundredths as 1/10 of a second; do the same.
                    val shown = if (delayCs <= 1) 10 else delayCs
                    onFrame(canvas.copyOf(), shown * 10)
                    totalMs += shown * 10
                    frames++
                    if (frames >= MAX_FRAMES) break@loop
                    // What to do before the next frame.
                    when (disposal) {
                        2 -> for (y in top until minOf(top + h, height)) for (x in left until minOf(left + w, width)) {
                            if (y >= 0 && x >= 0) canvas[y * width + x] = 0
                        }
                        3 -> saved?.copyInto(canvas)
                    }
                    delayCs = 10; transparent = -1; disposal = 0
                }
                0x3B -> break@loop
                else -> break@loop // unknown block: stop with what we have
            }
        }
        if (frames == 0) throw GifException("This GIF has no pictures")
        return Info(width, height, frames, totalMs)
    }

    /** GIF interlacing stores rows in four passes: every 8th from 0, every 8th from 4, every 4th from 2, every 2nd from 1. */
    fun interlacedRow(row: Int, height: Int): Int {
        val pass1 = (height + 7) / 8
        val pass2 = (height + 3) / 8
        val pass3 = (height + 1) / 4
        return when {
            row < pass1 -> row * 8
            row < pass1 + pass2 -> (row - pass1) * 8 + 4
            row < pass1 + pass2 + pass3 -> (row - pass1 - pass2) * 4 + 2
            else -> (row - pass1 - pass2 - pass3) * 2 + 1
        }
    }
}
