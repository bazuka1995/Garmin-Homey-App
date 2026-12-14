package dev.garminhomey.companion.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Luggage
import dev.garminhomey.companion.batteryLevels
import dev.garminhomey.companion.lowBatteryCount
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.groupAsDevice
import dev.garminhomey.companion.groupOnOffText
import dev.garminhomey.companion.groupState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.BlindLook
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.HomeyViewModel
import dev.garminhomey.companion.blindLook
import dev.garminhomey.companion.Kind
import kotlin.math.roundToInt

/** Room for the floating bottom bar under the last card. */
val BottomBarSpace = 120.dp

@Composable
fun DevicesScreen(
    vm: HomeyViewModel,
    onSetUp: (() -> Unit)?,
    onWatch: () -> Unit,
    onKeyProblem: () -> Unit = {},
    onBatteries: (() -> Unit)? = null,
) {
    val me = vm.meUser
    DevicesContent(
        devices = vm.devices,
        favourites = vm.favourites,
        loading = vm.loading,
        configured = vm.settings.isConfigured,
        loadedOnce = vm.devicesComplete,
        message = vm.message,
        onMessageShown = { vm.message = null },
        onRefresh = vm::refresh,
        onSetUp = onSetUp,
        onWatch = onWatch,
        onStar = vm::toggleFavourite,
        onToggle = vm::setOn,
        onPercent = vm::setPercent,
        onState = vm::setState,
        onClimate = vm::setClimate,
        onDim = vm::setDim,
        onLight = vm::setLight,
        keyProblem = vm.keyMissing.isNotEmpty(),
        onKeyProblem = onKeyProblem,
        groups = vm.groups,
        groupActions = GroupActions(vm::setGroupOn, vm::setGroupDim, vm::setGroupPercent, vm::setGroupState),
        presence = if (vm.presenceOn && me.isNotBlank()) {
            PresenceState(vm.meHome, vm::setPresent, vm.presenceLoading, vm.meHomeError, vm::loadPresence)
        } else null,
        lowBatteries = lowBatteryCount(vm.devices),
        onBatteries = onBatteries?.takeIf { batteryLevels(vm.devices).isNotEmpty() },
    )
}

/**
 * You at home or away: [home] is null until Homey says. [problem] is why Homey
 * couldn't say; then a tap on the card asks again ([onRetry]).
 */
data class PresenceState(
    val home: Boolean?,
    val onChange: (Boolean) -> Unit,
    val loading: Boolean = false,
    val problem: String? = null,
    val onRetry: () -> Unit = {},
)

/** What a group card can do: every member is changed. */
data class GroupActions(
    val onToggle: (DeviceGroup, Boolean) -> Unit = { _, _ -> },
    val onDim: (DeviceGroup, Int) -> Unit = { _, _ -> },
    val onPercent: (DeviceGroup, Int) -> Unit = { _, _ -> },
    val onState: (DeviceGroup, String) -> Unit = { _, _ -> },
)

/** Extra things a device card shows when it stands for a group. */
private data class GroupLook(val count: Int, val status: String?, val missing: Boolean)

/** The device list itself, without the view model, so it can be previewed and tested. */
@Composable
fun DevicesContent(
    devices: List<HomeyDevice>,
    favourites: List<String>,
    loading: Boolean,
    configured: Boolean,
    message: String?,
    onMessageShown: () -> Unit,
    onRefresh: () -> Unit,
    /** Opens Settings; null when Settings is already on screen beside this one. */
    onSetUp: (() -> Unit)?,
    onWatch: () -> Unit,
    onStar: (String) -> Unit,
    onToggle: (HomeyDevice, Boolean) -> Unit,
    onPercent: (HomeyDevice, Int) -> Unit,
    onState: (HomeyDevice, String) -> Unit,
    onClimate: (HomeyDevice, String, Any) -> Unit,
    onDim: (HomeyDevice, Int) -> Unit,
    onLight: (HomeyDevice, Map<String, Any>) -> Unit,
    /** The API key lacks permissions: a warning chip under the title. */
    keyProblem: Boolean = false,
    onKeyProblem: () -> Unit = {},
    /** Groups made in Settings, shown above the rooms. */
    groups: List<DeviceGroup> = emptyList(),
    groupActions: GroupActions = GroupActions(),
    /** The home/away card at the top; null hides it. */
    presence: PresenceState? = null,
    /** Devices with a low battery, for the badge on the battery button. */
    lowBatteries: Int = 0,
    /** Opens the Batteries screen; null hides the battery button. */
    onBatteries: (() -> Unit)? = null,
    /** Homey's device list has loaded: an empty list then means Homey has nothing the app can show. */
    loadedOnce: Boolean = false,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = MaterialTheme.colorScheme
    val onCount = devices.count { it.kind == Kind.TOGGLE && it.capability == "onoff" && it.isOn }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Homey") },
                subtitle = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (devices.isNotEmpty()) Text("${devices.size} devices · $onCount on")
                        if (keyProblem) {
                            AssistChip(
                                onClick = onKeyProblem,
                                label = { Text("Key permissions") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = colors.errorContainer,
                                    labelColor = colors.onErrorContainer,
                                    leadingIconContentColor = colors.onErrorContainer,
                                ),
                                border = null,
                                modifier = Modifier.padding(start = if (devices.isNotEmpty()) 8.dp else 0.dp),
                            )
                        }
                    }
                },
                actions = {
                    if (onBatteries != null) {
                        FilledTonalIconButton(onClick = onBatteries, modifier = Modifier.padding(end = 4.dp)) {
                            BadgedBox(
                                badge = {
                                    if (lowBatteries > 0) {
                                        Badge(containerColor = colors.error, contentColor = colors.onError) { Text("$lowBatteries") }
                                    }
                                },
                            ) {
                                Icon(
                                    if (lowBatteries > 0) Icons.Rounded.BatteryAlert else Icons.Rounded.BatteryFull,
                                    contentDescription = if (lowBatteries > 0) "Batteries, $lowBatteries low" else "Batteries",
                                )
                            }
                        }
                    }
                    FilledTonalIconButton(onClick = onRefresh, enabled = configured) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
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
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = BottomBarSpace - 24.dp)) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                devices.isEmpty() && loading -> LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp))
                devices.isEmpty() -> EmptyState(configured, loadedOnce, onSetUp, Modifier.align(Alignment.Center))
                else -> DeviceList(
                    devices, favourites, loading, onWatch, onStar, onToggle, onPercent, onState, onClimate, onDim, onLight,
                    groups, groupActions, presence,
                )
            }
        }
    }
}

@Composable
private fun DeviceList(
    devices: List<HomeyDevice>,
    favourites: List<String>,
    loading: Boolean,
    onWatch: () -> Unit,
    onStar: (String) -> Unit,
    onToggle: (HomeyDevice, Boolean) -> Unit,
    onPercent: (HomeyDevice, Int) -> Unit,
    onState: (HomeyDevice, String) -> Unit,
    onClimate: (HomeyDevice, String, Any) -> Unit,
    onDim: (HomeyDevice, Int) -> Unit,
    onLight: (HomeyDevice, Map<String, Any>) -> Unit,
    groups: List<DeviceGroup>,
    groupActions: GroupActions,
    presence: PresenceState?,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        item(key = "progress") {
            Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(8.dp)) {
                if (loading) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (presence != null) {
            item(key = "presence") { PresenceCard(presence) }
        }
        item(key = "watch") {
            WatchCard(
                starredDevices = favourites.count { id -> devices.any { it.id == id } },
                starredGroups = favourites.count { id -> groups.any { it.id == id } },
                onWatch = onWatch,
            )
        }
        if (groups.isNotEmpty()) {
            item(key = "groups") { SectionTitle("Groups") }
            itemsIndexed(groups, key = { _, it -> "group:${it.id}" }) { index, group ->
                val state = groupState(group, devices)
                val shown = groupAsDevice(group, state)
                DeviceCard(
                    device = shown,
                    index = index,
                    count = groups.size,
                    starred = group.id in favourites,
                    onStar = { onStar(group.id) },
                    onToggle = { groupActions.onToggle(group, it) },
                    onPercent = { groupActions.onPercent(group, it) },
                    onState = { groupActions.onState(group, it) },
                    onDim = { groupActions.onDim(group, it) },
                    onLight = {},
                    groupLook = GroupLook(
                        count = state.members.size,
                        status = if (group.type == GroupType.ONOFF) groupOnOffText(state) else null,
                        missing = state.incomplete,
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                )
            }
        }
        devices.groupBy { it.zone }.forEach { (zone, roomDevices) ->
            item(key = "zone:$zone") { SectionTitle(zone.ifBlank { "Other" }) }
            itemsIndexed(roomDevices, key = { _, it -> it.id }) { index, device ->
                val climate = device.climate
                if (device.kind == Kind.THERMOSTAT && climate != null) {
                    ThermostatCard(
                        device = device,
                        climate = climate,
                        index = index,
                        count = roomDevices.size,
                        starred = device.id in favourites,
                        onStar = { onStar(device.id) },
                        onClimate = { cap, value -> onClimate(device, cap, value) },
                        modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                    )
                } else DeviceCard(
                    device = device,
                    index = index,
                    count = roomDevices.size,
                    starred = device.id in favourites,
                    onStar = { onStar(device.id) },
                    onToggle = { onToggle(device, it) },
                    onPercent = { onPercent(device, it) },
                    onState = { onState(device, it) },
                    onDim = { onDim(device, it) },
                    onLight = { onLight(device, it) },
                    modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                )
            }
        }
    }
}

/** Big tinted card at the top: what the watch will show, and a way to send it. */
@Composable
private fun WatchCard(starredDevices: Int, starredGroups: Int, onWatch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onWatch,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(
                Icons.Rounded.Watch,
                MaterialShapes.Cookie9Sided.toShape(),
                container = colors.primary,
                content = colors.onPrimary,
                size = 56.dp,
            )
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text("On your watch", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (starredDevices == 0 && starredGroups == 0) "Nothing starred, so the watch shows every device. Star the ones you want."
                    else "${starredText(starredDevices, starredGroups).replaceFirstChar { it.uppercase() }}. Tap to send to your watch.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = 0.8f),
                )
            }
        }
    }
}

/** "You're home" / "You're away" with a switch that tells Homey. Glows while you're home. */
@Composable
private fun PresenceCard(presence: PresenceState) {
    val colors = MaterialTheme.colorScheme
    val home = presence.home == true
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(if (home) colors.secondaryContainer else colors.surfaceBright, effects, label = "presence")
    val content by animateColorAsState(if (home) colors.onSecondaryContainer else colors.onSurface, effects, label = "presence content")
    // Homey couldn't say: don't guess, offer to ask again.
    val failed = presence.home == null && presence.problem != null
    Card(
        onClick = { if (failed) presence.onRetry() else presence.onChange(!home) },
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(
                if (home) Icons.Rounded.Home else Icons.Rounded.Luggage,
                MaterialShapes.Clover4Leaf.toShape(),
                container = if (home) colors.secondary else colors.surfaceContainerHighest,
                content = if (home) colors.onSecondary else colors.onSurfaceVariant,
                size = 56.dp,
            )
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(
                    when (presence.home) {
                        true -> "You're home"
                        false -> "You're away"
                        null -> "Home or away?"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when {
                        presence.home != null -> "Homey uses this for its home and away Flows."
                        presence.problem != null -> presence.problem
                        presence.loading -> "Asking Homey…"
                        else -> "Homey doesn't know yet. Tap to say you're home."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failed) colors.error else LocalContentColor.current.copy(alpha = 0.8f),
                )
            }
            if (failed) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
            } else {
                Switch(
                    checked = home,
                    onCheckedChange = presence.onChange,
                    thumbContent = if (home) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                    } else null,
                    modifier = Modifier.semantics { contentDescription = "Home" },
                )
            }
        }
    }
}

@Composable
private fun EmptyState(configured: Boolean, loadedOnce: Boolean, onSetUp: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.padding(32.dp).padding(bottom = BottomBarSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ShapeIcon(
            Icons.Rounded.Home,
            MaterialShapes.SoftBurst.toShape(),
            container = colors.tertiaryContainer,
            content = colors.onTertiaryContainer,
            size = 96.dp,
        )
        Text(
            when {
                !configured -> "Connect your Homey"
                loadedOnce -> "No devices to control"
                else -> "No devices loaded"
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            when {
                // Homey answered, but has nothing this app can switch, move or read.
                configured && loadedOnce ->
                    "Homey has no lights, plugs, blinds, thermostats or sensors this app can show. Added one? Tap refresh."
                configured -> "Check the connection in Settings, then tap refresh."
                onSetUp == null -> "Add Homey's address and an API key in Settings, on the right."
                else -> "Add Homey's address and an API key to get started."
            },
            textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant,
        )
        if (!configured && onSetUp != null) {
            Button(onClick = onSetUp, modifier = Modifier.padding(top = 8.dp)) { Text("Open settings") }
        }
    }
}

/** How a device looks: its icon, the shape behind it, and the colour it glows when on. */
private data class Look(val icon: ImageVector, val active: Boolean, val tint: Color, val onTint: Color, val glow: Color, val onGlow: Color)

@Composable
private fun lookOf(device: HomeyDevice): Look {
    val c = MaterialTheme.colorScheme
    val name = device.name.lowercase()
    val blind = blindLook(device) ?: BlindLook.HALF
    return when (device.kind) {
        Kind.TOGGLE -> if (device.capability == "onoff") {
            val icon = when {
                listOf("light", "lamp", "bulb", "led", "spot").any { it in name } -> Icons.Rounded.Lightbulb
                listOf("plug", "socket", "outlet", "machine", "heater", "fan").any { it in name } -> Icons.Rounded.Power
                // A name that says nothing (e.g. a group called "Downstairs"): Homey's class.
                device.deviceClass == "light" -> Icons.Rounded.Lightbulb
                device.deviceClass == "socket" -> Icons.Rounded.Power
                else -> Icons.Rounded.ToggleOn
            }
            Look(icon, device.isOn, c.tertiary, c.onTertiary, c.tertiaryContainer, c.onTertiaryContainer)
        } else {
            Look(blindIcon(blind), !device.isOn, c.primary, c.onPrimary, c.primaryContainer, c.onPrimaryContainer)
        }
        Kind.POSITION -> Look(blindIcon(blind), device.percent > 0, c.primary, c.onPrimary, c.primaryContainer, c.onPrimaryContainer)
        Kind.UPDOWN -> Look(blindIcon(blind), device.value == "up" || device.value == "down", c.secondary, c.onSecondary, c.secondaryContainer, c.onSecondaryContainer)
        // Drawn by ThermostatCard; this is only a fallback.
        Kind.THERMOSTAT -> Look(Icons.Rounded.ToggleOn, false, c.secondary, c.onSecondary, c.secondaryContainer, c.onSecondaryContainer)
        // Glows when something needs a look: a door open, motion, a low battery.
        Kind.SENSOR -> Look(sensorIcon(device), sensorReadings(device).any { it.alert }, c.tertiary, c.onTertiary, c.tertiaryContainer, c.onTertiaryContainer)
    }
}

@Composable
private fun DeviceCard(
    device: HomeyDevice,
    index: Int,
    count: Int,
    starred: Boolean,
    onStar: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onPercent: (Int) -> Unit,
    onState: (String) -> Unit,
    onDim: (Int) -> Unit,
    onLight: (Map<String, Any>) -> Unit,
    modifier: Modifier = Modifier,
    /** Set when the card stands for a group. */
    groupLook: GroupLook? = null,
) {
    val colors = MaterialTheme.colorScheme
    val look = lookOf(device)
    var colourSheet by remember { mutableStateOf(false) }
    val lightColour = lightColour(device)
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(if (look.active) look.glow else colors.surfaceBright, effects, label = "card")
    val content by animateColorAsState(if (look.active) look.onGlow else colors.onSurface, effects, label = "card content")
    val iconBack by animateColorAsState(if (look.active) look.tint else colors.surfaceContainerHighest, effects, label = "icon")
    val iconFront by animateColorAsState(if (look.active) look.onTint else colors.onSurfaceVariant, effects, label = "icon content")
    val shape = when (device.kind) {
        Kind.TOGGLE -> MaterialShapes.Cookie9Sided
        Kind.POSITION -> MaterialShapes.Clover4Leaf
        Kind.UPDOWN, Kind.THERMOSTAT -> MaterialShapes.Pill
        Kind.SENSOR -> MaterialShapes.Gem
    }.toShape()

    // Slider position while dragging; resets when Homey's value changes.
    val slider = remember(device.percent) {
        // value, steps (9 stops between 0 and 100 = steps of 10%), range
        SliderState(device.percent.toFloat(), 9, 0f..100f)
    }

    // Brightness: sent while dragging once the slider rests, and when let go.
    val dimSlider = remember { SliderState(device.dimPercent.toFloat(), 0, 0f..100f) }
    val dimSend = rememberDebounced(send = onDim)
    LaunchedEffect(device.dimPercent) {
        // Follow Homey (or an undo) unless a change is waiting to be sent.
        if (dimSend.pending == null) dimSlider.value = device.dimPercent.toFloat()
    }

    val cardColors = CardDefaults.cardColors(containerColor = container, contentColor = content)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (groupLook != null) {
                    StackedIcon(look.icon, shape, iconBack, iconFront, groupLook.count)
                } else {
                    ShapeIcon(look.icon, shape, iconBack, iconFront)
                }
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        groupLook?.status ?: statusText(device, slider.value.roundToInt(), dimSlider.value.roundToInt()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.75f),
                    )
                    if (groupLook?.missing == true) {
                        Text(
                            "Some devices are missing",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                        )
                    }
                }
                if (lightColour != null) {
                    ColourButton(
                        lightColour,
                        onClick = { colourSheet = true },
                        modifier = Modifier.padding(horizontal = 4.dp),
                        label = "${device.name} colour",
                    )
                }
                IconButton(onClick = onStar) {
                    Icon(
                        if (starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = when {
                            groupLook != null && starred -> "Remove group from watch"
                            groupLook != null -> "Show group on watch"
                            starred -> "Remove from watch"
                            else -> "Show on watch"
                        },
                        tint = if (starred) colors.primary else LocalContentColor.current.copy(alpha = 0.6f),
                    )
                }
                if (device.kind == Kind.TOGGLE) {
                    Switch(
                        checked = device.isOn,
                        onCheckedChange = onToggle,
                        thumbContent = if (device.isOn) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                        } else null,
                        // A switch of its own to TalkBack: give it the card's name.
                        modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = device.name },
                    )
                }
            }
            when (device.kind) {
                Kind.POSITION -> Slider(
                    state = slider,
                    onValueChange = { slider.value = it },
                    onValueChangeFinished = { onPercent(slider.value.roundToInt()) },
                    modifier = Modifier.padding(start = 60.dp, end = 8.dp).semantics { contentDescription = "${device.name} position" },
                )
                Kind.UPDOWN -> UpDownButtons(device.value as? String, onState, Modifier.padding(start = 60.dp, end = 8.dp, top = 8.dp))
                Kind.TOGGLE -> if (device.dimmable) Slider(
                    state = dimSlider,
                    onValueChange = {
                        dimSlider.value = it
                        dimSend.offer(it.roundToInt())
                    },
                    onValueChangeFinished = { dimSend.flush() },
                    modifier = Modifier.padding(start = 60.dp, end = 8.dp).semantics { contentDescription = "${device.name} brightness" },
                )
                Kind.SENSOR -> {
                    val readings = sensorReadings(device)
                    if (readings.any { !it.minor }) SensorChips(readings, Modifier.padding(start = 60.dp, end = 8.dp, top = 8.dp))
                }
                Kind.THERMOSTAT -> Unit
            }
        }
    }

    if (colourSheet) {
        LightSheet(device, onLight, onDismiss = { colourSheet = false })
    }

    if (device.kind == Kind.TOGGLE) {
        Card(onClick = { onToggle(!device.isOn) }, shape = groupShape(index, count), colors = cardColors, modifier = modifier) { body() }
    } else {
        Card(shape = groupShape(index, count), colors = cardColors, modifier = modifier) { body() }
    }
}

/**
 * A group's icon: the type's shape with a second one peeking out behind it,
 * like a stack, and the number of devices in a small badge.
 */
@Composable
private fun StackedIcon(icon: ImageVector, shape: Shape, back: Color, front: Color, count: Int) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(52.dp).semantics(mergeDescendants = true) { contentDescription = "Group of $count" }) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(40.dp)
                .clip(shape)
                .background(back.copy(alpha = 0.45f)),
        )
        Box(Modifier.align(Alignment.BottomStart)) { ShapeIcon(icon, shape, back, front, size = 44.dp) }
        Badge(
            containerColor = colors.inverseSurface,
            contentColor = colors.inverseOnSurface,
            modifier = Modifier.align(Alignment.BottomEnd),
        ) { Text("$count") }
    }
}

/**
 * Open / Close as one connected pair, for blinds that only go up and down (no
 * position). No Stop: blinds like Aqara's run to the end on their own. The
 * direction it's moving in is filled.
 */
@Composable
private fun UpDownButtons(state: String?, onState: (String) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(
        Triple("up", "Open", Icons.Rounded.KeyboardArrowUp),
        Triple("down", "Close", Icons.Rounded.KeyboardArrowDown),
    )
    val current = state
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GroupGap)) {
        options.forEachIndexed { i, (value, label, icon) ->
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 20.dp else 6.dp,
                bottomStart = if (i == 0) 20.dp else 6.dp,
                topEnd = if (i == options.lastIndex) 20.dp else 6.dp,
                bottomEnd = if (i == options.lastIndex) 20.dp else 6.dp,
            )
            val inner: @Composable () -> Unit = {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(label, modifier = Modifier.padding(start = 4.dp))
            }
            val weight = Modifier.weight(1f)
            if (value == current) {
                Button(onClick = { onState(value) }, shape = shape, modifier = weight, contentPadding = PaddingValues(8.dp)) { inner() }
            } else {
                FilledTonalButton(onClick = { onState(value) }, shape = shape, modifier = weight, contentPadding = PaddingValues(8.dp)) { inner() }
            }
        }
    }
}

/** "On", "Off", or "On · 60%" for a dimmable light ([dim] is the brightness shown). */
internal fun statusText(device: HomeyDevice, position: Int = device.percent, dim: Int = device.dimPercent): String = when (device.kind) {
    Kind.TOGGLE -> when {
        device.capability == "onoff" -> when {
            !device.isOn -> "Off"
            device.dimmable -> "On · $dim%"
            else -> "On"
        }
        else -> if (device.isOn) "Closed" else "Open"
    }
    // The readings are on the card as chips; the line under the name keeps the small print.
    Kind.SENSOR -> sensorReadings(device).firstOrNull { it.minor }?.text
        ?: if (sensorReadings(device).isEmpty()) "No readings yet" else "Sensor"
    Kind.POSITION -> "$position% open"
    Kind.UPDOWN -> when (device.value) {
        // Homey keeps the last command, so say where the blind went, not "Opening" forever.
        "up" -> "Open"
        "down" -> "Closed"
        else -> "Open or close"
    }
    Kind.THERMOSTAT -> formatTemperature(device.climate?.target, device.climate?.step ?: 0.5)
}
