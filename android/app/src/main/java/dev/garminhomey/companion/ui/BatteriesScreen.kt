package dev.garminhomey.companion.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.BatteryUnknown
import androidx.compose.material.icons.rounded.Battery2Bar
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.BatteryLevel
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.batteryLevels

/**
 * Every device with a battery, lowest first; low ones in red. Full screen,
 * over the bottom bar; back (arrow or gesture) returns to Controls.
 */
@Composable
fun BatteriesScreen(
    devices: List<HomeyDevice>,
    /** Homey's whole device list has loaded; if not, say the list may be short. */
    complete: Boolean,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val levels = batteryLevels(devices)
    val low = levels.count { it.low }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = MaterialTheme.colorScheme

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Batteries") },
                subtitle = {
                    Text(
                        when {
                            levels.isEmpty() -> "No devices with batteries"
                            low == 0 && levels.all { it.known } -> "${devicesText(levels.size)} · all OK"
                            low == 0 -> "${devicesText(levels.size)} · none low"
                            else -> "${devicesText(levels.size)} · $low low"
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfaceContainer,
                    scrolledContainerColor = colors.surfaceContainer,
                ),
                scrollBehavior = scroll,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (levels.isEmpty()) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ShapeIcon(Icons.Rounded.BatteryStd, MaterialShapes.SoftBurst.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer, size = 96.dp)
                    Text("No batteries here", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (complete) "None of your devices report a battery level."
                        else "Showing devices the app has loaded. Tap refresh on Controls to load them all.",
                        textAlign = TextAlign.Center,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(GroupGap),
                    modifier = Modifier.navigationBarsPadding(),
                ) {
                    if (!complete) {
                        item(key = "partial") {
                            Text(
                                "Showing devices the app has loaded.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                    itemsIndexed(levels, key = { _, it -> it.device.id }) { index, level ->
                        BatteryCard(level, index, levels.size, Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}

private fun devicesText(count: Int) = if (count == 1) "1 device" else "$count devices"

/** "9%", "Low" / "OK" for a device that only says whether it's low, or "Unknown" with no reading yet. */
internal fun batteryText(level: BatteryLevel): String = when {
    level.percent != null -> "${level.percent}%"
    level.low -> "Low"
    !level.known -> "Unknown"
    else -> "OK"
}

private fun batteryIcon(level: BatteryLevel): ImageVector = when {
    level.low -> Icons.Rounded.BatteryAlert
    !level.known -> Icons.AutoMirrored.Rounded.BatteryUnknown
    level.percent == null -> Icons.Rounded.BatteryStd
    level.percent >= 90 -> Icons.Rounded.BatteryFull
    level.percent >= 50 -> Icons.Rounded.Battery5Bar
    else -> Icons.Rounded.Battery2Bar
}

/** One device: icon, name and room, the level, and a bar. */
@Composable
private fun BatteryCard(level: BatteryLevel, index: Int, count: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val container = if (level.low) colors.errorContainer else colors.surfaceBright
    val content = if (level.low) colors.onErrorContainer else colors.onSurface
    val text = batteryText(level)
    val device = level.device
    Card(
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "${device.name}, ${device.zone.ifBlank { "no room" }}, battery $text" +
                if (level.low && level.percent != null) ", low" else ""
        },
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeIcon(
                    batteryIcon(level),
                    MaterialShapes.Gem.toShape(),
                    container = if (level.low) colors.error else colors.secondaryContainer,
                    content = if (level.low) colors.onError else colors.onSecondaryContainer,
                )
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        device.zone.ifBlank { "Other" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.75f),
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (level.low) colors.error else content,
                )
            }
            if (level.percent != null) {
                LinearProgressIndicator(
                    progress = { level.percent / 100f },
                    color = if (level.low) colors.error else colors.primary,
                    trackColor = if (level.low) colors.error.copy(alpha = 0.2f) else colors.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier.fillMaxWidth().padding(start = 60.dp, top = 8.dp),
                )
            }
        }
    }
}
