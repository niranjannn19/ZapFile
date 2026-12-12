package app.zapfile.debug

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.core.content.FileProvider
import java.io.File

/**
 * DEBUG BUILDS ONLY. Shares every file in the app's own test folder (files/Download/test, or the
 * sub-folder named by "--es folder x") to File Converter as one multi-file share, so batch conversion
 * can be tested without opening the system file picker.
 * "--es target app.zapfile.check" sends them to the release-check build instead.
 * Start it with: adb shell am start -n app.zapfile/.debug.ShareTestFilesActivity --es folder photos
 */
class ShareTestFilesActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val base = File(getExternalFilesDir(null), "Download/test")
        val folder = intent.getStringExtra("folder")?.let { File(base, it) } ?: base
        val only = intent.getStringExtra("file") // "--es file x.pdf" shares just that one file
        val files = folder.listFiles()?.filter { it.isFile && (only == null || it.name == only) }?.sortedBy { it.name }.orEmpty()
        if (files.isNotEmpty()) {
            val uris = files.map { FileProvider.getUriForFile(this, "$packageName.files", it) }
            val share = Intent(Intent.ACTION_SEND_MULTIPLE)
                .setPackage(intent.getStringExtra("target") ?: packageName)
                .setType(intent.getStringExtra("type") ?: "*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            share.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            startActivity(share)
        }
        finish()
    }
}
