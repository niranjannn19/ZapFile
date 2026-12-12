package app.zapfile.core.pdftext

import kotlin.math.abs

/**
 * One line of text found on a PDF page, with where it sits (in points, measured from the top of the page).
 * PDFs only store lines and letters, not paragraphs, so paragraphs are rebuilt from these.
 */
data class TextLine(
    val text: String,
    val fontSize: Float,
    val bold: Boolean,
    val top: Float,
    val bottom: Float,
)

/** A paragraph rebuilt from lines. [top] is where its first line starts, from the top of the page. */
data class TextParagraph(val text: String, val fontSize: Float, val bold: Boolean, val top: Float = 0f)

/** A picture found on a PDF page: the image file (PNG or JPG), its size on the page and where it starts. */
class PageImage(val bytes: ByteArray, val widthPt: Float, val heightPt: Float, val top: Float)

/** One thing on a page, in reading order. */
sealed interface PageItem {
    data class Paragraph(val paragraph: TextParagraph) : PageItem
    class Picture(val image: PageImage) : PageItem
}

/** Puts paragraphs and pictures of one page in reading order: top to bottom. */
object PageAssembler {

    fun order(paragraphs: List<TextParagraph>, images: List<PageImage>): List<PageItem> =
        (paragraphs.map { it.top to PageItem.Paragraph(it) } + images.map { it.top to PageItem.Picture(it) })
            .sortedBy { it.first } // a stable sort: equal positions keep text first
            .map { it.second }

    /** Shrinks a picture to fit the text width of the page, keeping its shape. Never makes it bigger. */
    fun fitToWidth(widthPt: Float, heightPt: Float, maxWidthPt: Float): Pair<Float, Float> {
        if (widthPt <= maxWidthPt || widthPt <= 0f) return widthPt to heightPt
        val scale = maxWidthPt / widthPt
        return maxWidthPt to heightPt * scale
    }
}

/** Joins lines back into paragraphs, the way a person reading the page would. */
object ParagraphBuilder {

    /** Lines starting like "• ", "- ", "1. " or "a) " begin a new list item. */
    private val listStart = Regex("^([•●▪◦‣∙*–-]|\\d{1,3}[.)]|[a-zA-Z][.)])\\s")

    fun build(lines: List<TextLine>): List<TextParagraph> {
        val paragraphs = mutableListOf<TextParagraph>()
        var current = mutableListOf<TextLine>()

        fun finish() {
            if (current.isNotEmpty()) paragraphs += merge(current)
            current = mutableListOf()
        }

        for (line in lines) {
            if (line.text.isBlank()) continue
            val previous = current.lastOrNull()
            if (previous != null && startsNewParagraph(previous, line)) finish()
            current += line
        }
        finish()
        return paragraphs
    }

    private fun startsNewParagraph(previous: TextLine, next: TextLine): Boolean {
        // Distance from one line's baseline to the next. Normal lines are about 1.2 x the font size apart.
        val step = next.bottom - previous.bottom
        return when {
            listStart.containsMatchIn(next.text.trimStart()) -> true // a new bullet or number
            abs(next.fontSize - previous.fontSize) > previous.fontSize * 0.15f -> true // different size: a heading starts or ends
            next.bold != previous.bold && next.text.length < 120 -> true // a bold line on its own is usually a heading
            step > previous.fontSize * 1.55f -> true // a clear empty space between the lines
            step < 0 -> true // the text jumped back up: a new column or block
            else -> false
        }
    }

    private fun merge(lines: List<TextLine>): TextParagraph {
        val text = StringBuilder()
        for (line in lines) {
            val piece = line.text.trim()
            when {
                text.isEmpty() -> text.append(piece)
                // "conver-" + "sion" -> "conversion"
                text.endsWith("-") && piece.firstOrNull()?.isLowerCase() == true -> {
                    text.setLength(text.length - 1)
                    text.append(piece)
                }
                else -> text.append(' ').append(piece)
            }
        }
        val characters = lines.sumOf { it.text.length }.coerceAtLeast(1)
        val size = lines.sumOf { (it.fontSize * it.text.length).toDouble() }.toFloat() / characters
        val boldCharacters = lines.filter { it.bold }.sumOf { it.text.length }
        return TextParagraph(text.toString().replace(Regex("\\s+"), " "), size, boldCharacters * 2 > characters, lines.first().top)
    }
}
