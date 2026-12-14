package dev.garminhomey.companion.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.HomeyViewModel
import dev.garminhomey.companion.Kind
import dev.garminhomey.companion.LAYOUT_FOLDERS
import dev.garminhomey.companion.LAYOUT_HEADINGS
import dev.garminhomey.companion.LAYOUT_LIST
import dev.garminhomey.companion.StarredFlow
import dev.garminhomey.companion.blindLook
import dev.garminhomey.companion.BlindLook
import dev.garminhomey.companion.isFlowRef
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.orderedDeviceIds
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** What a row on the Sorting tab stands for. */
enum class SortKind(val label: String) { DEVICE("Device"), GROUP("Group"), FLOW("Flow") }

/** One row of the Sorting tab: a starred device, group or Flow. */
data class SortItem(
    /** Its ref in the watch order: a device ID, a group ID or "f:" and a Flow ID. */
    val ref: String,
    val name: String,
    val kind: SortKind,
    /** The device, if it has loaded; for its icon. */
    val device: HomeyDevice? = null,
    val group: DeviceGroup? = null,
    val advanced: Boolean = false,
)

/** A room on the Sorting tab and how many starred devices are in it. */
data class SortRoom(val name: String, val devices: Int)

/** The rows for [order], named from what's loaded (a device that hasn't loaded yet is "Starred device"). */
fun sortItems(order: List<String>, devices: List<HomeyDevice>, groups: List<DeviceGroup>, flows: List<StarredFlow>): List<SortItem> {
    val devicesById = devices.associateBy { it.id }
    val groupsById = groups.associateBy { it.id }
    return order.mapNotNull { ref ->
        when {
            isFlowRef(ref) -> {
                val flow = flows.firstOrNull { "f:" + it.id == ref } ?: return@mapNotNull null
                SortItem(ref, flow.name.ifBlank { "Flow" }, SortKind.FLOW, advanced = flow.advanced)
            }
            isGroupId(ref) -> {
                val group = groupsById[ref] ?: return@mapNotNull null
                SortItem(ref, group.name, SortKind.GROUP, group = group)
            }
            else -> {
                val device = devicesById[ref]
                SortItem(ref, device?.name ?: "Starred device", SortKind.DEVICE, device = device)
            }
        }
    }
}

/** The rooms in [roomOrder] with their number of starred devices. */
fun sortRooms(roomOrder: List<String>, order: List<String>, deviceRooms: Map<String, String>): List<SortRoom> {
    val devices = orderedDeviceIds(order)
    return roomOrder.map { room -> SortRoom(room, devices.count { deviceRooms[it] == room }) }
}

@Composable
fun SortingScreen(vm: HomeyViewModel, onControls: (() -> Unit)?) {
    val order = vm.watchOrder
    SortingContent(
        items = sortItems(order, vm.devices, vm.groups, vm.starredFlows),
        layout = vm.listLayout,
        onLayout = vm::pickListLayout,
        rooms = sortRooms(vm.roomOrder, order, vm.deviceRooms),
        onMoveItem = vm::moveWatchItem,
        onRemove = { item ->
            if (item.kind == SortKind.FLOW) vm.unstarFlow(item.ref.removePrefix("f:")) else vm.toggleFavourite(item.ref)
        },
        onMoveRoom = vm::moveRoom,
        onControls = onControls,
    )
}

private val LayoutChoices = listOf(
    LAYOUT_LIST to "One list",
    LAYOUT_HEADINGS to "Room headings",
    LAYOUT_FOLDERS to "Room folders",
)

/** The Sorting tab without the view model, so it can be previewed and tested. */
@Composable
fun SortingContent(
    items: List<SortItem>,
    layout: String,
    onLayout: (String) -> Unit,
    rooms: List<SortRoom>,
    onMoveItem: (from: String, to: String) -> Unit,
    onRemove: (SortItem) -> Unit,
    onMoveRoom: (from: String, to: String) -> Unit,
    /** Opens Controls, to star things. */
    onControls: (() -> Unit)?,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = MaterialTheme.colorScheme
    val byRoom = layout != LAYOUT_LIST
    val haptics = LocalHapticFeedback.current

    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = from.key as? String ?: return@rememberReorderableLazyListState
        val b = to.key as? String ?: return@rememberReorderableLazyListState
        // Items and rooms are separate lists: a drag over the other list moves nothing (and doesn't tick).
        when {
            a.startsWith(ITEM) && b.startsWith(ITEM) -> {
                onMoveItem(a.removePrefix(ITEM), b.removePrefix(ITEM))
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
            a.startsWith(ROOM) && b.startsWith(ROOM) -> {
                onMoveRoom(a.removePrefix(ROOM), b.removePrefix(ROOM))
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Sorting") },
                subtitle = { Text("Order of things on your watch") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfaceContainer,
                    scrolledContainerColor = colors.surfaceContainer,
                ),
                scrollBehavior = scroll,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = BottomBarSpace),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            item(key = "layout") { LayoutCard(layout, onLayout) }
            if (items.isEmpty()) {
                item(key = "empty") { SortingEmptyState(onControls) }
                return@LazyColumn
            }
            item(key = "itemsTitle") { SectionTitle(if (byRoom) "Flows, groups and devices" else "On your watch") }
            itemsIndexed(items, key = { _, it -> ITEM + it.ref }) { index, item ->
                ReorderableItem(reorder, key = ITEM + item.ref) { dragging ->
                    SortRow(
                        icon = { ItemIcon(item) },
                        title = item.name,
                        label = item.kind.label + if (item.advanced) " · Advanced" else "",
                        index = index,
                        count = items.size,
                        dragging = dragging,
                        onMove = { to -> items.getOrNull(to)?.let { onMoveItem(item.ref, it.ref) } },
                        onRemove = { onRemove(item) },
                        handle = Modifier.draggableHandle(
                            onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                        longPress = Modifier.longPressDraggableHandle(
                            onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                    )
                }
            }
            if (byRoom) {
                item(key = "roomsTitle") { SectionTitle("Rooms") }
                item(key = "roomsNote") {
                    Text(
                        "On the watch, Flows and groups come first, then these rooms. A device's place in the list " +
                            "above sets its place in its room. Devices with no room go under Other, at the end.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                    )
                }
                if (rooms.isEmpty()) {
                    item(key = "noRooms") {
                        Text(
                            "None of your starred devices has a room yet. Open Controls to load them. " +
                                "If this stays, your API key may need View zones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
                itemsIndexed(rooms, key = { _, it -> ROOM + it.name }) { index, room ->
                    ReorderableItem(reorder, key = ROOM + room.name) { dragging ->
                        SortRow(
                            icon = {
                                ShapeIcon(
                                    Icons.Rounded.MeetingRoom, MaterialShapes.Square.toShape(),
                                    colors.secondaryContainer, colors.onSecondaryContainer,
                                )
                            },
                            title = room.name,
                            label = if (room.devices == 1) "1 device" else "${room.devices} devices",
                            index = index,
                            count = rooms.size,
                            dragging = dragging,
                            onMove = { to -> rooms.getOrNull(to)?.let { onMoveRoom(room.name, it.name) } },
                            onRemove = null,
                            handle = Modifier.draggableHandle(
                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                            ),
                            longPress = Modifier.longPressDraggableHandle(
                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                            ),
                        )
                    }
                }
            }
            item(key = "footer") {
                Text(
                    "Drag the handle, or hold a row, to move it. Then tap the watch button to send the new order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
                )
            }
        }
    }
}

private const val ITEM = "item:"
private const val ROOM = "room:"

/** One list, room headings or room folders, with a line on each. */
@Composable
private fun LayoutCard(layout: String, onLayout: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column {
        SectionTitle("Layout")
        Card(
            shape = groupShape(0, 1),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceBright),
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    LayoutChoices.forEachIndexed { index, (mode, label) ->
                        ToggleButton(
                            checked = layout == mode,
                            onCheckedChange = { onLayout(mode) },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                LayoutChoices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            // Wider for longer names, so "Room headings" fits on a phone.
                            modifier = Modifier.weight(label.length.toFloat()).semantics { role = Role.RadioButton },
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LayoutHelp("One list", "everything in the order below.", layout == LAYOUT_LIST)
                    LayoutHelp("Room headings", "devices under a heading for each room.", layout == LAYOUT_HEADINGS)
                    LayoutHelp("Room folders", "one row per room; open it to see its devices.", layout == LAYOUT_FOLDERS)
                }
            }
        }
    }
}

@Composable
private fun LayoutHelp(name: String, text: String, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold))
            append(name)
            pop()
            append(": $text")
        },
        style = MaterialTheme.typography.bodyMedium,
        color = if (selected) colors.onSurface else colors.onSurfaceVariant,
    )
}

/**
 * A row that can be dragged: icon, title, a small label, a remove button
 * (when [onRemove] isn't null) and the drag handle. TalkBack gets "Move up"
 * and "Move down" actions ([onMove] with the new index).
 */
@Composable
private fun SortRow(
    icon: @Composable () -> Unit,
    title: String,
    label: String,
    index: Int,
    count: Int,
    dragging: Boolean,
    onMove: (Int) -> Unit,
    onRemove: (() -> Unit)?,
    handle: Modifier,
    longPress: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "drag elevation")
    val actions = buildList {
        if (index > 0) add(CustomAccessibilityAction("Move up") { onMove(index - 1); true })
        if (index < count - 1) add(CustomAccessibilityAction("Move down") { onMove(index + 1); true })
    }
    Card(
        // While dragged it's a card of its own, rounded all round.
        shape = if (dragging) groupShape(0, 1) else groupShape(index, count),
        colors = CardDefaults.cardColors(
            containerColor = if (dragging) colors.surfaceContainerHighest else colors.surfaceBright,
            contentColor = colors.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .then(longPress),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            // TalkBack offers custom actions only on the node it focuses: the
            // name and label (read as one) and the handle both carry them.
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 16.dp, end = 8.dp)
                    .semantics(mergeDescendants = true) { customActions = actions },
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove $title from watch", tint = colors.onSurfaceVariant)
                }
            }
            Box(
                handle.size(48.dp).semantics {
                    contentDescription = "Drag to move $title"
                    customActions = actions
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

/** A small icon for a row: like Controls for devices, stacked for groups, a bolt or tree for Flows. */
@Composable
private fun ItemIcon(item: SortItem) {
    val c = MaterialTheme.colorScheme
    when (item.kind) {
        SortKind.FLOW -> if (item.advanced) {
            ShapeIcon(Icons.Rounded.AccountTree, MaterialShapes.Flower.toShape(), c.tertiaryContainer, c.onTertiaryContainer)
        } else {
            ShapeIcon(Icons.Rounded.Bolt, MaterialShapes.Cookie9Sided.toShape(), c.secondaryContainer, c.onSecondaryContainer)
        }
        SortKind.GROUP -> {
            val icon = when (item.group?.type) {
                GroupType.POSITION, GroupType.UPDOWN -> blindIcon(BlindLook.HALF)
                null -> Icons.Rounded.Workspaces
                else -> Icons.Rounded.Lightbulb
            }
            ShapeIcon(icon, MaterialShapes.Clover4Leaf.toShape(), c.primaryContainer, c.onPrimaryContainer)
        }
        SortKind.DEVICE -> ShapeIcon(deviceIcon(item.device), MaterialShapes.Circle.toShape(), c.surfaceContainerHighest, c.onSurfaceVariant)
    }
}

private fun deviceIcon(device: HomeyDevice?): ImageVector {
    device ?: return Icons.Rounded.Star
    val name = device.name.lowercase()
    return when (device.kind) {
        Kind.TOGGLE -> if (device.capability == "onoff") {
            when {
                listOf("light", "lamp", "bulb", "led", "spot").any { it in name } || device.deviceClass == "light" -> Icons.Rounded.Lightbulb
                listOf("plug", "socket", "outlet", "machine", "heater", "fan").any { it in name } || device.deviceClass == "socket" -> Icons.Rounded.Power
                else -> Icons.Rounded.ToggleOn
            }
        } else blindIcon(blindLook(device) ?: BlindLook.HALF)
        Kind.POSITION, Kind.UPDOWN -> blindIcon(blindLook(device) ?: BlindLook.HALF)
        Kind.THERMOSTAT -> Icons.Rounded.Thermostat
        Kind.SENSOR -> sensorIcon(device)
    }
}

@Composable
private fun SortingEmptyState(onControls: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ShapeIcon(
            Icons.Rounded.Star,
            MaterialShapes.SoftBurst.toShape(),
            container = colors.tertiaryContainer,
            content = colors.onTertiaryContainer,
            size = 96.dp,
        )
        Text("Nothing starred yet", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Star devices on Controls (and groups or Flows), and they show up here to put in order.",
            textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant,
        )
        if (onControls != null) {
            Button(onClick = onControls, modifier = Modifier.padding(top = 8.dp)) { Text("Open Controls") }
        }
    }
}
