package dev.garminhomey.companion.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.Choice
import dev.garminhomey.companion.Climate
import dev.garminhomey.companion.EnumCap
import dev.garminhomey.companion.HomeyDevice
import java.util.Locale
import kotlin.math.roundToInt

/** How long − and + must rest before the new target goes to Homey. */
private const val TARGET_DELAY_MS = 800L

/**
 * "22°" or "21.5°", depending on the thermostat's step, and "--" when unknown.
 * Written exactly like the watch's Devices.temperature (always a point, never
 * a comma), so the glance preview matches the watch.
 */
fun formatTemperature(value: Double?, step: Double): String {
    if (value == null) return "--"
    return if (step >= 1.0 || value == value.roundToInt().toDouble()) "${value.roundToInt()}°"
    else String.format(Locale.ROOT, "%.1f°", value)
}

/**
 * A thermostat or air conditioner: target temperature with − and +, then a
 * row of mode buttons and a row of fan speed buttons (whatever the device
 * offers), and a power switch if it has one. Glows warm when heating and cool
 * when cooling.
 */
@Composable
fun ThermostatCard(
    device: HomeyDevice,
    climate: Climate,
    index: Int,
    count: Int,
    starred: Boolean,
    onStar: () -> Unit,
    onClimate: (cap: String, value: Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val modeId = climate.mode?.value.orEmpty().lowercase()
    val on = climate.power != false && modeId != "off"
    val (tint, onTint, glow, onGlow) = when {
        "cool" in modeId -> listOf(colors.primary, colors.onPrimary, colors.primaryContainer, colors.onPrimaryContainer)
        "heat" in modeId -> listOf(colors.tertiary, colors.onTertiary, colors.tertiaryContainer, colors.onTertiaryContainer)
        else -> listOf(colors.secondary, colors.onSecondary, colors.secondaryContainer, colors.onSecondaryContainer)
    }
    val icon = when {
        "cool" in modeId -> Icons.Rounded.AcUnit
        "heat" in modeId -> Icons.Rounded.Whatshot
        else -> Icons.Rounded.Thermostat
    }
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(if (on) glow else colors.surfaceBright, effects, label = "card")
    val content by animateColorAsState(if (on) onGlow else colors.onSurface, effects, label = "card content")
    val iconBack by animateColorAsState(if (on) tint else colors.surfaceContainerHighest, effects, label = "icon")
    val iconFront by animateColorAsState(if (on) onTint else colors.onSurfaceVariant, effects, label = "icon content")

    // The target shown while tapping − and +; sent once the taps stop, so
    // going from 18° to 22° is one change for Homey, not eight. Scrolled away,
    // another tab or a reload before then: it's still sent, and a waiting
    // value wins over what a reload brings.
    val currentTarget by rememberUpdatedState(climate.target)
    val targetSend = rememberDebounced<Double>(TARGET_DELAY_MS) { wanted ->
        if (wanted != currentTarget) onClimate("target_temperature", wanted)
    }
    val shown = targetSend.pending ?: climate.target
    fun nudge(steps: Int) {
        val start = shown ?: climate.measured ?: ((climate.min + climate.max) / 2)
        val next = (start + steps * climate.step).coerceIn(climate.min, climate.max)
        targetSend.offer((next / climate.step).roundToInt() * climate.step)
    }

    Card(
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = modifier,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeIcon(icon, MaterialShapes.Sunny.toShape(), iconBack, iconFront)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            climate.measured?.let { "Now ${formatTemperature(it, 0.1)}" },
                            climate.mode?.currentTitle,
                            climate.fan?.currentTitle?.let { "Fan $it" },
                        ).joinToString(" · ").ifEmpty { "Thermostat" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.75f),
                    )
                }
                IconButton(onClick = onStar) {
                    Icon(
                        if (starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = if (starred) "Remove from watch" else "Show on watch",
                        tint = if (starred) colors.primary else LocalContentColor.current.copy(alpha = 0.6f),
                    )
                }
                climate.power?.let { power ->
                    Switch(
                        checked = power,
                        onCheckedChange = { onClimate("onoff", it) },
                        thumbContent = if (power) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                        } else null,
                        // A switch of its own to TalkBack: say what it switches.
                        modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = "${device.name} power" },
                    )
                }
            }

            // Target temperature: − 22° +
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp),
            ) {
                FilledTonalIconButton(onClick = { nudge(-1) }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.Remove, contentDescription = "Cooler")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 132.dp)) {
                    Text(formatTemperature(shown, climate.step), style = MaterialTheme.typography.displayMedium)
                    Text("Target", style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f))
                }
                FilledTonalIconButton(onClick = { nudge(1) }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Warmer")
                }
            }

            climate.mode?.let { ChoiceRow("Mode", it) { id -> onClimate(it.capability, id) } }
            climate.fan?.let { ChoiceRow("Fan", it) { id -> onClimate(it.capability, id) } }
        }
    }
}

/** A labelled row of connected buttons, one per option; the current one is filled. */
@Composable
private fun ChoiceRow(label: String, cap: EnumCap, onPick: (String) -> Unit) {
    if (cap.options.isEmpty()) return
    Column(Modifier.padding(top = 12.dp, end = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(GroupGap),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            cap.options.forEachIndexed { i, option -> ChoiceButton(option, i, cap.options.size, option.id == cap.value, onPick) }
        }
    }
}

@Composable
private fun ChoiceButton(option: Choice, index: Int, count: Int, selected: Boolean, onPick: (String) -> Unit) {
    val shape = RoundedCornerShape(
        topStart = if (index == 0) 20.dp else 6.dp,
        bottomStart = if (index == 0) 20.dp else 6.dp,
        topEnd = if (index == count - 1) 20.dp else 6.dp,
        bottomEnd = if (index == count - 1) 20.dp else 6.dp,
    )
    val padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    if (selected) {
        Button(onClick = { onPick(option.id) }, shape = shape, contentPadding = padding) { Text(option.title) }
    } else {
        FilledTonalButton(onClick = { onPick(option.id) }, shape = shape, contentPadding = padding) { Text(option.title) }
    }
}
