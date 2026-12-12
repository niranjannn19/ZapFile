package app.zapfile.core.plugins

import app.zapfile.core.matrix.ConverterPlugin
import app.zapfile.core.model.Fidelity
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FileFormat.AVI
import app.zapfile.core.model.FileFormat.AVIF
import app.zapfile.core.model.FileFormat.BMP
import app.zapfile.core.model.FileFormat.GIF
import app.zapfile.core.model.FileFormat.WEBP
import app.zapfile.core.model.FileFormat.DOCX
import app.zapfile.core.model.FileFormat.HEIC
import app.zapfile.core.model.FileFormat.JPG
import app.zapfile.core.model.FileFormat.MKV
import app.zapfile.core.model.FileFormat.MOV
import app.zapfile.core.model.FileFormat.MP3
import app.zapfile.core.model.FileFormat.MP4
import app.zapfile.core.model.FileFormat.PDF
import app.zapfile.core.model.FileFormat.PNG
import app.zapfile.core.model.FileFormat.THREE_GP
import app.zapfile.core.model.FileFormat.WEBM
import app.zapfile.core.model.Note
import app.zapfile.core.model.Operation
import app.zapfile.core.model.PageTools
import app.zapfile.core.model.Route
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.model.ToolKind

/*
 * The first four plugins (the "MVP"). Each one only DESCRIBES what it can do.
 * To add a conversion later, add a Route line here (or write a new plugin and add it
 * to AllPlugins at the bottom). Nothing else needs to change.
 */

private const val ANDROID_9 = 28
private const val ANDROID_10 = 29
private const val ANDROID_12 = 31

/** Picture formats the app can open, and the ones it can create. */
val ReadableImages = listOf(JPG, PNG, HEIC, WEBP, BMP, GIF, AVIF)
val WritableImages = listOf(JPG, PNG, WEBP, BMP, HEIC)

/** Formats that can have see-through parts. */
private val MayBeSeeThrough = setOf(PNG, WEBP, GIF, AVIF)

/** The oldest Android version that can open this picture format. */
private fun readSdk(format: FileFormat) = when (format) {
    HEIC -> ANDROID_9
    AVIF -> ANDROID_12
    else -> 26
}

object ImagePlugin : ConverterPlugin {
    override val id = "image"

    /** Every picture format to every other one, with an honest note where something changes. */
    override val routes = ReadableImages.flatMap { from ->
        WritableImages.filter { it != from }.map { to ->
            val notes = buildList {
                if (from == GIF) add(Note.GIF_FIRST_FRAME)
                if (to == JPG && from in MayBeSeeThrough) add(Note.JPG_NO_TRANSPARENCY)
                if (to == BMP) add(Note.BMP_BIG)
            }
            Route(
                from = from,
                to = to,
                fidelity = if (to == PNG || to == BMP) Fidelity.PERFECT else Fidelity.GOOD,
                notes = notes,
                minSdk = maxOf(readSdk(from), if (to == HEIC) ANDROID_10 else 26),
            )
        }
    } + listOf(PNG, JPG).map { to ->
        // SVG drawings are drawn at the size you choose, so they stay sharp.
        Route(
            from = FileFormat.SVG,
            to = to,
            fidelity = Fidelity.GOOD,
            notes = listOfNotNull(Note.SVG_JPG_WHITE.takeIf { to == JPG }, Note.SVG_EFFECTS),
        )
    }

    override val operations = listOf(
        Operation(
            id = "compress-image",
            kind = ToolKind.COMPRESS,
            title = "Compress Image",
            subtitle = "Shrink photos, keep them sharp",
            inputs = setOf(JPG, PNG, HEIC, WEBP),
            category = ToolCategory.IMAGES,
        ),
        Operation(
            id = "resize-image",
            kind = ToolKind.RESIZE,
            title = "Resize Image",
            subtitle = "Change size in pixels or percent",
            inputs = ReadableImages.toSet(),
            category = ToolCategory.IMAGES,
            keywords = setOf("dimensions", "pixels"),
        ),
        Operation(
            id = "rotate-image",
            kind = ToolKind.ROTATE,
            title = "Rotate or Flip Image",
            subtitle = "Turn a picture or mirror it",
            inputs = ReadableImages.toSet(),
            category = ToolCategory.IMAGES,
            fidelity = Fidelity.PERFECT,
            keywords = setOf("rotate", "flip", "mirror", "turn", "sideways", "upside"),
        ),
        Operation(
            id = "upscale-image",
            kind = ToolKind.UPSCALE,
            title = "Enlarge Picture",
            subtitle = "Make a picture 2, 3 or 4 times bigger",
            inputs = ReadableImages.toSet(),
            category = ToolCategory.IMAGES,
            notes = listOf(Note.UPSCALE),
            keywords = setOf("upscale", "enlarge", "bigger", "larger", "increase", "resolution", "hd", "sharpen", "zoom", "ai", "esrgan", "enhance"),
        ),
        Operation(
            id = "image-to-sticker",
            kind = ToolKind.CONVERT,
            title = "Image to WhatsApp Sticker",
            subtitle = "Convert any picture into a 512x512 WebP sticker",
            inputs = ReadableImages.toSet(),
            output = WEBP,
            category = ToolCategory.IMAGES,
            fidelity = Fidelity.GOOD,
            keywords = setOf("sticker", "whatsapp", "wa", "stiker"),
        ),
    )
}

object PdfPlugin : ConverterPlugin {
    override val id = "pdf"

    override val routes = ReadableImages.map { from ->
        Route(
            from = from,
            to = PDF,
            fidelity = if (from == JPG || from == PNG) Fidelity.PERFECT else Fidelity.GOOD,
            notes = listOfNotNull(Note.GIF_FIRST_FRAME.takeIf { from == GIF }),
            minSdk = readSdk(from),
        )
    } + listOf(JPG, PNG).map { to ->
        // Each page becomes one picture. Several pages come out as a ZIP or into a folder.
        Route(
            from = PDF,
            to = to,
            fidelity = Fidelity.GOOD,
            notes = listOf(Note.PDF_TO_IMAGES),
        )
    }

    private fun pages(id: String, title: String, subtitle: String, keywords: Set<String>, notes: List<Note> = emptyList()) = Operation(
        id = id,
        kind = ToolKind.PAGES,
        title = title,
        subtitle = subtitle,
        inputs = setOf(PDF),
        output = PDF,
        category = ToolCategory.PDF_TOOLS,
        fidelity = Fidelity.PERFECT,
        notes = notes,
        keywords = keywords + setOf("pages", "page"),
    )

    override val operations = listOf(
        Operation(
            id = "compress-pdf",
            kind = ToolKind.COMPRESS,
            title = "Compress PDF",
            subtitle = "Make a PDF smaller to send",
            inputs = setOf(PDF),
            category = ToolCategory.PDF_TOOLS,
        ),
        Operation(
            id = "merge-pdf",
            kind = ToolKind.MERGE,
            title = "Merge PDF",
            subtitle = "Join several PDFs into one",
            inputs = setOf(PDF),
            output = PDF,
            category = ToolCategory.PDF_TOOLS,
            fidelity = Fidelity.PERFECT,
        ),
        pages(
            PageTools.SPLIT, "Split PDF", "Cut a PDF into several smaller PDFs",
            setOf("split", "cut", "separate", "divide", "break"),
        ),
        pages(
            PageTools.EXTRACT, "Extract Pages", "Keep only the pages you choose",
            setOf("extract", "keep", "pick", "select", "choose", "save"),
        ),
        pages(
            PageTools.DELETE, "Delete Pages", "Remove pages you don't need",
            setOf("delete", "remove", "erase", "drop"),
        ),
        pages(
            PageTools.ROTATE, "Rotate PDF Pages", "Turn all pages or just some",
            setOf("rotate", "turn", "sideways", "upside", "landscape", "portrait"),
        ),
        pages(
            PageTools.ORGANIZE, "Organize Pages", "Move, turn or remove pages, with previews",
            setOf("organize", "reorder", "rearrange", "arrange", "move", "sort", "order", "thumbnails"),
        ),
    )
}

object OfficePlugin : ConverterPlugin {
    override val id = "office"

    override val routes = listOf(
        // These warnings say honestly what the on-phone engines do (see OfficeEngine in the app).
        Route(
            PDF, DOCX, Fidelity.APPROXIMATE,
            notes = listOf(Note.PDF_TO_DOCX),
        ),
        Route(
            PDF, FileFormat.TXT, Fidelity.APPROXIMATE,
            notes = listOf(Note.PDF_TO_TXT),
        ),
        Route(
            FileFormat.TXT, PDF, Fidelity.GOOD,
            notes = listOf(Note.TXT_TO_PDF),
        ),
        Route(
            FileFormat.HTML, PDF, Fidelity.APPROXIMATE,
            notes = listOf(Note.HTML_TO_PDF),
        ),
        Route(
            FileFormat.PPTX, PDF, Fidelity.APPROXIMATE,
            notes = listOf(Note.PPTX_TO_PDF),
        ),
        Route(
            FileFormat.EPUB, PDF, Fidelity.APPROXIMATE,
            notes = listOf(Note.EPUB_TO_PDF),
        ),
        Route(
            DOCX, PDF, Fidelity.APPROXIMATE,
            notes = listOf(Note.DOCX_TO_PDF),
        ),
    )
}

/** Sound formats the app can open and create, and the videos whose sound it can take out. */
val ReadableAudio = listOf(FileFormat.MP3, FileFormat.M4A, FileFormat.WAV, FileFormat.FLAC, FileFormat.OGG, FileFormat.OPUS, FileFormat.AMR, FileFormat.AAC)
val WritableAudio = listOf(FileFormat.MP3, FileFormat.M4A, FileFormat.WAV, FileFormat.FLAC, FileFormat.OPUS)
val ReadableVideo = listOf(MP4, MOV, MKV, WEBM, THREE_GP, AVI)

/** Lossless formats: nothing is lost going between them. */
private val LosslessAudio = setOf(FileFormat.WAV, FileFormat.FLAC)

object MediaPlugin : ConverterPlugin {
    override val id = "media"

    /** Any sound (or the sound of any video) to any sound format the app can write. */
    override val routes = (ReadableAudio + ReadableVideo).flatMap { from ->
        WritableAudio.filter { it != from }.map { to ->
            Route(
                from = from,
                to = to,
                fidelity = if (from in LosslessAudio && to in LosslessAudio) Fidelity.PERFECT else Fidelity.GOOD,
                notes = listOfNotNull(Note.WAV_LARGE.takeIf { to == FileFormat.WAV }),
                // Android 10 added the Opus encoder and the OGG file writer.
                minSdk = if (to == FileFormat.OPUS) ANDROID_10 else 26,
            )
        }
    }
}

/** Video to video: any video to MP4 (H.264 picture, AAC sound), Compress Video and Mute Video. */
object VideoPlugin : ConverterPlugin {
    override val id = "video"

    override val routes = ReadableVideo.filter { it != MP4 }.map { from ->
        Route(
            from = from,
            to = MP4,
            fidelity = Fidelity.GOOD,
            notes = when (from) {
                MKV, WEBM -> listOf(Note.SUBTITLES_DROPPED)
                AVI -> listOf(Note.AVI_OLD)
                else -> emptyList()
            },
        )
    }

    override val operations = listOf(
        Operation(
            id = "compress-video",
            kind = ToolKind.COMPRESS,
            title = "Compress Video",
            subtitle = "Make a video smaller to send",
            inputs = ReadableVideo.toSet(),
            output = MP4,
            category = ToolCategory.VIDEO,
            notes = listOf(Note.COMPRESS_VIDEO),
        ),
        Operation(
            id = "mute-video",
            kind = ToolKind.MUTE,
            title = "Mute Video",
            subtitle = "Remove the sound from a video",
            inputs = ReadableVideo.toSet(),
            output = MP4,
            category = ToolCategory.VIDEO,
            keywords = setOf("mute", "remove", "sound"),
        ),
        Operation(
            id = "video-to-sticker",
            kind = ToolKind.CONVERT,
            title = "Video to WhatsApp Sticker",
            subtitle = "Extract a 512x512 WebP sticker from a video",
            inputs = ReadableVideo.toSet(),
            output = WEBP,
            category = ToolCategory.VIDEO,
            fidelity = Fidelity.GOOD,
            keywords = setOf("sticker", "whatsapp", "wa", "stiker", "video"),
        ),
    )
}

/** Archives the app can unpack. RAR is not here: there is no free, permissive way to open it. */
val ExtractableArchives = listOf(FileFormat.ZIP, FileFormat.SEVEN_Z, FileFormat.TAR, FileFormat.TAR_GZ, FileFormat.GZ)

/** Packing files into one archive, and unpacking archives into a folder. */
object ArchivePlugin : ConverterPlugin {
    override val id = "archive"

    private fun create(id: String, format: FileFormat, title: String, subtitle: String) = Operation(
        id = id,
        kind = ToolKind.ARCHIVE,
        title = title,
        subtitle = subtitle,
        inputs = emptySet(),
        output = format,
        category = ToolCategory.ARCHIVES,
        fidelity = Fidelity.PERFECT,
        keywords = setOf("zip", "archive", "pack"),
        anyFile = true,
    )

    override val operations = listOf(
        create("create-zip", FileFormat.ZIP, "Create ZIP", "Pack files into one .zip"),
        create("create-tar-gz", FileFormat.TAR_GZ, "Create TAR.GZ", "Pack files into one .tar.gz"),
        create("create-tar", FileFormat.TAR, "Create TAR", "Pack files into one .tar (not squeezed)"),
        Operation(
            id = "extract-archive",
            kind = ToolKind.EXTRACT,
            title = "Extract Archive",
            subtitle = "Unpack ZIP, 7Z, TAR or GZ into a folder",
            inputs = ExtractableArchives.toSet(),
            category = ToolCategory.ARCHIVES,
            fidelity = Fidelity.PERFECT,
            notes = listOf(Note.ARCHIVE_PASSWORD),
            keywords = setOf("unzip", "extract", "unpack", "open"),
        ),
    )
}

/** Spreadsheets: Excel and CSV between each other and to PDF, and simple tables out of PDFs. */
object DataPlugin : ConverterPlugin {
    override val id = "data"

    override val routes = listOf(
        Route(FileFormat.CSV, FileFormat.XLSX, Fidelity.PERFECT),
        Route(
            FileFormat.XLSX, FileFormat.CSV, Fidelity.GOOD,
            notes = listOf(Note.XLSX_TO_CSV),
        ),
        Route(
            FileFormat.XLSX, PDF, Fidelity.GOOD,
            notes = listOf(Note.XLSX_TO_PDF),
        ),
        Route(FileFormat.CSV, PDF, Fidelity.GOOD),
        Route(
            PDF, FileFormat.XLSX, Fidelity.APPROXIMATE,
            notes = listOf(Note.PDF_TO_XLSX),
        ),
    )
}

/** Video to GIF, and GIF back to MP4 video. */
object GifPlugin : ConverterPlugin {
    override val id = "gif"

    override val routes = ReadableVideo.map { from ->
        Route(
            from = from,
            to = GIF,
            fidelity = Fidelity.GOOD,
            notes = listOf(Note.VIDEO_TO_GIF),
            keywords = setOf("maker", "animated", "animation", "meme"),
        )
    } + Route(
        GIF, MP4, Fidelity.GOOD,
        notes = listOf(Note.GIF_TO_MP4),
    )

    override val operations = listOf(
        Operation(
            id = "gif-to-sticker",
            kind = ToolKind.CONVERT,
            title = "GIF to WhatsApp Sticker",
            subtitle = "Convert a GIF into a 512x512 WebP sticker",
            inputs = setOf(GIF),
            output = WEBP,
            category = ToolCategory.IMAGES,
            fidelity = Fidelity.GOOD,
            keywords = setOf("sticker", "whatsapp", "wa", "stiker", "gif"),
        ),
    )
}

/** Every plugin in the app. The matrix is built from this list. */
val AllPlugins: List<ConverterPlugin> = listOf(ImagePlugin, PdfPlugin, OfficePlugin, MediaPlugin, VideoPlugin, ArchivePlugin, DataPlugin, GifPlugin)
