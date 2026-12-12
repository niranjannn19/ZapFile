package app.zapfile.convert

import app.zapfile.ui.CoreText
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.zapfile.ZapFileApplication
import app.zapfile.R
import app.zapfile.core.model.FileFormat
import app.zapfile.core.output.OutputNames
import app.zapfile.core.options.supportsBatch
import app.zapfile.history.HistoryChild
import app.zapfile.history.HistoryItem
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

/**
 * Does one conversion in the background, with a progress notification and a Cancel button.
 * Whatever happens, the temporary files are cleaned up and History gets a line.
 */
class ConversionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container get() = (applicationContext as ZapFileApplication).container
    private var title = ""
    private var lastPercent = -1

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0)

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(ConversionRunner.KEY_JOB) ?: return failed(FailureReason.UNKNOWN)
        val spec = container.runner.readJob(jobId) ?: return failed(FailureReason.UNKNOWN)
        val tool = container.matrix.tool(spec.toolId) ?: return failed(FailureReason.NOT_SUPPORTED)
        val engine = container.engines.engineFor(tool) ?: return failed(FailureReason.NOT_SUPPORTED)
        title = CoreText.title(applicationContext, tool)

        val inputs = spec.files.map { file ->
            InputFile(Uri.parse(file.uri), file.name, file.size, file.formatId?.let { id -> FileFormat.entries.firstOrNull { it.id == id } })
        }
        val sizeBefore = inputs.sumOf { it.size.coerceAtLeast(0) }
        val workDir = File(applicationContext.cacheDir, "work/$id").apply { mkdirs() }

        // When the phone is nearly full, say so kindly before starting, instead of failing halfway.
        // The work folder needs room for a copy of the biggest file and its result.
        val biggest = inputs.maxOfOrNull { it.size.coerceAtLeast(0) } ?: 0L
        val free = workDir.usableSpace
        if (free in 1 until biggest * 2 + MIN_FREE_BYTES) {
            workDir.deleteRecursively()
            container.runner.deleteJob(jobId)
            return failed(FailureReason.NO_SPACE)
        }

        // Show the notification. If Android does not allow it right now, the work still runs.
        runCatching { setForeground(foregroundInfo(0)) }

        if (inputs.size > 1 && tool.supportsBatch) {
            return try {
                runBatch(tool, engine, inputs, spec.options, workDir)
            } finally {
                workDir.deleteRecursively()
                container.runner.deleteJob(jobId)
                BatchFiles.clearSkip(applicationContext, id)
            }
        }

        return try {
            val output = engine.run(applicationContext, ConversionRequest(tool, inputs, spec.options), workDir) { report(it) }
            report(0.97f)
            val folder = output.folder
            val saved = if (folder != null) {
                // Extract Archive, Split PDF and PDF to pictures already wrote everything into the folder the person picked.
                SavedFile(folder.uri, folder.name, DocumentsContract.Document.MIME_TYPE_DIR, folder.bytes, inDownloads = false)
            } else {
                val file = requireNotNull(output.file)
                val format = requireNotNull(output.format)
                container.outputSaver.save(file, output.name ?: OutputNames.forTool(tool, inputs.first().name, format), format)
            }

            container.history.add(
                HistoryItem(
                    id = id.toString(),
                    toolId = tool.id,
                    toolTitle = title,
                    inputName = inputs.first().name,
                    fileCount = inputs.size,
                    outputName = saved.name,
                    outputUri = saved.uri.toString(),
                    outputMime = saved.mimeType,
                    sizeBefore = sizeBefore,
                    sizeAfter = saved.size,
                    time = System.currentTimeMillis(),
                    success = true,
                ),
            )
            ConversionNotifications.finished(
                applicationContext, id.hashCode(), title,
                applicationContext.getString(R.string.notification_done, saved.name),
            )
            Result.success(
                Data.Builder()
                    .putString(ConversionRunner.KEY_OUTPUT_URI, saved.uri.toString())
                    .putString(ConversionRunner.KEY_OUTPUT_NAME, saved.name)
                    .putString(ConversionRunner.KEY_OUTPUT_MIME, saved.mimeType)
                    .putLong(ConversionRunner.KEY_SIZE_BEFORE, sizeBefore)
                    .putLong(ConversionRunner.KEY_SIZE_AFTER, saved.size)
                    .putBoolean(ConversionRunner.KEY_ALREADY_SMALL, output.alreadySmall)
                    .putBoolean(ConversionRunner.KEY_IN_DOWNLOADS, saved.inDownloads)
                    .putInt(ConversionRunner.KEY_FILE_COUNT, folder?.files ?: output.count)
                    .build(),
            )
        } catch (e: CancellationException) {
            throw e // cancelled: nothing is saved, the clean-up below still runs
        } catch (e: Throwable) {
            Log.w(LOG_TAG, "Conversion failed: ${tool.id}", e)
            val reason = reasonFor(e)
            container.history.add(
                HistoryItem(
                    id = id.toString(),
                    toolId = tool.id,
                    toolTitle = title,
                    inputName = inputs.first().name,
                    fileCount = inputs.size,
                    sizeBefore = sizeBefore,
                    time = System.currentTimeMillis(),
                    success = false,
                    failure = reason.name,
                ),
            )
            ConversionNotifications.finished(
                applicationContext, id.hashCode(), title,
                applicationContext.getString(R.string.notification_failed, inputs.first().name),
            )
            failed(reason)
        } finally {
            workDir.deleteRecursively()
            container.runner.deleteJob(jobId)
        }
    }

    /**
     * Many files, one after another, with the same settings. A file that fails (or is skipped) doesn't stop
     * the others; at the end there is one result list and one History entry for the whole batch.
     */
    private suspend fun runBatch(
        tool: app.zapfile.core.model.Tool,
        engine: ConversionEngine,
        inputs: List<InputFile>,
        options: app.zapfile.core.options.ConversionOptions,
        workDir: File,
    ): Result {
        val entries = ArrayList<BatchEntry>()
        inputs.forEachIndexed { index, input ->
            val fileDir = File(workDir, "$index").apply { mkdirs() }
            batchProgress(index, inputs.size, input.name, 0f)
            val entry = try {
                val output = engine.run(applicationContext, ConversionRequest(tool, listOf(input), options), fileDir) { fraction ->
                    if (BatchFiles.takeSkip(applicationContext, id)) throw SkipFileException()
                    batchProgress(index, inputs.size, input.name, fraction)
                }
                val file = output.file ?: throw ConversionException(FailureReason.UNKNOWN)
                val format = output.format ?: throw ConversionException(FailureReason.UNKNOWN)
                val saved = container.outputSaver.save(file, output.name ?: OutputNames.forTool(tool, input.name, format), format)
                BatchEntry(input.name, saved.name, saved.uri.toString(), saved.mimeType, input.size.coerceAtLeast(0), saved.size)
            } catch (e: CancellationException) {
                // "Cancel all": keep what is finished in History, then stop.
                if (entries.any { it.success }) addBatchHistory(tool, inputs, entries)
                throw e
            } catch (e: SkipFileException) {
                BatchEntry(input.name, sizeBefore = input.size.coerceAtLeast(0), skipped = true)
            } catch (e: Throwable) {
                Log.w(LOG_TAG, "Batch file failed: ${tool.id}", e)
                BatchEntry(input.name, sizeBefore = input.size.coerceAtLeast(0), failure = reasonFor(e).name)
            } finally {
                fileDir.deleteRecursively()
            }
            entries += entry
            BatchFiles.writeResults(applicationContext, id, entries)
        }
        addBatchHistory(tool, inputs, entries)
        val done = entries.count { it.success }
        ConversionNotifications.finished(
            applicationContext, id.hashCode(), title,
            applicationContext.resources.getQuantityString(R.plurals.notification_batch_done, inputs.size, done, inputs.size),
        )
        return Result.success(
            Data.Builder()
                .putBoolean(ConversionRunner.KEY_BATCH, true)
                .putInt(ConversionRunner.KEY_BATCH_TOTAL, inputs.size)
                .putInt(ConversionRunner.KEY_BATCH_DONE, done)
                .putInt(ConversionRunner.KEY_BATCH_FAILED, entries.count { it.failure != null })
                .build(),
        )
    }

    private suspend fun addBatchHistory(tool: app.zapfile.core.model.Tool, inputs: List<InputFile>, entries: List<BatchEntry>) {
        container.history.add(
            HistoryItem(
                id = id.toString(),
                toolId = tool.id,
                toolTitle = title,
                inputName = applicationContext.resources.getQuantityString(R.plurals.history_batch_files, inputs.size, inputs.size),
                fileCount = inputs.size,
                outputName = applicationContext.resources.getQuantityString(R.plurals.history_batch_done, inputs.size, entries.count { it.success }, inputs.size),
                sizeBefore = entries.sumOf { it.sizeBefore },
                sizeAfter = entries.sumOf { it.sizeAfter },
                time = System.currentTimeMillis(),
                success = entries.any { it.success },
                failure = if (entries.none { it.success }) entries.firstNotNullOfOrNull { it.failure } else null,
                children = entries.map {
                    HistoryChild(it.inputName, it.outputName, it.outputUri, it.outputMime, it.failure, it.skipped)
                },
            ),
        )
    }

    private var lastBatchKey = ""

    private suspend fun batchProgress(index: Int, total: Int, name: String, fraction: Float) {
        val overall = ((index + fraction.coerceIn(0f, 1f)) / total * 100).toInt().coerceIn(0, 100)
        val key = "$index/$overall"
        if (key == lastBatchKey) return
        lastBatchKey = key
        setProgress(
            Data.Builder()
                .putInt(ConversionRunner.KEY_PROGRESS, overall)
                .putInt(ConversionRunner.KEY_BATCH_INDEX, index)
                .putInt(ConversionRunner.KEY_BATCH_TOTAL, total)
                .putString(ConversionRunner.KEY_BATCH_NAME, name)
                .build(),
        )
        runCatching { setForeground(foregroundInfo(overall)) }
    }

    /** Updates the progress on screen and in the notification, at most once per percent. */
    private suspend fun report(fraction: Float) {
        val percent = (fraction * 100).toInt().coerceIn(0, 100)
        if (percent == lastPercent) return
        lastPercent = percent
        setProgress(Data.Builder().putInt(ConversionRunner.KEY_PROGRESS, percent).build())
        runCatching { setForeground(foregroundInfo(percent)) }
    }

    private fun foregroundInfo(percent: Int): ForegroundInfo {
        val notification = ConversionNotifications.progress(applicationContext, id, title.ifEmpty { applicationContext.getString(R.string.app_name) }, percent)
        val notificationId = notificationIdFor(id)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun failed(reason: FailureReason) =
        Result.failure(Data.Builder().putString(ConversionRunner.KEY_REASON, reason.name).build())

    private fun reasonFor(error: Throwable): FailureReason = when (error) {
        is ConversionException -> error.reason
        is OutOfMemoryError -> FailureReason.TOO_BIG
        is FileNotFoundException, is SecurityException -> FailureReason.UNREADABLE
        else -> when {
            // "Disk full" can come wrapped inside other errors (Media3, PdfBox), so look at every cause.
            generateSequence(error) { it.cause }.take(8).any { cause ->
                cause.message.orEmpty().let { it.contains("ENOSPC") || it.contains("No space", ignoreCase = true) }
            } -> FailureReason.NO_SPACE
            error is IOException -> FailureReason.UNREADABLE
            else -> FailureReason.UNKNOWN
        }
    }

    private companion object {
        const val LOG_TAG = "ZapFile"

        /** Room always left free on the phone, so converting never fills it to the brim. */
        const val MIN_FREE_BYTES = 50L * 1024 * 1024

        /** The progress notification uses a different number from the "done" one, so both can show. */
        fun notificationIdFor(id: UUID) = id.hashCode() + 1
    }
}
