package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.docx.Alignment
import app.zapfile.core.docx.PageSetup
import app.zapfile.core.options.ImageMath
import app.zapfile.core.options.PixelSize
import app.zapfile.core.options.WordLayout
import app.zapfile.core.pdftext.PageAssembler
import app.zapfile.core.pdftext.PageItem
import java.io.ByteArrayOutputStream
import app.zapfile.core.docx.DocxDocument
import app.zapfile.core.docx.DocxException
import app.zapfile.core.docx.DocxInline
import app.zapfile.core.docx.DocxPageBreak
import app.zapfile.core.docx.DocxParagraph
import app.zapfile.core.docx.DocxReader
import app.zapfile.core.docx.DocxWriter
import app.zapfile.core.docx.DocxBlock
import app.zapfile.core.model.FileFormat
import app.zapfile.core.pdftext.ParagraphBuilder
import app.zapfile.core.pdftext.TextLine
import app.zapfile.core.pdftext.TextParagraph
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.pptx.PptxReader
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

/**
 * Word to PDF and PDF to Word, done on the phone. Both are "approximate":
 * simple documents work well, and the tool screen says honestly what may change.
 */
class OfficeEngine : ConversionEngine {
    override val pluginId = "office"

    override fun canRun(tool: Tool): Boolean = tool.kind == ToolKind.CONVERT &&
        (tool.output == FileFormat.PDF || tool.output == FileFormat.DOCX || tool.output == FileFormat.TXT)

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput = when (request.tool.output) {
        FileFormat.PDF -> toPdf(context, request, workDir, onProgress)
        FileFormat.DOCX -> pdfToWord(context, request.inputs.single(), request.options.wordLayout, workDir, onProgress)
        FileFormat.TXT -> pdfToText(context, request.inputs.single(), workDir, onProgress)
        else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
    }

    // ---------- Text, web pages, eBooks and slides to PDF ----------

    private suspend fun toPdf(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val input = request.inputs.single()
        val output = File(workDir, "output.pdf")
        when (input.format) {
            FileFormat.DOCX -> return wordToPdf(context, input, workDir, onProgress)
            FileFormat.TXT -> {
                val text = TextPdf.decode(readAllBytes(context, input, MAX_TEXT_FILE))
                onProgress(0.1f)
                TextPdf.write(text, request.options, output) { onProgress(0.1f + 0.85f * it) }
            }
            FileFormat.HTML -> {
                WebPdf.html(context, readAllBytes(context, input, MAX_TEXT_FILE), workDir, output)
            }
            FileFormat.EPUB -> {
                PDFBoxResourceLoader.init(context.applicationContext)
                WebPdf.epub(context, readAllBytes(context, input, MAX_BOOK_FILE), workDir, output, onProgress)
            }
            FileFormat.PPTX -> {
                val bytes = readAllBytes(context, input, MAX_BOOK_FILE)
                if (FormatDetector.isLegacyOffice(bytes)) throw ConversionException(FailureReason.OLD_OFFICE_FORMAT)
                val deck = try {
                    PptxReader.read(bytes.inputStream())
                } catch (e: ZippedFileException) {
                    throw ConversionException(FailureReason.UNREADABLE, e)
                } catch (e: Exception) {
                    throw ConversionException(FailureReason.UNREADABLE, e)
                }
                onProgress(0.2f)
                SlidesPdf.write(deck, output) { onProgress(0.2f + 0.75f * it) }
            }
            else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
        }
        return EngineOutput(output, FileFormat.PDF)
    }

    // ---------- Word to PDF ----------

    private suspend fun wordToPdf(context: Context, input: InputFile, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val bytes = readAll(context, input)
        if (FormatDetector.isLegacyOffice(bytes)) throw ConversionException(FailureReason.OLD_WORD_FORMAT)
        val document = try {
            DocxReader.read(bytes)
        } catch (e: DocxException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        } catch (e: Exception) {
            throw ConversionException(FailureReason.UNREADABLE, e) // broken XML inside the file
        }
        onProgress(0.2f)
        val output = File(workDir, "output.pdf")
        output.outputStream().buffered().use { out ->
            DocxPdfRenderer(document).render(out) { done, total ->
                currentCoroutineContext().ensureActive()
                onProgress(0.2f + 0.75f * done / total.coerceAtLeast(1))
            }
        }
        return EngineOutput(output, FileFormat.PDF)
    }

    // ---------- PDF to Word ----------

    private suspend fun pdfToWord(
        context: Context,
        input: InputFile,
        layout: WordLayout,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        PDFBoxResourceLoader.init(context.applicationContext)
        val source = File(workDir, "input.pdf")
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        stream.use { from -> source.outputStream().use { to -> from.copyTo(to) } }

        val document = if (layout == WordLayout.EXACT) exactLook(source, onProgress) else editable(source, workDir, onProgress)
        val output = File(workDir, "output.docx")
        output.outputStream().buffered().use { DocxWriter.write(document, it) }
        return EngineOutput(output, FileFormat.DOCX)
    }

    // ---------- PDF to text ----------

    /** The words of every page as plain text: one paragraph per line, a blank line between paragraphs. */
    private suspend fun pdfToText(context: Context, input: InputFile, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        PDFBoxResourceLoader.init(context.applicationContext)
        val source = File(workDir, "input.pdf")
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        stream.use { from -> source.outputStream().use { to -> from.copyTo(to) } }
        val output = File(workDir, "output.txt")
        var textCharacters = 0
        openPdf(source, workDir).use { pdf ->
            output.bufferedWriter(Charsets.UTF_8).use { out ->
                val count = pdf.numberOfPages.coerceAtLeast(1)
                for (number in 1..pdf.numberOfPages) {
                    currentCoroutineContext().ensureActive()
                    val paragraphs = paragraphsOf(pdf, number)
                    if (number > 1 && paragraphs.isNotEmpty()) out.write(NEW_LINE)
                    for (paragraph in paragraphs) {
                        out.write(paragraph.text)
                        out.write(NEW_LINE)
                        out.write(NEW_LINE)
                        textCharacters += paragraph.text.count { !it.isWhitespace() }
                    }
                    onProgress(0.95f * number / count)
                }
            }
        }
        // A scan has no words inside: say so instead of handing back an empty file.
        if (textCharacters < 3) throw ConversionException(FailureReason.SCANNED_PDF)
        return EngineOutput(output, FileFormat.TXT)
    }

    private fun openPdf(source: File, workDir: File): PDDocument = try {
        PDDocument.load(source, MemoryUsageSetting.setupMixed(48L * 1024 * 1024).setTempDir(workDir))
    } catch (e: InvalidPasswordException) {
        throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
    } catch (e: IOException) {
        throw ConversionException(FailureReason.UNREADABLE, e)
    }

    /** The paragraphs on one page (1 = first page), in reading order. */
    private fun paragraphsOf(pdf: PDDocument, number: Int): List<TextParagraph> {
        val collector = LineCollector()
        collector.sortByPosition = true
        collector.startPage = number
        collector.endPage = number
        collector.writeText(pdf, NothingWriter)
        return ParagraphBuilder.build(collector.lines)
    }

    /** "Editable text": the words, headings and lists, with the pictures placed between them. */
    private suspend fun editable(source: File, workDir: File, onProgress: suspend (Float) -> Unit): DocxDocument {
        val pdf = openPdf(source, workDir)

        val pages = mutableListOf<List<PageItem>>()
        var textCharacters = 0
        pdf.use {
            val count = pdf.numberOfPages.coerceAtLeast(1)
            for (number in 1..pdf.numberOfPages) {
                currentCoroutineContext().ensureActive()
                val paragraphs = paragraphsOf(pdf, number)
                textCharacters += paragraphs.sumOf { p -> p.text.count { !it.isWhitespace() } }
                val pictures = runCatching { PdfImageFinder(pdf.getPage(number - 1)).find() }.getOrDefault(emptyList())
                pages += PageAssembler.order(paragraphs, pictures)
                onProgress(0.9f * number / count)
            }
        }

        // No text at all: the pages are pictures (a scan). The message suggests "Keep exact look" instead.
        if (textCharacters < 3) throw ConversionException(FailureReason.SCANNED_PDF)
        return toDocx(pages)
    }

    /** Turns the collected paragraphs and pictures into Word. Bigger or bold short lines become headings. */
    private fun toDocx(pages: List<List<PageItem>>): DocxDocument {
        val sizes = pages.flatten().filterIsInstance<PageItem.Paragraph>().map { it.paragraph.fontSize }.sorted()
        val normal = sizes.getOrNull(sizes.size / 2) ?: 11f // the most typical size is the body text
        val page = PageSetup()
        val textWidth = page.width - page.marginLeft - page.marginRight
        val textHeight = page.height - page.marginTop - page.marginBottom - 24f
        val blocks = mutableListOf<DocxBlock>()
        pages.forEachIndexed { index, items ->
            if (index > 0) blocks += DocxPageBreak
            for (item in items) {
                when (item) {
                    is PageItem.Paragraph -> {
                        val line = item.paragraph
                        val text = line.text.trim()
                        if (text.isEmpty()) continue
                        val short = text.length <= 120
                        val heading = when {
                            short && line.fontSize >= normal * 1.5f -> 1
                            short && line.fontSize >= normal * 1.2f -> 2
                            else -> 0
                        }
                        blocks += DocxParagraph(
                            inlines = listOf(DocxInline.Text(text, bold = heading == 0 && line.bold && short)),
                            heading = heading,
                        )
                    }
                    is PageItem.Picture -> {
                        // Same size as in the PDF, but never wider than the text or taller than a page.
                        var (width, height) = PageAssembler.fitToWidth(item.image.widthPt, item.image.heightPt, textWidth)
                        if (height > textHeight) {
                            width *= textHeight / height
                            height = textHeight
                        }
                        blocks += DocxParagraph(listOf(DocxInline.Image(item.image.bytes, width, height)), alignment = Alignment.CENTER)
                    }
                }
            }
        }
        return DocxDocument(blocks, page)
    }

    /**
     * "Keep exact look": every page becomes one picture, so it looks just like the PDF.
     * The words can no longer be edited; the option says so before converting.
     */
    private suspend fun exactLook(source: File, onProgress: suspend (Float) -> Unit): DocxDocument {
        val blocks = mutableListOf<DocxBlock>()
        var setup = PageSetup()
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: SecurityException) {
                throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
            } catch (e: IOException) {
                throw ConversionException(FailureReason.UNREADABLE, e)
            }
            renderer.use {
                val count = renderer.pageCount.coerceAtLeast(1)
                for (index in 0 until renderer.pageCount) {
                    currentCoroutineContext().ensureActive()
                    renderer.openPage(index).use { page ->
                        // The Word page takes the size of the first PDF page, with small margins.
                        if (index == 0) setup = PageSetup(page.width.toFloat(), page.height.toFloat(), 18f, 18f, 18f, 18f)
                        val scale = EXACT_DPI / 72f
                        val size = ImageMath.fitWithin(
                            PixelSize((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1)),
                            EXACT_MAX_SIDE,
                        )
                        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                        val bytes = try {
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                                out.toByteArray()
                            }
                        } finally {
                            bitmap.recycle()
                        }
                        // Fit the picture inside the margins, leaving a little room so Word never spills onto a new page.
                        val boxWidth = setup.width - 36f
                        val boxHeight = setup.height - 36f - 14f
                        val fit = minOf(boxWidth / page.width, boxHeight / page.height)
                        if (index > 0) blocks += DocxPageBreak
                        blocks += DocxParagraph(
                            listOf(DocxInline.Image(bytes, page.width * fit, page.height * fit)),
                            alignment = Alignment.CENTER,
                        )
                    }
                    onProgress(0.9f * (index + 1) / count)
                }
            }
        }
        return DocxDocument(blocks, setup)
    }

    private fun readAll(context: Context, input: InputFile): ByteArray {
        if (input.size > MAX_WORD_FILE) throw ConversionException(FailureReason.TOO_BIG)
        val stream = context.contentResolver.openInputStream(input.uri) ?: throw ConversionException(FailureReason.UNREADABLE)
        return stream.use { it.readBytes() }
    }

    /**
     * PdfBox's text reader, told to hand us each line with its size and position instead of plain text.
     * ParagraphBuilder (in core) then joins the lines into paragraphs.
     */
    private class LineCollector : PDFTextStripper() {
        val lines = mutableListOf<TextLine>()
        private val text = StringBuilder()
        private var sizeTotal = 0f
        private var characters = 0
        private var boldCharacters = 0
        private var top = Float.MAX_VALUE
        private var bottom = 0f

        override fun writeString(value: String, positions: MutableList<TextPosition>) {
            text.append(value)
            for (position in positions) {
                sizeTotal += position.fontSizeInPt
                characters++
                val font = position.font?.name.orEmpty()
                if (font.contains("Bold", ignoreCase = true) || font.contains("Black", ignoreCase = true)) boldCharacters++
                // y is the baseline, measured from the top of the page.
                top = minOf(top, position.yDirAdj - position.heightDir)
                bottom = maxOf(bottom, position.yDirAdj)
            }
        }

        override fun writeWordSeparator() {
            text.append(' ')
        }

        override fun writeLineSeparator() = finishLine()

        override fun writeParagraphEnd() = finishLine()

        override fun writePageEnd() = finishLine()

        private fun finishLine() {
            val value = text.toString().replace(Regex("\\s+"), " ").trim()
            if (value.isNotEmpty() && characters > 0) {
                lines += TextLine(value, sizeTotal / characters, boldCharacters * 2 > characters, top, bottom)
            }
            text.setLength(0)
            sizeTotal = 0f
            characters = 0
            boldCharacters = 0
            top = Float.MAX_VALUE
            bottom = 0f
        }
    }

    /** PdfBox needs somewhere to write; we collect paragraphs ourselves, so this drops everything. */
    private object NothingWriter : Writer() {
        override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    private companion object {
        const val MAX_TEXT_FILE = 30L * 1024 * 1024
        const val MAX_BOOK_FILE = 150L * 1024 * 1024
        const val NEW_LINE = "\n"
        /** Word files bigger than this are refused, so the phone never runs out of memory. */
        const val MAX_WORD_FILE = 60L * 1024 * 1024

        /** "Keep exact look" draws pages at 150 dots per inch: sharp to read, not too big. */
        const val EXACT_DPI = 150f
        const val EXACT_MAX_SIDE = 2000
    }
}
