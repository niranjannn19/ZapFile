package app.zapfile.convert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import app.zapfile.core.docx.Alignment
import app.zapfile.core.docx.DocxDocument
import app.zapfile.core.docx.DocxInline
import app.zapfile.core.docx.DocxPageBreak
import app.zapfile.core.docx.DocxParagraph
import app.zapfile.core.docx.DocxTable
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a Word document onto PDF pages with Android's own text engine, so every script the phone
 * can show (Hindi, Tamil, Arabic, emoji...) comes out right, and the text in the PDF stays selectable.
 * All sizes are in points: one PDF unit is one point.
 */
class DocxPdfRenderer(private val document: DocxDocument) {

    private val page = document.page
    private val pdf = PdfDocument()
    private var pageNumber = 0
    private var current: PdfDocument.Page? = null
    private var y = 0f

    private val left = page.marginLeft
    private val contentWidth = (page.width - page.marginLeft - page.marginRight).coerceAtLeast(72f)
    private val top = page.marginTop
    private val bottom = page.height - page.marginBottom

    private val canvas: Canvas get() = (current ?: newPage()).canvas

    /** Draws everything. [onBlock] is told after each block, for the progress bar. */
    suspend fun render(out: OutputStream, onBlock: suspend (done: Int, total: Int) -> Unit) {
        try {
            newPage()
            document.blocks.forEachIndexed { index, block ->
                when (block) {
                    is DocxParagraph -> drawParagraph(block, left, contentWidth)
                    is DocxTable -> drawTable(block)
                    DocxPageBreak -> newPage()
                }
                onBlock(index + 1, document.blocks.size)
            }
            finishPage()
            pdf.writeTo(out)
        } finally {
            pdf.close()
            pagePictures.forEach { it.recycle() }
        }
    }

    /** Pictures drawn on the current page. They must stay in memory until the page is finished. */
    private val pagePictures = mutableListOf<Bitmap>()

    private fun finishPage() {
        current?.let { pdf.finishPage(it) }
        current = null
        pagePictures.forEach { it.recycle() }
        pagePictures.clear()
    }

    private fun newPage(): PdfDocument.Page {
        finishPage()
        pageNumber++
        val info = PdfDocument.PageInfo.Builder(page.width.toInt(), page.height.toInt(), pageNumber).create()
        return pdf.startPage(info).also {
            current = it
            y = top
        }
    }

    // ---------- Paragraphs ----------

    /** A paragraph is split into pieces of text and pictures; each piece is drawn in turn. */
    private fun drawParagraph(paragraph: DocxParagraph, x: Float, width: Float) {
        val pieces = mutableListOf<MutableList<DocxInline>>(mutableListOf())
        val pictures = mutableListOf<DocxInline.Image?>()
        for (inline in paragraph.inlines) {
            if (inline is DocxInline.Image) {
                pictures.add(inline)
                pieces.add(mutableListOf())
            } else {
                pieces.last().add(inline)
            }
        }
        pieces.forEachIndexed { index, inlines ->
            if (inlines.isNotEmpty() || (index == 0 && pictures.isEmpty())) {
                val layout = layoutFor(paragraph, inlines, width.toInt())
                drawLayout(layout, x)
            }
            pictures.getOrNull(index)?.let { drawPicture(it, x, width, paragraph.alignment) }
        }
        y += if (paragraph.heading > 0) 8f else 6f // space after each paragraph
    }

    private fun layoutFor(paragraph: DocxParagraph, inlines: List<DocxInline>, width: Int): StaticLayout {
        val baseSize = when (paragraph.heading) {
            1 -> 20f
            2 -> 16f
            3 -> 14f
            in 4..6 -> 12f
            else -> 11f
        }
        val text = SpannableStringBuilder()
        // A bullet or number in front, with the text indented after it.
        paragraph.list?.let { mark ->
            text.append(mark.label).append("  ")
        }
        for (inline in inlines) {
            when (inline) {
                is DocxInline.Text -> {
                    val start = text.length
                    text.append(inline.text)
                    val end = text.length
                    if (end == start) continue
                    val bold = inline.bold || paragraph.heading > 0
                    when {
                        bold && inline.italic -> text.setSpan(StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        bold -> text.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        inline.italic -> text.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    if (inline.underline) text.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    inline.sizePt?.let { text.setSpan(AbsoluteSizeSpan(it.toInt().coerceIn(4, 96)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                    inline.color?.let { text.setSpan(ForegroundColorSpan(Color.rgb(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                }
                DocxInline.LineBreak -> text.append('\n')
                is DocxInline.Image -> Unit
            }
        }
        if (text.isEmpty()) text.append(' ') // an empty paragraph still takes up one line
        paragraph.list?.let { mark ->
            val indent = 18 * (mark.level + 1)
            text.setSpan(LeadingMarginSpan.Standard(indent, indent + 14), 0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        }

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSize
            color = Color.BLACK
        }
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, max(width, 10))
            .setAlignment(
                when (paragraph.alignment) {
                    Alignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                    Alignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                },
            )
            .setLineSpacing(0f, 1.15f)
            .setIncludePad(false)
        if (paragraph.alignment == Alignment.JUSTIFY) builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        return builder.build()
    }

    /** Draws a block of text, moving to a new page between lines when the page is full. */
    private fun drawLayout(layout: StaticLayout, x: Float) {
        var line = 0
        while (line < layout.lineCount) {
            if (y + (layout.getLineBottom(line) - layout.getLineTop(line)) > bottom && y > top) newPage()
            // How many lines fit on this page from here?
            val startTop = layout.getLineTop(line)
            var last = line
            while (last + 1 < layout.lineCount && y + (layout.getLineBottom(last + 1) - startTop) <= bottom) last++
            val height = (layout.getLineBottom(last) - startTop).toFloat()
            canvas.save()
            canvas.clipRect(x - 1, y, x + layout.width + 1, y + height)
            canvas.translate(x, y - startTop)
            layout.draw(canvas)
            canvas.restore()
            y += height
            line = last + 1
        }
    }

    // ---------- Pictures ----------

    private fun drawPicture(picture: DocxInline.Image, areaX: Float, width: Float, alignment: Alignment) {
        // Read the picture shrunk to about 200 dots per inch of its printed size: sharp, but not huge.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(picture.bytes, 0, picture.bytes.size, bounds)
        if (bounds.outWidth <= 0) return // not a PNG or JPG (for example an old WMF drawing): skipped
        var drawWidth = min(picture.widthPt.coerceAtLeast(8f), width)
        var drawHeight = drawWidth * picture.heightPt.coerceAtLeast(8f) / picture.widthPt.coerceAtLeast(8f)
        val maxHeight = bottom - top
        if (drawHeight > maxHeight) {
            drawWidth *= maxHeight / drawHeight
            drawHeight = maxHeight
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= drawWidth * 200 / 72) sample *= 2
        val bitmap: Bitmap = BitmapFactory.decodeByteArray(
            picture.bytes, 0, picture.bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return
        if (y + drawHeight > bottom && y > top) newPage()
        // Follow the paragraph's alignment: a centred picture stays centred.
        val x = when (alignment) {
            Alignment.CENTER -> areaX + (width - drawWidth) / 2
            Alignment.RIGHT -> areaX + width - drawWidth
            else -> areaX
        }
        canvas.drawBitmap(bitmap, null, RectF(x, y, x + drawWidth, y + drawHeight), Paint(Paint.FILTER_BITMAP_FLAG))
        // The PDF page reads the picture only when the page is finished, so it is freed after that.
        pagePictures += bitmap
        y += drawHeight + 4f
    }

    // ---------- Tables ----------

    /** Simple tables: equal-width columns, a thin border around every cell. */
    private fun drawTable(table: DocxTable) {
        val columns = table.rows.maxOf { it.size }.coerceAtLeast(1)
        val cellWidth = contentWidth / columns
        val padding = 4f
        val border = Paint().apply {
            color = Color.GRAY
            style = Paint.Style.STROKE
            strokeWidth = 0.5f
        }
        for (row in table.rows) {
            // Lay out every cell first to know how tall the row is.
            val cells = row.map { cell ->
                cell.paragraphs.map { layoutFor(it, it.inlines.filterNot { inline -> inline is DocxInline.Image }, (cellWidth - 2 * padding).toInt()) }
            }
            val rowHeight = cells.maxOf { layouts -> layouts.sumOf { it.height + 2 } } + 2 * padding
            if (y + rowHeight > bottom && y > top) newPage()
            cells.forEachIndexed { column, layouts ->
                val cellX = left + column * cellWidth
                var cellY = y + padding
                for (layout in layouts) {
                    canvas.save()
                    canvas.translate(cellX + padding, cellY)
                    layout.draw(canvas)
                    canvas.restore()
                    cellY += layout.height + 2
                }
                canvas.drawRect(cellX, y, cellX + cellWidth, y + rowHeight.toFloat(), border)
            }
            y += rowHeight.toFloat()
        }
        y += 8f
    }
}
