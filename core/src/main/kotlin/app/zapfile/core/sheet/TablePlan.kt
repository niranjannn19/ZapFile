package app.zapfile.core.sheet

import app.zapfile.core.options.TableLayout
import kotlin.math.min

/**
 * Works out how a table fits on PDF pages: page shape, letter size, column widths, and which columns
 * go on which page when they don't all fit side by side. Sizes are in points (72 points = 1 inch).
 */
data class TablePlan(
    val landscape: Boolean,
    val fontSize: Float,
    /** Width of each column, in points. */
    val columnWidths: List<Float>,
    /** Groups of columns that share a page width, left to right. Usually just one group. */
    val columnGroups: List<List<Int>>,
    val pageWidth: Float,
    val pageHeight: Float,
    val margin: Float,
) {
    companion object {
        const val A4_SHORT = 595f
        const val A4_LONG = 842f
        const val MARGIN = 36f
        const val CELL_PADDING = 4f
        /** Average letter width as a share of the letter size, for normal text. */
        const val CHAR_WIDTH = 0.55f
        const val MIN_COLUMN_CHARS = 3
        const val MAX_COLUMN_CHARS = 40
        const val NORMAL_FONT = 9f
        const val SMALLEST_FONT = 5f

        fun plan(rows: List<List<String>>, layout: TableLayout): TablePlan {
            val columns = rows.maxOfOrNull { it.size } ?: 0
            // How many characters each column needs: its longest line, within sensible limits.
            val chars = (0 until columns).map { c ->
                rows.maxOfOrNull { row -> row.getOrNull(c)?.lineSequence()?.maxOfOrNull { it.length } ?: 0 } ?: 0
            }.map { it.coerceIn(MIN_COLUMN_CHARS, MAX_COLUMN_CHARS) }

            fun widths(font: Float) = chars.map { it * font * CHAR_WIDTH + 2 * CELL_PADDING }
            fun usable(landscape: Boolean) = (if (landscape) A4_LONG else A4_SHORT) - 2 * MARGIN

            return when (layout) {
                TableLayout.FIT_WIDTH -> {
                    val natural = widths(NORMAL_FONT).sum()
                    // Turn the page if that lets the table fit at a larger size.
                    val landscape = natural > usable(false)
                    val room = usable(landscape)
                    val font = if (natural <= room) NORMAL_FONT else (NORMAL_FONT * room / natural).coerceAtLeast(SMALLEST_FONT)
                    val w = widths(font)
                    // Still too wide at the smallest size: share the room out, long cells will wrap.
                    val total = w.sum()
                    val scaled = if (total > room) w.map { it * room / total } else w
                    build(landscape, font, scaled, listOf((0 until columns).toList()))
                }
                TableLayout.PORTRAIT, TableLayout.LANDSCAPE -> {
                    val landscape = layout == TableLayout.LANDSCAPE
                    val room = usable(landscape)
                    val w = widths(NORMAL_FONT).map { min(it, room) }
                    build(landscape, NORMAL_FONT, w, groups(w, room))
                }
            }
        }

        /** Splits columns into groups that each fit across the page. */
        fun groups(widths: List<Float>, room: Float): List<List<Int>> {
            val result = ArrayList<List<Int>>()
            var current = ArrayList<Int>()
            var used = 0f
            widths.forEachIndexed { i, w ->
                if (current.isNotEmpty() && used + w > room) {
                    result += current
                    current = ArrayList()
                    used = 0f
                }
                current += i
                used += w
            }
            if (current.isNotEmpty() || result.isEmpty()) result += current
            return result
        }

        private fun build(landscape: Boolean, font: Float, widths: List<Float>, groups: List<List<Int>>) = TablePlan(
            landscape = landscape,
            fontSize = font,
            columnWidths = widths,
            columnGroups = groups,
            pageWidth = if (landscape) A4_LONG else A4_SHORT,
            pageHeight = if (landscape) A4_SHORT else A4_LONG,
            margin = MARGIN,
        )
    }
}
