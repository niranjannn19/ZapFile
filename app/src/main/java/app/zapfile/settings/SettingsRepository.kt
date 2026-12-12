package app.zapfile.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Saves the user's settings on the phone. Nothing is ever sent anywhere. */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val FAVOURITES = stringPreferencesKey("favourites")
        val REDUCE_EFFECTS = booleanPreferencesKey("reduce_effects")
    }

    /** Starred tool ids, oldest first. */
    val favourites: Flow<List<String>> = context.dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs -> prefs[Keys.FAVOURITES]?.split(',')?.filter { it.isNotBlank() }.orEmpty() }

    /** Stars a tool, or unstars it if it already is a favourite. */
    suspend fun toggleFavourite(toolId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FAVOURITES]?.split(',')?.filter { it.isNotBlank() }.orEmpty()
            val updated = if (toolId in current) current - toolId else current + toolId
            prefs[Keys.FAVOURITES] = updated.joinToString(",")
        }
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { prefs ->
            AppSettings(
                themeMode = prefs[Keys.THEME_MODE]
                    ?.let { saved -> ThemeMode.entries.firstOrNull { it.name == saved } }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
                reduceEffects = prefs[Keys.REDUCE_EFFECTS] ?: false,
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setReduceEffects(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REDUCE_EFFECTS] = enabled }
    }
}
