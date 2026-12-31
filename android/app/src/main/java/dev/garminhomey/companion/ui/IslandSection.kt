package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.ISLAND_MAX
import dev.garminhomey.companion.island.IslandLink
import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.deviceRow

/** A device or group that can be in the Island; [detail] is its room, or that it's a group. */
data class IslandChoice(val id: String, val name: String, val detail: String)

/** The "Island" settings. */
data class IslandSettings(
    val link: IslandLink,
    /** The chosen IDs, in the Island's order. */
    val picked: List<String>,
    /** Everything that can be chosen. */
    val choices: List<IslandChoice>,
    /** Names of chosen devices that haven't loaded in the app, from when the Island last read them. */
    val knownNames: Map<String, String>,
    val onPick: (List<String>) -> Unit,
    /** Settings came into view: Essentials may have been installed or allowed meanwhile. */
    val onShown: () -> Unit,
)

/** Groups first, then what can be switched, opened, closed or set to a temperature, in room order. */
fun islandChoices(devices: List<HomeyDevice>, groups: List<DeviceGroup>): List<IslandChoice> =
    groups.map { IslandChoice(it.id, it.name, "Group") } +
        devices.filter { device -> deviceRow(device).let { it.kind != WidgetKind.READING || it.climate != null } }.map { IslandChoice(it.id, it.name, it.zone) }

/** [ids] with the one at [index] moved up (-1) or down (1). */
fun moved(ids: List<String>, index: Int, by: Int): List<String> {
    val to = index + by
    if (index !in ids.indices || to !in ids.indices) return ids
    return ids.toMutableList().apply { add(to, removeAt(index)) }
}

@Composable
fun IslandGroup(island: IslandSettings) {
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    var choosing by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        island.onShown()
        onPauseOrDispose { }
    }
    Group {
        Card(shape = groupShape(0, 2), colors = cardColors) {
            val connected = island.link == IslandLink.CONNECTED
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeIcon(
                    if (connected) Icons.Rounded.Check else Icons.Rounded.Link,
                    MaterialShapes.Pill.toShape(), colors.primaryContainer, colors.onPrimaryContainer,
                )
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        when (island.link) {
                            IslandLink.CONNECTED -> "Allowed in the Island"
                            IslandLink.NOT_ALLOWED -> "Not connected yet"
                            IslandLink.NOT_INSTALLED -> "Needs the Island app"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        when (island.link) {
                            IslandLink.CONNECTED -> "Expand the Island and tap the Homey card in the Brief."
                            IslandLink.NOT_ALLOWED -> "In the Island app, open Island apps, turn on Homey and tap Allow."
                            IslandLink.NOT_INSTALLED -> "Install Island by sameerasw (it used to be part of Essentials) and turn it on. Then a Homey card can show in its Brief."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
        Card(shape = groupShape(1, 2), colors = cardColors) {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeIcon(Icons.Rounded.ToggleOn, MaterialShapes.Cookie9Sided.toShape(), colors.secondaryContainer, colors.onSecondaryContainer)
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                        Text("Devices in the Island", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (island.picked.isEmpty()) "Up to $ISLAND_MAX lights, plugs, blinds, thermostats or groups."
                            else "${island.picked.size} of $ISLAND_MAX",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { choosing = true }) { Text("Choose") }
                }
                island.picked.forEachIndexed { index, id -> PickedRow(island, index, id) }
            }
        }
    }
    if (choosing) IslandPicker(island, onClose = { choosing = false })
}

/** A chosen device, with buttons to move it or take it out. */
@Composable
private fun PickedRow(island: IslandSettings, index: Int, id: String) {
    val name = island.nameOf(id)
    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = { island.onPick(moved(island.picked, index, -1)) }, enabled = index > 0) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move $name up")
        }
        IconButton(onClick = { island.onPick(moved(island.picked, index, 1)) }, enabled = index < island.picked.lastIndex) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move $name down")
        }
        IconButton(onClick = { island.onPick(island.picked - id) }) {
            Icon(Icons.Rounded.Close, contentDescription = "Remove $name")
        }
    }
}

private fun IslandSettings.nameOf(id: String): String =
    choices.firstOrNull { it.id == id }?.name ?: knownNames[id] ?: "Unknown device"

/** Ticks take effect straight away; at [ISLAND_MAX] the rest are greyed out. */
@Composable
private fun IslandPicker(island: IslandSettings, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
        title = { Text("Devices in the Island") },
        text = {
            Column {
                Text("${island.picked.size} of $ISLAND_MAX chosen", modifier = Modifier.padding(bottom = 8.dp))
                if (island.choices.isEmpty()) {
                    Text("No devices loaded yet. Connect to Homey first, or refresh on the Controls tab.")
                }
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    items(island.choices, key = { it.id }) { choice ->
                        val checked = choice.id in island.picked
                        val enabled = checked || island.picked.size < ISLAND_MAX
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .toggleable(checked, enabled = enabled, role = Role.Checkbox) { on ->
                                    island.onPick(if (on) island.picked + choice.id else island.picked - choice.id)
                                }
                                .padding(vertical = 8.dp)
                                .alpha(if (enabled) 1f else 0.38f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(choice.name, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                                if (choice.detail.isNotEmpty()) Text(choice.detail, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
    )
}
