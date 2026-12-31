package dev.garminhomey.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.CardColors
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.selection.selectableGroup
import dev.garminhomey.companion.DEFAULT_THEME_COLOUR
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.Permission
import dev.garminhomey.companion.Settings
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.Warning

/** The colours and the bar with the tabs, and what to do when they change. */
data class Appearance(
    val useSystemColours: Boolean,
    val colour: Int,
    val onSystemColours: (Boolean) -> Unit,
    val onColour: (Int) -> Unit,
    /** The bar with the tabs is frosted glass too, with [barOpacity] percent of its own colour. */
    val glassBar: Boolean = false,
    val barOpacity: Int = 40,
    val onGlassBar: (Boolean) -> Unit = {},
    val onBarOpacity: (Int) -> Unit = {},
)

/** A colour in the picker; [name] is read out by TalkBack. */
data class ThemeColour(val name: String, val argb: Int)

/** Colours offered in the picker. The first is the app icon's cyan. */
val ThemeColours = listOf(
    ThemeColour("Cyan", DEFAULT_THEME_COLOUR),
    ThemeColour("Blue", 0xFF3F7BF5.toInt()),
    ThemeColour("Indigo", 0xFF6A5ACD.toInt()),
    ThemeColour("Purple", 0xFF9C6ADE.toInt()),
    ThemeColour("Pink", 0xFFE5508E.toInt()),
    ThemeColour("Red", 0xFFE53935.toInt()),
    ThemeColour("Orange", 0xFFFB8C00.toInt()),
    ThemeColour("Amber", 0xFFFFC107.toInt()),
    ThemeColour("Green", 0xFF43A047.toInt()),
    ThemeColour("Teal", 0xFF00897B.toInt()),
)

/**
 * What's typed in the connection fields but not saved yet. Held by the view
 * model, so switching tabs or folding the phone doesn't lose a pasted key.
 */
class SettingsDraft(settings: Settings) {
    var address by mutableStateOf(settings.homeyAddress)
    var homeyId by mutableStateOf(settings.homeyId)
    val apiKey = TextFieldState(settings.apiKey)

    /** Back to the saved values, e.g. after saving (the fields are trimmed then). */
    fun reset(settings: Settings) {
        address = settings.homeyAddress
        homeyId = settings.homeyId
        apiKey.setTextAndPlaceCursorAtEnd(settings.apiKey)
    }
}

@Composable
fun SettingsScreen(
    draft: SettingsDraft,
    onSave: (address: String, homeyId: String, apiKey: String) -> Unit,
    onWatch: () -> Unit,
    appearance: Appearance,
    glance: GlanceSettings,
    /** Permissions the saved key lacks; a warning card shows at the top when there are any. */
    missing: List<Permission> = emptyList(),
    /** Every permission the app uses, listed on that card so a new key gets them all. */
    needed: List<Permission> = missing,
    /** Device groups; null hides the section. */
    groups: GroupsSettings? = null,
    /** Who you are, buzz, home/away switch and watch face; null hides the section. */
    watch: WatchExtras? = null,
    /** The devices in the Essentials Island; null hides the section. */
    island: IslandSettings? = null,
) {
    var address by draft::address
    var homeyId by draft::homeyId
    val apiKey = draft.apiKey
    var showKey by remember { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = MaterialTheme.colorScheme

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Settings") },
                subtitle = { Text("Homey connection and watch") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfaceContainer,
                    scrolledContainerColor = colors.surfaceContainer,
                ),
                scrollBehavior = scroll,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = BottomBarSpace),
        ) {
            if (missing.isNotEmpty()) MissingPermissionsCard(needed, missing)
            SectionTitle("Homey connection")
            Group {
                FieldCard(0, 3, Icons.Rounded.Lan, MaterialShapes.Cookie9Sided.toShape(), colors.primaryContainer, colors.onPrimaryContainer) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Local IP address") },
                        placeholder = { Text("192.168.1.20") },
                        supportingText = { Text("In the Homey app's settings, or your router's list of devices.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FieldCard(1, 3, Icons.Rounded.Cloud, MaterialShapes.Clover4Leaf.toShape(), colors.secondaryContainer, colors.onSecondaryContainer) {
                    OutlinedTextField(
                        value = homeyId,
                        onValueChange = { homeyId = it },
                        label = { Text("Homey ID (optional)") },
                        supportingText = { Text("For use away from home: the long code in the my.homey.app address bar.") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FieldCard(2, 3, Icons.Rounded.Key, MaterialShapes.Sunny.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer) {
                    OutlinedSecureTextField(
                        state = apiKey,
                        label = { Text("API key") },
                        supportingText = { Text("my.homey.app: Settings, API Keys. Allow viewing and controlling devices, and viewing and starting Flows.") },
                        textObfuscationMode = if (showKey) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showKey) "Hide key" else "Show key",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Button(
                onClick = { onSave(address, homeyId, apiKey.text.toString()) },
                enabled = (address.isNotBlank() || homeyId.isNotBlank()) && apiKey.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp).height(56.dp),
            ) {
                Text("Save and connect", style = MaterialTheme.typography.titleMedium)
            }

            SectionTitle("Appearance")
            AppearanceGroup(appearance)

            SectionTitle("Watch glance")
            GlanceGroup(glance)

            if (watch != null) {
                SectionTitle("On your watch")
                WatchExtrasGroup(watch)
            }

            if (groups != null) {
                SectionTitle("Groups")
                GroupsGroup(groups)
            }

            if (island != null) {
                SectionTitle("Island")
                IslandGroup(island)
            }

            SectionTitle("Watch")
            Group {
                RowCard(
                    0, 2, Icons.Rounded.Watch, MaterialShapes.Pill.toShape(), colors.primary, colors.onPrimary,
                    title = "Send to watch",
                    subtitle = "Sends these details, your starred devices, groups and Flows, and the glance to your watch.",
                    onClick = onWatch,
                )
                RowCard(
                    1, 2, Icons.Rounded.Info, MaterialShapes.Circle.toShape(), colors.surfaceContainerHighest, colors.onSurfaceVariant,
                    title = "Homey for Garmin",
                    subtitle = "Version ${versionName()}",
                )
            }
        }
    }
}

/**
 * "Phone colours" switch, and when it's off, a row of colours to pick from.
 * The picked colour becomes a cookie with a tick. Then the see-through bar.
 */
@Composable
private fun AppearanceGroup(appearance: Appearance) {
    val colors = MaterialTheme.colorScheme
    val showSwitch = systemColoursAvailable
    val showPicker = !showSwitch || !appearance.useSystemColours
    val colourCards = (if (showSwitch) 1 else 0) + (if (showPicker) 1 else 0)
    val count = colourCards + (if (canSeeThrough) 1 else 0)
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    Group {
        if (showSwitch) {
            Card(
                onClick = { appearance.onSystemColours(!appearance.useSystemColours) },
                shape = groupShape(0, count),
                colors = cardColors,
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeIcon(Icons.Rounded.Palette, MaterialShapes.Flower.toShape(), colors.tertiaryContainer, colors.onTertiaryContainer)
                    Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                        Text("Phone colours", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Material You colours from your wallpaper. Turn off to pick your own.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = appearance.useSystemColours,
                        onCheckedChange = appearance.onSystemColours,
                        thumbContent = if (appearance.useSystemColours) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                        } else null,
                        // A switch of its own to TalkBack: give it the card's name.
                        modifier = Modifier.semantics { contentDescription = "Phone colours" },
                    )
                }
            }
        }
        if (showPicker) {
            Card(shape = groupShape(colourCards - 1, count), colors = cardColors) {
                Column(Modifier.padding(vertical = 16.dp)) {
                    Text(
                        "App colour",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .selectableGroup()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        ThemeColours.forEach { colour ->
                            Swatch(colour, selected = colour.argb == appearance.colour, onClick = { appearance.onColour(colour.argb) })
                        }
                    }
                }
            }
        }
        if (canSeeThrough) SeeThroughCard(appearance, groupShape(count - 1, count), cardColors)
    }
}

@Composable
private fun SeeThroughCard(appearance: Appearance, shape: Shape, cardColors: CardColors) {
    val colors = MaterialTheme.colorScheme
    Card(shape = shape, colors = cardColors) {
        Row(
            Modifier.toggleable(appearance.glassBar, role = Role.Switch, onValueChange = appearance.onGlassBar).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeIcon(Icons.Rounded.BlurOn, MaterialShapes.Pill.toShape(), colors.secondaryContainer, colors.onSecondaryContainer)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text("See-through bar", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The bar with the tabs is frosted glass too, so the page shows through it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Switch(
                checked = appearance.glassBar,
                onCheckedChange = null,
                thumbContent = if (appearance.glassBar) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                } else null,
            )
        }
        if (appearance.glassBar) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Text("Opacity of the bar: ${appearance.barOpacity}%", style = MaterialTheme.typography.titleSmall)
            val slider = remember { SliderState(appearance.barOpacity.toFloat(), 8, 0f..90f) }
            Slider(
                state = slider,
                onValueChange = {
                    slider.value = it
                    val percent = (it / 10).roundToInt() * 10
                    if (percent != appearance.barOpacity) appearance.onBarOpacity(percent)
                },
                modifier = Modifier.semantics { contentDescription = "Opacity of the bar"; stateDescription = "${appearance.barOpacity}%" },
            )
        }
    }
}

@Composable
private fun Swatch(colour: ThemeColour, selected: Boolean, onClick: () -> Unit) {
    val fill = Color(colour.argb)
    val shape = if (selected) MaterialShapes.Cookie9Sided.toShape() else CircleShape
    // Black and white have equal contrast at a luminance of about 0.18.
    val tick = if (fill.luminance() > 0.18f) Color.Black else Color.White
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(52.dp)
            .clip(shape)
            .background(fill)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .semantics { contentDescription = colour.name },
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = tick)
    }
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
    }
}

/** A grouped card with an icon beside a text field. */
@Composable
private fun FieldCard(
    index: Int,
    count: Int,
    icon: ImageVector,
    shape: Shape,
    container: Color,
    content: Color,
    field: @Composable () -> Unit,
) {
    Card(
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
            Column(Modifier.padding(top = 8.dp)) { ShapeIcon(icon, shape, container, content) }
            Column(Modifier.weight(1f).padding(start = 16.dp)) { field() }
        }
    }
}

/** A grouped card row: icon, title and subtitle; tappable when [onClick] is set. */
@Composable
private fun RowCard(
    index: Int,
    count: Int,
    icon: ImageVector,
    shape: Shape,
    container: Color,
    content: Color,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright)
    val body: @Composable () -> Unit = {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(icon, shape, container, content)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (onClick != null) {
        Card(onClick = onClick, shape = groupShape(index, count), colors = colors) { body() }
    } else {
        Card(shape = groupShape(index, count), colors = colors) { body() }
    }
}

/**
 * Red card at the top of Settings: every permission the app uses, the ones
 * the key lacks marked "Missing", and how to fix it.
 */
@Composable
fun MissingPermissionsCard(needed: List<Permission>, missing: List<Permission>) {
    val colors = MaterialTheme.colorScheme
    // Missing ones are always listed, even if not in [needed].
    val all = needed + missing.filterNot { it in needed }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(20.dp)) {
            ShapeIcon(Icons.Rounded.Warning, MaterialShapes.Cookie9Sided.toShape(), colors.error, colors.onError)
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Your API key is missing permissions", style = MaterialTheme.typography.titleMedium)
                Text(
                    "In my.homey.app, go to Settings › API Keys, delete this key and make a new one with all of these allowed:",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                all.forEach {
                    val lacking = it in missing
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (lacking) Icons.Rounded.Close else Icons.Rounded.Check,
                            contentDescription = null,
                            tint = if (lacking) colors.error else LocalContentColor.current,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            it.title + if (it.optional) " (optional)" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        if (lacking) {
                            Text(
                                "Missing",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.error,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}