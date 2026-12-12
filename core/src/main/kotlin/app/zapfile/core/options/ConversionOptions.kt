package app.zapfile.core.options

import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import app.zapfile.core.model.PageTools
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import kotlinx.serialization.Serializable

/**
 * Every choice a person can make before converting. Each tool only shows the few that matter to it
 * (see [optionGroups]); the rest are ignored. The defaults are what most people want.
 */
@Serializable
data class ConversionOptions(
    /** JPG quality from 50 to 100. */
    val jpgQuality: Int = 90,
    val resizeMode: ResizeMode = ResizeMode.LONGEST_SIDE,
    /** New length of the longest side, in pixels. */
    val resizeLongestSide: Int = 1920,
    /** New size as a percentage of the original. */
    val resizePercent: Int = 50,
    val imageCompression: ImageCompression = ImageCompression.MEDIUM,
    val pageSize: PageSize = PageSize.A4,
    val pageOrientation: PageOrientation = PageOrientation.AUTO,
    val pageMargin: PageMargin = PageMargin.SMALL,
    val pdfCompression: PdfCompression = PdfCompression.MEDIUM,
    /** MP3 quality in kilobits per second: 128, 192 or 320. */
    val mp3Bitrate: Int = 192,
    val wordLayout: WordLayout = WordLayout.EDITABLE,
    /** WebP: lossless keeps every pixel (bigger file); lossy uses the quality slider. */
    val webpLossless: Boolean = false,
    /** Rotate: 0, 90, 180 or 270 degrees, clockwise. */
    val rotateDegrees: Int = 90,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    /** Compress Video: the new height in pixels (1080, 720, 480), or 0 to keep the size. */
    val videoHeight: Int = 720,
    val videoQuality: VideoQuality = VideoQuality.MEDIUM,
    /** Extract: the folder the person picked to unpack into (a link from the system folder picker). */
    val destinationFolder: String? = null,

    // ---- PDF page tools ----
    /** Pages typed by the person, like "1-3, 5". Read with PageRanges. */
    val pageRanges: String = "",
    val splitMode: SplitMode = SplitMode.EACH_PAGE,
    /** Split every N pages. */
    val splitEvery: Int = 2,
    /** Rotate Pages: 90 = a quarter turn right, 270 = a quarter turn left, 180 = upside down. */
    val pageRotation: Int = 90,
    /** Rotate Pages and PDF to pictures: true = every page, false = only the pages in [pageRanges]. */
    val allPages: Boolean = true,
    /** Where several finished files go: one ZIP, or a folder the person picks ([destinationFolder]). */
    val bundle: Bundle = Bundle.ZIP,
    /** Organize Pages: the new page list, top to bottom. Empty means "no change". */
    val pageEdits: List<PageEdit> = emptyList(),

    // ---- PDF to pictures ----
    /** How sharp each page picture is, in dots per inch: 96, 150 or 300. */
    val imageDpi: Int = 150,

    // ---- Enlarge picture ----
    /** 2, 3 or 4 times bigger. */
    val upscaleFactor: Int = 2,
    val upscaleMethod: UpscaleMethod = UpscaleMethod.LANCZOS,
    val upscaleSharpen: Boolean = true,
    /** True: the AI model (sharper, slower). False: the fast Lanczos or bicubic enlarger. */
    val upscaleAi: Boolean = true,

    // ---- Video to GIF ----
    /** Where the GIF starts in the video, in seconds. */
    val gifStartSeconds: Double = 0.0,
    /** How long the GIF is, in seconds (at most [GifMath.MAX_SECONDS]). */
    val gifLengthSeconds: Double = 5.0,
    val gifFps: Int = 10,
    /** GIF width in pixels; the height follows the video's shape. */
    val gifWidth: Int = 480,
    val gifLoop: Boolean = true,
    /** Dithering mixes dots of nearby colours, so smooth areas look less blocky. */
    val gifDither: Boolean = true,

    // ---- Spreadsheets ----
    /** Excel to CSV: which sheet (0 = first). */
    val sheetIndex: Int = 0,
    /** Excel or CSV to PDF: how the table is laid out on the page. */
    val tableLayout: TableLayout = TableLayout.FIT_WIDTH,
    /** PDF to Excel: true puts every page on one sheet, false makes one sheet per page. */
    val excelOneSheet: Boolean = false,

    // ---- Text to PDF ----
    /** Letter size in points. */
    val textFontSize: Int = 12,

    // ---- SVG to pictures ----
    /** Output width in pixels; the height follows the drawing's shape. */
    val svgWidth: Int = 1024,
)

/** How Excel and CSV tables are put on PDF pages. */
enum class TableLayout { PORTRAIT, LANDSCAPE, FIT_WIDTH }

/** GIF choices and limits. */
object GifMath {
    const val MAX_SECONDS = 30.0
    val Fps = listOf(10, 15, 20)
    val Widths = listOf(320, 480, 640)
    val LengthChoices = listOf(3.0, 5.0, 10.0, 15.0, 30.0)

    /** The part of the video the GIF covers, kept inside the video and within the limit. */
    fun clip(startSeconds: Double, lengthSeconds: Double, videoSeconds: Double): Pair<Double, Double> {
        val start = startSeconds.coerceIn(0.0, (videoSeconds - 0.1).coerceAtLeast(0.0))
        val length = lengthSeconds.coerceIn(0.1, MAX_SECONDS).coerceAtMost(videoSeconds - start).coerceAtLeast(0.1)
        return start to length
    }

    /** The times (in milliseconds) of each frame to take. */
    fun frameTimesMs(startSeconds: Double, lengthSeconds: Double, fps: Int): List<Long> {
        val count = (lengthSeconds * fps).toInt().coerceAtLeast(1)
        return (0 until count).map { ((startSeconds + it.toDouble() / fps) * 1000).toLong() }
    }

    /** GIF delays are in hundredths of a second; spreads the rounding so the total time stays right. */
    fun delaysCs(frames: Int, fps: Int): List<Int> {
        var used = 0
        return (1..frames).map { i ->
            val target = (i * 100.0 / fps).toInt()
            (target - used).coerceAtLeast(2).also { used += it }
        }
    }

    /** A rough size estimate in bytes, so people know GIFs get big. */
    fun estimateBytes(width: Int, height: Int, fps: Int, seconds: Double): Long =
        (width.toLong() * height * fps * seconds * 0.35).toLong()
}

/** Text size choices for Text to PDF. */
val TextFontSizes = listOf(10, 12, 14, 16)

/** Width choices for SVG to pictures. */
val SvgWidths = listOf(512, 1024, 2048)

/** How Split PDF cuts: by typed ranges (one file per part), every N pages, or one file per page. */
enum class SplitMode { RANGES, EVERY_N, EACH_PAGE }

/** Several finished files go into one ZIP file, or straight into a folder. */
enum class Bundle { ZIP, FOLDER }

/** One page in Organize Pages: which original page (1 = first) and how much extra to turn it, clockwise. */
@Serializable
data class PageEdit(val page: Int, val rotation: Int = 0)

/** Lanczos keeps edges a little crisper; bicubic is a little softer and smoother. */
enum class UpscaleMethod { LANCZOS, BICUBIC }

/** The picture sharpness choices for PDF to pictures: screen, good, print. */
val ImageDpis = listOf(96, 150, 300)

/** The Enlarge choices. */
val UpscaleFactors = listOf(2, 3, 4)

/** Page turns offered by Rotate Pages, clockwise: right, left, upside down. */
val PageRotations = listOf(90, 270, 180)

/** How hard Compress Video squeezes: a share of the normal bitrate for the chosen size. */
enum class VideoQuality(val share: Double) { HIGH(1.0), MEDIUM(0.6), LOW(0.35) }

/** The sizes Compress Video offers. 0 means "keep the original size". */
val VideoHeights = listOf(0, 1080, 720, 480)

object VideoMath {
    /**
     * A sensible bitrate (bits per second) for H.264 video of this height:
     * about 8 Mbit/s for 1080p, scaled by the number of pixels, then by the quality share.
     */
    fun bitrateFor(height: Int, quality: VideoQuality): Int {
        val pixels = (height.coerceAtLeast(144).toDouble() * height * 16 / 9)
        val full = 8_000_000.0 * pixels / (1080.0 * 1920)
        return (full * quality.share).toInt().coerceIn(300_000, 20_000_000)
    }

    /** The height to aim for: never bigger than the video already is. */
    fun targetHeight(wanted: Int, original: Int): Int = if (wanted <= 0 || original in 1..wanted) original else wanted
}

/**
 * PDF to Word: EDITABLE keeps text (and pictures) you can edit;
 * EXACT turns each page into one picture, so it looks the same but the text cannot be edited.
 */
enum class WordLayout { EDITABLE, EXACT }

/** The MP3 qualities offered. 192 is the default: good sound, sensible size. */
val Mp3Bitrates = listOf(128, 192, 320)

enum class ResizeMode { LONGEST_SIDE, PERCENT }

/** How hard to shrink a picture: how big it may stay, and the JPG quality used. */
enum class ImageCompression(val maxLongestSide: Int, val jpgQuality: Int) {
    LIGHT(4096, 85),
    MEDIUM(2560, 75),
    STRONG(1600, 60),
}

/**
 * How hard to shrink a PDF.
 * LIGHT and MEDIUM only shrink the pictures inside, so text stays selectable.
 * PICTURES turns each page into a picture: smallest, but text can no longer be selected.
 */
enum class PdfCompression(val maxImageSide: Int, val jpgQuality: Int, val pageDpi: Int) {
    LIGHT(2000, 80, 0),
    MEDIUM(1400, 65, 0),
    PICTURES(0, 60, 110),
}

enum class PageSize { A4, FIT_IMAGE }

enum class PageOrientation { AUTO, PORTRAIT, LANDSCAPE }

/** Space around each picture on the page, in points (72 points = 1 inch). */
enum class PageMargin(val points: Float) { NONE(0f), SMALL(18f), LARGE(36f) }

/** The groups of settings a tool can show on its screen. */
enum class OptionGroup {
    JPG_QUALITY, RESIZE, IMAGE_COMPRESSION, PDF_PAGES, PDF_COMPRESSION, MP3_BITRATE, WORD_LAYOUT, WEBP_MODE, ROTATE, VIDEO_COMPRESSION,
    /** Split PDF: how to cut, and where the parts go. */
    SPLIT,
    /** A "pages" box: which pages to keep (Extract) or remove (Delete). */
    PAGE_RANGE,
    /** Rotate Pages: which way, and all or some pages. */
    PAGE_ROTATE,
    /** Organize Pages: the page thumbnails screen. */
    PAGE_ORGANIZER,
    /** PDF to pictures: sharpness, which pages, ZIP or folder. */
    PDF_EXPORT,
    /** Enlarge: how much bigger, method, sharpening. */
    UPSCALE,
    /** Video to GIF: part of the video, speed, size, loop, dithering. */
    GIF,
    /** Excel or CSV to PDF: table layout. */
    TABLE_PDF,
    /** Excel to CSV: which sheet. */
    SHEET_PICK,
    /** Text to PDF: letter size and margins. */
    TEXT_PDF,
    /** SVG to pictures: output width. */
    SVG_SIZE,
    /** PDF to Excel: one sheet or one per page. */
    PDF_TO_EXCEL,
}

private fun Tool.onlyImagesIn() = inputs.all { it.family == FormatFamily.IMAGE }

/** Which settings this tool shows. Worked out from what the tool does, so new tools get them for free. */
val Tool.optionGroups: Set<OptionGroup>
    get() = buildSet {
        when (kind) {
            ToolKind.CONVERT -> {
                // The quality slider is for formats that shrink pictures by dropping fine detail.
                if (output == FileFormat.JPG || output == FileFormat.WEBP || output == FileFormat.HEIC) add(OptionGroup.JPG_QUALITY)
                if (FileFormat.PDF in inputs && output?.family == FormatFamily.IMAGE) add(OptionGroup.PDF_EXPORT)
                if (output == FileFormat.GIF && inputs.all { it.family == FormatFamily.VIDEO }) add(OptionGroup.GIF)
                if (output == FileFormat.PDF && inputs.all { it.family == FormatFamily.SPREADSHEET }) add(OptionGroup.TABLE_PDF)
                if (output == FileFormat.CSV && FileFormat.XLSX in inputs) add(OptionGroup.SHEET_PICK)
                if (output == FileFormat.PDF && inputs == setOf(FileFormat.TXT)) add(OptionGroup.TEXT_PDF)
                if (inputs == setOf(FileFormat.SVG)) add(OptionGroup.SVG_SIZE)
                if (output == FileFormat.XLSX && FileFormat.PDF in inputs) add(OptionGroup.PDF_TO_EXCEL)
                if (output == FileFormat.WEBP) add(OptionGroup.WEBP_MODE)
                if (output == FileFormat.PDF && onlyImagesIn()) add(OptionGroup.PDF_PAGES)
                // Sound quality matters for formats that drop some detail to stay small.
                if (output == FileFormat.MP3 || output == FileFormat.M4A || output == FileFormat.OPUS) add(OptionGroup.MP3_BITRATE)
                if (output == FileFormat.DOCX && FileFormat.PDF in inputs) add(OptionGroup.WORD_LAYOUT)
            }
            ToolKind.COMPRESS -> {
                if (onlyImagesIn()) add(OptionGroup.IMAGE_COMPRESSION)
                if (FileFormat.PDF in inputs) add(OptionGroup.PDF_COMPRESSION)
                if (inputs.all { it.family == FormatFamily.VIDEO }) add(OptionGroup.VIDEO_COMPRESSION)
            }
            ToolKind.RESIZE -> add(OptionGroup.RESIZE)
            ToolKind.ROTATE -> add(OptionGroup.ROTATE)
            ToolKind.MUTE, ToolKind.ARCHIVE, ToolKind.EXTRACT -> Unit
            ToolKind.MERGE -> Unit
            ToolKind.UPSCALE -> add(OptionGroup.UPSCALE)
            ToolKind.PAGES -> when (id) {
                PageTools.SPLIT -> add(OptionGroup.SPLIT)
                PageTools.EXTRACT, PageTools.DELETE -> add(OptionGroup.PAGE_RANGE)
                PageTools.ROTATE -> add(OptionGroup.PAGE_ROTATE)
                PageTools.ORGANIZE -> add(OptionGroup.PAGE_ORGANIZER)
                else -> Unit
            }
        }
    }

/** True for tools that work on several files at once, like "Image to PDF" and "Merge PDF". */
val Tool.takesManyFiles: Boolean
    get() = kind == ToolKind.MERGE || kind == ToolKind.ARCHIVE || OptionGroup.PDF_PAGES in optionGroups

/** The smallest number of files the tool needs before it can start. */
/**
 * True when one input file can give several finished files, so the person chooses ZIP or a folder:
 * Split PDF, and PDF to pictures.
 */
val Tool.makesManyFiles: Boolean
    get() = OptionGroup.SPLIT in optionGroups || OptionGroup.PDF_EXPORT in optionGroups

/**
 * True for tools that work on one file at a time but can be given many files: each file is converted
 * on its own with the same settings ("batch"). Tools whose settings depend on the one file
 * (page numbers, a part of a video, a sheet name) or that make several files from one are left out.
 */
val Tool.supportsBatch: Boolean
    get() {
        if (anyFile || takesManyFiles || makesManyFiles) return false
        if (kind !in setOf(ToolKind.CONVERT, ToolKind.COMPRESS, ToolKind.RESIZE, ToolKind.ROTATE, ToolKind.MUTE, ToolKind.UPSCALE)) return false
        val perFile = setOf(OptionGroup.GIF, OptionGroup.SHEET_PICK, OptionGroup.PAGE_RANGE, OptionGroup.PAGE_ROTATE, OptionGroup.PAGE_ORGANIZER, OptionGroup.SPLIT)
        return optionGroups.none { it in perFile }
    }

/** Most files one batch takes, so a job stays a sensible size. */
const val MAX_BATCH_FILES = 100

val Tool.minFiles: Int
    get() = if (kind == ToolKind.MERGE) 2 else 1

/**
 * The format that comes out when [input] goes into this tool.
 * Tools that keep the format (compress, resize, rotate) save formats the app cannot write
 * as the closest one it can: HEIC and AVIF photos become JPG, GIF becomes PNG (it keeps see-through parts).
 */
fun Tool.outputFormatFor(input: FileFormat): FileFormat = output ?: when (input) {
    FileFormat.HEIC, FileFormat.AVIF -> FileFormat.JPG
    FileFormat.GIF, FileFormat.SVG -> FileFormat.PNG
    else -> input
}
