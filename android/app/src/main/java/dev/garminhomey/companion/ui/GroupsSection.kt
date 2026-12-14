package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.garminhomey.companion.BlindLook
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.Kind
import dev.garminhomey.companion.derivedGroupType
import dev.garminhomey.companion.groupFamily
import dev.garminhomey.companion.groupState
import dev.garminhomey.companion.groupableDevices
import dev.garminhomey.companion.selectableIds
import dev.garminhomey.companion.tickedFamily

/**
 * The group editor's state: which group is open, and its name and ticks not
 * saved yet. Held by the view model, so folding or unfolding the phone keeps
 * the editor open with what was typed.
 */
class GroupDraft {
    /** Null: closed; "" a new group; else the ID of the group being edited. */
    var editing by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf("")
    var ticked by mutableStateOf<List<String>>(emptyList())

    /** Opens the editor on [group], or on a new group when null. */
    fun open(group: DeviceGroup?) {
        editing = group?.id ?: ""
        name = group?.name.orEmpty()
        ticked = group?.memberIds.orEmpty()
    }

    fun close() {
        editing = null
        name = ""
        ticked = emptyList()
    }
}

/** The groups made in the app, the devices to make them from, and what to do on a change. */
data class GroupsSettings(
    val groups: List<DeviceGroup>,
    val devices: List<HomeyDevice>,
    val onSave: (DeviceGroup) -> Unit,
    val onDelete: (String) -> Unit,
    val draft: GroupDraft = GroupDraft(),
)

/** Whether a group can be made: some family has at least 2 devices. */
internal fun canMakeGroup(devices: List<HomeyDevice>): Boolean =
    groupableDevices(devices).groupBy { groupFamily(it) }.values.any { it.size >= 2 }

/** "Dimmer group · 3 devices". */
internal fun groupSubtitle(group: DeviceGroup): String {
    val kind = when (group.type) {
        GroupType.ONOFF -> "On/off group"
        GroupType.DIM -> "Dimmer group"
        GroupType.POSITION -> "Blinds group"
        GroupType.UPDOWN -> "Up/down blinds group"
    }
    val count = group.memberIds.size
    return "$kind · $count ${if (count == 1) "device" else "devices"}"
}

private data class TypeLook(val icon: ImageVector, val shape: Shape, val container: Color, val content: Color)

@Composable
private fun typeLook(type: GroupType): TypeLook {
    val c = MaterialTheme.colorScheme
    return when (type) {
        GroupType.ONOFF, GroupType.DIM ->
            TypeLook(Icons.Rounded.Lightbulb, MaterialShapes.Cookie9Sided.toShape(), c.tertiaryContainer, c.onTertiaryContainer)
        GroupType.POSITION ->
            TypeLook(blindIcon(BlindLook.HALF), MaterialShapes.Clover4Leaf.toShape(), c.primaryContainer, c.onPrimaryContainer)
        GroupType.UPDOWN ->
            TypeLook(blindIcon(BlindLook.HALF), MaterialShapes.Pill.toShape(), c.secondaryContainer, c.onSecondaryContainer)
    }
}

/** Settings' Groups section: a card per group (tap to edit), then "New group". */
@Composable
fun GroupsGroup(settings: GroupsSettings) {
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceBright)
    val draft = settings.draft
    val canMake = canMakeGroup(settings.devices)

    Group {
        if (settings.groups.isEmpty()) {
            Card(shape = groupShape(0, 1), colors = cardColors) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeIcon(Icons.Rounded.Info, MaterialShapes.Circle.toShape(), colors.surfaceContainerHighest, colors.onSurfaceVariant)
                    Text(
                        "Control several lights or blinds as one, here and on the watch.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(start = 16.dp),
                    )
                }
            }
        }
        settings.groups.forEachIndexed { index, group ->
            val look = typeLook(group.type)
            // Only say so once devices have loaded; before that, every group would look broken.
            val missing = settings.devices.isNotEmpty() && groupState(group, settings.devices).incomplete
            Card(
                onClick = { draft.open(group) },
                shape = groupShape(index, settings.groups.size),
                colors = cardColors,
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeIcon(look.icon, look.shape, look.container, look.content)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(group.name, style = MaterialTheme.typography.titleMedium)
                        Text(groupSubtitle(group), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        if (missing) {
                            Text("Some devices are missing", style = MaterialTheme.typography.bodySmall, color = colors.error)
                        }
                    }
                }
            }
        }
    }
    FilledTonalButton(
        onClick = { draft.open(null) },
        enabled = canMake,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Text("New group", modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
    }
    if (!canMake) {
        Text(
            if (groupableDevices(settings.devices).isEmpty()) "Groups are made from your devices. Connect to Homey first."
            else "A group needs 2 lights, plugs or switches, or 2 blinds of the same kind.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }

    draft.editing?.let { id ->
        val group = settings.groups.firstOrNull { it.id == id }
        GroupEditorDialog(
            draft = draft,
            initial = group,
            devices = settings.devices,
            onSave = {
                settings.onSave(it)
                draft.close()
            },
            onDelete = group?.let { g ->
                {
                    settings.onDelete(g.id)
                    draft.close()
                }
            },
            onDismiss = draft::close,
        )
    }
}

/** The editor, full screen. */
@Composable
fun GroupEditorDialog(
    draft: GroupDraft,
    initial: DeviceGroup?,
    devices: List<HomeyDevice>,
    onSave: (DeviceGroup) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GroupEditor(draft, initial, devices, onSave, onDelete, onDismiss)
    }
}

/**
 * Ticked members that loaded but can't be in this group: not groupable at all
 * (e.g. now a sensor), or of another family than the group's. Listed on their
 * own so they can be unticked.
 */
internal fun misfitMembers(tickedIds: List<String>, devices: List<HomeyDevice>): List<HomeyDevice> {
    val family = tickedFamily(tickedIds, devices)
    val byId = devices.associateBy { it.id }
    return tickedIds.mapNotNull { byId[it] }.filter { device ->
        val f = groupFamily(device)
        f == null || (family != null && f != family)
    }
}

/**
 * A group's name and its devices. There's no type to pick: the first device
 * ticked decides the kind of group, and devices of other kinds are greyed out
 * until everything is unticked again.
 */
@Composable
fun GroupEditor(
    draft: GroupDraft,
    initial: DeviceGroup?,
    devices: List<HomeyDevice>,
    onSave: (DeviceGroup) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var name by draft::name
    var ticked by draft::ticked
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val groupable = groupableDevices(devices)
    val selectable = selectableIds(ticked, groupable)
    val family = tickedFamily(ticked, groupable)
    val type = derivedGroupType(ticked, groupable) ?: initial?.type
    // Ticked but can't be in this group: listed apart, so they can be unticked.
    val misfits = misfitMembers(ticked, devices)
    val misfitIds = misfits.mapTo(HashSet()) { it.id }
    // Members that didn't load this time stay in the group.
    val notLoaded = ticked.count { id -> devices.none { it.id == id } }
    val canSave = name.isNotBlank() && ticked.size >= 2 && type != null

    fun save() {
        if (!canSave) return
        onSave(DeviceGroup(initial?.id ?: DeviceGroup.newId(), name.trim(), type, ticked))
    }

    Scaffold(
        containerColor = colors.surfaceContainer,
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "New group" else "Edit group") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                },
                actions = {
                    Button(onClick = ::save, enabled = canSave, modifier = Modifier.padding(end = 8.dp)) { Text("Save") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceContainer),
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
            modifier = Modifier.padding(padding).imePadding(),
        ) {
            item(key = "name") {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    placeholder = { Text("Downstairs lights") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item(key = "note") {
                val note = when {
                    family == null -> "Tick 2 or more devices. The first one you tick decides the kind of group."
                    else -> family.note + ". " + when (type) {
                        GroupType.DIM -> "They work as one dimmer."
                        GroupType.ONOFF -> "They switch on and off together."
                        GroupType.POSITION -> "They move to one position together."
                        GroupType.UPDOWN, null -> "They open and close together."
                    }
                }
                Text(
                    note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                if (notLoaded > 0) {
                    Text(
                        "Some devices are missing: $notLoaded didn't load. They stay in the group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            if (misfits.isNotEmpty()) {
                item(key = "misfits") { SectionTitle("Can't be in this group") }
                itemsIndexed(misfits, key = { _, it -> "misfit:" + it.id }) { index, device ->
                    PickRow(
                        device = device,
                        checked = true,
                        enabled = true,
                        index = index,
                        count = misfits.size,
                        onChange = { tick -> if (!tick) ticked = ticked - device.id },
                    )
                }
            }
            groupable.filterNot { it.id in misfitIds }.groupBy { it.zone }.forEach { (zone, roomDevices) ->
                item(key = "zone:$zone") { SectionTitle(zone.ifBlank { "Other" }) }
                itemsIndexed(roomDevices, key = { _, it -> it.id }) { index, device ->
                    val checked = device.id in ticked
                    PickRow(
                        device = device,
                        checked = checked,
                        enabled = device.id in selectable,
                        index = index,
                        count = roomDevices.size,
                        onChange = { tick -> ticked = if (tick) ticked + device.id else ticked - device.id },
                    )
                }
            }
            if (onDelete != null) {
                item(key = "delete") {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Text("Delete group", modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
                    }
                }
            }
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${initial?.name ?: "group"}?") },
            text = { Text("The devices stay. Send to watch afterwards to take the group off the watch too.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

/** What a device is, under its name in the editor. */
internal fun pickLabel(device: HomeyDevice): String = when {
    device.kind == Kind.POSITION -> "Blind with position"
    device.kind == Kind.UPDOWN -> "Up/down blind"
    device.kind == Kind.SENSOR -> "Sensor"
    device.kind == Kind.THERMOSTAT -> "Thermostat"
    !device.hasOnOff -> "Open/closed"
    device.dimmable -> "Dimmable"
    else -> "On/off"
}

@Composable
private fun PickRow(
    device: HomeyDevice,
    checked: Boolean,
    enabled: Boolean,
    index: Int,
    count: Int,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val name = device.name.lowercase()
    val (icon, shape) = when (device.kind) {
        Kind.POSITION -> blindIcon(BlindLook.HALF) to MaterialShapes.Clover4Leaf
        Kind.UPDOWN -> blindIcon(BlindLook.HALF) to MaterialShapes.Pill
        Kind.SENSOR, Kind.THERMOSTAT -> Icons.Rounded.Info to MaterialShapes.Circle
        else -> when {
            device.deviceClass == "light" || listOf("light", "lamp", "bulb", "led", "spot").any { it in name } -> Icons.Rounded.Lightbulb
            device.deviceClass == "socket" || listOf("plug", "socket", "outlet").any { it in name } -> Icons.Rounded.Power
            else -> Icons.Rounded.ToggleOn
        } to MaterialShapes.Cookie9Sided
    }
    Card(
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = if (checked) colors.secondaryContainer else colors.surfaceBright),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .alpha(if (enabled) 1f else 0.38f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeIcon(
                icon,
                shape.toShape(),
                if (checked) colors.secondary else colors.surfaceContainerHighest,
                if (checked) colors.onSecondary else colors.onSurfaceVariant,
                size = 40.dp,
            )
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(device.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pickLabel(device), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}
