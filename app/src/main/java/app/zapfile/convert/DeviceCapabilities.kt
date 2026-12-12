package app.zapfile.convert

import android.media.MediaCodecList
import android.os.Build
import app.zapfile.core.matrix.DeviceSupport
import app.zapfile.core.model.FileFormat

/**
 * Asks Android what this phone's chips can really do, so the app never offers a tool that would fail.
 * For example: HEIC output needs an HEVC encoder, AVIF input needs an AV1 decoder.
 */
class DeviceCapabilities : DeviceSupport {

    private val codecs by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }

    private fun hasEncoder(mime: String) = codecs.any { it.isEncoder && it.supportedTypes.any { type -> type.equals(mime, true) } }
    private fun hasDecoder(mime: String) = codecs.any { !it.isEncoder && it.supportedTypes.any { type -> type.equals(mime, true) } }

    override fun canRead(format: FileFormat): Boolean = when (format) {
        FileFormat.AVIF -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasDecoder("video/av01")
        FileFormat.HEIC -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        // Sound formats need a matching decoder on the phone.
        FileFormat.OGG -> hasDecoder("audio/vorbis")
        FileFormat.OPUS -> hasDecoder("audio/opus")
        FileFormat.AMR -> hasDecoder("audio/3gpp") || hasDecoder("audio/amr-wb")
        FileFormat.FLAC -> hasDecoder("audio/flac")
        FileFormat.M4A, FileFormat.AAC -> hasDecoder("audio/mp4a-latm")
        FileFormat.WEBM -> hasDecoder("video/x-vnd.on2.vp8") || hasDecoder("video/x-vnd.on2.vp9")
        else -> true
    }

    /** Video tools that make an MP4 need an H.264 video encoder and an AAC sound encoder. */
    override fun canRun(operationId: String): Boolean = when (operationId) {
        "compress-video", "mute-video" -> canWrite(FileFormat.MP4)
        else -> true
    }

    override fun canWrite(format: FileFormat): Boolean = when (format) {
        FileFormat.HEIC -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (hasEncoder("image/vnd.android.heic") || hasEncoder("video/hevc"))
        FileFormat.M4A -> hasEncoder("audio/mp4a-latm")
        FileFormat.MP4 -> hasEncoder("video/avc") && hasEncoder("audio/mp4a-latm")
        FileFormat.FLAC -> hasEncoder("audio/flac")
        // Opus files need the Opus encoder and the OGG file writer, both from Android 10.
        FileFormat.OPUS -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasEncoder("audio/opus")
        else -> true
    }
}
