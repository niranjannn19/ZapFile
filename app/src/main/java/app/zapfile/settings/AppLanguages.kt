package app.zapfile.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * The app's own language choice ("per-app language"). Android remembers it: on Android 13 and
 * newer in the system settings, on older phones through AppCompat's small saved file.
 */
object AppLanguages {

    /** Language tags the app is translated into. Keep in step with res/xml/locales_config.xml. */
    val available = listOf("en")

    /** The chosen language tag, or null for "System default". */
    fun current(): String? = AppCompatDelegate.getApplicationLocales().takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()

    /** Switches the app to [tag], or back to the phone's language when [tag] is null. The screen redraws by itself. */
    fun set(tag: String?) {
        AppCompatDelegate.setApplicationLocales(
            if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }

    /** The language's own name, like "English", "हिन्दी" or "தமிழ்". */
    fun nativeName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
