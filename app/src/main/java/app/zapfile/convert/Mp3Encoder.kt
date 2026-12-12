package app.zapfile.convert

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.OutputStream

/**
 * Turns plain sound samples into MP3, using jump3r (LAME rewritten in Java, so no native code).
 * We wire LAME's parts together ourselves, because jump3r's ready-made wrapper needs desktop Java (javax.sound).
 */
class Mp3Encoder(sampleRate: Int, private val channels: Int, bitrateKbps: Int, private val out: OutputStream) {

    private val lame = Lame()
    private val flags: LameGlobalFlags
    private var buffer = ByteArray(0)

    init {
        require(channels == 1 || channels == 2) { "MP3 holds 1 or 2 channels" }
        // LAME is built from many small parts that need to know about each other.
        val gain = GainAnalysis()
        val bits = BitStream()
        val presets = Presets()
        val quantizeTools = QuantizePVT()
        val quantize = Quantize()
        val vbrTag = VBRTag()
        val version = Version()
        val id3 = ID3Tag()
        val reservoir = Reservoir()
        val takehiro = Takehiro()
        val parse = Parse()
        val mpg = MPGLib()
        val mpgInterface = Interface()
        val common = Common()
        lame.setModules(gain, bits, presets, quantizeTools, quantize, vbrTag, version, id3, mpg)
        bits.setModules(gain, mpg, version, vbrTag)
        id3.setModules(bits, version)
        presets.setModules(lame)
        quantize.setModules(bits, reservoir, quantizeTools, takehiro)
        quantizeTools.setModules(takehiro, reservoir, lame.enc.psy)
        reservoir.setModules(bits)
        takehiro.setModules(quantizeTools)
        vbrTag.setModules(lame, bits, version)
        parse.setModules(version, id3, presets)
        mpg.setModules(mpgInterface, common)
        mpgInterface.setModules(vbrTag, common)

        flags = lame.lame_init()
        flags.num_channels = channels
        flags.in_samplerate = sampleRate // LAME changes the sample rate itself if MP3 needs another one
        flags.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        flags.VBR = VbrMode.vbr_off // constant bitrate: the size is predictable
        flags.brate = bitrateKbps
        flags.quality = 5 // LAME's "medium" speed/quality balance; good sound and fast enough on a phone
        id3.id3tag_init(flags)
        flags.write_id3tag_automatic = false
        flags.findReplayGain = false
        check(lame.lame_init_params(flags) >= 0) { "The MP3 encoder did not accept these settings" }
    }

    /** Encodes [count] samples per channel. Samples are 16-bit values (-32768..32767). */
    fun encode(left: IntArray, right: IntArray, count: Int) {
        if (count == 0) return
        // LAME wants 32-bit samples, so 16-bit values are moved up by 16 bits.
        for (i in 0 until count) {
            left[i] = left[i] shl 16
            right[i] = right[i] shl 16
        }
        val needed = (1.25 * count).toInt() + 7200
        if (buffer.size < needed) buffer = ByteArray(needed)
        val written = lame.lame_encode_buffer_int(flags, left, if (channels == 2) right else left, count, buffer, 0, buffer.size)
        check(written >= 0) { "MP3 encoding failed ($written)" }
        out.write(buffer, 0, written)
    }

    /** Writes the last bit of sound and closes the encoder. */
    fun finish() {
        if (buffer.size < 7200) buffer = ByteArray(7200)
        val written = lame.lame_encode_flush(flags, buffer, 0, buffer.size)
        if (written > 0) out.write(buffer, 0, written)
        lame.lame_close(flags)
    }
}
