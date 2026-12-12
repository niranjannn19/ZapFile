package app.zapfile.settings

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemIsDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemIsDark
        LIGHT -> false
        DARK -> true
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Use colours from the user's wallpaper (Android 12 and newer). */
    val dynamicColor: Boolean = false,
    /** Solid panels instead of glass, and calmer motion. */
    val reduceEffects: Boolean = false,
)
