package app.zapfile.convert

import android.content.Context
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.zapfile.core.model.Tool
import app.zapfile.core.options.ConversionOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** The details of one job, written to a small file so the background worker can read them. */
@Serializable
data class JobSpec(val toolId: String, val files: List<JobFile>, val options: ConversionOptions)

@Serializable
data class JobFile(val uri: String, val name: String, val size: Long, val formatId: String?)

/** Starts conversions in the background, and lets screens watch or cancel them. */
class ConversionRunner(private val context: Context) {

    private val workManager get() = WorkManager.getInstance(context)
    private val jobsFolder get() = File(context.filesDir, "jobs").apply { mkdirs() }

    /** Starts a job and returns its id. The work carries on even if the person leaves the app. */
    fun start(tool: Tool, files: List<PickedFile>, options: ConversionOptions): UUID {
        val jobId = UUID.randomUUID().toString()
        val spec = JobSpec(
            toolId = tool.id,
            files = files.map { JobFile(it.uri.toString(), it.name, it.size, it.format?.id) },
            options = options,
        )
        File(jobsFolder, "$jobId.json").writeText(json.encodeToString(JobSpec.serializer(), spec))

        val request = OneTimeWorkRequestBuilder<ConversionWorker>()
            .setInputData(Data.Builder().putString(KEY_JOB, jobId).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) // start right away
            .addTag(TAG)
            .build()
        workManager.enqueue(request)
        return request.id
    }

    fun observe(workId: UUID): Flow<WorkInfo?> = workManager.getWorkInfoByIdFlow(workId)

    fun cancel(workId: UUID) {
        workManager.cancelWorkById(workId)
    }

    /** In a batch: skip the file being converted now and carry on with the next one. */
    fun skipCurrent(workId: UUID) = BatchFiles.requestSkip(context, workId)

    fun batchResults(workId: UUID): List<BatchEntry>? = BatchFiles.readResults(context, workId)

    internal fun readJob(jobId: String): JobSpec? = runCatching {
        json.decodeFromString(JobSpec.serializer(), File(jobsFolder, "$jobId.json").readText())
    }.getOrNull()

    internal fun deleteJob(jobId: String) {
        File(jobsFolder, "$jobId.json").delete()
    }

    companion object {
        const val TAG = "conversion"
        const val KEY_JOB = "job"
        const val KEY_PROGRESS = "progress"
        const val KEY_OUTPUT_URI = "outputUri"
        const val KEY_OUTPUT_NAME = "outputName"
        const val KEY_OUTPUT_MIME = "outputMime"
        const val KEY_SIZE_BEFORE = "sizeBefore"
        const val KEY_SIZE_AFTER = "sizeAfter"
        const val KEY_ALREADY_SMALL = "alreadySmall"
        const val KEY_IN_DOWNLOADS = "inDownloads"
        const val KEY_REASON = "reason"
        const val KEY_FILE_COUNT = "fileCount"
        const val KEY_BATCH = "batch"
        const val KEY_BATCH_INDEX = "batchIndex"
        const val KEY_BATCH_TOTAL = "batchTotal"
        const val KEY_BATCH_NAME = "batchName"
        const val KEY_BATCH_DONE = "batchDone"
        const val KEY_BATCH_FAILED = "batchFailed"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
