package app.zapfile.core.output

import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.PageTools
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind

/** Chooses friendly names for finished files, like "holiday.png" or "report-compressed.pdf". */
object OutputNames {

    private const val MAX_LENGTH = 80

    /** "My Photo.HEIC" becomes "My Photo". Characters that are not allowed in file names become "_". */
    fun baseName(fileName: String): String {
        val withoutEnding = fileName.substringBeforeLast('.', missingDelimiterValue = fileName)
        val clean = withoutEnding
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .trim('.')
            .take(MAX_LENGTH)
        return clean.ifEmpty { "file" }
    }

    /** The name for what [tool] makes from a file called [firstInputName]. */
    fun forTool(tool: Tool, firstInputName: String, output: FileFormat): String {
        val base = baseName(firstInputName)
        val extension = output.extensions.first()
        val suffix = when (tool.kind) {
            ToolKind.CONVERT -> ""
            ToolKind.COMPRESS -> "-compressed"
            ToolKind.RESIZE -> "-resized"
            ToolKind.MERGE -> "-merged"
            ToolKind.ROTATE -> "-rotated"
            ToolKind.MUTE -> "-muted"
            ToolKind.ARCHIVE, ToolKind.EXTRACT -> ""
            ToolKind.UPSCALE -> "-enlarged"
            ToolKind.PAGES -> when (tool.id) {
                PageTools.SPLIT -> "-part"
                PageTools.EXTRACT -> "-pages"
                PageTools.DELETE -> "-edited"
                PageTools.ROTATE -> "-rotated"
                else -> "-organized"
            }
        }
        return "$base$suffix.$extension"
    }

    /** Adds " (1)", " (2)"... until the name is free, so nothing is ever overwritten. */
    fun unique(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val base = name.substringBeforeLast('.', missingDelimiterValue = name)
        val ending = name.substringAfterLast('.', missingDelimiterValue = "").let { if (it.isEmpty()) "" else ".$it" }
        var number = 1
        while (exists("$base ($number)$ending")) number++
        return "$base ($number)$ending"
    }
}
