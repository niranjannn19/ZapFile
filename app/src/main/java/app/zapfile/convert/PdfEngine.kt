package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.PageTools
import app.zapfile.core.options.ConversionOptions
import app.zapfile.core.options.SplitMode
import app.zapfile.core.output.OutputNames
import app.zapfile.core.pdf.PageRanges
import app.zapfile.core.pdf.PageSelection
import com.tom_roush.pdfbox.cos.COSArray
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.options.ImageMath
import app.zapfile.core.options.OptionGroup
import app.zapfile.core.options.PdfCompression
import app.zapfile.core.options.PdfLayout
import app.zapfile.core.options.PixelSize
import app.zapfile.core.options.optionGroups
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap

/**
 * PDFs: pictures to PDF, Compress PDF, Merge PDF, the page tools (split, extract, delete, rotate,
 * organize) and PDF to pictures.
 * Uses PdfBox-Android, so text in a compressed or merged PDF stays selectable.
 */
class PdfEngine : ConversionEngine {
    override val pluginId = "pdf"

    override fun canRun(tool: Tool): Boolean = when (tool.kind) {
        ToolKind.CONVERT -> OptionGroup.PDF_PAGES in tool.optionGroups || OptionGroup.PDF_EXPORT in tool.optionGroups
        ToolKind.COMPRESS -> FileFormat.PDF in tool.inputs
        ToolKind.MERGE, ToolKind.PAGES -> true
        ToolKind.RESIZE, ToolKind.ROTATE, ToolKind.MUTE, ToolKind.ARCHIVE, ToolKind.EXTRACT, ToolKind.UPSCALE -> false
    }

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        PDFBoxResourceLoader.init(context.applicationContext)
        val output = File(workDir, "output.pdf")
        val tool = request.tool
        return when (tool.kind) {
            ToolKind.CONVERT -> if (OptionGroup.PDF_EXPORT in tool.optionGroups) {
                pdfToPictures(context, request, workDir, onProgress)
            } else {
                imagesToPdf(context, request, output, onProgress)
                EngineOutput(output, FileFormat.PDF)
            }
            ToolKind.COMPRESS -> compress(context, request, workDir, output, onProgress)
            ToolKind.MERGE -> {
                merge(context, request, workDir, output, onProgress)
                EngineOutput(output, FileFormat.PDF)
            }
            ToolKind.PAGES -> pageTool(context, request, workDir, output, onProgress)
            ToolKind.RESIZE, ToolKind.ROTATE, ToolKind.MUTE, ToolKind.ARCHIVE, ToolKind.EXTRACT, ToolKind.UPSCALE ->
                throw ConversionException(FailureReason.NOT_SUPPORTED)
        }
    }

    // ---------- Pictures to PDF: one picture per page, in the order they were picked ----------

    private suspend fun imagesToPdf(context: Context, request: ConversionRequest, output: File, onProgress: suspend (Float) -> Unit) {
        val budget = BitmapLoader.pixelBudget()
        PDDocument().use { document ->
            request.inputs.forEachIndexed { index, input ->
                var bitmap = BitmapLoader.load(context, input.uri) { width, height ->
                    maxOf(
                        ImageMath.sampleSizeForPixels(width, height, budget),
                        ImageMath.sampleSizeForLongestSide(width, height, PAGE_PICTURE_MAX),
                    )
                }
                bitmap = BitmapLoader.scaleTo(bitmap, ImageMath.fitWithin(PixelSize(bitmap.width, bitmap.height), PAGE_PICTURE_MAX))
                bitmap = BitmapLoader.onWhite(bitmap)
                try {
                    val image = JPEGFactory.createFromImage(document, bitmap, 0.9f)
                    val place = PdfLayout.place(bitmap.width, bitmap.height, request.options)
                    val page = PDPage(PDRectangle(place.pageWidth, place.pageHeight))
                    document.addPage(page)
                    PDPageContentStream(document, page).use { it.drawImage(image, place.x, place.y, place.width, place.height) }
                } finally {
                    bitmap.recycle()
                }
                onProgress(0.9f * (index + 1) / request.inputs.size)
            }
            document.save(output)
        }
    }

    // ---------- Compress PDF ----------

    private suspend fun compress(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        output: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val level = request.options.pdfCompression
        val source = copyToWorkDir(context, request.inputs.single(), workDir, "input.pdf")
        onProgress(0.05f)
        if (level == PdfCompression.PICTURES) pagesToPictures(source, output, level, onProgress)
        else shrinkPictures(source, output, workDir, level, onProgress)

        // If nothing got smaller, hand back the original rather than a bigger file.
        if (output.length() >= source.length()) {
            source.copyTo(output, overwrite = true)
            return EngineOutput(output, FileFormat.PDF, alreadySmall = true)
        }
        return EngineOutput(output, FileFormat.PDF)
    }

    /** Makes the pictures inside the PDF smaller. Text, links and layout are left alone. */
    private suspend fun shrinkPictures(source: File, output: File, workDir: File, level: PdfCompression, onProgress: suspend (Float) -> Unit) {
        open(source, workDir).use { document ->
            val done = IdentityHashMap<COSBase, PDImageXObject?>() // a picture used on many pages is shrunk once
            val pages = document.pages
            val count = document.numberOfPages.coerceAtLeast(1)
            pages.forEachIndexed { index, page ->
                page.resources?.let { shrinkIn(document, it, level, done, depth = 0) }
                onProgress(0.05f + 0.85f * (index + 1) / count)
            }
            document.save(output)
        }
    }

    private fun shrinkIn(document: PDDocument, resources: PDResources, level: PdfCompression, done: IdentityHashMap<COSBase, PDImageXObject?>, depth: Int) {
        for (name in resources.xObjectNames.toList()) {
            val item = try { resources.getXObject(name) } catch (e: IOException) { continue }
            when (item) {
                is PDFormXObject -> if (depth < 3) item.resources?.let { shrinkIn(document, it, level, done, depth + 1) }
                is PDImageXObject -> {
                    val key = item.cosObject
                    val smaller = if (done.containsKey(key)) done[key] else smaller(document, item, level).also { done[key] = it }
                    if (smaller != null) resources.put(name, smaller)
                }
            }
        }
    }

    /** A smaller JPG copy of one picture, or null if it is better left as it is. */
    private fun smaller(document: PDDocument, image: PDImageXObject, level: PdfCompression): PDImageXObject? {
        // Leave masks and see-through pictures alone: JPG would lose their transparency.
        val dictionary = image.cosObject
        if (image.isStencil || dictionary.containsKey(COSName.SMASK) || dictionary.containsKey(COSName.MASK)) return null
        if (image.width < 64 || image.height < 64) return null

        val bitmap = try {
            readPicture(image, level.maxImageSide)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Skipped a picture that could not be read", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w(LOG_TAG, "Skipped a picture that was too big", e)
            null
        } ?: return null

        val fitted = BitmapLoader.scaleTo(bitmap, ImageMath.fitWithin(PixelSize(bitmap.width, bitmap.height), level.maxImageSide))
        val flat = BitmapLoader.onWhite(fitted)
        return try {
            val jpeg = JPEGFactory.createFromImage(document, flat, level.jpgQuality / 100f)
            if (jpeg.cosObject.length < dictionary.length) jpeg else null
        } catch (e: IOException) {
            null
        } finally {
            flat.recycle()
        }
    }

    /**
     * Reads one picture from a PDF, already a bit smaller if it is big.
     * JPG pictures (the most common kind) go straight to Android's own decoder, which is fast and can shrink while reading.
     */
    private fun readPicture(image: PDImageXObject, maxSide: Int): Bitmap? {
        val sample = ImageMath.sampleSizeForLongestSide(image.width, image.height, maxSide)
        val colours = runCatching { image.colorSpace.numberOfComponents }.getOrDefault(0)
        if (image.suffix == "jpg" && colours != 4) { // 4 = CMYK print colours, which Android shows wrongly
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            image.createInputStream(listOf(COSName.DCT_DECODE.name)).use { BitmapFactory.decodeStream(it, null, options) }
                ?.let { return it }
        }
        // Other pictures: PdfBox reads them at full size (its shrink-while-reading has a bug), so skip huge ones.
        if (image.width.toLong() * image.height > BitmapLoader.pixelBudget()) return null
        return image.image
    }

    /** The strongest level: every page becomes one picture. Text can no longer be selected. */
    private suspend fun pagesToPictures(source: File, output: File, level: PdfCompression, onProgress: suspend (Float) -> Unit) {
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: SecurityException) {
                throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
            } catch (e: IOException) {
                throw ConversionException(FailureReason.UNREADABLE, e)
            }
            renderer.use {
                PDDocument().use { document ->
                    val count = renderer.pageCount.coerceAtLeast(1)
                    for (index in 0 until renderer.pageCount) {
                        renderer.openPage(index).use { page ->
                            val scale = level.pageDpi / 72f
                            val size = ImageMath.fitWithin(
                                PixelSize((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1)),
                                PAGE_PICTURE_MAX,
                            )
                            val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val image = JPEGFactory.createFromImage(document, bitmap, level.jpgQuality / 100f)
                                val pdPage = PDPage(PDRectangle(page.width.toFloat(), page.height.toFloat()))
                                document.addPage(pdPage)
                                PDPageContentStream(document, pdPage).use {
                                    it.drawImage(image, 0f, 0f, page.width.toFloat(), page.height.toFloat())
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        onProgress(0.05f + 0.85f * (index + 1) / count)
                    }
                    document.save(output)
                }
            }
        }
    }

    // ---------- Merge PDF ----------

    private suspend fun merge(context: Context, request: ConversionRequest, workDir: File, output: File, onProgress: suspend (Float) -> Unit) {
        val files = request.inputs.mapIndexed { index, input -> copyToWorkDir(context, input, workDir, "input$index.pdf") }
        onProgress(0.3f)
        // Check every file first, so a password-protected one gives a clear message.
        files.forEach { file -> open(file, workDir).close() }
        onProgress(0.4f)
        val merger = PDFMergerUtility()
        files.forEach { merger.addSource(it) }
        merger.destinationFileName = output.path
        try {
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly().setTempDir(workDir))
        } catch (e: IOException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        onProgress(0.95f)
    }

    // ---------- Page tools: split, extract, delete, rotate, organize ----------

    private suspend fun pageTool(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        output: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val input = request.inputs.single()
        val options = request.options
        val source = copyToWorkDir(context, input, workDir, "input.pdf")
        onProgress(0.05f)
        open(source, workDir).use { document ->
            val count = document.numberOfPages
            if (count == 0) throw ConversionException(FailureReason.UNREADABLE)
            fun typed(): List<List<Int>> = when (val selection = PageRanges.parse(options.pageRanges, count)) {
                is PageSelection.Ok -> selection.groups
                is PageSelection.Problem -> throw ConversionException(FailureReason.PAGES_INVALID)
            }

            if (request.tool.id == PageTools.SPLIT) {
                val groups = when (options.splitMode) {
                    SplitMode.RANGES -> typed()
                    SplitMode.EVERY_N -> PageRanges.every(options.splitEvery, count)
                    SplitMode.EACH_PAGE -> PageRanges.every(1, count)
                }
                return split(context, document, groups, input.name, options, workDir, onProgress)
            }

            // The new page list: (original page, starting at 0) and how far to turn it.
            val order: List<Pair<Int, Int>> = when (request.tool.id) {
                PageTools.EXTRACT -> typed().flatten().distinct().map { it - 1 to 0 }
                PageTools.DELETE -> PageRanges.remaining(typed().flatten(), count).map { it - 1 to 0 }
                PageTools.ROTATE -> {
                    val chosen = if (options.allPages) (1..count).toSet() else typed().flatten().toSet()
                    (1..count).map { it - 1 to if (it in chosen) options.pageRotation else 0 }
                }
                PageTools.ORGANIZE -> options.pageEdits
                    .filter { it.page in 1..count }
                    .distinctBy { it.page }
                    .map { it.page - 1 to it.rotation }
                else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
            }
            // Keeping nothing would make an empty PDF, which nobody can open.
            if (order.isEmpty()) throw ConversionException(FailureReason.PAGES_INVALID)
            onProgress(0.3f)
            arrangePages(document, order)
            onProgress(0.5f)
            document.save(output)
        }
        onProgress(0.95f)
        return EngineOutput(output, FileFormat.PDF)
    }

    /**
     * Puts the pages in a new order (dropping the ones not listed) and turns them, inside the same document,
     * so text, fonts and links stay exactly as they were. Settings a page inherits from its old place
     * in the page tree (size, resources, rotation) are copied onto the page first, so nothing gets lost.
     */
    private fun arrangePages(document: PDDocument, order: List<Pair<Int, Int>>) {
        val pages = document.pages.toList()
        for (page in pages) keepInherited(page)
        val root = document.documentCatalog.cosObject.getCOSDictionary(COSName.PAGES)
            ?: throw ConversionException(FailureReason.UNREADABLE)
        val kids = COSArray()
        for ((index, turn) in order) {
            val page = pages[index]
            page.cosObject.setItem(COSName.PARENT, root)
            if (turn % 360 != 0) page.rotation = Math.floorMod(page.rotation + turn, 360)
            kids.add(page.cosObject)
        }
        root.setItem(COSName.KIDS, kids)
        root.setInt(COSName.COUNT, order.size)
    }

    /** Copies what a page inherits from its parents onto the page itself. */
    private fun keepInherited(page: PDPage) {
        page.mediaBox = page.mediaBox
        page.cropBox = page.cropBox
        page.rotation = page.rotation
        page.resources?.let { page.resources = it }
    }

    /** Split PDF: one new PDF for each group of pages, delivered as a ZIP or into a folder. */
    private suspend fun split(
        context: Context,
        document: PDDocument,
        groups: List<List<Int>>,
        inputName: String,
        options: ConversionOptions,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput {
        val base = OutputNames.baseName(inputName)
        val results = ManyFiles(context, options, workDir, "$base split")
        for (page in document.pages) keepInherited(page)
        groups.forEachIndexed { index, group ->
            currentCoroutineContext().ensureActive()
            val label = if (group.size == 1) "page ${group.first()}" else pagesLabel(group)
            val file = results.newFile("$base ($label).pdf")
            PDDocument().use { part ->
                for (number in group) {
                    val page = document.getPage(number - 1)
                    val imported = part.importPage(page)
                    imported.mediaBox = page.mediaBox
                    imported.cropBox = page.cropBox
                    imported.rotation = page.rotation
                    page.resources?.let { imported.resources = it }
                }
                part.save(file)
            }
            onProgress(0.05f + 0.85f * (index + 1) / groups.size)
        }
        return results.finish(FileFormat.PDF)
    }

    /** "pages 1-3", or "pages 1, 4, 7" when they don't follow on. */
    private fun pagesLabel(group: List<Int>): String {
        val runs = group.zipWithNext().all { (a, b) -> b == a + 1 }
        return if (runs) "pages ${group.first()}-${group.last()}" else "pages " + group.joinToString(", ").take(40)
    }

    // ---------- PDF to pictures ----------

    /** One picture per page at the chosen sharpness. Several pages come out as a ZIP or into a folder. */
    private suspend fun pdfToPictures(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val input = request.inputs.single()
        val options = request.options
        val format = request.tool.output ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        val source = copyToWorkDir(context, input, workDir, "input.pdf")
        val base = OutputNames.baseName(input.name)
        val results = ManyFiles(context, options, workDir, "$base pictures")
        val extension = format.extensions.first()
        val compressFormat = if (format == FileFormat.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (format == FileFormat.PNG) 100 else options.jpgQuality.coerceIn(50, 100)
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val renderer = openRenderer(descriptor)
            renderer.use {
                val count = renderer.pageCount
                if (count == 0) throw ConversionException(FailureReason.UNREADABLE)
                val pages = if (options.allPages) (1..count).toList() else when (val selection = PageRanges.parse(options.pageRanges, count)) {
                    is PageSelection.Ok -> selection.pages
                    is PageSelection.Problem -> throw ConversionException(FailureReason.PAGES_INVALID)
                }
                val digits = count.toString().length
                pages.forEachIndexed { index, number ->
                    currentCoroutineContext().ensureActive()
                    renderer.openPage(number - 1).use { page ->
                        val size = pictureSize(page.width, page.height, options.imageDpi)
                        val bitmap = try {
                            Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                        } catch (e: OutOfMemoryError) {
                            throw ConversionException(FailureReason.TOO_BIG, e)
                        }
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val name = if (count == 1) "$base.$extension"
                            else "$base page ${number.toString().padStart(digits, '0')}.$extension"
                            results.newFile(name).outputStream().buffered().use { out ->
                                if (!bitmap.compress(compressFormat, quality, out)) throw ConversionException(FailureReason.UNKNOWN)
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    onProgress(0.9f * (index + 1) / pages.size)
                }
            }
        }
        return results.finish(format)
    }

    /** Page size in points (1/72 inch) to pixels at [dpi], kept within a safe size for the phone's memory. */
    private fun pictureSize(widthPt: Int, heightPt: Int, dpi: Int): PixelSize {
        val scale = dpi / 72f
        var size = PixelSize((widthPt * scale).toInt().coerceAtLeast(1), (heightPt * scale).toInt().coerceAtLeast(1))
        size = ImageMath.fitWithin(size, MAX_PAGE_PICTURE_SIDE)
        val pixels = size.width.toLong() * size.height
        if (pixels > MAX_PAGE_PICTURE_PIXELS) {
            val shrink = kotlin.math.sqrt(MAX_PAGE_PICTURE_PIXELS.toDouble() / pixels)
            size = PixelSize((size.width * shrink).toInt().coerceAtLeast(1), (size.height * shrink).toInt().coerceAtLeast(1))
        }
        return size
    }

    private fun openRenderer(descriptor: ParcelFileDescriptor): PdfRenderer = try {
        PdfRenderer(descriptor)
    } catch (e: SecurityException) {
        throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
    } catch (e: IOException) {
        throw ConversionException(FailureReason.UNREADABLE, e)
    }

    // ---------- Shared helpers ----------

    /** Opens a PDF. A password-protected PDF gives a clear message instead of a crash. */
    private fun open(file: File, workDir: File): PDDocument {
        val document = try {
            PDDocument.load(file, MemoryUsageSetting.setupMixed(MEMORY_FOR_PDF).setTempDir(workDir))
        } catch (e: InvalidPasswordException) {
            throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
        } catch (e: IOException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        // Some PDFs are "locked" against editing but open without a password. Saving needs the lock removed.
        if (document.isEncrypted) document.isAllSecurityToBeRemoved = true
        return document
    }

    private fun copyToWorkDir(context: Context, input: InputFile, workDir: File, name: String): File {
        val target = File(workDir, name)
        val stream = try {
            context.contentResolver.openInputStream(input.uri)
        } catch (e: Exception) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        } ?: throw ConversionException(FailureReason.UNREADABLE)
        stream.use { from -> target.outputStream().use { to -> from.copyTo(to) } }
        return target
    }

    private companion object {
        /** Pictures on PDF pages are at most this many pixels long (A4 at 300 dots per inch). */
        const val PAGE_PICTURE_MAX = 2480
        /** PDF to pictures: big enough for A3 at 300 dots per inch, small enough for the phone's memory. */
        const val MAX_PAGE_PICTURE_SIDE = 7000
        const val MAX_PAGE_PICTURE_PIXELS = 25_000_000L
        const val MEMORY_FOR_PDF = 48L * 1024 * 1024
        const val LOG_TAG = "ZapFile"
    }
}
