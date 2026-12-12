package app.zapfile.convert

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** What happened to one file in a batch (many files converted one by one with the same settings). */
@Serializable
data class BatchEntry(
    val inputName: String,
    val outputName: String? = null,
    val outputUri: String? = null,
    val outputMime: String? = null,
    val sizeBefore: Long = 0,
    val sizeAfter: Long = 0,
    /** A FailureReason name when this file failed. */
    val failure: String? = null,
    /** True when the person tapped "Skip this file". */
    val skipped: Boolean = false,
) {
    val success: Boolean get() = outputUri != null
}

/** Thrown inside a batch when the person skips the file being converted. */
class SkipFileException : Exception("skipped")

/**
 * Small files that let the batch screen and the background job talk:
 * the list of results, and a "skip the current file" flag.
 */
object BatchFiles {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(BatchEntry.serializer())

    private fun folder(context: Context) = File(context.filesDir, "jobs").apply { mkdirs() }

    fun writeResults(context: Context, workId: UUID, entries: List<BatchEntry>) {
        File(folder(context), "batch-$workId.json").writeText(json.encodeToString(serializer, entries))
        // Keep only the 20 newest result lists; they are tiny, but there is no reason to keep them forever.
        folder(context).listFiles { f -> f.name.startsWith("batch-") }?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
    }

    fun readResults(context: Context, workId: UUID): List<BatchEntry>? = runCatching {
        json.decodeFromString(serializer, File(folder(context), "batch-$workId.json").readText())
    }.getOrNull()

    fun requestSkip(context: Context, workId: UUID) {
        File(folder(context), "skip-$workId").writeText("1")
    }

    /** True once, then the flag is cleared, so only the current file is skipped. */
    fun takeSkip(context: Context, workId: UUID): Boolean {
        val flag = File(folder(context), "skip-$workId")
        return flag.exists() && flag.delete()
    }

    fun clearSkip(context: Context, workId: UUID) {
        File(folder(context), "skip-$workId").delete()
    }
}
