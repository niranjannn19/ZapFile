package app.zapfile

import androidx.compose.runtime.CompositionLocalProvider
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.rememberEffects
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapfile.settings.AppSettings
import app.zapfile.ui.theme.ZapFileTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** AppCompatActivity (not plain ComponentActivity) so the app's own language works on older Android too. */
class MainActivity : AppCompatActivity() {

    /** Files shared into the app that still need to be shown. */
    private val incomingFiles = MutableStateFlow<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as ZapFileApplication).container
        val settingsRepository = container.settingsRepository
        // Only the first time: turning the phone must not open the shared files again.
        if (savedInstanceState == null) incomingFiles.value = sharedFiles(intent)

        setContent {
            val incoming by incomingFiles.collectAsStateWithLifecycle()
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val scope = rememberCoroutineScope()
            val darkTheme = settings.themeMode.isDark(systemIsDark = isSystemInDarkTheme())

            // Keep the status bar and navigation bar icons readable in light and dark mode.
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { darkTheme },
                )
                onDispose { }
            }

            val effects = rememberEffects(userReduce = settings.reduceEffects)
            ZapFileTheme(darkTheme = darkTheme, dynamicColor = settings.dynamicColor) {
              CompositionLocalProvider(LocalEffects provides effects) {
                ZapFileApp(
                    container = container,
                    incomingFiles = incoming,
                    onIncomingFilesShown = { incomingFiles.value = emptyList() },
                    settings = settings,
                    supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    appVersion = BuildConfig.VERSION_NAME,
                    onThemeModeChange = { scope.launch { settingsRepository.setThemeMode(it) } },
                    onDynamicColorChange = { scope.launch { settingsRepository.setDynamicColor(it) } },
                    onReduceEffectsChange = { scope.launch { settingsRepository.setReduceEffects(it) } },
                )
              }
            }
        }
    }

    /** Files shared while the app was already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedFiles(intent).takeIf { it.isNotEmpty() }?.let { incomingFiles.value = it }
    }

    /** The files in a "Share" or "Open with" request, if any. */
    private fun sharedFiles(intent: Intent?): List<String> {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            else -> emptyList()
        }
        return uris.map { it.toString() }
    }

    private companion object {
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
