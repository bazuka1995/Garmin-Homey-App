package dev.garminhomey.companion.island

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialkolor.rememberDynamicColorScheme
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.iconFor

private val Tile = RoundedCornerShape(20.dp)
private val LineGap = 6.dp

/** The Island gives a page at most 640 dp; what's over it scrolls. */
private const val MAX_HEIGHT_DP = 640
private const val LINE_DP = 60

/** A first guess at the page's height, so it hardly jumps before the real one is known. */
fun islandPageHeight(rows: List<WidgetRow>): Int =
    (80 + islandLayout(rows).size.coerceAtLeast(1) * (LINE_DP + LineGap.value.toInt())).coerceAtMost(MAX_HEIGHT_DP)

/** Colours from the Island's own accent; its background shows through the page. */
@Composable
fun IslandTheme(accent: Color, dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = rememberDynamicColorScheme(seedColor = accent, isDark = dark), content = content)
}

/** The page behind the "Homey" card: a button for each chosen device. */
@Composable
fun IslandPage(state: IslandState, onTap: (id: String, action: WidgetAction) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().heightIn(max = MAX_HEIGHT_DP.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(LineGap),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Homey", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(
                if (state.loading) "Updating…" else islandSummary(state.copy(error = null)),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        state.error?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.error,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (state.rows.isEmpty() && !state.loading && state.error == null) {
            Text(
                "Homey doesn't know these devices any more. Choose others in the app's Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        islandLayout(state.rows).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(LineGap)) {
                line.forEach { row ->
                    if (row.kind == WidgetKind.SWITCH) SwitchTile(row, onTap, Modifier.weight(1f))
                    else BlindTile(row, onTap, Modifier.weight(1f))
                }
            }
        }
    }
}

/** The whole tile switches; its colour says whether it's on. */
@Composable
private fun SwitchTile(row: WidgetRow, onTap: (String, WidgetAction) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val back by animateColorAsState(if (row.on) colors.primary else colors.surfaceContainerHighest, label = "tile")
    val front by animateColorAsState(if (row.on) colors.onPrimary else colors.onSurface, label = "tile text")
    Surface(
        onClick = { onTap(row.id, WidgetAction.TOGGLE) },
        enabled = row.targets.isNotEmpty(),
        shape = Tile,
        color = back,
        contentColor = front,
        modifier = modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(row.on)
            stateDescription = row.status
        },
    ) {
        Label(row, Modifier.heightIn(min = LINE_DP.dp).padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

/** Where the blind is, with Open and Close. */
@Composable
private fun BlindTile(row: WidgetRow, onTap: (String, WidgetAction) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = Tile, color = colors.surfaceContainerHighest, contentColor = colors.onSurface, modifier = modifier) {
        Row(
            Modifier.heightIn(min = LINE_DP.dp).padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label(row, Modifier.weight(1f).padding(vertical = 8.dp))
            listOf("Open" to WidgetAction.OPEN, "Close" to WidgetAction.CLOSE).forEach { (text, action) ->
                FilledTonalButton(
                    onClick = { onTap(row.id, action) },
                    enabled = row.targets.isNotEmpty(),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                    modifier = Modifier.semantics { contentDescription = "$text ${row.name}" },
                ) {
                    Text(text, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Label(row: WidgetRow, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(iconFor(row.icon)), contentDescription = null, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 10.dp)) {
            Text(row.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.status, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
