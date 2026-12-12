package app.zapfile.convert

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.output.OutputNames
import app.zapfile.core.pdftext.PageWord
import app.zapfile.core.pdftext.TableBuilder
import app.zapfile.core.sheet.Cell
import app.zapfile.core.sheet.CellType
import app.zapfile.core.sheet.Csv
import app.zapfile.core.sheet.Numbers
import app.zapfile.core.sheet.Sheet
import app.zapfile.core.sheet.TablePlan
import app.zapfile.core.sheet.Workbook
import app.zapfile.core.sheet.XlsxReader
import app.zapfile.core.sheet.XlsxWriter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.Writer

/** Spreadsheets: CSV to Excel, Excel to CSV, Excel or CSV to a PDF table, and PDF to Excel. */
class DataEngine : ConversionEngine {
    override val pluginId = "data"

    override fun canRun(tool: Tool): Boolean = tool.kind == ToolKind.CONVERT

    override suspend fun run(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val input = request.inputs.single()
        val from = input.format ?: throw ConversionException(FailureReason.UNREADABLE)
        val to = request.tool.output ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        return when {
            from == FileFormat.PDF && to == FileFormat.XLSX -> pdfToExcel(context, input, request.options, workDir, onProgress)
            else -> {
                val book = readBook(context, input, from)
                onProgress(0.3f)
                when (to) {
                    FileFormat.XLSX -> File(workDir, "output.xlsx").also { f -> f.outputStream().buffered().use { XlsxWriter.write(book, it) } }
                        .let { EngineOutput(it, FileFormat.XLSX) }
                    FileFormat.CSV -> {
                        val sheet = book.sheets.getOrElse(request.options.sheetIndex) { book.sheets.first() }
                        val file = File(workDir, "output.csv")
                        file.outputStream().buffered().use { Csv.write(sheet, it) }
                        // Name it after the sheet when there are several, so people know which one it is.
                        val name = if (book.sheets.size > 1) "${OutputNames.baseName(input.name)} - ${OutputNames.baseName(sheet.name)}.csv" else null
                        EngineOutput(file, FileFormat.CSV, name = name)
                    }
                    FileFormat.PDF -> {
                        val file = File(workDir, "output.pdf")
                        TablePdf.write(book, request.options, file) { currentCoroutineContext().ensureActive(); onProgress(0.3f + 0.65f * it) }
                        EngineOutput(file, FileFormat.PDF)
                    }
                    else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
                }
            }
        }
    }

    private fun readBook(context: Context, input: InputFile, format: FileFormat): Workbook {
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        return try {
            stream.use {
                when (format) {
                    FileFormat.CSV -> {
                        if (input.size > MAX_CSV_BYTES) throw ConversionException(FailureReason.TOO_BIG)
                        val bytes = it.readBytes()
                        Workbook(listOf(Csv.toSheet(decode(bytes), OutputNames.baseName(input.name).take(31))))
                    }
                    FileFormat.XLSX -> {
                        val bytes = it.readBytes()
                        if (FormatDetector.isLegacyOffice(bytes)) throw ConversionException(FailureReason.OLD_OFFICE_FORMAT)
                        XlsxReader.read(bytes.inputStream())
                    }
                    else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
                }
            }
        } catch (e: ZippedFileException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        } catch (e: OutOfMemoryError) {
            throw ConversionException(FailureReason.TOO_BIG, e)
        }
    }

    /** CSV files are usually UTF-8; old Windows ones are often Windows-1252. Use UTF-8 unless it is clearly broken. */
    private fun decode(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.contains('�')) String(bytes, charset("windows-1252")) else utf8
    }

    // ---------- PDF to Excel ----------

    private suspend fun pdfToExcel(context: Context, input: InputFile, options: ConversionOptions, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        PDFBoxResourceLoader.init(context.applicationContext)
        val source = File(workDir, "input.pdf")
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        stream.use { from -> source.outputStream().use { to -> from.copyTo(to) } }
        val pdf = try {
            PDDocument.load(source, MemoryUsageSetting.setupMixed(48L * 1024 * 1024).setTempDir(workDir))
        } catch (e: InvalidPasswordException) {
            throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
        } catch (e: IOException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        val pages = ArrayList<List<List<String>>>()
        var characters = 0
        pdf.use {
            val count = pdf.numberOfPages.coerceAtLeast(1)
            for (number in 1..pdf.numberOfPages) {
                currentCoroutineContext().ensureActive()
                val collector = WordCollector()
                collector.sortByPosition = true
                collector.startPage = number
                collector.endPage = number
                collector.writeText(pdf, NothingWriter)
                characters += collector.words.sumOf { w -> w.text.count { !it.isWhitespace() } }
                pages += TableBuilder.build(collector.words)
                onProgress(0.9f * number / count)
            }
        }
        if (characters < 3) throw ConversionException(FailureReason.SCANNED_PDF)

        fun cells(rows: List<List<String>>) = rows.map { row ->
            row.map { text -> if (text.isEmpty()) Cell.EMPTY else Numbers.parse(text)?.let { Cell(text, CellType.NUMBER, it) } ?: Cell(text) }
        }
        val sheets = if (options.excelOneSheet || pages.size == 1) {
            val all = ArrayList<List<String>>()
            pages.forEachIndexed { i, rows -> if (i > 0 && rows.isNotEmpty()) all += emptyList<String>(); all += rows }
            listOf(Sheet("Sheet1", cells(all)))
        } else {
            pages.mapIndexed { i, rows -> Sheet("Page ${i + 1}", cells(rows)) }
        }
        val file = File(workDir, "output.xlsx")
        file.outputStream().buffered().use { XlsxWriter.write(Workbook(sheets), it) }
        return EngineOutput(file, FileFormat.XLSX)
    }

    /** PdfBox's text reader, told to hand us each word with where it is on the page. */
    private class WordCollector : PDFTextStripper() {
        val words = ArrayList<PageWord>()

        override fun writeString(value: String, positions: MutableList<TextPosition>) {
            // A "string" can hold several words; split on spaces, keeping each word's own box.
            var start = -1
            for (i in 0..positions.size) {
                val space = i == positions.size || positions[i].unicode.isBlank()
                if (!space && start < 0) start = i
                if (space && start >= 0) {
                    val first = positions[start]
                    val last = positions[i - 1]
                    val text = positions.subList(start, i).joinToString("") { it.unicode }
                    val top = positions.subList(start, i).minOf { it.yDirAdj - it.heightDir }
                    val bottom = positions.subList(start, i).maxOf { it.yDirAdj }
                    words += PageWord(text, first.xDirAdj, last.xDirAdj + last.widthDirAdj, top, bottom)
                    start = -1
                }
            }
        }
    }

    private object NothingWriter : Writer() {
        override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    private companion object {
        const val MAX_CSV_BYTES = 60L * 1024 * 1024
    }
}

/**
 * Draws spreadsheet tables onto A4 PDF pages: column widths from the content, long cells wrap,
 * the first row repeats at the top of every page, page numbers at the bottom. Text stays selectable.
 */
object TablePdf {

    suspend fun write(book: Workbook, options: ConversionOptions, file: File, onProgress: suspend (Float) -> Unit) {
        val document = PdfDocument()
        try {
            var pageNumber = 0
            val totalRows = book.sheets.sumOf { it.rows.size }.coerceAtLeast(1)
            var doneRows = 0
            for (sheet in book.sheets) {
                val rows = sheet.rows.map { row -> row.map { it.text } }
                if (rows.isEmpty()) continue
                val columns = rows.maxOf { it.size }
                val padded = rows.map { it + List(columns - it.size) { "" } }
                val plan = TablePlan.plan(padded, options.tableLayout)
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = plan.fontSize; color = Color.BLACK }
                val bold = TextPaint(paint).apply { typeface = Typeface.DEFAULT_BOLD }
                val grid = Paint().apply { color = Color.rgb(190, 190, 190); strokeWidth = 0.5f; style = Paint.Style.STROKE }
                val headerFill = Paint().apply { color = Color.rgb(238, 241, 246) }
                val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.DKGRAY }
                val title = if (book.sheets.size > 1) sheet.name else null

                for (group in plan.columnGroups) {
                    val widths = group.map { plan.columnWidths[it] }
                    fun layouts(row: List<String>, header: Boolean) = group.mapIndexed { i, c ->
                        val width = (widths[i] - 2 * TablePlan.CELL_PADDING).toInt().coerceAtLeast(1)
                        StaticLayout.Builder.obtain(row[c], 0, row[c].length, if (header) bold else paint, width)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
                    }
                    val header = layouts(padded.first(), true)
                    val headerHeight = header.maxOf { it.height } + 2 * TablePlan.CELL_PADDING
                    var page: PdfDocument.Page? = null
                    var y = 0f

                    fun startPage() {
                        page?.let { finishPage(document, it, small, ++pageNumber, plan) }
                        val info = PdfDocument.PageInfo.Builder(plan.pageWidth.toInt(), plan.pageHeight.toInt(), pageNumber + 1).create()
                        val p = document.startPage(info)
                        page = p
                        y = plan.margin
                        if (title != null) {
                            p.canvas.drawText(title, plan.margin, y + 10f, TextPaint(bold).apply { textSize = 11f })
                            y += 18f
                        }
                        drawRow(p.canvas, header, widths, plan.margin, y, headerHeight, grid, headerFill)
                        y += headerHeight
                    }
                    startPage()
                    for (r in 1 until padded.size) {
                        val cells = layouts(padded[r], false)
                        val height = (cells.maxOf { it.height } + 2 * TablePlan.CELL_PADDING)
                            .coerceAtMost(plan.pageHeight - 2 * plan.margin - headerHeight - 30f)
                        if (y + height > plan.pageHeight - plan.margin - 14f) startPage()
                        drawRow(page!!.canvas, cells, widths, plan.margin, y, height, grid, null)
                        y += height
                        doneRows++
                        if (r % 50 == 0) onProgress((doneRows.toFloat() / totalRows / plan.columnGroups.size).coerceAtMost(1f))
                    }
                    page?.let { finishPage(document, it, small, ++pageNumber, plan) }
                }
            }
            if (pageNumber == 0) throw ConversionException(FailureReason.UNREADABLE) // nothing to print
            file.outputStream().buffered().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    private fun drawRow(
        canvas: android.graphics.Canvas, cells: List<StaticLayout>, widths: List<Float>,
        left: Float, top: Float, height: Float, grid: Paint, fill: Paint?,
    ) {
        var x = left
        cells.forEachIndexed { i, layout ->
            if (fill != null) canvas.drawRect(x, top, x + widths[i], top + height, fill)
            canvas.drawRect(x, top, x + widths[i], top + height, grid)
            canvas.save()
            canvas.clipRect(x, top, x + widths[i], top + height)
            canvas.translate(x + TablePlan.CELL_PADDING, top + TablePlan.CELL_PADDING)
            layout.draw(canvas)
            canvas.restore()
            x += widths[i]
        }
    }

    private fun finishPage(document: PdfDocument, page: PdfDocument.Page, paint: TextPaint, number: Int, plan: TablePlan) {
        val text = "$number"
        page.canvas.drawText(text, plan.pageWidth / 2 - paint.measureText(text) / 2, plan.pageHeight - plan.margin / 2, paint)
        document.finishPage(page)
    }
}
