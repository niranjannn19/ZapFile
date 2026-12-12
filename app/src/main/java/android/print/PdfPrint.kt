package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Saves what a WebView would print straight into a PDF file, without showing the print screen.
 * Android's print callbacks can only be created from inside this package, which is why this small
 * class lives here. It is used by HTML to PDF and EPUB to PDF.
 */
class PdfPrint(private val attributes: PrintAttributes) {

    fun print(adapter: PrintDocumentAdapter, file: File, onDone: (Boolean) -> Unit) {
        adapter.onStart()
        adapter.onLayout(null, attributes, null, object : PrintDocumentAdapter.LayoutResultCallback() {
            override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                val descriptor = try {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE)
                } catch (e: Exception) {
                    finish(adapter, onDone, false)
                    return
                }
                adapter.onWrite(arrayOf(PageRange.ALL_PAGES), descriptor, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                    override fun onWriteFinished(pages: Array<out PageRange>?) {
                        runCatching { descriptor.close() }
                        finish(adapter, onDone, true)
                    }

                    override fun onWriteFailed(error: CharSequence?) {
                        runCatching { descriptor.close() }
                        finish(adapter, onDone, false)
                    }

                    override fun onWriteCancelled() {
                        runCatching { descriptor.close() }
                        finish(adapter, onDone, false)
                    }
                })
            }

            override fun onLayoutFailed(error: CharSequence?) = finish(adapter, onDone, false)

            override fun onLayoutCancelled() = finish(adapter, onDone, false)
        }, null)
    }

    private fun finish(adapter: PrintDocumentAdapter, onDone: (Boolean) -> Unit, ok: Boolean) {
        runCatching { adapter.onFinish() }
        onDone(ok)
    }
}
