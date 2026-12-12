package app.zapfile.convert

import android.content.Context
import android.net.Uri
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.options.ConversionOptions
import java.io.File

/**
 * One file going into a conversion. Its format was already checked when it was picked.
 * [format] is null only for tools that take any file at all, like "Create ZIP".
 */
data class InputFile(val uri: Uri, val name: String, val size: Long, val format: FileFormat?)

/** Everything an engine needs to do one job. */
data class ConversionRequest(val tool: Tool, val inputs: List<InputFile>, val options: ConversionOptions)

/**
 * What an engine made: a finished file in the temporary work folder.
 * [alreadySmall] is true when shrinking would have made the file bigger, so the original was kept.
 */
data class EngineOutput(
    val file: File?,
    val format: FileFormat?,
    val alreadySmall: Boolean = false,
    /** Set instead of [file] when the result is a whole folder (Extract Archive). */
    val folder: FolderResult? = null,
    /** A better file name than the usual one, e.g. "report-pages.zip". */
    val name: String? = null,
    /** How many files are inside, when [file] is a ZIP of results. */
    val count: Int = 1,
)

/** A folder of unpacked files, already saved in the place the person picked. */
data class FolderResult(val uri: Uri, val name: String, val files: Int, val bytes: Long)

/** Why a conversion failed. Each one has a plain-language message on screen. */
enum class FailureReason {
    PASSWORD_PROTECTED, UNREADABLE, NOT_SUPPORTED, TOO_BIG, NO_SPACE, UNKNOWN,
    /** The video has no sound track. */
    NO_AUDIO,
    /** The video's sound is in a format this phone cannot play. */
    AUDIO_NOT_SUPPORTED,
    /** The PDF is made of scanned pictures, so there is no text to take out yet. */
    SCANNED_PDF,
    /** An old Word file (.doc from before 2007). */
    OLD_WORD_FORMAT,
    /** An archive that tried to write outside its folder or would unpack to far too much data. */
    ARCHIVE_UNSAFE,
    /** The pages typed don't fit this PDF, or nothing would be left. */
    PAGES_INVALID,
    /** Enlarge Picture: the result would be too big for the phone's memory. */
    UPSCALE_TOO_BIG,
    /** AI Enlarge could not start on this phone (no graphics or processor support for the model). */
    AI_NOT_AVAILABLE,
    /** An old Office file (.xls or .ppt from before 2007). */
    OLD_OFFICE_FORMAT,
    /** An eBook with DRM copy protection. */
    DRM_PROTECTED,
}

class ConversionException(val reason: FailureReason, cause: Throwable? = null) : Exception(reason.name, cause)

/**
 * The part that really changes files. The matrix in :core says WHAT exists;
 * an engine says HOW to do it. Each engine works for one plugin from :core.
 */
interface ConversionEngine {
    /** The id of the :core plugin whose tools this engine runs, e.g. "image". */
    val pluginId: String

    /** Whether this engine can already run [tool]. Tools nobody can run yet show "Coming in the next update". */
    fun canRun(tool: Tool): Boolean

    /**
     * Does the work and writes the result into [workDir].
     * Calls [onProgress] with a number from 0 to 1 now and then.
     * Throws [ConversionException] with a reason when something goes wrong.
     */
    suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput
}

/** Finds the engine for a tool. Adding an engine to the list in AppContainer is all it takes. */
class EngineRegistry(engines: List<ConversionEngine>) {
    private val byPlugin = engines.associateBy { it.pluginId }

    fun engineFor(tool: Tool): ConversionEngine? = byPlugin[tool.pluginId]?.takeIf { it.canRun(tool) }

    fun isReady(tool: Tool): Boolean = engineFor(tool) != null
}
