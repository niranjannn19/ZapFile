package app.zapfile.ui.components

import app.zapfile.ui.design.CardTransition
import app.zapfile.ui.design.sharedContainer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import app.zapfile.ui.design.Radii
import app.zapfile.ui.design.liquidPress
import app.zapfile.ui.subtitleText
import app.zapfile.ui.titleText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zapfile.core.model.Tool
import app.zapfile.ui.icon

/**
 * A large, friendly card for one tool, used in the Popular grid and in search results.
 * [sharedKey] (from CardTransition.key) lets the card grow into the tool screen when tapped.
 */
@Composable
fun ToolCard(tool: Tool, onClick: () -> Unit, modifier: Modifier = Modifier, sharedKey: String? = null) {
    val interaction = remember { MutableInteractionSource() }
    Card(
        onClick = {
            CardTransition.lastKey = sharedKey
            onClick()
        },
        interactionSource = interaction,
        modifier = modifier
            .sharedContainer(sharedKey, Radii.medium)
            .liquidPress(interaction)
            .fillMaxWidth()
            .heightIn(min = 120.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            ToolIcon(tool)
            Spacer(Modifier.size(12.dp))
            Text(
                text = tool.titleText(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tool.subtitleText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The coloured rounded square with the tool's icon. */
@Composable
fun ToolIcon(tool: Tool, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.size(44.dp),
        shape = Radii.icon,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(tool.icon(), contentDescription = null)
        }
    }
}
