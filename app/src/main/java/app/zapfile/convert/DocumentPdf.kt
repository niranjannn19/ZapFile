package app.zapfile.convert

import android.content.Context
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
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.pptx.Align
import app.zapfile.core.pptx.Anchor
import app.zapfile.core.pptx.SlideDeck
import app.zapfile.core.pptx.SlidePicture
import app.zapfile.core.pptx.SlideShape
import app.zapfile.core.pptx.SlideTable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/** Text files to A4 PDF pages. Uses Android's own text layout, so every script works (Hindi, Tamil, Arabic, ...). */
object TextPdf {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842

    /** Text files come in many encodings; byte order marks are trusted, then UTF-8, then Windows-1252. */
    fun decode(bytes: ByteArray): String = when {
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8).let { if (it.contains('�')) String(bytes, charset("windows-1252")) else it }
    }

    suspend fun write(text: String, options: ConversionOptions, file: File, onProgress: suspend (Float) -> Unit) {
        val margin = maxOf(options.pageMargin.points * 2f, 24f) // text needs a little more room than pictures
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = options.textFontSize.toFloat().coerceIn(6f, 32f)
            color = Color.BLACK
            typeface = Typeface.DEFAULT
        }
        val width = (PAGE_WIDTH - 2 * margin).toInt()
        val usable = PAGE_HEIGHT - 2 * margin
        val document = PdfDocument()
        try {
            // Long files are laid out in pieces, so memory stays small.
            val pieces = chunks(text.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    "))
            var pageNumber = 0
            var page: PdfDocument.Page? = null
            var y = 0f
            fun newPage() {
                page?.let { document.finishPage(it) }
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, ++pageNumber).create())
                y = 0f
            }
            newPage()
            pieces.forEachIndexed { index, piece ->
                currentCoroutineContext().ensureActive()
                val layout = StaticLayout.Builder.obtain(piece, 0, piece.length, paint, width)
                    .setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY).build()
                var line = 0
                while (line < layout.lineCount) {
                    // How many lines fit on what is left of this page.
                    val top = layout.getLineTop(line)
                    var last = line
                    while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - top <= usable - y) last++
                    if (layout.getLineBottom(last) - top > usable - y && y > 0f) { newPage(); continue }
                    val canvas = page!!.canvas
                    canvas.save()
                    canvas.translate(margin, margin + y - top)
                    canvas.clipRect(0f, top.toFloat(), width.toFloat(), layout.getLineBottom(last).toFloat())
                    layout.draw(canvas)
                    canvas.restore()
                    y += layout.getLineBottom(last) - top
                    line = last + 1
                    if (line < layout.lineCount) newPage()
                }
                onProgress((index + 1f) / pieces.size)
            }
            page?.let { document.finishPage(it) }
            file.outputStream().buffered().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    /** Splits text into pieces of about 20,000 characters, always at a line end. */
    private fun chunks(text: String): List<String> {
        if (text.isEmpty()) return listOf(" ")
        val result = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(text.length, start + 20_000)
            if (end < text.length) {
                val newline = text.lastIndexOf('\n', end)
                if (newline > start) end = newline + 1
            }
            result += text.substring(start, end).removeSuffix("\n").ifEmpty { " " }
            start = end
        }
        return result
    }
}

/**
 * PowerPoint slides to PDF: one page per slide at the slide's own shape. Draws backgrounds, filled shapes,
 * pictures, simple tables and text boxes (with sizes, styles, colours, alignment and bullets).
 */
object SlidesPdf {

    suspend fun write(deck: SlideDeck, file: File, onProgress: suspend (Float) -> Unit) {
        val document = PdfDocument()
        val width = deck.widthPt.toInt().coerceIn(72, 5000)
        val height = deck.heightPt.toInt().coerceIn(72, 5000)
        try {
            deck.slides.forEachIndexed { index, slide ->
                currentCoroutineContext().ensureActive()
                val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                val canvas = page.canvas
                canvas.drawColor(slide.background ?: Color.WHITE)
                slide.backgroundPicture?.let { bytes -> picture(bytes, 2000)?.let { bmp -> draw(canvas, bmp, RectF(0f, 0f, width.toFloat(), height.toFloat())) } }
                for (item in slide.items) {
                    val box = RectF(item.box.x, item.box.y, item.box.x + item.box.width, item.box.y + item.box.height)
                    when (item) {
                        is SlidePicture -> picture(item.bytes, 1600)?.let { draw(canvas, it, box) }
                        is SlideShape -> shape(canvas, item, box)
                        is SlideTable -> table(canvas, item, box)
                    }
                }
                document.finishPage(page)
                onProgress((index + 1f) / deck.slides.size)
            }
            file.outputStream().buffered().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    private fun picture(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null // EMF, WMF and other formats Android can't draw
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull()
    }

    private fun draw(canvas: Canvas, bitmap: Bitmap, box: RectF) {
        canvas.drawBitmap(bitmap, null, box, Paint(Paint.FILTER_BITMAP_FLAG))
        bitmap.recycle()
    }

    private fun shape(canvas: Canvas, shape: SlideShape, box: RectF) {
        shape.fill?.let { fill ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
            if (shape.ellipse) canvas.drawOval(box, paint) else canvas.drawRect(box, paint)
        }
        shape.line?.let { line ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; style = Paint.Style.STROKE; strokeWidth = 1f }
            if (shape.ellipse) canvas.drawOval(box, paint) else canvas.drawRect(box, paint)
        }
        if (shape.paragraphs.isEmpty()) return
        val inset = 7.2f // PowerPoint's default text margin: 0.1 inch
        val width = (box.width() - 2 * inset).toInt().coerceAtLeast(10)
        val layouts = shape.paragraphs.map { p ->
            val text = SpannableStringBuilder()
            p.bullet?.let { text.append("    ".repeat(p.level)).append(it).append("  ") }
            for (run in p.runs) {
                val start = text.length
                text.append(run.text)
                val end = text.length
                if (end == start) continue
                text.setSpan(AbsoluteSizeSpan(run.sizePt.toInt().coerceAtLeast(1)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(ForegroundColorSpan(run.color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val style = (if (run.bold) Typeface.BOLD else 0) or (if (run.italic) Typeface.ITALIC else 0)
                if (style != 0) text.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.underline) text.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (text.isEmpty()) text.append(" ")
            val size = p.runs.firstOrNull()?.sizePt ?: 18f
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.BLACK }
            if (p.bullet != null && p.runs.isNotEmpty()) text.setSpan(ForegroundColorSpan(p.runs.first().color), 0, text.length.coerceAtMost(1), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(
                    when (p.align) {
                        Align.CENTER -> Layout.Alignment.ALIGN_CENTER
                        Align.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    },
                )
                .setIncludePad(false)
                .build()
        }
        val total = layouts.sumOf { it.height }
        val free = box.height() - 2 * inset - total
        var y = box.top + inset + when (shape.anchor) {
            Anchor.TOP -> 0f
            Anchor.MIDDLE -> (free / 2).coerceAtLeast(0f)
            Anchor.BOTTOM -> free.coerceAtLeast(0f)
        }
        for (layout in layouts) {
            canvas.save()
            canvas.translate(box.left + inset, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height
        }
    }

    private fun table(canvas: Canvas, table: SlideTable, box: RectF) {
        val rows = table.rows.size.coerceAtLeast(1)
        val columns = table.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val cellW = box.width() / columns
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = table.sizePt; color = Color.BLACK }
        val grid = Paint().apply { color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 0.75f }
        val layouts = table.rows.map { row ->
            (0 until columns).map { c ->
                val text = row.getOrElse(c) { "" }
                StaticLayout.Builder.obtain(text, 0, text.length, paint, (cellW - 8).toInt().coerceAtLeast(1)).setIncludePad(false).build()
            }
        }
        val heights = layouts.map { r -> maxOf(r.maxOf { it.height } + 8f, box.height() / rows) }
        var y = box.top
        layouts.forEachIndexed { r, row ->
            row.forEachIndexed { c, layout ->
                val x = box.left + c * cellW
                canvas.drawRect(x, y, x + cellW, y + heights[r], grid)
                canvas.save()
                canvas.translate(x + 4, y + 4)
                layout.draw(canvas)
                canvas.restore()
            }
            y += heights[r]
        }
    }
}

/** Image-free helper to read a whole input file, refusing ones bigger than [maxBytes]. */
internal fun readAllBytes(context: Context, input: InputFile, maxBytes: Long): ByteArray {
    if (input.size > maxBytes) throw ConversionException(FailureReason.TOO_BIG)
    val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
    return stream.use { it.readBytes() }
}
