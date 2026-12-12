package app.zapfile

import android.app.Application
import android.content.Context
import app.zapfile.convert.ArchiveEngine
import app.zapfile.convert.DataEngine
import app.zapfile.convert.GifEngine
import app.zapfile.convert.AudioEngine
import app.zapfile.convert.ConversionRunner
import app.zapfile.convert.DeviceCapabilities
import app.zapfile.convert.OfficeEngine
import app.zapfile.convert.EngineRegistry
import app.zapfile.convert.ImageEngine
import app.zapfile.convert.OutputSaver
import app.zapfile.convert.PdfEngine
import app.zapfile.convert.VideoEngine
import app.zapfile.core.matrix.ConversionMatrix
import app.zapfile.history.HistoryRepository
import app.zapfile.core.plugins.AllPlugins
import app.zapfile.core.search.SearchIndex
import app.zapfile.settings.SearchHistoryRepository
import app.zapfile.settings.SettingsRepository

/** Runs once when the app starts. Holds the few shared objects the screens need. */
class ZapFileApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Simple "manual wiring": one place that creates the objects every screen shares. */
class AppContainer(context: Context) {
    val settingsRepository = SettingsRepository(context.applicationContext)
    val searchHistory = SearchHistoryRepository(context.applicationContext)

    /** Built once from every converter plugin. All screens read from it. */
    val matrix = ConversionMatrix(AllPlugins, DeviceCapabilities())
    val searchIndex = SearchIndex(matrix.tools)

    /** The engines that do the real work. A tool with no engine here shows "Coming in the next update". */
    val engines = EngineRegistry(
        listOf(ImageEngine(), PdfEngine(), AudioEngine(), OfficeEngine(), VideoEngine(), ArchiveEngine(), DataEngine(), GifEngine()),
    )
    val runner = ConversionRunner(context.applicationContext)
    val outputSaver = OutputSaver(context.applicationContext)
    val history = HistoryRepository(context.applicationContext)
}
