package app.zapfile.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.zapfile.R
import app.zapfile.ui.design.rememberGlassState
import app.zapfile.ui.design.glassBackdrop
import app.zapfile.ui.design.Spacing
import app.zapfile.ui.design.Radii
import app.zapfile.ui.components.scrolledPastTitle
import app.zapfile.ui.components.LargeTitle
import app.zapfile.ui.components.GlassTopBar
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import java.util.Locale
import app.zapfile.settings.AppLanguages
import androidx.compose.material.icons.outlined.Language
import androidx.compose.foundation.layout.Column
import app.zapfile.settings.AppSettings
import app.zapfile.settings.ThemeMode

@Composable
fun SettingsScreen(
    settings: AppSettings,
    supportsDynamicColor: Boolean,
    appVersion: String,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onReduceEffectsChange: (Boolean) -> Unit,
    bottomPadding: Dp = 0.dp,
) {
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    var showLanguages by rememberSaveable { mutableStateOf(false) }
    // Looks: a large title that tucks into a floating glass bar; each section is one solid rounded card.
    // Every row does exactly what it did before.
    val listState = rememberLazyListState()
    val glass = rememberGlassState()
    val scrolled by listState.scrolledPastTitle()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().glassBackdrop(glass),
            contentPadding = PaddingValues(
                start = Spacing.screenEdge,
                end = Spacing.screenEdge,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Spacing.xs,
                bottom = bottomPadding + Spacing.m,
            ),
        ) {
            item(key = "title") { LargeTitle(stringResource(R.string.nav_settings)) }

            item(key = "appearance_title") { GroupTitle(stringResource(R.string.settings_appearance)) }
            item(key = "appearance") {
                SettingsCard {
                    ThemeMode.entries.forEach { mode ->
                        val selected = settings.themeMode == mode
                        ListItem(
                            colors = ClearRow,
                            headlineContent = { Text(stringResource(mode.label())) },
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            modifier = Modifier.selectable(
                                selected = selected,
                                onClick = { onThemeModeChange(mode) },
                                role = Role.RadioButton,
                            ),
                        )
                    }
                    if (supportsDynamicColor) {
                        ListItem(
                            colors = ClearRow,
                            headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                            supportingContent = { Text(stringResource(R.string.settings_dynamic_color_sub)) },
                            trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = null) },
                            modifier = Modifier.toggleable(
                                value = settings.dynamicColor,
                                onValueChange = onDynamicColorChange,
                                role = Role.Switch,
                            ),
                        )
                    }
                    ListItem(
                        colors = ClearRow,
                        headlineContent = { Text(stringResource(R.string.settings_reduce_effects)) },
                        supportingContent = { Text(stringResource(R.string.settings_reduce_effects_sub)) },
                        trailingContent = { Switch(checked = settings.reduceEffects, onCheckedChange = null) },
                        modifier = Modifier.toggleable(
                            value = settings.reduceEffects,
                            onValueChange = onReduceEffectsChange,
                            role = Role.Switch,
                        ),
                    )
                    val current = remember { AppLanguages.current() }
                    ListItem(
                        colors = ClearRow,
                        headlineContent = { Text(stringResource(R.string.settings_language)) },
                        supportingContent = { Text(current?.let { AppLanguages.nativeName(it) } ?: stringResource(R.string.settings_language_system)) },
                        leadingContent = { Icon(Icons.Outlined.Language, contentDescription = null) },
                        modifier = Modifier.clickable { showLanguages = true },
                    )
                }
            }

            item(key = "privacy_title") { GroupTitle(stringResource(R.string.settings_privacy)) }
            item(key = "privacy") {
                SettingsCard {
                    ListItem(
                        colors = ClearRow,
                        headlineContent = { Text(stringResource(R.string.settings_privacy_title)) },
                        supportingContent = { Text(stringResource(R.string.settings_privacy_sub)) },
                        leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                    )
                }
            }

            item(key = "about_title") { GroupTitle(stringResource(R.string.settings_about)) }
            item(key = "about") {
                SettingsCard {
                    ListItem(
                        colors = ClearRow,
                        headlineContent = { Text(stringResource(R.string.app_name)) },
                        supportingContent = { Text(stringResource(R.string.settings_about_text, appVersion)) },
                        leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    )
                    ListItem(
                        colors = ClearRow,
                        headlineContent = { Text(stringResource(R.string.settings_licenses)) },
                        supportingContent = { Text(stringResource(R.string.settings_licenses_sub)) },
                        leadingContent = { Icon(Icons.Outlined.Description, contentDescription = null) },
                        modifier = Modifier.clickable { showLicenses = true },
                    )
                }
            }
        }
        GlassTopBar(
            title = stringResource(R.string.nav_settings),
            glass = glass,
            scrolled = scrolled,
            visible = scrolled,
        )
    }
    }

    if (showLanguages) {
        val current = remember { AppLanguages.current() }
        val choices = listOf<String?>(null) + AppLanguages.available
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    choices.forEach { tag ->
                        val selected = tag == current || (tag != null && current != null && Locale.forLanguageTag(current).language == tag)
                        ListItem(
                            headlineContent = { Text(tag?.let { AppLanguages.nativeName(it) } ?: stringResource(R.string.settings_language_system)) },
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            modifier = Modifier.selectable(
                                selected = selected,
                                onClick = {
                                    showLanguages = false
                                    AppLanguages.set(tag)
                                },
                                role = Role.RadioButton,
                            ),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguages = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showLicenses) {
        val context = LocalContext.current
        val text = remember { runCatching { context.assets.open("open_source_licenses.txt").bufferedReader().use { it.readText() } }.getOrDefault("") }
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text(stringResource(R.string.settings_licenses)) },
            text = {
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.organize_done)) } },
        )
    }
}

@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Spacing.m, end = Spacing.m, top = Spacing.l, bottom = Spacing.xs),
    )
}

/** One settings section: a solid rounded card holding its rows. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Radii.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        content = content,
    )
}

/** Rows sit on their card, so they have no background of their own. */
private val ClearRow: ListItemColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

private fun ThemeMode.label(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}
