package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.FACE_BATTERY
import dev.garminhomey.companion.FACE_DEVICE
import dev.garminhomey.companion.FACE_LIGHTS
import dev.garminhomey.companion.FACE_TEMP
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.HomeyUser
import dev.garminhomey.companion.Kind

/** The "On your watch" settings: who you are, buzz, home/away switch and the watch face. */
data class WatchExtras(
    /** Who you are: a Homey user ID, or "". */
    val me: String,
    val users: List<HomeyUser>,
    val usersLoading: Boolean,
    /** Why Homey's users couldn't be loaded. */
    val usersError: String?,
    /** The lights warning is set to "I'm away", so it needs to know who you are too. */
    val warnNeedsMe: Boolean,
    val onMe: (String) -> Unit,
    val buzz: Boolean,
    val onBuzz: (Boolean) -> Unit,
    val presence: Boolean,
    val onPresence: (Boolean) -> Unit,
    /** [FACE_LIGHTS], [FACE_TEMP], [FACE_DEVICE] or [FACE_BATTERY]. */
    val faceShow: String,
    val faceId: String,
    /** Starred devices and groups, for "A device or group". */
    val deviceOptions: List<GlanceOption>,
    /** Temperature sensors and thermostats, for "A temperature". */
    val tempOptions: List<GlanceOption>,
    val onFace: (show: String, id: String) -> Unit,
    /** Asks Homey for its users again; null when it said no, as asking again won't help. */
    val onRetryUsers: (() -> Unit)? = null,
)

/**
 * Devices that measure a temperature: sensors with measure_temperature and
 * thermostats (their measured temperature, or the target if none). Room order.
 */
fun temperatureOptions(devices: List<HomeyDevice>): List<GlanceOption> = devices.mapNotNull { device ->
    when {
        device.kind == Kind.THERMOSTAT -> {
            val c = device.climate
            GlanceOption(device.id, device.name, formatTemperature(c?.measured ?: c?.target, 0.1))
        }
        device.kind == Kind.SENSOR && "measure_temperature" in device.extra ->
            GlanceOption(device.id, device.name, formatTemperature(device.number("measure_temperature"), 0.1))
        else -> null
    }
}

@Composable
fun WatchExtrasGroup(extras: WatchExtras) {
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    val askMe = extras.presence || extras.warnNeedsMe
    val count = if (askMe) 4 else 3
    // Turning the home/away switch on with nobody picked opens "Who are you?".
    var promptMe by remember { mutableStateOf(false) }
    Group {
        SwitchCard(
            0, count, Icons.Rounded.Vibration, MaterialShapes.Cookie9Sided.toShape(), colors.primaryContainer, colors.onPrimaryContainer,
            title = "Vibrate when done",
            subtitle = "The watch buzzes when a device or Flow has changed.",
            checked = extras.buzz,
            onChange = extras.onBuzz,
        )
        SwitchCard(
            1, count, Icons.Rounded.Home, MaterialShapes.Clover4Leaf.toShape(), colors.secondaryContainer, colors.onSecondaryContainer,
            title = "Show home/away switch",
            subtitle = "Tell Homey from your watch when you leave or get home.",
            checked = extras.presence,
            onChange = { on ->
                extras.onPresence(on)
                if (on && extras.me.isEmpty()) promptMe = true
            },
        )
        if (askMe) {
            Card(shape = groupShape(2, count), colors = cardColors) {
                WhoAreYou(extras, prompt = promptMe, onPrompted = { promptMe = false })
            }
        }
        Card(shape = groupShape(count - 1, count), colors = cardColors) { WatchFace(extras) }
    }
}

/** A grouped card with an icon, title, subtitle and a switch; the whole card toggles. */
@Composable
private fun SwitchCard(
    index: Int,
    count: Int,
    icon: ImageVector,
    shape: Shape,
    container: Color,
    content: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = { onChange(!checked) },
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceBright),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(icon, shape, container, content)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                thumbContent = if (checked) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null,
                // A switch of its own to TalkBack: give it the card's name.
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

/** "Who are you?": which Homey user is you. Shared by the home/away switch and "I'm away". */
@Composable
private fun WhoAreYou(extras: WatchExtras, prompt: Boolean, onPrompted: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(prompt, extras.users.isNotEmpty()) {
        if (prompt && extras.users.isNotEmpty()) {
            expanded = true
            onPrompted()
        }
    }
    val current = extras.users.firstOrNull { it.id == extras.me }
    val missing = extras.me.isEmpty() && !extras.usersLoading
    val neededFor = when {
        extras.presence && extras.warnNeedsMe -> "Needed for the home/away switch and \"I'm away\"."
        extras.presence -> "Needed for the home/away switch."
        else -> "Needed for \"I'm away\"."
    }
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(Icons.Rounded.Person, MaterialShapes.Pill.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer)
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it && extras.users.isNotEmpty() },
                modifier = Modifier.weight(1f).padding(start = 16.dp),
            ) {
                OutlinedTextField(
                    value = when {
                        current != null -> current.name
                        extras.usersLoading -> "Loading…"
                        extras.me.isNotEmpty() && extras.users.isEmpty() -> "Saved"
                        else -> "Pick yourself"
                    },
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Who are you?") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    isError = missing,
                    supportingText = if (missing) {
                        { Text(neededFor) }
                    } else null,
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    extras.users.forEach { user ->
                        DropdownMenuItem(
                            text = { Text(user.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                if (user.id == extras.me) Icon(Icons.Rounded.Check, contentDescription = "Chosen")
                                else Spacer(Modifier.size(24.dp))
                            },
                            onClick = {
                                extras.onMe(user.id)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        extras.usersError?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.error,
                modifier = Modifier.padding(start = 60.dp, top = 4.dp),
            )
            extras.onRetryUsers?.let { retry ->
                TextButton(onClick = retry, enabled = !extras.usersLoading, modifier = Modifier.padding(start = 48.dp)) { Text("Try again") }
            }
        }
    }
}

/** The watch face choices, in the order shown. */
internal val FaceChoices = listOf(
    FACE_LIGHTS to "Lights on",
    FACE_TEMP to "A temperature",
    FACE_DEVICE to "A device or group",
    FACE_BATTERY to "Low batteries",
)

/** What the Homey data field on the watch face shows, and how to add it. */
@Composable
private fun WatchFace(extras: WatchExtras) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(vertical = 16.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(Icons.Rounded.Watch, MaterialShapes.Sunny.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer)
            Text("On your watch face", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp))
        }
        Column(Modifier.selectableGroup().padding(top = 4.dp)) {
            FaceChoices.forEach { (id, label) ->
                val selected = extras.faceShow == id
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.RadioButton) {
                            // Already chosen: nothing changes (before devices load, the
                            // check below would clear the picked device).
                            if (selected) return@selectable
                            // Keep the picked device only if it fits the new choice.
                            val options = when (id) {
                                FACE_DEVICE -> extras.deviceOptions
                                FACE_TEMP -> extras.tempOptions
                                else -> emptyList()
                            }
                            extras.onFace(id, extras.faceId.takeIf { f -> options.any { it.id == f } }.orEmpty())
                        }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
        when (extras.faceShow) {
            FACE_DEVICE -> FacePicker(
                extras, extras.deviceOptions, label = "Device or group",
                empty = "Star devices on the Controls tab to pick one here.",
            )
            FACE_TEMP -> FacePicker(
                extras, extras.tempOptions, label = "Temperature",
                empty = "No temperature sensors or thermostats loaded.",
            )
            FACE_BATTERY -> Hint("Shows how many of the watch's devices have a low battery.")
        }
        Hint("On the watch: hold the watch face › Edit › pick a data field › Homey.")
    }
}

/** A drop-down of [options] for the watch face; "Pick one" until one is picked. */
@Composable
private fun FacePicker(extras: WatchExtras, options: List<GlanceOption>, label: String, empty: String) {
    val colors = MaterialTheme.colorScheme
    if (options.isEmpty()) {
        Hint(empty, error = true)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.id == extras.faceId }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
    ) {
        OutlinedTextField(
            value = current?.name ?: "Pick one",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            isError = current == null,
            supportingText = if (current == null) {
                { Text("Until you pick one, it shows lights on.") }
            } else null,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.widthIn(min = 160.dp)) {
                            Text(option.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (option.status.isNotEmpty()) {
                                Text(
                                    option.status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        if (option.id == extras.faceId) Icon(Icons.Rounded.Check, contentDescription = "Chosen")
                        else Spacer(Modifier.size(24.dp))
                    },
                    onClick = {
                        extras.onFace(extras.faceShow, option.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
