package app.zapfile.convert

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.print.PdfPrint
import android.print.PrintAttributes
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.zapfile.core.archive.ArchiveSafety
import app.zapfile.core.epub.EpubReader
import app.zapfile.core.ooxml.Zipped
import app.zapfile.core.ooxml.ZippedFileException
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.coroutines.resume

/**
 * Web pages (HTML) and EPUB books to PDF, drawn by the phone's own web engine (WebView) on A4 pages.
 *
 * Safety: JavaScript is off, and every request is answered by us. Only files inside the job's own
 * work folder can load; anything else (internet addresses, other files on the phone) gets an empty reply.
 * The app has no internet permission anyway.
 */
object WebPdf {

    private const val LOAD_TIMEOUT_MS = 60_000L
    private const val A4_CSS_WIDTH = 794
    private const val A4_CSS_HEIGHT = 1123

    /** One HTML file to PDF. Pictures and styles stored online are left out. */
    suspend fun html(context: Context, bytes: ByteArray, workDir: File, output: File) {
        val folder = File(workDir, "page").apply { mkdirs() }
        val page = File(folder, "index.html")
        page.writeBytes(bytes)
        printFile(context, page, folder, output)
    }

    /** An EPUB book: each chapter is printed in reading order, then all are joined into one PDF. */
    suspend fun epub(context: Context, bytes: ByteArray, workDir: File, output: File, onProgress: suspend (Float) -> Unit) {
        val parts = try {
            Zipped.unzip(ByteArrayInputStream(bytes)) { true }
        } catch (e: ZippedFileException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        val book = try {
            EpubReader.read(parts)
        } catch (e: ZippedFileException) {
            if (e.message?.contains("DRM") == true) throw ConversionException(FailureReason.DRM_PROTECTED, e)
            throw ConversionException(FailureReason.UNREADABLE, e)
        }
        // Unpack safely into the work folder so chapters can find their pictures and styles.
        val folder = File(workDir, "book").apply { mkdirs() }
        for ((name, data) in parts) {
            val path = ArchiveSafety.safePath(name) ?: continue
            val target = File(folder, path.joinToString(File.separator))
            target.parentFile?.mkdirs()
            target.writeBytes(data)
        }
        val chapterPdfs = ArrayList<File>()
        book.chapters.forEachIndexed { index, chapter ->
            currentCoroutineContext().ensureActive()
            val path = ArchiveSafety.safePath(chapter) ?: return@forEachIndexed
            val file = File(folder, path.joinToString(File.separator))
            val pdf = File(workDir, "chapter$index.pdf")
            printFile(context, file, folder, pdf)
            if (pdf.length() > 0) chapterPdfs += pdf
            onProgress(0.9f * (index + 1) / book.chapters.size)
        }
        if (chapterPdfs.isEmpty()) throw ConversionException(FailureReason.UNREADABLE)
        if (chapterPdfs.size == 1) {
            chapterPdfs.single().copyTo(output, overwrite = true)
            return
        }
        val merger = PDFMergerUtility()
        chapterPdfs.forEach { merger.addSource(it) }
        merger.destinationFileName = output.path
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly().setTempDir(workDir))
    }

    /** Loads one local file into an offscreen WebView and saves its printout as PDF. */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun printFile(context: Context, file: File, allowedFolder: File, output: File) = withContext(Dispatchers.Main) {
        val allowed = allowedFolder.canonicalPath
        val web = WebView(context.applicationContext)
        try {
            web.settings.apply {
                javaScriptEnabled = false
                allowFileAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                allowContentAccess = false
                blockNetworkLoads = true
                loadsImagesAutomatically = true
            }
            // Lay the page out exactly one A4 page wide (794 CSS pixels), so printing doesn't shrink it.
            val density = context.resources.displayMetrics.density
            val width = (A4_CSS_WIDTH * density).toInt()
            val height = (A4_CSS_HEIGHT * density).toInt()
            web.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, width, height)
            withTimeout(LOAD_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    web.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            val uri = request.url
                            val local = uri.scheme == "file" && uri.path?.let { File(it).canonicalPath.startsWith(allowed) } == true
                            // null means "load it normally": only our own files. Everything else gets nothing.
                            return if (local) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                    }
                    web.loadUrl(Uri.fromFile(file).toString())
                }
            }
            // Give pictures a moment to be drawn.
            awaitFrame()
            delay(300)
            val attributes = PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                // 72 dpi: the web engine measures margins in this unit, so half an inch stays half an inch.
                // Text and pictures are still saved at full quality.
                .setResolution(PrintAttributes.Resolution("pdf", "pdf", 72, 72))
                .setMinMargins(PrintAttributes.Margins(500, 500, 500, 500)) // in mils: about 1.3 cm
                .build()
            val ok = suspendCancellableCoroutine { continuation ->
                PdfPrint(attributes).print(web.createPrintDocumentAdapter(file.name), output) { done ->
                    if (continuation.isActive) continuation.resume(done)
                }
            }
            if (!ok) throw ConversionException(FailureReason.UNKNOWN)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw ConversionException(FailureReason.UNREADABLE, e)
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }
}
