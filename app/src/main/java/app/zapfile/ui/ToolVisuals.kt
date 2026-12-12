package app.zapfile.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Gif
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoSizeSelectLarge
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.ui.graphics.vector.ImageVector
import app.zapfile.R
import app.zapfile.convert.FailureReason
import app.zapfile.core.model.Fidelity
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.model.ToolKind
import app.zapfile.core.model.PageTools
import app.zapfile.core.options.Bundle
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.makesManyFiles

/*
 * How things from the matrix LOOK: icons and labels.
 * The matrix itself knows nothing about the screen, so this is the only file that pairs the two.
 */

/** Picks an icon from what the tool does. New tools get a sensible icon without any extra work. */
fun Tool.icon(): ImageVector = when (kind) {
    ToolKind.COMPRESS -> Icons.Outlined.Compress
    ToolKind.MERGE -> Icons.AutoMirrored.Outlined.CallMerge
    ToolKind.RESIZE -> Icons.Outlined.PhotoSizeSelectLarge
    ToolKind.ROTATE -> Icons.AutoMirrored.Outlined.RotateRight
    ToolKind.MUTE -> Icons.AutoMirrored.Outlined.VolumeOff
    ToolKind.ARCHIVE -> Icons.Outlined.FolderZip
    ToolKind.EXTRACT -> Icons.Outlined.Unarchive
    ToolKind.UPSCALE -> Icons.Outlined.ZoomOutMap
    ToolKind.PAGES -> when (id) {
        PageTools.SPLIT -> Icons.Outlined.ContentCut
        PageTools.EXTRACT -> Icons.Outlined.FilterNone
        PageTools.DELETE -> Icons.Outlined.Delete
        PageTools.ROTATE -> Icons.AutoMirrored.Outlined.RotateRight
        else -> Icons.Outlined.GridView
    }
    ToolKind.CONVERT -> when {
        output == FileFormat.TXT -> Icons.Outlined.TextFields
        output == FileFormat.GIF && inputs.any { it.family == FormatFamily.VIDEO } -> Icons.Outlined.Gif
        output == FileFormat.XLSX || output == FileFormat.CSV -> Icons.Outlined.TableChart
        output == FileFormat.PDF -> Icons.Outlined.PictureAsPdf
        output == FileFormat.DOCX -> Icons.AutoMirrored.Outlined.Article
        output?.family == FormatFamily.IMAGE -> Icons.Outlined.Image
        output?.family == FormatFamily.AUDIO -> Icons.Outlined.MusicNote
        output?.family == FormatFamily.VIDEO -> Icons.Outlined.Movie
        else -> Icons.Outlined.Transform
    }
}

fun ToolCategory.icon(): ImageVector = when (this) {
    ToolCategory.DOCUMENTS -> Icons.Outlined.Description
    ToolCategory.IMAGES -> Icons.Outlined.Image
    ToolCategory.AUDIO -> Icons.Outlined.Audiotrack
    ToolCategory.VIDEO -> Icons.Outlined.Movie
    ToolCategory.EBOOKS -> Icons.AutoMirrored.Outlined.MenuBook
    ToolCategory.ARCHIVES -> Icons.Outlined.FolderZip
    ToolCategory.PDF_TOOLS -> Icons.Outlined.PictureAsPdf
    ToolCategory.CAD_3D -> Icons.Outlined.ViewInAr
    ToolCategory.DATA -> Icons.Outlined.DataObject
    ToolCategory.MORE -> Icons.Outlined.MoreHoriz
}

@StringRes
fun ToolCategory.labelRes(): Int = when (this) {
    ToolCategory.DOCUMENTS -> R.string.category_documents
    ToolCategory.IMAGES -> R.string.category_images
    ToolCategory.AUDIO -> R.string.category_audio
    ToolCategory.VIDEO -> R.string.category_video
    ToolCategory.EBOOKS -> R.string.category_ebooks
    ToolCategory.ARCHIVES -> R.string.category_archives
    ToolCategory.PDF_TOOLS -> R.string.category_pdf_tools
    ToolCategory.CAD_3D -> R.string.category_3d_cad
    ToolCategory.DATA -> R.string.category_data
    ToolCategory.MORE -> R.string.category_more
}

/** The plain-language message for a failed conversion. */
@StringRes
fun FailureReason.messageRes(): Int = when (this) {
    FailureReason.PASSWORD_PROTECTED -> R.string.error_password
    FailureReason.UNREADABLE -> R.string.error_unreadable
    FailureReason.NOT_SUPPORTED -> R.string.error_not_supported
    FailureReason.TOO_BIG -> R.string.error_too_big
    FailureReason.NO_SPACE -> R.string.error_no_space
    FailureReason.UNKNOWN -> R.string.error_unknown
    FailureReason.NO_AUDIO -> R.string.error_no_audio
    FailureReason.AUDIO_NOT_SUPPORTED -> R.string.error_audio_not_supported
    FailureReason.SCANNED_PDF -> R.string.error_scanned_pdf
    FailureReason.OLD_WORD_FORMAT -> R.string.error_old_word
    FailureReason.ARCHIVE_UNSAFE -> R.string.error_archive_unsafe
    FailureReason.PAGES_INVALID -> R.string.error_pages_invalid
    FailureReason.UPSCALE_TOO_BIG -> R.string.error_upscale_too_big
    FailureReason.AI_NOT_AVAILABLE -> R.string.error_ai_not_available
    FailureReason.OLD_OFFICE_FORMAT -> R.string.error_old_office
    FailureReason.DRM_PROTECTED -> R.string.error_drm
}

/** Same as above, from the name saved in History or sent back by the worker. */
@StringRes
fun failureMessageRes(name: String?): Int =
    (FailureReason.entries.firstOrNull { it.name == name } ?: FailureReason.UNKNOWN).messageRes()

/** The word on the big button: Convert, Compress, Resize or Merge. */
@StringRes
fun ToolKind.actionRes(): Int = when (this) {
    ToolKind.CONVERT -> R.string.action_convert
    ToolKind.COMPRESS -> R.string.action_compress
    ToolKind.RESIZE -> R.string.action_resize
    ToolKind.ROTATE -> R.string.action_rotate
    ToolKind.MUTE -> R.string.action_mute
    ToolKind.ARCHIVE -> R.string.action_pack
    ToolKind.EXTRACT -> R.string.action_extract
    ToolKind.MERGE -> R.string.action_merge
    ToolKind.PAGES -> R.string.action_save_pdf
    ToolKind.UPSCALE -> R.string.action_enlarge
}

/** The word on the big button for this tool and these choices. */
@StringRes
fun Tool.actionRes(options: ConversionOptions): Int = when {
    kind == ToolKind.EXTRACT -> R.string.action_extract
    makesManyFiles && options.bundle == Bundle.FOLDER -> R.string.action_choose_folder_save
    kind == ToolKind.PAGES -> when (id) {
        PageTools.SPLIT -> R.string.action_split
        PageTools.EXTRACT -> R.string.action_extract_pages
        PageTools.DELETE -> R.string.action_delete_pages
        PageTools.ROTATE -> R.string.action_rotate
        else -> R.string.action_save_pdf
    }
    else -> kind.actionRes()
}

@StringRes
fun Fidelity.labelRes(): Int = when (this) {
    Fidelity.PERFECT -> R.string.fidelity_perfect
    Fidelity.GOOD -> R.string.fidelity_good
    Fidelity.APPROXIMATE -> R.string.fidelity_approximate
    Fidelity.EXPERIMENTAL -> R.string.fidelity_experimental
}
