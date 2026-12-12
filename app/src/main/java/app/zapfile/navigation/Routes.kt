package app.zapfile.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import app.zapfile.R
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

// Every screen in the app has a "route": a small object that says where to go.

@Serializable object HomeRoute
@Serializable object AllToolsRoute
@Serializable object HistoryRoute
@Serializable object SettingsRoute
@Serializable data class CategoryRoute(val category: String)
/** One tool. [uris] are files that were already chosen (for example shared from another app). */
@Serializable data class ToolRoute(val toolId: String, val uris: List<String> = emptyList())
/** A running or finished conversion: progress, then the result. */
@Serializable data class JobRoute(val workId: String, val toolId: String)
/** "What do you want to do with this file?" after sharing files into the app. */
@Serializable data class OpenWithRoute(val uris: List<String>)

/** The four tabs in the bottom bar. */
enum class TopLevelDestination(
    val route: Any,
    val routeClass: KClass<out Any>,
    @param:StringRes val label: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    HOME(HomeRoute, HomeRoute::class, R.string.nav_home, Icons.Outlined.Home, Icons.Filled.Home),
    ALL_TOOLS(AllToolsRoute, AllToolsRoute::class, R.string.nav_all_tools, Icons.Outlined.Apps, Icons.Filled.Apps),
    HISTORY(HistoryRoute, HistoryRoute::class, R.string.nav_history, Icons.Outlined.History, Icons.Filled.History),
    SETTINGS(SettingsRoute, SettingsRoute::class, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}
