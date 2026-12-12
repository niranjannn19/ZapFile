package app.zapfile.core.audio

import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Writes a WAV file: a 44-byte header followed by plain 16-bit samples.
 * The header holds the total size, which is only known at the end, so [finish] goes back and fills it in.
 */
class WavWriter(private val file: RandomAccessFile, private val sampleRate: Int, private val channels: Int) {

    private var dataBytes = 0L

    init {
        file.setLength(0)
        file.write(header(0))
    }

    /** Writes [frames] frames of interleaved 16-bit samples (left, right, left, right...). */
    fun write(samples: ShortArray, frames: Int) {
        val count = frames * channels
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            val value = samples[i].toInt()
            bytes[i * 2] = value.toByte() // little-endian: low byte first
            bytes[i * 2 + 1] = (value shr 8).toByte()
        }
        file.write(bytes)
        dataBytes += bytes.size
    }

    fun finish() {
        file.seek(0)
        file.write(header(dataBytes))
    }

    private fun header(dataSize: Long): ByteArray = WavHeader.build(sampleRate, channels, dataSize)
}

/** The 44-byte header at the start of every simple WAV file. */
object WavHeader {
    fun build(sampleRate: Int, channels: Int, dataSize: Long): ByteArray {
        val header = ByteArray(44)
        fun text(at: Int, value: String) = value.forEachIndexed { i, c -> header[at + i] = c.code.toByte() }
        fun int(at: Int, value: Long) { for (i in 0 until 4) header[at + i] = (value shr (8 * i)).toByte() }
        fun short(at: Int, value: Int) { header[at] = value.toByte(); header[at + 1] = (value shr 8).toByte() }
        val blockAlign = channels * 2
        text(0, "RIFF")
        int(4, 36 + dataSize)
        text(8, "WAVE")
        text(12, "fmt ")
        int(16, 16) // size of the "fmt " part
        short(20, 1) // 1 = plain PCM samples
        short(22, channels)
        int(24, sampleRate.toLong())
        int(28, sampleRate.toLong() * blockAlign) // bytes per second
        short(32, blockAlign)
        short(34, 16) // bits per sample
        text(36, "data")
        int(40, dataSize)
        return header
    }

    fun writeTo(out: OutputStream, sampleRate: Int, channels: Int, dataSize: Long) = out.write(build(sampleRate, channels, dataSize))
}

/**
 * Changes the sample rate of sound, for example from 44,100 to 48,000 samples a second (Opus only takes 48,000).
 * Uses straight-line blending between neighbouring samples: simple, fast and fine for speech and music.
 * Feed it chunks one after another; it remembers where it was between chunks.
 */
class Resampler(private val fromRate: Int, private val toRate: Int, private val channels: Int) {

    private val step = fromRate.toDouble() / toRate
    private var position = 0.0 // where we are in the input, in frames, relative to the current chunk
    private val last = ShortArray(channels) // the last frame of the previous chunk
    private var hasLast = false

    val isNeeded: Boolean get() = fromRate != toRate

    /** Resamples [frames] interleaved frames and returns the new samples (also interleaved). */
    fun process(input: ShortArray, frames: Int): ShortArray {
        if (!isNeeded) return input.copyOf(frames * channels)
        // Pretend the previous chunk's last frame sits at index -1, so blending carries over smoothly.
        fun sample(frame: Int, channel: Int): Int = when {
            frame < 0 -> if (hasLast) last[channel].toInt() else input[channel].toInt()
            else -> input[frame * channels + channel].toInt()
        }
        // How many new frames fit before the last input frame.
        val count = if (position < frames - 1) kotlin.math.ceil((frames - 1 - position) / step).toInt() else 0
        val out = ShortArray(count * channels)
        for (n in 0 until count) {
            val index = kotlin.math.floor(position).toInt()
            val fraction = position - index
            for (channel in 0 until channels) {
                val a = sample(index, channel)
                val b = sample(index + 1, channel)
                out[n * channels + channel] = (a + (b - a) * fraction).toInt().coerceIn(-32768, 32767).toShort()
            }
            position += step
        }
        if (frames > 0) {
            for (channel in 0 until channels) last[channel] = input[(frames - 1) * channels + channel]
            hasLast = true
        }
        position -= frames // carry on from the same spot in the next chunk
        return out
    }
}
