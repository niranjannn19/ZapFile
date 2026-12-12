package app.zapfile.convert

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import app.zapfile.core.detect.FormatDetector
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/** A file the person picked or shared, after we looked at it. */
data class PickedFile(
    val uri: Uri,
    val name: String,
    /** Size in bytes, or -1 if unknown. */
    val size: Long,
    /** What the file really is, or null if it is not a format the app knows. */
    val format: FileFormat?,
    /** False if the file could not be opened at all (moved, deleted, no permission). */
    val readable: Boolean,
    /** True for old Office files like .doc, so the app can explain that they are not supported yet. */
    val oldOfficeFile: Boolean = false,
    /** For PDFs: how many pages, or null if unknown (for example a password-protected PDF). */
    val pageCount: Int? = null,
    /** For pictures: the size in pixels, or null if unknown. */
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    /** For videos: the length in seconds. */
    val durationSeconds: Double? = null,
    /** For Excel files: the names of the sheets. */
    val sheetNames: List<String> = emptyList(),
)

/** Looks at a picked file: its name, size and real format (from its first bytes). */
object FileInspector {

    suspend fun inspect(context: Context, uri: Uri): PickedFile = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name: String? = null
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        val displayName = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        val header = runCatching { resolver.openInputStream(uri)?.use { readStart(it, FormatDetector.HEADER_SIZE) } }
            .onFailure { Log.w("ZapFile", "Could not open $uri", it) }
            .getOrNull()
        val format = FormatDetector.detect(header, mimeType, displayName)
        val bounds = if (format?.family == FormatFamily.IMAGE && header != null) imageSize(context, uri) else null
        PickedFile(
            uri = uri,
            name = displayName,
            size = size,
            format = format,
            readable = header != null,
            oldOfficeFile = FormatDetector.isLegacyOffice(header),
            pageCount = if (format == FileFormat.PDF && header != null) pageCount(context, uri) else null,
            durationSeconds = if (format?.family == FormatFamily.VIDEO && header != null) videoSeconds(context, uri) else null,
            sheetNames = if (format == FileFormat.XLSX && header != null) sheetNames(context, uri) else emptyList(),
            imageWidth = bounds?.first,
            imageHeight = bounds?.second,
        )
    }

    /** Counts the pages with Android's own PDF reader. Quick, because no page is drawn. */
    private fun pageCount(context: Context, uri: Uri): Int? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            PdfRenderer(descriptor).use { it.pageCount }
        }
    }.getOrNull()

    private fun videoSeconds(context: Context, uri: Uri): Double? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun sheetNames(context: Context, uri: Uri): List<String> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { app.zapfile.core.sheet.XlsxReader.sheetNames(it) }
    }.getOrNull().orEmpty()

    /** The picture's size, read from its header only (nothing is decoded). */
    private fun imageSize(context: Context, uri: Uri): Pair<Int, Int>? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }.getOrNull()

    /** Reads up to [count] bytes from the start of a file. */
    private fun readStart(stream: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val read = stream.read(buffer, filled, count - filled)
            if (read < 0) break
            filled += read
        }
        return buffer.copyOf(filled)
    }
}
