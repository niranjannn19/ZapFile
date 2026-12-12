package app.zapfile.core.model

/** How close the result is to the original. Shown to people before they convert. */
enum class Fidelity {
    /** Nothing is lost. */
    PERFECT,
    /** Looks the same to the eye; some data is simplified (for example JPG compression). */
    GOOD,
    /** The content survives but the layout or details may change. Always shown with a warning. */
    APPROXIMATE,
    /** May fail on some files. */
    EXPERIMENTAL,
}

/**
 * What a tool does. PAGES is every PDF page tool (split, extract, delete, rotate, organize):
 * which one is told apart by the tool id, see [PageTools].
 */
enum class ToolKind { CONVERT, COMPRESS, MERGE, RESIZE, ROTATE, MUTE, ARCHIVE, EXTRACT, PAGES, UPSCALE }

/** The ids of the PDF page tools. */
object PageTools {
    const val SPLIT = "split-pdf"
    const val EXTRACT = "extract-pages"
    const val DELETE = "delete-pages"
    const val ROTATE = "rotate-pages"
    const val ORGANIZE = "organize-pages"
}

/** One arrow in the conversion matrix: "this format can become that format". */
data class Route(
    val from: FileFormat,
    val to: FileFormat,
    val fidelity: Fidelity,
    /** Plain-language notes shown before converting; empty if there is nothing to warn about. */
    val notes: List<Note> = emptyList(),
    /** Oldest Android version (API level) on which this route works. 26 = Android 8.0. */
    val minSdk: Int = 26,
    /** Extra words people might type to find this conversion, like "maker" for video to GIF. */
    val keywords: Set<String> = emptySet(),
) {
    /** The notes in English, or null. */
    val warning: String? get() = notes.english()
}

/** A tool that is not a format change: compress, merge, resize... */
data class Operation(
    val id: String,
    val kind: ToolKind,
    val title: String,
    val subtitle: String,
    val inputs: Set<FileFormat>,
    /** The format that comes out, or null when the file keeps its own format. */
    val output: FileFormat? = null,
    val category: ToolCategory,
    val fidelity: Fidelity = Fidelity.GOOD,
    val notes: List<Note> = emptyList(),
    val minSdk: Int = 26,
    /** Extra words people might type to find this tool. */
    val keywords: Set<String> = emptySet(),
    /** True for tools that take any file at all, like "Create ZIP". [inputs] is then empty. */
    val anyFile: Boolean = false,
) {
    val warning: String? get() = notes.english()
}

/**
 * Something a person can tap: one card on Home, one row in All Tools, one search result.
 * The matrix builds these from routes and operations. Screens never create them by hand.
 */
data class Tool(
    val id: String,
    val kind: ToolKind,
    val title: String,
    val subtitle: String,
    val inputs: Set<FileFormat>,
    val output: FileFormat?,
    val categories: Set<ToolCategory>,
    val fidelity: Fidelity,
    val notes: List<Note>,
    val minSdk: Int,
    /** Which plugin does the work. */
    val pluginId: String,
    val keywords: Set<String> = emptySet(),
    /** True for tools that take any file at all, like "Create ZIP". */
    val anyFile: Boolean = false,
) {
    /** The notes in English, or null. The app shows the translated notes instead. */
    val warning: String? get() = notes.english()
}
