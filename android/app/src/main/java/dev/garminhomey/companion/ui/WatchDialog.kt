package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.GarminLink
import dev.garminhomey.companion.Settings
import dev.garminhomey.companion.Watch

/** "2 starred devices", "1 starred group", "1 starred device and 2 groups"; empty when nothing is starred. */
internal fun starredText(devices: Int, groups: Int): String {
    fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
    return when {
        devices == 0 && groups == 0 -> ""
        groups == 0 -> plural(devices, "starred device", "starred devices")
        devices == 0 -> plural(groups, "starred group", "starred groups")
        else -> "${plural(devices, "starred device", "starred devices")} and ${plural(groups, "group", "groups")}"
    }
}

@Composable
fun WatchDialog(
    garmin: GarminLink,
    settings: Settings,
    starredCount: Int,
    flowCount: Int = 0,
    /** Starred groups; [starredCount] counts only devices. */
    groupCount: Int = 0,
    /** Why the lights warning's away choice can't work; "Always" is sent instead. */
    warnNote: String? = null,
    /** Why the watch won't show the home/away switch. */
    presenceNote: String? = null,
    onDismiss: () -> Unit,
) {
    var watches by remember { mutableStateOf(emptyList<Watch>()) }
    // In GarminLink (in the view model), so folding or unfolding the phone
    // mid-send still shows the answer when it comes.
    val result = garmin.result
    val close = {
        garmin.clearResult()
        onDismiss()
    }

    // Read the watches again every few seconds while the dialog is open, so
    // "Not connected" changes to "Connected" when the watch comes back.
    LaunchedEffect(garmin.ready) {
        while (garmin.ready) {
            watches = garmin.watches()
            delay(3_000)
        }
    }

    AlertDialog(
        onDismissRequest = close,
        confirmButton = { TextButton(onClick = close) { Text("Close") } },
        title = { Text("Send to watch") },
        text = {
            // Scrolls: with big text, two notes or a second watch it's higher than the screen.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val devicesText = if (starredCount == 0 && groupCount == 0) "no starred devices, so the watch shows them all."
                else "your ${starredText(starredCount, groupCount)}."
                val flowsText = if (flowCount == 0) ""
                else " It also sends your $flowCount starred ${if (flowCount == 1) "Flow" else "Flows"}."
                Text(
                    "Open Homey on your watch, then tap Send. This sends Homey's address, your API key and " +
                        devicesText + flowsText,
                    style = MaterialTheme.typography.bodyMedium,
                )
                listOfNotNull(warnNote, presenceNote).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                val problem = garmin.problem
                when {
                    problem != null -> Text(problem, color = MaterialTheme.colorScheme.error)
                    !garmin.ready -> Text("Connecting to Garmin Connect…")
                    watches.isEmpty() -> Text("No watches found in Garmin Connect.")
                    else -> watches.forEach { watch ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(watch.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (watch.connected) "Connected" else "Not connected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { garmin.openOnWatch(watch) }) { Text("Open on watch") }
                                Button(onClick = { garmin.sendSettings(watch, settings, awayWorks = warnNote == null) }) { Text("Send") }
                            }
                        }
                    }
                }
                result?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        },
    )
}
