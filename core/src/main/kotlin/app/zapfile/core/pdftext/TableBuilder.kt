package app.zapfile.core.pdftext

import kotlin.math.max
import kotlin.math.min

/** One word on a PDF page, with its box in points measured from the top-left of the page. */
data class PageWord(val text: String, val left: Float, val right: Float, val top: Float, val bottom: Float)

/**
 * PDF to Excel: puts the words of a page into rows and columns by where they sit.
 * Words on the same line become one row; words close together become one cell; cells line up
 * into columns by their left edges across the whole page. Works well for simple tables.
 */
object TableBuilder {

    fun build(words: List<PageWord>): List<List<String>> {
        if (words.isEmpty()) return emptyList()
        val lines = lines(words)
        // Cells: words on a line with a small gap between them belong together.
        val cellLines = lines.map { line -> cells(line) }
        val columns = columnStarts(cellLines.flatten().map { it.left }, averageCharWidth(words))
        return cellLines.map { line ->
            val row = MutableList(columns.size) { "" }
            for (cell in line) {
                val index = columns.indexOfLast { it <= cell.left + 1f }.coerceAtLeast(0)
                row[index] = if (row[index].isEmpty()) cell.text else row[index] + " " + cell.text
            }
            row.dropLastWhile { it.isEmpty() }
        }
    }

    private class Span(val text: String, val left: Float, val right: Float)

    /** Groups words into lines: a word belongs to a line if it overlaps it enough vertically. */
    private fun lines(words: List<PageWord>): List<List<PageWord>> {
        val sorted = words.sortedWith(compareBy({ (it.top + it.bottom) / 2 }, { it.left }))
        val result = ArrayList<MutableList<PageWord>>()
        var lineTop = 0f
        var lineBottom = 0f
        for (w in sorted) {
            val current = result.lastOrNull()
            val overlap = min(lineBottom, w.bottom) - max(lineTop, w.top)
            val height = min(lineBottom - lineTop, w.bottom - w.top).coerceAtLeast(0.1f)
            if (current != null && overlap > height * 0.5f) {
                current += w
                lineTop = min(lineTop, w.top)
                lineBottom = max(lineBottom, w.bottom)
            } else {
                result += mutableListOf(w)
                lineTop = w.top
                lineBottom = w.bottom
            }
        }
        return result.map { line -> line.sortedBy { it.left } }
    }

    private fun cells(line: List<PageWord>): List<Span> {
        val spans = ArrayList<Span>()
        val charWidth = averageCharWidth(line)
        var text = StringBuilder(line.first().text)
        var left = line.first().left
        var right = line.first().right
        for (w in line.drop(1)) {
            if (w.left - right < charWidth * 1.6f) {
                text.append(' ').append(w.text)
                right = w.right
            } else {
                spans += Span(text.toString(), left, right)
                text = StringBuilder(w.text)
                left = w.left
                right = w.right
            }
        }
        spans += Span(text.toString(), left, right)
        return spans
    }

    /** Left edges that are close together count as one column. */
    fun columnStarts(lefts: List<Float>, charWidth: Float): List<Float> {
        val result = ArrayList<Float>()
        for (x in lefts.sorted()) {
            if (result.isEmpty() || x - result.last() > charWidth * 2f) result += x
        }
        return result
    }

    private fun averageCharWidth(words: List<PageWord>): Float {
        val chars = words.sumOf { it.text.length }.coerceAtLeast(1)
        return (words.sumOf { (it.right - it.left).toDouble() } / chars).toFloat().coerceAtLeast(1f)
    }
}
