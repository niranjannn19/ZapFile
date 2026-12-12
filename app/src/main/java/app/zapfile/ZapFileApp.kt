package app.zapfile

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import app.zapfile.ui.design.CardTransition
import app.zapfile.ui.design.LocalEffects
import app.zapfile.ui.design.LocalScreenAnimationScope
import app.zapfile.ui.design.LocalSharedScope
import app.zapfile.ui.design.Motion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import app.zapfile.ui.components.GlassNavigationBar
import app.zapfile.ui.components.NavBarItem
import app.zapfile.ui.design.AppBackground
import app.zapfile.ui.design.GlassState
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.rememberGlassState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapfile.ui.Favourites
import app.zapfile.ui.LocalFavourites
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.zapfile.core.model.ToolCategory
import app.zapfile.feature.history.HistoryScreen
import app.zapfile.feature.job.JobScreen
import app.zapfile.feature.openwith.OpenWithScreen
import app.zapfile.navigation.JobRoute
import app.zapfile.navigation.OpenWithRoute
import androidx.compose.runtime.LaunchedEffect
import java.util.UUID
import app.zapfile.feature.home.HomeScreen
import app.zapfile.feature.settings.SettingsScreen
import app.zapfile.feature.tool.ToolScreen
import app.zapfile.feature.tools.AllToolsScreen
import app.zapfile.feature.tools.CategoryScreen
import app.zapfile.navigation.AllToolsRoute
import app.zapfile.navigation.CategoryRoute
import app.zapfile.navigation.HistoryRoute
import app.zapfile.navigation.HomeRoute
import app.zapfile.navigation.SettingsRoute
import app.zapfile.navigation.ToolRoute
import app.zapfile.navigation.TopLevelDestination
import app.zapfile.settings.AppSettings
import app.zapfile.settings.ThemeMode

/** The whole app: bottom bar plus the screen that is currently showing. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ZapFileApp(
    container: AppContainer,
    incomingFiles: List<String>,
    onIncomingFilesShown: () -> Unit,
    settings: AppSettings,
    supportsDynamicColor: Boolean,
    appVersion: String,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onReduceEffectsChange: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    // Starred tools, shared with every screen through LocalFavourites.
    val favouriteIds by container.settingsRepository.favourites.collectAsStateWithLifecycle(initialValue = emptyList())
    val favouriteScope = rememberCoroutineScope()
    val favourites = remember(favouriteIds) {
        Favourites(favouriteIds) { id -> favouriteScope.launch { container.settingsRepository.toggleFavourite(id) } }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar = TopLevelDestination.entries.any { currentDestination.isOn(it) }

    // Files shared from another app: ask what to do with them.
    LaunchedEffect(incomingFiles) {
        if (incomingFiles.isNotEmpty()) {
            navController.navigate(OpenWithRoute(incomingFiles))
            onIncomingFilesShown()
        }
    }

    // The bottom bar blurs whatever screen is behind it.
    val glass = rememberGlassState()

    CompositionLocalProvider(LocalFavourites provides favourites) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                BottomBar(navController, currentDestination, glass)
            }
        },
    ) { innerPadding ->
        // Home scrolls under the floating bar (so the glass has something to show) and pads its own list;
        // the other tabs simply stop above the bar, exactly as before.
        val barPadding = innerPadding.calculateBottomPadding()
        AppBackground(Modifier.fillMaxSize().glassBackdrop(glass)) {
        // Lets a tapped card grow into the screen it opens (see ui/design/SharedTransitions.kt).
        SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
        val motion = ScreenMotion(reduceMotion = LocalEffects.current.reduceMotion)
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .consumeWindowInsets(innerPadding),
            enterTransition = { motion.enter(initialState, targetState, back = false) },
            exitTransition = { motion.exit(initialState, targetState, back = false) },
            popEnterTransition = { motion.enter(initialState, targetState, back = true) },
            popExitTransition = { motion.exit(initialState, targetState, back = true) },
        ) {
            screen<HomeRoute> {
                HomeScreen(
                    matrix = container.matrix,
                    searchIndex = container.searchIndex,
                    searchHistory = container.searchHistory,
                    history = container.history,
                    onToolClick = { navController.navigate(ToolRoute(it)) },
                    onCategoryClick = { navController.navigate(CategoryRoute(it.name)) },
                    bottomPadding = barPadding,
                )
            }
            screen<AllToolsRoute> {
                // Scrolls under the floating tab bar, like Home.
                AllToolsScreen(matrix = container.matrix, onToolClick = { navController.navigate(ToolRoute(it)) }, bottomPadding = barPadding)
            }
            screen<HistoryRoute> { HistoryScreen(history = container.history, bottomPadding = barPadding) }
            screen<SettingsRoute> {
                SettingsScreen(
                    settings = settings,
                    supportsDynamicColor = supportsDynamicColor,
                    appVersion = appVersion,
                    onThemeModeChange = onThemeModeChange,
                    onDynamicColorChange = onDynamicColorChange,
                    onReduceEffectsChange = onReduceEffectsChange,
                    bottomPadding = barPadding,
                )
            }
            screen<CategoryRoute> { entry ->
                val category = ToolCategory.valueOf(entry.toRoute<CategoryRoute>().category)
                CategoryScreen(
                    matrix = container.matrix,
                    category = category,
                    onBack = { navController.navigateUp() },
                    onToolClick = { navController.navigate(ToolRoute(it)) },
                )
            }
            screen<ToolRoute> { entry ->
                val route = entry.toRoute<ToolRoute>()
                ToolScreen(
                    tool = container.matrix.tool(route.toolId),
                    matrix = container.matrix,
                    engines = container.engines,
                    runner = container.runner,
                    initialUris = route.uris,
                    onBack = { navController.navigateUp() },
                    // Swap to a tool that fits the file, keeping the file.
                    onOpenTool = { toolId, uris ->
                        navController.navigate(ToolRoute(toolId, uris)) { popUpTo<ToolRoute> { inclusive = true } }
                    },
                    onStarted = { workId -> navController.navigate(JobRoute(workId.toString(), route.toolId)) },
                )
            }
            screen<JobRoute> { entry ->
                val route = entry.toRoute<JobRoute>()
                JobScreen(
                    workId = UUID.fromString(route.workId),
                    tool = container.matrix.tool(route.toolId),
                    runner = container.runner,
                    onBack = { navController.navigateUp() },
                    // Start fresh on the same tool, with no file chosen.
                    onConvertAnother = {
                        navController.navigate(ToolRoute(route.toolId)) { popUpTo<ToolRoute> { inclusive = true } }
                    },
                )
            }
            screen<OpenWithRoute> { entry ->
                OpenWithScreen(
                    uris = entry.toRoute<OpenWithRoute>().uris,
                    matrix = container.matrix,
                    engines = container.engines,
                    onClose = { navController.navigateUp() },
                    onToolClick = { toolId, uris -> navController.navigate(ToolRoute(toolId, uris)) },
                )
            }
        }
        }
        }
        }
    }
    }
}

/** A screen in the app. Same as composable<T>, plus it shares its enter/exit animation for card morphs. */
private inline fun <reified T : Any> NavGraphBuilder.screen(noinline content: @Composable (NavBackStackEntry) -> Unit) {
    composable<T> { entry ->
        CompositionLocalProvider(LocalScreenAnimationScope provides this) { content(entry) }
    }
}

/**
 * How screens come and go, all on springs:
 * between the four tabs a quick cross-fade; opening a screen slides it in a little from the side
 * (and back out when going back, which the back gesture can preview); a screen opened from a card
 * only fades, because the card itself grows into it. With reduced motion: a short plain fade.
 */
private class ScreenMotion(private val reduceMotion: Boolean) {

    fun enter(from: NavBackStackEntry, to: NavBackStackEntry, back: Boolean): EnterTransition = when {
        reduceMotion -> fadeIn(tween(QUICK_MS))
        isTab(from) && isTab(to) -> fadeIn(tween(TAB_FADE_MS, delayMillis = TAB_FADE_MS / 2))
        !back && opensFromCard(to) -> fadeIn(Motion.enter())
        else -> fadeIn(Motion.enter()) + slideInHorizontally(Motion.enterOffset) { width -> if (back) -width / 6 else width / 6 }
    }

    fun exit(from: NavBackStackEntry, to: NavBackStackEntry, back: Boolean): ExitTransition = when {
        reduceMotion -> fadeOut(tween(QUICK_MS))
        isTab(from) && isTab(to) -> fadeOut(tween(TAB_FADE_MS / 2))
        back && opensFromCard(from) -> fadeOut(Motion.enter())
        else -> fadeOut(Motion.enter()) + slideOutHorizontally(Motion.enterOffset) { width -> if (back) width / 6 else -width / 6 }
    }

    private fun isTab(entry: NavBackStackEntry) = TopLevelDestination.entries.any { entry.destination.isOn(it) }

    /** True when this tool or category screen was opened by tapping a card that grows into it. */
    private fun opensFromCard(entry: NavBackStackEntry): Boolean = when {
        entry.destination.hasRoute(ToolRoute::class) -> CardTransition.keyFor(entry.toRoute<ToolRoute>().toolId) != null
        entry.destination.hasRoute(CategoryRoute::class) -> true
        else -> false
    }

    private companion object {
        const val QUICK_MS = 120
        const val TAB_FADE_MS = 180
    }
}

@Composable
private fun BottomBar(navController: NavHostController, currentDestination: NavDestination?, glass: GlassState) {
    val destinations = TopLevelDestination.entries
    val items = destinations.map { NavBarItem(stringResource(it.label), it.icon, it.selectedIcon) }
    GlassNavigationBar(
        glass = glass,
        items = items,
        selectedIndex = destinations.indexOfFirst { currentDestination.isOn(it) },
        onSelect = { index ->
            navController.navigate(destinations[index].route) {
                // Go back to Home first, so the back button never cycles through tabs.
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        },
    )
}

private fun NavDestination?.isOn(destination: TopLevelDestination): Boolean =
    this?.hierarchy?.any { it.hasRoute(destination.routeClass) } == true
