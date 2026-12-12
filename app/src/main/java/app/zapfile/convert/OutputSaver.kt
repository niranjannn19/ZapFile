package app.zapfile.convert

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import app.zapfile.core.model.FileFormat
import app.zapfile.core.output.OutputNames
import java.io.File

/** A finished file, saved where the person can find it. */
data class SavedFile(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val size: Long,
    /** True when it is in the phone's public Downloads/ZapFile folder. */
    val inDownloads: Boolean,
)

/**
 * Saves finished files without asking for any storage permission.
 * Android 10+: Downloads/ZapFile. Android 8 and 9: the app's own folder (use "Save as" to copy it elsewhere).
 */
class OutputSaver(private val context: Context) {

    fun save(file: File, wantedName: String, format: FileFormat): SavedFile {
        val mimeType = format.mimeTypes.first()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToDownloads(file, wantedName, mimeType)
        else saveToAppFolder(file, wantedName, mimeType)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(file: File, wantedName: String, mimeType: String): SavedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, wantedName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.Downloads.IS_PENDING, 1) // hidden from other apps until it is complete
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw ConversionException(FailureReason.NO_SPACE)
        try {
            val out = resolver.openOutputStream(uri) ?: throw ConversionException(FailureReason.UNKNOWN)
            out.use { to -> file.inputStream().use { from -> from.copyTo(to) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            // Never leave half a file behind.
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        // If the name was taken, Android picked a new one like "photo (1).png". Read it back.
        val finalName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: wantedName
        return SavedFile(uri, finalName, mimeType, file.length(), inDownloads = true)
    }

    private fun saveToAppFolder(file: File, wantedName: String, mimeType: String): SavedFile {
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, FOLDER)
        folder.mkdirs()
        val name = OutputNames.unique(wantedName) { File(folder, it).exists() }
        val target = File(folder, name)
        try {
            file.copyTo(target)
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        return SavedFile(uri, name, mimeType, target.length(), inDownloads = false)
    }

    private companion object {
        const val FOLDER = "ZapFile"
    }
}
