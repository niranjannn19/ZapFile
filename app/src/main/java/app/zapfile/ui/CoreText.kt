package app.zapfile.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.zapfile.R
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import app.zapfile.core.model.Note
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.pdf.PageSelection
import app.zapfile.core.pdf.ProblemCode

/*
 * The converter core is plain Kotlin and only knows English. Everything it says to people
 * (format names, tool names, notes, page problems) is shown through here, from strings.xml,
 * so it can be translated. Written as plain `when` lists (not looked up by name) so the
 * release build's resource shrinking keeps every string. Made by core_text.py.
 */
object CoreText {

    fun formatLabel(context: Context, format: FileFormat): String = when (format) {
        FileFormat.HTML -> context.getString(R.string.format_html_label)
        FileFormat.TXT -> context.getString(R.string.format_txt_label)
        else -> format.label
    }

    @StringRes
    fun formatDescriptionRes(format: FileFormat): Int = when (format) {
        FileFormat.PDF -> R.string.format_pdf
        FileFormat.DOCX -> R.string.format_docx
        FileFormat.TXT -> R.string.format_txt
        FileFormat.HTML -> R.string.format_html
        FileFormat.PPTX -> R.string.format_pptx
        FileFormat.XLSX -> R.string.format_xlsx
        FileFormat.CSV -> R.string.format_csv
        FileFormat.EPUB -> R.string.format_epub
        FileFormat.JPG -> R.string.format_jpg
        FileFormat.PNG -> R.string.format_png
        FileFormat.HEIC -> R.string.format_heic
        FileFormat.WEBP -> R.string.format_webp
        FileFormat.BMP -> R.string.format_bmp
        FileFormat.GIF -> R.string.format_gif
        FileFormat.SVG -> R.string.format_svg
        FileFormat.AVIF -> R.string.format_avif
        FileFormat.MP3 -> R.string.format_mp3
        FileFormat.M4A -> R.string.format_m4a
        FileFormat.WAV -> R.string.format_wav
        FileFormat.FLAC -> R.string.format_flac
        FileFormat.OGG -> R.string.format_ogg
        FileFormat.OPUS -> R.string.format_opus
        FileFormat.AMR -> R.string.format_amr
        FileFormat.AAC -> R.string.format_aac
        FileFormat.MP4 -> R.string.format_mp4
        FileFormat.MOV -> R.string.format_mov
        FileFormat.MKV -> R.string.format_mkv
        FileFormat.WEBM -> R.string.format_webm
        FileFormat.THREE_GP -> R.string.format_three_gp
        FileFormat.AVI -> R.string.format_avi
        FileFormat.ZIP -> R.string.format_zip
        FileFormat.SEVEN_Z -> R.string.format_seven_z
        FileFormat.TAR -> R.string.format_tar
        FileFormat.TAR_GZ -> R.string.format_tar_gz
        FileFormat.GZ -> R.string.format_gz
    }

    @StringRes
    fun familyRes(family: FormatFamily): Int = when (family) {
        FormatFamily.DOCUMENT -> R.string.family_document
        FormatFamily.IMAGE -> R.string.family_image
        FormatFamily.AUDIO -> R.string.family_audio
        FormatFamily.VIDEO -> R.string.family_video
        FormatFamily.ARCHIVE -> R.string.family_archive
        FormatFamily.SPREADSHEET -> R.string.family_spreadsheet
        FormatFamily.EBOOK -> R.string.family_ebook
    }

    @StringRes
    fun noteRes(note: Note): Int = when (note) {
        Note.GIF_FIRST_FRAME -> R.string.note_gif_first_frame
        Note.JPG_NO_TRANSPARENCY -> R.string.note_jpg_no_transparency
        Note.BMP_BIG -> R.string.note_bmp_big
        Note.SVG_JPG_WHITE -> R.string.note_svg_jpg_white
        Note.SVG_EFFECTS -> R.string.note_svg_effects
        Note.UPSCALE -> R.string.note_upscale
        Note.PDF_TO_IMAGES -> R.string.note_pdf_to_images
        Note.PDF_TO_DOCX -> R.string.note_pdf_to_docx
        Note.PDF_TO_TXT -> R.string.note_pdf_to_txt
        Note.TXT_TO_PDF -> R.string.note_txt_to_pdf
        Note.HTML_TO_PDF -> R.string.note_html_to_pdf
        Note.PPTX_TO_PDF -> R.string.note_pptx_to_pdf
        Note.EPUB_TO_PDF -> R.string.note_epub_to_pdf
        Note.DOCX_TO_PDF -> R.string.note_docx_to_pdf
        Note.WAV_LARGE -> R.string.note_wav_large
        Note.SUBTITLES_DROPPED -> R.string.note_subtitles_dropped
        Note.AVI_OLD -> R.string.note_avi_old
        Note.COMPRESS_VIDEO -> R.string.note_compress_video
        Note.ARCHIVE_PASSWORD -> R.string.note_archive_password
        Note.XLSX_TO_CSV -> R.string.note_xlsx_to_csv
        Note.XLSX_TO_PDF -> R.string.note_xlsx_to_pdf
        Note.PDF_TO_XLSX -> R.string.note_pdf_to_xlsx
        Note.VIDEO_TO_GIF -> R.string.note_video_to_gif
        Note.GIF_TO_MP4 -> R.string.note_gif_to_mp4
    }

    /** Title and subtitle of the tools that are not a plain format change. */
    private fun operationRes(id: String): Pair<Int, Int>? = when (id) {
        "compress-image" -> R.string.op_compress_image to R.string.op_compress_image_sub
        "resize-image" -> R.string.op_resize_image to R.string.op_resize_image_sub
        "rotate-image" -> R.string.op_rotate_image to R.string.op_rotate_image_sub
        "upscale-image" -> R.string.op_upscale_image to R.string.op_upscale_image_sub
        "compress-pdf" -> R.string.op_compress_pdf to R.string.op_compress_pdf_sub
        "merge-pdf" -> R.string.op_merge_pdf to R.string.op_merge_pdf_sub
        "split-pdf" -> R.string.op_split_pdf to R.string.op_split_pdf_sub
        "extract-pages" -> R.string.op_extract_pages to R.string.op_extract_pages_sub
        "delete-pages" -> R.string.op_delete_pages to R.string.op_delete_pages_sub
        "rotate-pages" -> R.string.op_rotate_pages to R.string.op_rotate_pages_sub
        "organize-pages" -> R.string.op_organize_pages to R.string.op_organize_pages_sub
        "compress-video" -> R.string.op_compress_video to R.string.op_compress_video_sub
        "mute-video" -> R.string.op_mute_video to R.string.op_mute_video_sub
        "create-zip" -> R.string.op_create_zip to R.string.op_create_zip_sub
        "create-tar-gz" -> R.string.op_create_tar_gz to R.string.op_create_tar_gz_sub
        "create-tar" -> R.string.op_create_tar to R.string.op_create_tar_sub
        "extract-archive" -> R.string.op_extract_archive to R.string.op_extract_archive_sub
        else -> null
    }

    fun title(context: Context, tool: Tool): String {
        operationRes(tool.id)?.let { return context.getString(it.first) }
        val output = tool.output
        if (tool.kind != ToolKind.CONVERT || output == null || tool.inputs.isEmpty()) return tool.title
        val from = if (tool.inputs.size == 1) formatLabel(context, tool.inputs.single())
        else context.getString(familyRes(tool.inputs.first().family))
        return context.getString(R.string.tool_from_to, from, formatLabel(context, output))
    }

    fun subtitle(context: Context, tool: Tool): String {
        operationRes(tool.id)?.let { return context.getString(it.second) }
        val output = tool.output
        if (tool.kind != ToolKind.CONVERT || output == null || tool.inputs.isEmpty()) return tool.subtitle
        val from = if (tool.inputs.size == 1) context.getString(formatDescriptionRes(tool.inputs.single()))
        else tool.inputs.joinToString(context.getString(R.string.list_separator)) { formatLabel(context, it) }
        return context.getString(R.string.tool_from_to, from, context.getString(formatDescriptionRes(output)))
    }

    /** All the tool's notes as one paragraph, or null when there are none. */
    fun notes(context: Context, tool: Tool): String? =
        tool.notes.joinToString(" ") { context.getString(noteRes(it)) }.ifEmpty { null }

    fun problem(context: Context, problem: PageSelection.Problem): String {
        val a = problem.args
        return when (problem.code) {
            ProblemCode.TYPE_PAGES -> context.getString(R.string.problem_type_pages)
            ProblemCode.PAGES_START_AT_ONE -> context.getString(R.string.problem_pages_start_at_one)
            ProblemCode.PAGE_MISSING -> context.resources.getQuantityString(R.plurals.problem_page_missing, a[1] as Int, a[0], a[1])
            ProblemCode.LOW_TO_HIGH -> context.getString(R.string.problem_low_to_high, a[0], a[1])
            ProblemCode.NOT_A_NUMBER -> context.getString(R.string.problem_not_a_number, a[0])
            ProblemCode.DELETE_EVERY_PAGE -> context.getString(R.string.problem_delete_every_page)
            ProblemCode.ONE_PAGE_SPLIT -> context.getString(R.string.problem_one_page_split)
            ProblemCode.ARRANGE_FIRST -> context.getString(R.string.problem_arrange_first)
            ProblemCode.PICTURE_TOO_LARGE -> context.getString(R.string.problem_picture_too_large, a[0], a[1])
            ProblemCode.FACTOR_TOO_LARGE -> context.getString(R.string.problem_factor_too_large, a[0], a[1])
        }
    }
}

/** The tool's name in the app's language. */
@Composable
fun Tool.titleText(): String = CoreText.title(LocalContext.current, this)

/** The tool's one-line description in the app's language. */
@Composable
fun Tool.subtitleText(): String = CoreText.subtitle(LocalContext.current, this)

/** A format's short name, like "PDF" or "Text". */
@Composable
fun FileFormat.labelText(): String = CoreText.formatLabel(LocalContext.current, this)

/** A format in plain words, like "iPhone photo". */
@Composable
fun FileFormat.descriptionText(): String = LocalContext.current.getString(CoreText.formatDescriptionRes(this))
