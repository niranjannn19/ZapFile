package app.zapfile.convert

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import app.zapfile.core.archive.ArchiveSafety
import app.zapfile.core.archive.EntryNames
import app.zapfile.core.archive.ExtractionBudget
import app.zapfile.core.archive.UnsafeArchiveException
import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind
import app.zapfile.core.output.OutputNames
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.PasswordRequiredException
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Archives: pack files into ZIP, TAR or TAR.GZ, and unpack ZIP, 7Z, TAR, TAR.GZ and GZ into a folder
 * the person picked. Unpacking is guarded: names that try to escape the folder are skipped, and
 * "zip bombs" (tiny files that unpack to gigabytes) are stopped.
 */
class ArchiveEngine : ConversionEngine {
    override val pluginId = "archive"

    override fun canRun(tool: Tool): Boolean = tool.kind == ToolKind.ARCHIVE || tool.kind == ToolKind.EXTRACT

    override suspend fun run(
        context: Context,
        request: ConversionRequest,
        workDir: File,
        onProgress: suspend (Float) -> Unit,
    ): EngineOutput = when (request.tool.kind) {
        ToolKind.ARCHIVE -> pack(context, request, workDir, onProgress)
        ToolKind.EXTRACT -> unpack(context, request, workDir, onProgress)
        else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
    }

    // ---------- Packing ----------

    private suspend fun pack(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val format = request.tool.output ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        val output = File(workDir, "output.${format.extensions.first()}")
        val names = EntryNames()
        val total = request.inputs.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
        var done = 0L
        val progress: suspend (Long) -> Unit = { bytes ->
            done += bytes
            onProgress((done.toFloat() / total).coerceAtMost(0.95f))
        }

        when (format) {
            FileFormat.ZIP -> ZipArchiveOutputStream(output).use { zip ->
                zip.setEncoding("UTF-8")
                for (input in request.inputs) {
                    zip.putArchiveEntry(ZipArchiveEntry(names.next(input.name)))
                    open(context, input.uri).use { copy(it, zip, null, progress) }
                    zip.closeArchiveEntry()
                }
            }
            FileFormat.TAR, FileFormat.TAR_GZ -> {
                val file = output.outputStream().buffered()
                val stream: OutputStream = if (format == FileFormat.TAR_GZ) GzipCompressorOutputStream(file) else file
                TarArchiveOutputStream(stream).use { tar ->
                    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX) // long names are kept
                    tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX) // files over 8 GB are allowed
                    for (input in request.inputs) {
                        // TAR needs each file's size up front. If Android did not say, copy the file first to measure it.
                        val known = input.size >= 0
                        val temp = if (known) null else File(workDir, "measure").also { f ->
                            open(context, input.uri).use { from -> f.outputStream().use { to -> from.copyTo(to) } }
                        }
                        val entry = TarArchiveEntry(names.next(input.name)).apply { size = temp?.length() ?: input.size }
                        tar.putArchiveEntry(entry)
                        (temp?.inputStream() ?: open(context, input.uri)).use { copy(it, tar, null, progress) }
                        tar.closeArchiveEntry()
                        temp?.delete()
                    }
                }
            }
            else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
        }
        return EngineOutput(output, format)
    }

    // ---------- Unpacking ----------

    private suspend fun unpack(context: Context, request: ConversionRequest, workDir: File, onProgress: suspend (Float) -> Unit): EngineOutput {
        val input = request.inputs.single()
        val format = input.format ?: throw ConversionException(FailureReason.UNREADABLE)
        val tree = request.options.destinationFolder?.let(Uri::parse) ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        val resolver = context.contentResolver

        // Work on a private copy: 7Z needs to jump around in the file, and the size is needed for the bomb check.
        val archive = File(workDir, "archive")
        open(context, input.uri).use { from -> archive.outputStream().use { to -> from.copyTo(to) } }
        val budget = ExtractionBudget(archive.length())

        // A new folder named after the archive, inside the folder the person picked.
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val folderName = archiveBaseName(input.name)
        val root = DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, folderName)
            ?: throw ConversionException(FailureReason.UNKNOWN)
        val writer = FolderWriter(resolver, root)
        var finished = false
        try {
            val counted = CountingStream(archive.inputStream().buffered())
            val step: suspend () -> Unit = { onProgress((counted.count.toFloat() / archive.length().coerceAtLeast(1)).coerceAtMost(0.97f)) }
            when (format) {
                FileFormat.ZIP -> ZipArchiveInputStream(counted, "UTF-8", true, true).use { zip ->
                    unpackStream(zip, writer, budget, step) { entry ->
                        // Password-protected (encrypted) ZIP entries cannot be read.
                        if (!zip.canReadEntryData(entry)) throw ConversionException(FailureReason.PASSWORD_PROTECTED)
                    }
                }
                FileFormat.TAR -> TarArchiveInputStream(counted).use { unpackStream(it, writer, budget, step) {} }
                FileFormat.TAR_GZ -> TarArchiveInputStream(GzipCompressorInputStream(counted)).use { unpackStream(it, writer, budget, step) {} }
                FileFormat.GZ -> GzipCompressorInputStream(counted).use { gz ->
                    // A .gz holds one file. Its name is stored inside, or it is the archive name without ".gz".
                    val name = gz.metaData.fileName?.let { ArchiveSafety.safePath(it)?.last() } ?: input.name.removeSuffix(".gz").removeSuffix(".GZ")
                    budget.countEntry()
                    writer.file(listOf(name.ifEmpty { "file" })).let { uri ->
                        resolver.openOutputStream(uri)!!.use { out -> copy(gz, out, budget, { _ -> step() }) }
                    }
                }
                FileFormat.SEVEN_Z -> unpackSevenZ(archive, writer, budget, onProgress)
                else -> throw ConversionException(FailureReason.NOT_SUPPORTED)
            }
            finished = true
            return EngineOutput(null, null, folder = FolderResult(root, folderName, writer.files, budget.totalBytes))
        } catch (e: UnsafeArchiveException) {
            throw ConversionException(FailureReason.ARCHIVE_UNSAFE, e)
        } catch (e: PasswordRequiredException) {
            throw ConversionException(FailureReason.PASSWORD_PROTECTED, e)
        } finally {
            // Cancelled or failed: remove the half-unpacked folder.
            if (!finished) runCatching { DocumentsContract.deleteDocument(resolver, root) }
        }
    }

    private suspend fun <E : ArchiveEntry> unpackStream(
        stream: ArchiveInputStream<E>,
        writer: FolderWriter,
        budget: ExtractionBudget,
        step: suspend () -> Unit,
        check: (E) -> Unit,
    ) {
        while (true) {
            val entry = stream.nextEntry ?: break
            currentCoroutineContext().ensureActive()
            val path = ArchiveSafety.safePath(entry.name)
            if (path == null) {
                Log.w("ZapFile", "Skipped an unsafe name in an archive: ${entry.name}")
                continue
            }
            budget.countEntry()
            if (entry.isDirectory) {
                writer.folder(path)
                continue
            }
            check(entry)
            writer.resolver.openOutputStream(writer.file(path))!!.use { out -> copy(stream, out, budget, { _ -> step() }) }
        }
    }

    private suspend fun unpackSevenZ(archive: File, writer: FolderWriter, budget: ExtractionBudget, onProgress: suspend (Float) -> Unit) {
        SevenZFile.builder().setFile(archive).get().use { sevenZ ->
            val total = sevenZ.entries.count().coerceAtLeast(1)
            var index = 0
            while (true) {
                val entry = sevenZ.nextEntry ?: break
                currentCoroutineContext().ensureActive()
                index++
                val path = ArchiveSafety.safePath(entry.name) ?: continue
                budget.countEntry()
                if (entry.isDirectory) {
                    writer.folder(path)
                } else {
                    val stream = object : InputStream() {
                        override fun read(): Int = sevenZ.read()
                        override fun read(b: ByteArray, off: Int, len: Int): Int = sevenZ.read(b, off, len)
                    }
                    writer.resolver.openOutputStream(writer.file(path))!!.use { out -> copy(stream, out, budget, {}) }
                }
                onProgress((index.toFloat() / total).coerceAtMost(0.97f))
            }
        }
    }

    /** "photos.tar.gz" -> "photos" */
    private fun archiveBaseName(name: String): String =
        OutputNames.baseName(name).removeSuffix(".tar").removeSuffix(".TAR").ifEmpty { "archive" }

    private fun open(context: Context, uri: Uri): InputStream = try {
        context.contentResolver.openInputStream(uri)
    } catch (e: Exception) {
        throw ConversionException(FailureReason.UNREADABLE, e)
    } ?: throw ConversionException(FailureReason.UNREADABLE)

    /** Copies in chunks, checking Cancel and the zip-bomb budget as it goes. */
    private suspend fun copy(from: InputStream, to: OutputStream, budget: ExtractionBudget?, progress: suspend (Long) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = from.read(buffer)
            if (read < 0) break
            budget?.countBytes(read.toLong())
            to.write(buffer, 0, read)
            progress(read.toLong())
        }
    }

    /** Counts how many bytes of the archive have been read, for the progress bar. */
    private class CountingStream(stream: InputStream) : FilterInputStream(stream) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }
}
