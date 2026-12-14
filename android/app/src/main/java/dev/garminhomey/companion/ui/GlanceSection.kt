package dev.garminhomey.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material.icons.rounded.LooksTwo
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.GLANCE_NONE
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.LOW_BATTERY
import dev.garminhomey.companion.groupState
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.GLANCE_SUMMARY
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.Kind
import dev.garminhomey.companion.WARN_ALL
import dev.garminhomey.companion.WARN_ALWAYS
import dev.garminhomey.companion.WARN_ME
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt

/** A starred device that a glance line can show; [loaded] is false if the phone hasn't loaded it. */
data class GlanceOption(val id: String, val name: String, val status: String, val loaded: Boolean = true)

/** The glance choices, the starred devices to pick from, and what to do on a change. */
data class GlanceSettings(
    val lines: List<String>,
    val options: List<GlanceOption>,
    /** The summary line as the watch would show it, e.g. "2 on, blind 40%". */
    val summary: String,
    val onLine: (index: Int, choice: String) -> Unit,
    /** The lights-on warning; null hides its settings. */
    val warn: WarnSettings? = null,
)

/** The lights-on warning's choices, what to pick from, and what to do on a change. */
data class WarnSettings(
    val on: Boolean,
    /** Chosen device IDs; empty means every starred device that switches on and off. */
    val devices: List<String>,
    val whenChoice: String,
    /** Who you are (picked under On your watch); "" if nobody is picked. */
    val user: String,
    /** Starred devices that switch on and off, to choose from. */
    val candidates: List<GlanceOption>,
    /** Why Homey's users couldn't be loaded, shown under the choices. */
    val usersError: String?,
    /** How many watched lights are on now, for the preview. */
    val lightsOn: Int,
    val onOn: (Boolean) -> Unit,
    val onDevices: (List<String>) -> Unit,
    val onWhen: (String) -> Unit,
    /**
     * Homey said no to the users list (the key lacks View users). Another error
     * (a timeout) may pass on its own, so it gets a "Try again" instead.
     */
    val usersForbidden: Boolean = false,
    /** The key's permissions lack View presence or View users. */
    val awayScopesLack: Boolean = false,
    /** Asks Homey for its users again, after an error that wasn't a "no". */
    val onRetryUsers: () -> Unit = {},
) {
    /**
     * The key can't see who's home: the away choices are off, and the watch is
     * sent "Always" (as HomeyViewModel.awayBlocked).
     */
    val awayBlocked: Boolean get() = usersForbidden || awayScopesLack
}

/** Starred devices that can be switched on and off, in starred order. */
fun warnCandidates(favourites: List<String>, devices: List<HomeyDevice>): List<GlanceOption> =
    favourites.mapNotNull { id -> devices.firstOrNull { it.id == id && it.hasOnOff } }
        .map { GlanceOption(it.id, it.name, glanceStatus(it)) }

/**
 * How many of the watched devices are on: the chosen ones, or with none
 * chosen, every starred device that switches on and off. Like the watch's
 * WarnList.idsFor, which can't tell a light from a heater.
 */
fun lightsOnCount(devices: List<HomeyDevice>, favourites: List<String>, chosen: List<String>): Int {
    val watched = chosen.ifEmpty { favourites }
    return devices.count { it.id in watched && it.hasOnOff && it.isOn }
}

/** "1 light on", "2 lights on". */
fun lightsOnText(count: Int): String = if (count == 1) "1 light on" else "$count lights on"

/** The orange of the watch's warning triangle. */
val WarnOrange = Color(0xFFFF9800)

/**
 * Starred devices and groups in starred order; a device that isn't loaded is
 * "Unknown device". A group shows like the watch shows it: "1/2 on", "40%".
 */
fun glanceOptions(favourites: List<String>, devices: List<HomeyDevice>, groups: List<DeviceGroup> = emptyList()): List<GlanceOption> =
    favourites.mapNotNull { id ->
        if (isGroupId(id)) {
            val group = groups.firstOrNull { it.id == id } ?: return@mapNotNull null
            // With no members loaded the watch still shows the group's name.
            GlanceOption(id, group.name, groupGlanceStatus(group, groupState(group, devices).members))
        } else {
            val device = devices.firstOrNull { it.id == id }
            if (device == null) GlanceOption(id, "Unknown device", "", loaded = false)
            else GlanceOption(id, device.name, glanceStatus(device))
        }
    }

/**
 * Short status for the glance: "On", "40%", "Closed", "22° · Cool".
 * Must match the watch's Devices.shortStatus, or the preview will differ.
 */
fun glanceStatus(device: HomeyDevice): String = when (device.kind) {
    Kind.POSITION -> "${device.percent}%"
    Kind.UPDOWN -> when (device.value) {
        "up" -> "Open"
        "down" -> "Closed"
        else -> "" // the watch shows the name alone
    }
    Kind.THERMOSTAT -> {
        val c = device.climate
        val temp = formatTemperature(c?.target, c?.step ?: 0.5)
        when {
            c?.power == false -> "$temp · Off"
            // Named as the watch names it, so the preview matches the watch.
            c?.mode?.currentWatchTitle != null -> "$temp · ${c.mode.currentWatchTitle}"
            else -> temp
        }
    }
    // A dimmable light that's on adds its brightness, like the watch's "On 60%".
    Kind.TOGGLE -> if (device.capability == "onoff") onDimText(device.isOn, device.number("dim").takeIf { device.dimmable })
    else statusText(device)
    Kind.SENSOR -> sensorGlanceText(device)
}

/** The watch's Devices.dimmerLabel with a space: "Off", "On" or "On 60%" ([dim] is 0..1, null when unknown). */
private fun onDimText(on: Boolean, dim: Double?): String = when {
    !on -> "Off"
    dim != null -> "On ${percentOf(dim)}%"
    else -> "On"
}

/** 0..1 as 0..100, rounded like the watch's Devices.percent. */
private fun percentOf(value: Double): Int = (value * 100).roundToInt().coerceIn(0, 100)

/**
 * The watch's Devices.sensorLabel: every reading joined with " · ", e.g.
 * "21.5° · 48% · Low battery". The battery level only when there's nothing
 * else to say, and "No readings" when there's nothing at all.
 */
fun sensorGlanceText(device: HomeyDevice): String {
    val parts = mutableListOf<String>()
    device.number("measure_temperature")?.let { parts += formatTemperature(it, 0.1) }
    device.number("measure_humidity")?.let { parts += "${it.roundToInt()}%" }
    (device.extra["alarm_contact"] as? Boolean)?.let { parts += if (it) "Open" else "Closed" }
    (device.extra["alarm_motion"] as? Boolean)?.let { parts += if (it) "Motion" else "No motion" }
    val battery = device.number("measure_battery")
    val low = device.extra["alarm_battery"] == true || (battery != null && battery < LOW_BATTERY)
    when {
        low -> parts += "Low battery"
        parts.isEmpty() && battery != null -> parts += "Battery ${battery.roundToInt()}%"
    }
    return parts.joinToString(" · ").ifEmpty { "No readings" }
}

/**
 * A group's glance status, the watch's Groups.glanceText: "Off", "On" or
 * "1/2 on" for an on/off group, "On 60%" for a dimmer group (the average of
 * the lit members), "40%" for blinds and "Open"/"Closed" when every up/down
 * blind agrees. "" when there's nothing to say.
 */
fun groupGlanceStatus(group: DeviceGroup, members: List<HomeyDevice>): String {
    if (members.isEmpty()) return ""
    val lit = members.count { it.isOn }
    return when (group.type) {
        GroupType.ONOFF -> when (lit) {
            0 -> "Off"
            members.size -> "On"
            else -> "$lit/${members.size} on"
        }
        GroupType.DIM -> onDimText(lit > 0, members.filter { it.isOn }.mapNotNull { it.number("dim") }.averageOrNull())
        GroupType.POSITION -> members.mapNotNull { (it.value as? Number)?.toDouble() }.averageOrNull()
            ?.let { "${percentOf(it)}%" }.orEmpty()
        GroupType.UPDOWN -> when (members.map { it.value }.distinct().singleOrNull()) {
            "up" -> "Open"
            "down" -> "Closed"
            else -> ""
        }
    }
}

private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

/** Same as the watch's summary: "3 on, blind 40%" or "3 on, 2/4 blinds open". */
fun glanceSummary(devices: List<HomeyDevice>): String {
    val on = devices.count { it.kind == Kind.TOGGLE && it.capability == "onoff" && it.isOn }
    val blinds = devices.filter { it.kind == Kind.POSITION && it.value is Number }
    var text = "$on on"
    if (blinds.size == 1) {
        text += ", blind ${blinds[0].percent}%"
    } else if (blinds.size > 1) {
        val open = blinds.count { ((it.value as Number).toDouble() * 100).roundToInt() > 5 }
        text += ", $open/${blinds.size} blinds open"
    }
    return text
}

/** A preview of the glance, then a choice for each of its two lines. */
@Composable
fun GlanceGroup(glance: GlanceSettings) {
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    Group {
        Card(shape = groupShape(0, 3), colors = cardColors) {
            GlancePreview(glance, Modifier.padding(16.dp))
        }
        LineCard(1, "Top line", Icons.Rounded.LooksOne, glance, 0)
        LineCard(2, "Bottom line", Icons.Rounded.LooksTwo, glance, 1)
    }
    glance.warn?.let {
        Spacer(Modifier.height(12.dp))
        WarnGroup(it)
    }
    val hint = if (glance.options.isEmpty()) {
        "Tap Send to watch after changing this. Star devices on the Controls tab to show one here."
    } else {
        "Tap Send to watch after changing this."
    }
    Text(
        hint,
        style = MaterialTheme.typography.bodyMedium,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    )
}

/** Black, rounded, like the watch: grey title, white lines. */
@Composable
private fun GlancePreview(glance: GlanceSettings, modifier: Modifier = Modifier) {
    // With lights left on, the watch puts its warning in place of the bottom line.
    val warning = glance.warn?.takeIf { it.on && it.lightsOn > 0 }
    val shown = if (warning != null) glance.lines.take(1) else glance.lines
    val lines = shown.mapNotNull { previewText(it, glance) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        // The watch draws its connection as an icon; the preview shows "phone".
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "HOMEY",
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFFAAAAAA),
                maxLines = 1,
            )
            Icon(
                Icons.Rounded.Smartphone,
                contentDescription = "Connected to phone",
                tint = Color.White,
                modifier = Modifier.padding(start = 6.dp).size(14.dp),
            )
        }
        lines.forEach {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (warning != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Warning,
                    contentDescription = "Warning",
                    tint = WarnOrange,
                    modifier = Modifier.padding(end = 6.dp).size(18.dp),
                )
                Text(
                    lightsOnText(warning.lightsOn),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * "Warn when lights are left on", and when it's on: which devices and when.
 * "I'm away" uses who you are, picked under On your watch.
 */
@Composable
private fun WarnGroup(warn: WarnSettings) {
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    val count = if (!warn.on) 1 else 3
    Group {
        Card(onClick = { warn.onOn(!warn.on) }, shape = groupShape(0, count), colors = cardColors) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ShapeIcon(Icons.Rounded.Warning, MaterialShapes.Sunny.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer)
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text("Warn when lights are left on", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "The glance shows how many are on, with an orange warning sign.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = warn.on,
                    onCheckedChange = warn.onOn,
                    thumbContent = if (warn.on) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null,
                    // A switch of its own to TalkBack: give it the card's name.
                    modifier = Modifier.semantics { contentDescription = "Warn when lights are left on" },
                )
            }
        }
        if (warn.on) {
            Card(shape = groupShape(1, count), colors = cardColors) { WhichDevices(warn) }
            Card(shape = groupShape(2, count), colors = cardColors) { OnlyWhen(warn) }
        }
    }
}

/** "All starred lights" or "Choose…", then a tick list of the starred on/off devices. */
@Composable
private fun WhichDevices(warn: WarnSettings) {
    val colors = MaterialTheme.colorScheme
    var choosing by remember { mutableStateOf(warn.devices.isNotEmpty()) }
    Column(Modifier.padding(vertical = 16.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(Icons.Rounded.Lightbulb, MaterialShapes.Cookie9Sided.toShape(), colors.primaryContainer, colors.onPrimaryContainer)
            Text("Which devices", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp))
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
            SegmentedButton(
                selected = !choosing,
                onClick = {
                    choosing = false
                    warn.onDevices(emptyList())
                },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
            ) { Text("All starred", maxLines = 1) }
            SegmentedButton(
                selected = choosing,
                onClick = { choosing = true },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
            ) { Text("Choose…", maxLines = 1) }
        }
        when {
            !choosing -> Hint("Every starred device that switches on and off. To leave some out, tap Choose….")
            warn.candidates.isEmpty() -> Hint("Star lights on the Controls tab to pick them here.")
            else -> {
                warn.candidates.forEach { device ->
                    val checked = device.id in warn.devices
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(checked, role = Role.Checkbox) { on ->
                                warn.onDevices(if (on) warn.devices + device.id else warn.devices - device.id)
                            }
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(
                            device.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 16.dp),
                        )
                        Text(device.status, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
                if (warn.devices.isEmpty()) Hint("None ticked, so every starred device that switches on and off counts.")
            }
        }
    }
}

/** Always, only when I'm away, or only when everyone is away. */
@Composable
private fun OnlyWhen(warn: WarnSettings) {
    val colors = MaterialTheme.colorScheme
    val awayAllowed = !warn.awayBlocked
    Column(Modifier.padding(vertical = 16.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(Icons.Rounded.Home, MaterialShapes.Clover4Leaf.toShape(), colors.secondaryContainer, colors.onSecondaryContainer)
            Text("Only when", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp))
        }
        Column(Modifier.selectableGroup().padding(top = 4.dp)) {
            listOf(WARN_ALWAYS to "Always", WARN_ME to "I'm away", WARN_ALL to "Everyone is away").forEach { (id, label) ->
                val enabled = id == WARN_ALWAYS || awayAllowed
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = warn.whenChoice == id, enabled = enabled, role = Role.RadioButton) { warn.onWhen(id) }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    RadioButton(selected = warn.whenChoice == id, onClick = null, enabled = enabled)
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
        }
        when {
            warn.usersError != null && warn.usersForbidden -> Hint(warn.usersError, error = true)
            // Not a "no" from Homey: maybe a moment without a connection.
            warn.usersError != null -> {
                Hint(warn.usersError, error = true)
                TextButton(onClick = warn.onRetryUsers, modifier = Modifier.padding(start = 4.dp)) { Text("Try again") }
            }
            // The users loaded, but the key lacks View presence (or View users).
            warn.awayBlocked -> Hint(
                "Your API key can't see who's home. Give it View presence and View users to use these; " +
                    "until then the watch warns whenever the lights are on.",
                error = true,
            )
            warn.whenChoice == WARN_ME && warn.user.isEmpty() ->
                Hint("Pick who you are under On your watch, below.", error = true)
        }
    }
}

@Composable
internal fun Hint(text: String, error: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
    )
}

private fun previewText(choice: String, glance: GlanceSettings): String? = when (choice) {
    GLANCE_NONE -> null
    GLANCE_SUMMARY -> glance.summary
    // Like the watch, which skips a device it doesn't have (a group shows its name).
    else -> glance.options.firstOrNull { it.id == choice && it.loaded }
        ?.let { "${it.name} ${it.status}".trim() }
}

private fun choiceName(choice: String, glance: GlanceSettings): String = when (choice) {
    GLANCE_NONE -> "Nothing"
    GLANCE_SUMMARY -> "Summary"
    else -> glance.options.firstOrNull { it.id == choice }?.name ?: "Unknown device"
}

/** One glance line: an icon and a drop-down of Summary, Nothing and the starred devices. */
@Composable
private fun LineCard(index: Int, label: String, icon: ImageVector, glance: GlanceSettings, line: Int) {
    val colors = MaterialTheme.colorScheme
    val current = glance.lines.getOrElse(line) { GLANCE_NONE }
    var expanded by remember { mutableStateOf(false) }
    val choices = listOf(
        Triple(GLANCE_SUMMARY, "Summary", glance.summary),
        Triple(GLANCE_NONE, "Nothing", ""),
    ) + glance.options.map { Triple(it.id, it.name, it.status) }

    Card(shape = groupShape(index, 3), colors = CardDefaults.cardColors(containerColor = colors.surfaceBright)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val shape = if (line == 0) MaterialShapes.Cookie9Sided else MaterialShapes.Clover4Leaf
            ShapeIcon(icon, shape.toShape(), colors.secondaryContainer, colors.onSecondaryContainer)
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                modifier = Modifier.weight(1f).padding(start = 16.dp),
            ) {
                OutlinedTextField(
                    value = choiceName(current, glance),
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(label) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    choices.forEach { (id, name, status) ->
                        DropdownMenuItem(
                            text = {
                                Column(Modifier.widthIn(min = 160.dp)) {
                                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (status.isNotEmpty()) {
                                        Text(
                                            status,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            },
                            // A blank space when not chosen keeps the names lined up.
                            leadingIcon = {
                                if (id == current) Icon(Icons.Rounded.Check, contentDescription = "Chosen")
                                else Spacer(Modifier.size(24.dp))
                            },
                            onClick = {
                                glance.onLine(line, id)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
    }
}
