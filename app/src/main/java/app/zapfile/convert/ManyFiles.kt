package app.zapfile.convert

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.zapfile.core.model.FileFormat
import app.zapfile.core.options.Bundle
import app.zapfile.core.options.ConversionOptions
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.File
import java.io.IOException

/** Creates folders and files inside a folder the person picked, through Android's document system. */
internal class FolderWriter(val resolver: ContentResolver, private val root: Uri) {
    private val folders = HashMap<List<String>, Uri>()
    var files = 0
        private set

    fun folder(path: List<String>): Uri {
        if (path.isEmpty()) return root
        folders[path]?.let { return it }
        val parent = folder(path.dropLast(1))
        val created = DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, path.last())
            ?: throw IOException("Could not create folder ${path.last()}")
        folders[path] = created
        return created
    }

    fun file(path: List<String>): Uri {
        val parent = folder(path.dropLast(1))
        // "application/octet-stream" keeps the exact file name (no extra ending is added).
        val created = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", path.last())
            ?: throw IOException("Could not create file ${path.last()}")
        files++
        return created
    }
}

/**
 * Collects the several files one job makes (the parts of a split PDF, one picture per page)
 * and hands them over the way the person chose: one ZIP, or straight into a folder they picked.
 * When only one file comes out, it is handed back on its own, with no ZIP or folder around it.
 *
 * Each file is first finished in the work folder, then [finish] delivers them all.
 * If anything fails half way, the half-made folder is removed again.
 */
internal class ManyFiles(
    private val context: Context,
    private val options: ConversionOptions,
    private val workDir: File,
    /** Used for the ZIP or folder name, e.g. "report pages". */
    private val groupName: String,
) {
    private val made = ArrayList<Pair<String, File>>()
    private val names = HashSet<String>()

    /** A new empty file in the work folder for the result called [name]. */
    fun newFile(name: String): File {
        var unique = name
        var number = 1
        while (!names.add(unique.lowercase())) {
            unique = "${name.substringBeforeLast('.')} (${number++}).${name.substringAfterLast('.')}"
        }
        val file = File(workDir, "part-${made.size}")
        made += unique to file
        return file
    }

    val size get() = made.size

    /**
     * Delivers everything. [single] is the format of one result when only one file was made.
     * [singleName] is that result's file name.
     */
    fun finish(single: FileFormat, onProgress: (Float) -> Unit = {}): EngineOutput {
        if (made.isEmpty()) throw ConversionException(FailureReason.UNKNOWN)
        if (made.size == 1) return EngineOutput(made[0].second, single, name = made[0].first)
        return when (options.bundle) {
            Bundle.ZIP -> zip(onProgress)
            Bundle.FOLDER -> folder(onProgress)
        }
    }

    private fun zip(onProgress: (Float) -> Unit): EngineOutput {
        val output = File(workDir, "output.zip")
        ZipArchiveOutputStream(output).use { zip ->
            zip.setEncoding("UTF-8")
            made.forEachIndexed { index, (name, file) ->
                zip.putArchiveEntry(ZipArchiveEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeArchiveEntry()
                file.delete()
                onProgress((index + 1f) / made.size)
            }
        }
        return EngineOutput(output, FileFormat.ZIP, name = "$groupName.zip", count = made.size)
    }

    private fun folder(onProgress: (Float) -> Unit): EngineOutput {
        val tree = options.destinationFolder?.let(Uri::parse) ?: throw ConversionException(FailureReason.NOT_SUPPORTED)
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val root = try {
            DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, groupName)
        } catch (e: Exception) {
            throw ConversionException(FailureReason.UNKNOWN, e)
        } ?: throw ConversionException(FailureReason.UNKNOWN)
        val writer = FolderWriter(resolver, root)
        var finished = false
        var bytes = 0L
        try {
            made.forEachIndexed { index, (name, file) ->
                val uri = writer.file(listOf(name))
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw IOException("Could not write $name")
                bytes += file.length()
                file.delete()
                onProgress((index + 1f) / made.size)
            }
            finished = true
        } finally {
            if (!finished) runCatching { DocumentsContract.deleteDocument(resolver, root) }
        }
        return EngineOutput(null, null, folder = FolderResult(root, groupName, writer.files, bytes))
    }
}
