package app.zapfile.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import app.zapfile.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Opening, sharing and copying finished files. Used by the result screen, History and Home. */
object FileActions {

    /** Opens the file in another app, for example a photo viewer or PDF reader. */
    fun open(context: Context, uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(context, intent)
    }

    /** Opens the phone's Share sheet for the file. */
    fun share(context: Context, uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(context, Intent.createChooser(intent, null))
    }

    /** Copies a file to a place the person chose with "Save as". Returns true if it worked. */
    /** Shares several finished files at once (for example to a chat or e-mail). */
    fun shareMany(context: Context, uris: List<Uri>, mimeType: String) {
        if (uris.isEmpty()) return
        if (uris.size == 1) return share(context, uris.first(), mimeType)
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(mimeType)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The receiving app needs permission for every file, which goes through ClipData.
        intent.clipData = android.content.ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        launch(context, Intent.createChooser(intent, null))
    }

    suspend fun copy(context: Context, from: Uri, to: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val input = resolver.openInputStream(from) ?: return@runCatching false
            val output = resolver.openOutputStream(to) ?: return@runCatching false
            input.use { i -> output.use { o -> i.copyTo(o) } }
            true
        }.getOrDefault(false)
    }

    /** True if the file is still there (it may have been deleted in another app). */
    suspend fun exists(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)?.use { true } ?: false }.getOrDefault(false)
    }

    private fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_app_to_open, Toast.LENGTH_SHORT).show()
        }
    }
}
