package app.zapfile.core.pdf

import app.zapfile.core.image.UpscaleMath
import app.zapfile.core.model.PageTools
import app.zapfile.core.model.Tool
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.SplitMode
import app.zapfile.core.options.optionGroups

/**
 * Checks the choices on a tool's screen before it starts, and says kindly what is wrong.
 * Returns null when everything is fine. [pageCount] and the picture size may be unknown (null):
 * then only what can be checked is checked, and the engine checks the rest.
 */
object PageChecks {

    /** Stands in for the page count when it is unknown: big enough for any real PDF, small enough to list. */
    private const val UNKNOWN_PAGE_COUNT = 10_000

    /** The problem in English, or null. */
    fun problem(tool: Tool, options: ConversionOptions, pageCount: Int?, imageWidth: Int? = null, imageHeight: Int? = null): String? =
        check(tool, options, pageCount, imageWidth, imageHeight)?.message

    /** The problem as a code with its numbers (the app shows it translated), or null. */
    fun check(tool: Tool, options: ConversionOptions, pageCount: Int?, imageWidth: Int? = null, imageHeight: Int? = null): PageSelection.Problem? {
        val groups = tool.optionGroups
        if (OptionGroup.UPSCALE in groups && imageWidth != null && imageHeight != null) {
            if (!UpscaleMath.fits(imageWidth, imageHeight, options.upscaleFactor)) {
                val largest = UpscaleMath.largestFactor(imageWidth, imageHeight)
                return if (largest == null) {
                    PageSelection.Problem(ProblemCode.PICTURE_TOO_LARGE, listOf(imageWidth, imageHeight))
                } else {
                    PageSelection.Problem(ProblemCode.FACTOR_TOO_LARGE, listOf(options.upscaleFactor, largest))
                }
            }
        }

        val typedPages = when {
            tool.id == PageTools.SPLIT -> options.splitMode == SplitMode.RANGES
            tool.id == PageTools.EXTRACT || tool.id == PageTools.DELETE -> true
            tool.id == PageTools.ROTATE || OptionGroup.PDF_EXPORT in groups -> !options.allPages
            else -> false
        }
        if (typedPages) {
            // Without the page count, at least make sure something sensible was typed.
            val selection = PageRanges.parse(options.pageRanges, pageCount ?: UNKNOWN_PAGE_COUNT)
            if (selection is PageSelection.Problem) return selection
            if (tool.id == PageTools.DELETE && pageCount != null && selection is PageSelection.Ok &&
                PageRanges.remaining(selection.pages, pageCount).isEmpty()
            ) {
                return PageSelection.Problem(ProblemCode.DELETE_EVERY_PAGE)
            }
        }
        if (tool.id == PageTools.SPLIT && pageCount == 1) return PageSelection.Problem(ProblemCode.ONE_PAGE_SPLIT)
        if (tool.id == PageTools.ORGANIZE && options.pageEdits.isEmpty()) return PageSelection.Problem(ProblemCode.ARRANGE_FIRST)
        return null
    }

    /** How many files Split PDF will make, or null if the page count is unknown. */
    fun splitCount(options: ConversionOptions, pageCount: Int?): Int? {
        pageCount ?: return null
        return when (options.splitMode) {
            SplitMode.EACH_PAGE -> pageCount
            SplitMode.EVERY_N -> PageRanges.every(options.splitEvery, pageCount).size
            SplitMode.RANGES -> (PageRanges.parse(options.pageRanges, pageCount) as? PageSelection.Ok)?.groups?.size
        }
    }
}
