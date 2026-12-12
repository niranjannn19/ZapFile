package app.zapfile.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import app.zapfile.R

/** The tools the person starred, in the order they starred them, and a way to star or unstar one. */
class Favourites(val ids: List<String>, val toggle: (String) -> Unit) {
    fun contains(id: String) = id in ids
}

/** Available on every screen, so any tool row or tool screen can show its star. */
val LocalFavourites = staticCompositionLocalOf { Favourites(emptyList()) {} }

/** A star button: filled when the tool is a favourite. */
@Composable
fun FavouriteButton(toolId: String) {
    val favourites = LocalFavourites.current
    val starred = favourites.contains(toolId)
    IconButton(onClick = { favourites.toggle(toolId) }) {
        Icon(
            if (starred) Icons.Outlined.Star else Icons.Outlined.StarOutline,
            contentDescription = stringResource(if (starred) R.string.favourite_remove else R.string.favourite_add),
            tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
