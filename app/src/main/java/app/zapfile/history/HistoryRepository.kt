package app.zapfile.history

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** One line in History: one conversion, successful or not. */
@Serializable
data class HistoryItem(
    val id: String,
    val toolId: String,
    val toolTitle: String,
    val inputName: String,
    val fileCount: Int = 1,
    val outputName: String? = null,
    val outputUri: String? = null,
    val outputMime: String? = null,
    val sizeBefore: Long = 0,
    val sizeAfter: Long = 0,
    /** When it finished, in milliseconds since 1970. */
    val time: Long,
    val success: Boolean,
    /** A FailureReason name when it failed. */
    val failure: String? = null,
    /** For a batch: each file and what happened to it. Empty for a single conversion. */
    val children: List<HistoryChild> = emptyList(),
)

/** One file inside a batch in History. */
@Serializable
data class HistoryChild(
    val inputName: String,
    val outputName: String? = null,
    val outputUri: String? = null,
    val outputMime: String? = null,
    val failure: String? = null,
    val skipped: Boolean = false,
)

/**
 * Keeps the last 100 conversions in a small file on the phone (history.json).
 * Nothing is ever sent anywhere.
 */
class HistoryRepository(context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val mutex = Mutex()
    private var loaded = false
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())

    /** Newest first. */
    val items: StateFlow<List<HistoryItem>> = _items

    /** Reads the file the first time History is needed. */
    suspend fun load() = change { it }

    suspend fun add(item: HistoryItem) = change { current -> listOf(item) + current.filterNot { it.id == item.id } }

    suspend fun remove(id: String) = change { current -> current.filterNot { it.id == id } }

    suspend fun clear() = change { emptyList() }

    private suspend fun change(update: (List<HistoryItem>) -> List<HistoryItem>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _items.value = read()
                loaded = true
            }
            val updated = update(_items.value).take(MAX_ITEMS)
            if (updated != _items.value) {
                _items.value = updated
                write(updated)
            }
        }
    }

    private fun read(): List<HistoryItem> = runCatching {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList()
    }.getOrDefault(emptyList()) // a damaged file just means an empty History

    private fun write(items: List<HistoryItem>) {
        // Write to a spare file first, then swap, so a crash never leaves half a file.
        val spare = File(file.parentFile, "${file.name}.tmp")
        spare.writeText(json.encodeToString(serializer, items))
        if (!spare.renameTo(file)) {
            file.delete()
            spare.renameTo(file)
        }
    }

    private companion object {
        const val MAX_ITEMS = 100
        val json = Json { ignoreUnknownKeys = true }
        val serializer = ListSerializer(HistoryItem.serializer())
    }
}
