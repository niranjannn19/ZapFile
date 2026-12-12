package app.zapfile.core.docx

/*
 * A simple picture of a Word document: the parts we can read and draw.
 * Anything Word can do that is not here (text boxes, charts, columns...) is skipped, never a crash.
 */

/** A whole document. Sizes are in points (72 points = 1 inch). A4 is 595 x 842. */
data class DocxDocument(
    val blocks: List<DocxBlock>,
    val page: PageSetup = PageSetup(),
)

data class PageSetup(
    val width: Float = 595f,
    val height: Float = 842f,
    val marginTop: Float = 72f,
    val marginRight: Float = 72f,
    val marginBottom: Float = 72f,
    val marginLeft: Float = 72f,
)

/** Something that sits on its own line(s): a paragraph, a table or a page break. */
sealed interface DocxBlock

data class DocxParagraph(
    val inlines: List<DocxInline>,
    /** 0 = normal text, 1 = biggest heading, up to 6. */
    val heading: Int = 0,
    val alignment: Alignment = Alignment.LEFT,
    /** Set when the paragraph is part of a bulleted or numbered list. */
    val list: ListMark? = null,
) : DocxBlock {
    /** All the words in the paragraph, without formatting. */
    val text: String get() = inlines.filterIsInstance<DocxInline.Text>().joinToString("") { it.text }
}

data class DocxTable(val rows: List<List<DocxCell>>) : DocxBlock

data class DocxCell(val paragraphs: List<DocxParagraph>)

data object DocxPageBreak : DocxBlock

enum class Alignment { LEFT, CENTER, RIGHT, JUSTIFY }

/** "•" for bullets, or the number to show, like "1." or "2.". [level] 0 is the outermost list. */
data class ListMark(val label: String, val level: Int)

/** A piece of a paragraph. */
sealed interface DocxInline {
    data class Text(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        /** Font size in points, or null for the normal size. */
        val sizePt: Float? = null,
        /** Colour as 0xRRGGBB, or null for the normal colour. */
        val color: Int? = null,
    ) : DocxInline

    /** A picture inside the text. [bytes] is the PNG or JPG file. Sizes are in points. */
    class Image(val bytes: ByteArray, val widthPt: Float, val heightPt: Float) : DocxInline

    /** A new line inside the same paragraph (Shift+Enter in Word). */
    data object LineBreak : DocxInline
}
