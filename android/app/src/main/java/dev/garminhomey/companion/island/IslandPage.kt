package dev.garminhomey.companion.island

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialkolor.rememberDynamicColorScheme
import dev.garminhomey.companion.EnumCap
import dev.garminhomey.companion.ui.formatTemperature
import dev.garminhomey.companion.widget.RowClimate
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.iconFor

private val Tile = RoundedCornerShape(20.dp)
private val LineGap = 6.dp

/** The Island gives a page at most 640 dp; what's over it scrolls. */
private const val MAX_HEIGHT_DP = 640
private const val LINE_DP = 60
private const val FAN_DP = 44

/** A first guess at the page's height, so it hardly jumps before the real one is known. */
fun islandPageHeight(rows: List<WidgetRow>): Int =
    (80 + islandLayout(rows).size.coerceAtLeast(1) * (LINE_DP + LineGap.value.toInt()) +
        rows.count { it.climate?.showsFan == true } * FAN_DP).coerceAtMost(MAX_HEIGHT_DP)

/** The fan speeds only show while the thermostat runs, to keep the page short. */
private val RowClimate.showsFan: Boolean get() = on && fan != null

/** Colours from the Island's own accent; its background shows through the page. */
@Composable
fun IslandTheme(accent: Color, dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = rememberDynamicColorScheme(seedColor = accent, isDark = dark), content = content)
}

/** The page behind the "Homey" card: a button for each chosen device. */
@Composable
fun IslandPage(
    state: IslandState,
    onTap: (id: String, action: WidgetAction) -> Unit,
    onNudge: (id: String, steps: Int) -> Unit,
    onFan: (id: String, speed: String) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                    val climate = row.climate
                    when {
                        climate != null -> ClimateTile(row, climate, onTap, onNudge, onFan, Modifier.weight(1f))
                        row.kind == WidgetKind.SWITCH -> SwitchTile(row, onTap, Modifier.weight(1f))
                        else -> BlindTile(row, onTap, Modifier.weight(1f))
                    }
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

/** The tile switches the thermostat, if it can be; − and + change its target, and a line below its fan speed. */
@Composable
private fun ClimateTile(
    row: WidgetRow,
    climate: RowClimate,
    onTap: (String, WidgetAction) -> Unit,
    onNudge: (String, Int) -> Unit,
    onFan: (String, String) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val lit = climate.on && climate.canSwitch
    val back by animateColorAsState(if (lit) colors.primary else colors.surfaceContainerHighest, label = "tile")
    val front by animateColorAsState(if (lit) colors.onPrimary else colors.onSurface, label = "tile text")
    val content = @Composable {
        Column {
            Row(
                Modifier.heightIn(min = LINE_DP.dp).padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(row, Modifier.weight(1f).padding(vertical = 8.dp), climate.status)
                FilledTonalIconButton(onClick = { onNudge(row.id, -1) }, enabled = climate.next(-1) != climate.target) {
                    Icon(Icons.Rounded.Remove, contentDescription = "${row.name} cooler")
                }
                Text(
                    formatTemperature(climate.target, climate.step),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.widthIn(min = 56.dp),
                )
                FilledTonalIconButton(onClick = { onNudge(row.id, 1) }, enabled = climate.next(1) != climate.target) {
                    Icon(Icons.Rounded.Add, contentDescription = "${row.name} warmer")
                }
            }
            if (climate.showsFan) climate.fan?.let { fan -> FanLine(row.name, fan, lit) { onFan(row.id, it) } }
        }
    }
    if (climate.canSwitch) {
        Surface(
            onClick = { onTap(row.id, WidgetAction.TOGGLE) },
            shape = Tile,
            color = back,
            contentColor = front,
            modifier = modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(climate.on)
            },
            content = content,
        )
    } else {
        Surface(shape = Tile, color = back, contentColor = front, modifier = modifier, content = content)
    }
}

/** A button per speed; the current one is filled. None is, while the fan is on a speed that isn't offered (Auto). */
@Composable
private fun FanLine(name: String, fan: EnumCap, lit: Boolean, onPick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val picked = if (lit) ButtonDefaults.filledTonalButtonColors(colors.onPrimary, colors.primary)
    else ButtonDefaults.filledTonalButtonColors(colors.primary, colors.onPrimary)
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp).height((FAN_DP - 8).dp),
        horizontalArrangement = Arrangement.spacedBy(LineGap),
    ) {
        fan.options.forEach { speed ->
            val current = speed.id == fan.value
            FilledTonalButton(
                onClick = { onPick(speed.id) },
                colors = if (current) picked else ButtonDefaults.filledTonalButtonColors(),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
                modifier = Modifier.weight(1f).fillMaxHeight().semantics {
                    role = Role.RadioButton
                    selected = current
                    contentDescription = "$name fan ${speed.title}"
                },
            ) {
                Text(speed.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Label(row: WidgetRow, modifier: Modifier, status: String = row.status) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(iconFor(row.icon)), contentDescription = null, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 10.dp)) {
            Text(row.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
