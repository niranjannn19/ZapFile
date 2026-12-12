package app.zapfile.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.searchStore: DataStore<Preferences> by preferencesDataStore(name = "search_history")

/** Remembers the last few searches on the phone, newest first. Nothing leaves the device. */
class SearchHistoryRepository(private val context: Context) {

    private val key = stringPreferencesKey("recent")

    val recent: Flow<List<String>> = context.searchStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs -> decode(prefs[key]) }

    suspend fun remember(query: String) {
        val clean = query.trim().replace('\n', ' ')
        if (clean.length < 2) return
        context.searchStore.edit { prefs ->
            val updated = listOf(clean) + decode(prefs[key]).filterNot { it.equals(clean, ignoreCase = true) }
            prefs[key] = updated.take(MAX_ITEMS).joinToString("\n")
        }
    }

    suspend fun clear() {
        context.searchStore.edit { it.remove(key) }
    }

    private fun decode(saved: String?): List<String> = saved?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    private companion object {
        const val MAX_ITEMS = 8
    }
}
