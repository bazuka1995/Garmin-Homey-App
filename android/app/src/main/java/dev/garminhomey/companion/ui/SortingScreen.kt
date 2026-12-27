package dev.garminhomey.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.BlindLook
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.HomeyViewModel
import dev.garminhomey.companion.Kind
import dev.garminhomey.companion.LAYOUT_FOLDERS
import dev.garminhomey.companion.LAYOUT_LIST
import dev.garminhomey.companion.StarredFlow
import dev.garminhomey.companion.blindLook
import dev.garminhomey.companion.isFlowRef
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.roomOf
import dev.garminhomey.companion.watchRoomName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableColumn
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
    /** Homey no longer lists this device: it was removed there, but is still starred here. */
    val gone: Boolean = false,
) {
    /** The line under its name. */
    val label: String get() = if (gone) "Not in Homey any more" else kind.label + if (advanced) " · Advanced" else ""
}

/**
 * A room on the Sorting tab with its starred devices in their order. [other]
 * is the last one, for devices in no room: it stays at the end (the watch's
 * "Other").
 */
data class SortRoom(val name: String, val devices: List<SortItem>, val other: Boolean = false) {
    /** Its key in the list; unique, and never the same as an item's. */
    val key: String get() = if (other) OTHER_KEY else ROOM + name

    /** As the watch shows it. */
    val label: String get() = if (other) "Other" else watchRoomName(name)
}

/**
 * The rows for [order], named from what's loaded (a device that hasn't loaded
 * yet is "Starred device"). [existing] is every device ID Homey lists, or null
 * while that isn't known.
 */
fun sortItems(
    order: List<String>, devices: List<HomeyDevice>, groups: List<DeviceGroup>, flows: List<StarredFlow>, existing: Set<String>? = null,
): List<SortItem> {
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
                SortItem(ref, device?.name ?: "Starred device", SortKind.DEVICE, device = device, gone = device == null && existing != null && ref !in existing)
            }
        }
    }
}

/**
 * The rooms in [roomOrder], each with its devices from [items] in item order,
 * and last "Other" for devices with no room (when there are any). This is
 * what the watch gets in room layouts (see watchLayout).
 */
fun sortRooms(roomOrder: List<String>, items: List<SortItem>, deviceRooms: Map<String, String>): List<SortRoom> {
    val devices = items.filter { it.kind == SortKind.DEVICE }
    val rooms = roomOrder.map { room -> SortRoom(room, devices.filter { roomOf(it.ref, deviceRooms) == room }) }
        .filter { it.devices.isNotEmpty() }
    val placed = rooms.mapTo(HashSet()) { it.name }
    val other = devices.filter { roomOf(it.ref, deviceRooms).let { room -> room.isEmpty() || room !in placed } }
    return if (other.isEmpty()) rooms else rooms + SortRoom("", other, other = true)
}

/** The Flows and groups, which room layouts put above the rooms. */
fun topItems(items: List<SortItem>): List<SortItem> = items.filter { it.kind != SortKind.DEVICE }

/**
 * Whether a drag from the row with key [from] may move it to [to]: only
 * within one section (the one list, the Flows and groups at the top, or the
 * rooms). Headers, notes and "Other" have no section and never move.
 */
fun sameSection(from: Any?, to: Any?): Boolean {
    val a = sectionOf(from) ?: return false
    return a == sectionOf(to)
}

private fun sectionOf(key: Any?): String? {
    val k = key as? String ?: return null
    return listOf(ITEM, TOP, ROOM).firstOrNull { k.startsWith(it) }
}

/** What the Sorting tab can do. */
class SortingActions(
    val onLayout: (String) -> Unit = {},
    /** A drag in one list. */
    val onMoveItem: (from: String, to: String) -> Unit = { _, _ -> },
    /** A drag among the Flows and groups above the rooms. */
    val onMoveTop: (from: String, to: String) -> Unit = { _, _ -> },
    /** A drag inside one room (or "Other"). */
    val onMoveInRoom: (from: String, to: String) -> Unit = { _, _ -> },
    val onMoveRoom: (from: String, to: String) -> Unit = { _, _ -> },
    /** Takes it off the watch (unstars it). */
    val onRemove: (SortItem) -> Unit = {},
    val onSortAZ: () -> Unit = {},
    val onUndoSort: () -> Unit = {},
)

@Composable
fun SortingScreen(vm: HomeyViewModel, onControls: (() -> Unit)?) {
    val sorting = vm.sorting
    val items = sortItems(sorting.order, vm.devices, vm.groups, vm.starredFlows, existing = vm.homeyIds)
    SortingContent(
        items = items,
        layout = sorting.layout,
        rooms = sortRooms(sorting.roomOrder, items, vm.deviceRooms),
        actions = SortingActions(
            onLayout = sorting::pickLayout,
            onMoveItem = sorting::moveItem,
            onMoveTop = sorting::moveTop,
            onMoveInRoom = sorting::moveInRoom,
            onMoveRoom = sorting::moveRoom,
            onRemove = { item ->
                if (item.kind == SortKind.FLOW) vm.unstarFlow(item.ref.removePrefix("f:")) else vm.toggleFavourite(item.ref)
            },
            onSortAZ = vm::sortWatchAZ,
            onUndoSort = sorting::undoSort,
        ),
        onControls = onControls,
    )
}

private val LayoutChoices = listOf(
    LAYOUT_LIST to "One list",
    LAYOUT_FOLDERS to "By room",
)

/** What each layout looks like on the watch, in words. */
private val LayoutHelpTexts = listOf(
    LAYOUT_LIST to "Everything in one scrolling list, in the order you set below.",
    LAYOUT_FOLDERS to "Group devices by room. Tap a room to see its devices.",
)

/** The Sorting tab without the view model, so it can be previewed and tested. */
@Composable
fun SortingContent(
    /** Everything starred, in watch order. */
    items: List<SortItem>,
    layout: String,
    /** The rooms for room layouts (see [sortRooms]). */
    rooms: List<SortRoom>,
    actions: SortingActions,
    /** Opens Controls, to star things. */
    onControls: (() -> Unit)?,
    /** Rooms shown open at first, by key (for screenshots). */
    openRooms: Set<String> = emptySet(),
    listState: LazyListState = rememberLazyListState(),
) {
    val colors = MaterialTheme.colorScheme
    val byRoom = layout != LAYOUT_LIST
    val haptics = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(openRooms.toList()) }

    // Autoscroll while dragging starts at the edges of what can be seen: above
    // the floating pill, not under it.
    val reorder = rememberReorderableLazyListState(
        listState,
        scrollThresholdPadding = PaddingValues(bottom = BottomBarSpace),
    ) { from, to ->
        // Rows move only within their own section; a drag over another section moves nothing (and doesn't tick).
        if (!sameSection(from.key, to.key)) return@rememberReorderableLazyListState
        val a = from.key as String
        val b = to.key as String
        when {
            a.startsWith(ITEM) -> actions.onMoveItem(a.removePrefix(ITEM), b.removePrefix(ITEM))
            a.startsWith(TOP) -> actions.onMoveTop(a.removePrefix(TOP), b.removePrefix(TOP))
            else -> actions.onMoveRoom(a.removePrefix(ROOM), b.removePrefix(ROOM))
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    // While a room opens or closes, the rows below follow it frame by frame
    // instead of each chasing its new place with its own spring (which jitters).
    var resizing by remember { mutableIntStateOf(0) }
    val placement: FiniteAnimationSpec<IntOffset>? =
        if (resizing > 0) null else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold)
    val toggleRoom = { key: String ->
        open = if (key in open) open - key else open + key
        scope.launch {
            resizing++
            delay(RoomResizeMillis)
            resizing--
        }
        Unit
    }

    val sortAZ = {
        actions.onSortAZ()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar("Sorted A–Z", actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) actions.onUndoSort()
        }
        Unit
    }

    // No collapsing title bar here: the title is the list's first row and
    // scrolls away with it. A bar that grows or shrinks (or snaps after a
    // fling) moves the whole list, and a row held for dragging with it.
    Scaffold(
        containerColor = colors.surfaceContainer,
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = BottomBarSpace - 24.dp)) },
    ) { padding ->
        val fade = colors.surfaceContainer
        LazyColumn(
            state = listState,
            // Room to scroll the last row and the hint above the floating pill and watch button.
            contentPadding = PaddingValues(bottom = BottomBarSpace),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                // Rows fade out at the top instead of being cut off.
                .drawWithContent {
                    drawContent()
                    if (listState.canScrollBackward) {
                        val h = TopFade.toPx()
                        drawRect(Brush.verticalGradient(listOf(fade, fade.copy(alpha = 0f)), endY = h), size = Size(size.width, h))
                    }
                },
        ) {
            // The title and layout card come first and are never dragged, so a
            // dragged row is never the list's first item (which LazyColumn
            // keeps in place, jumping the rest).
            item(key = "header", contentType = "header") { SortingHeader() }
            item(key = "layout", contentType = "layout") { LayoutCard(layout, actions.onLayout) }
            if (items.isEmpty()) {
                item(key = "empty") { SortingEmptyState(onControls) }
                return@LazyColumn
            }
            item(key = "listTitle", contentType = "title") {
                ListTitle(
                    if (byRoom) "Top of the list" else "On your watch",
                    canSort = items.size > 1,
                    onSortAZ = sortAZ,
                    modifier = Modifier.animateItem(),
                )
            }
            val listed = if (byRoom) topItems(items) else items
            val prefix = if (byRoom) TOP else ITEM
            val moveListed = if (byRoom) actions.onMoveTop else actions.onMoveItem
            if (byRoom && listed.any { it.kind == SortKind.FLOW }) {
                item(key = "flowsNote", contentType = "note") {
                    Note("On the watch, your Flows sit together in one Flows row, in this order.", Modifier.animateItem())
                }
            }
            if (byRoom && listed.isEmpty()) {
                item(key = "topEmpty", contentType = "note") {
                    Note(
                        "No starred Flows or groups. Star them on Flows or Controls and they show here, above the rooms.",
                        Modifier.animateItem(),
                    )
                }
            }
            itemsIndexed(listed, key = { _, it -> prefix + it.ref }, contentType = { _, _ -> "row" }) { index, item ->
                ReorderableItem(reorder, key = prefix + item.ref) { dragging ->
                    SortRow(
                        icon = { ItemIcon(item) },
                        title = item.name,
                        label = item.label,
                        index = index,
                        count = listed.size,
                        dragging = dragging,
                        onMove = { to -> listed.getOrNull(to)?.let { moveListed(item.ref, it.ref) } },
                        onRemove = { actions.onRemove(item) },
                        handle = Modifier.draggableHandle(
                            onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                            onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                        ),
                    )
                }
            }
            if (byRoom) {
                item(key = "roomsTitle", contentType = "title") {
                    SectionTitle("Rooms", Modifier.animateItem().semantics { heading() })
                }
                item(key = "roomsNote", contentType = "note") {
                    Note(
                        if (rooms.any { !it.other }) {
                            "Drag a room by its handle to move it with its devices. Tap a room to see its devices and put them in order."
                        } else {
                            "None of your starred devices has a room yet. Open Controls to load them. " +
                                "If this stays, your API key may need View zones."
                        },
                        Modifier.animateItem(),
                    )
                }
                val movable = rooms.filter { !it.other }
                itemsIndexed(rooms, key = { _, it -> it.key }, contentType = { _, _ -> "room" }) { index, room ->
                    val expanded = room.key in open
                    val toggle = { toggleRoom(room.key) }
                    if (room.other) {
                        // Fixed at the end, like on the watch: no handle.
                        RoomCard(
                            room, index, rooms.size, dragging = false, expanded = expanded, onToggle = toggle,
                            onMoveRoom = null, handle = null, actions = actions, haptics = haptics,
                            modifier = Modifier.animateItem(placementSpec = placement),
                        )
                    } else {
                        ReorderableItem(reorder, key = room.key, animateItemModifier = Modifier.animateItem(placementSpec = placement)) { dragging ->
                            val at = movable.indexOf(room)
                            RoomCard(
                                room, index, rooms.size, dragging = dragging, expanded = expanded, onToggle = toggle,
                                onMoveRoom = { to ->
                                    // TalkBack's Move up/down, among the rooms that move.
                                    movable.getOrNull(at + to)?.let { actions.onMoveRoom(room.name, it.name) }
                                },
                                handle = Modifier.draggableHandle(
                                    onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                    onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                                ),
                                actions = actions,
                                haptics = haptics,
                                canMoveUp = at > 0,
                                canMoveDown = at < movable.size - 1,
                            )
                        }
                    }
                }
            }
            item(key = "footer", contentType = "note") {
                Text(
                    if (byRoom) {
                        "Devices with no room in Homey go under Other, at the end. Tap the watch button to send the new order."
                    } else {
                        "Drag the handle on the right of a row to move it. Then tap the watch button to send the new order."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.animateItem(placementSpec = placement).fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
                )
            }
        }
    }
}

private const val ITEM = "item:"
private const val TOP = "top:"
private const val ROOM = "room:"
private const val OTHER_KEY = "other"

/** How far rows fade out at the top. */
private val TopFade = 20.dp

/** How a room opens and closes; rows below follow without their own spring for [RoomResizeMillis]. */
private val RoomResize = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntSize.VisibilityThreshold)
private const val RoomResizeMillis = 500L

/** The tab title, as big as the other tabs' titles before they collapse, but part of the list. */
@Composable
private fun SortingHeader() {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = SortingHeaderTop, bottom = 4.dp)) {
        Text("Sorting", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
        Text("Order of things on your watch", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val SortingHeaderTop = 64.dp

/**
 * A section title with a small "Sort A–Z" icon button at its right, centred on
 * the title's line. The paddings keep the same height and text position as a
 * plain [SectionTitle] (20 dp above, 8 dp below a 20 dp line).
 */
@Composable
private fun ListTitle(text: String, canSort: Boolean, onSortAZ: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        FilledTonalIconButton(
            onClick = onSortAZ,
            enabled = canSort,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(Icons.Rounded.SortByAlpha, contentDescription = "Sort A to Z", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
}

/** One list or by room, with a line on each. */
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
                            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LayoutHelpTexts.forEach { (mode, text) ->
                        LayoutHelp(LayoutChoices.first { it.first == mode }.second, text, layout == mode)
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutHelp(name: String, text: String, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (selected) colors.primary else colors.onSurfaceVariant)) {
                append(name)
            }
            append(": $text")
        },
        style = MaterialTheme.typography.bodyMedium,
        color = if (selected) colors.onSurface else colors.onSurfaceVariant,
    )
}

/**
 * Corners for row [index] of [count] in a group, eased rather than switched
 * when a drag changes which row is first or last. A dragged row is rounded
 * all round.
 */
@Composable
private fun animatedGroupShape(index: Int, count: Int, dragging: Boolean, outer: Dp = 24.dp, inner: Dp = 6.dp): Shape {
    val top by animateDpAsState(if (dragging || index == 0) outer else inner, label = "top corners")
    val bottom by animateDpAsState(if (dragging || index == count - 1) outer else inner, label = "bottom corners")
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** TalkBack's "Move up" and "Move down" for a row ([onMove] with -1 or +1 places). */
private fun moveActions(canUp: Boolean, canDown: Boolean, onMove: (Int) -> Unit) = buildList {
    if (canUp) add(CustomAccessibilityAction("Move up") { onMove(-1); true })
    if (canDown) add(CustomAccessibilityAction("Move down") { onMove(1); true })
}

/**
 * A row that can be dragged by its handle: icon, title, a small label, a
 * remove button (when [onRemove] isn't null) and the handle. TalkBack gets
 * "Move up" and "Move down" ([onMove] with the new index). [inRoom] rows sit
 * inside a room card.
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
    inRoom: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "drag elevation")
    val actions = moveActions(index > 0, index < count - 1) { onMove(index + it) }
    Card(
        shape = if (inRoom) animatedGroupShape(index, count, dragging, outer = 16.dp, inner = 4.dp) else animatedGroupShape(index, count, dragging),
        colors = CardDefaults.cardColors(
            containerColor = when {
                dragging -> colors.surfaceContainerHighest
                inRoom -> colors.surfaceContainerLow
                else -> colors.surfaceBright
            },
            contentColor = colors.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        modifier = Modifier.padding(horizontal = if (inRoom) 8.dp else 16.dp),
    ) {
        Row(
            Modifier.padding(start = if (inRoom) 12.dp else 16.dp, end = 4.dp, top = if (inRoom) 6.dp else 10.dp, bottom = if (inRoom) 6.dp else 10.dp),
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
            DragHandle(title, actions, handle)
        }
    }
}

@Composable
private fun DragHandle(title: String, actions: List<CustomAccessibilityAction>, handle: Modifier) {
    Box(
        handle.size(48.dp).semantics {
            contentDescription = "Drag to move $title"
            customActions = actions
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A room: its name and number of devices, and when open its devices, which
 * can be dragged into order inside the room. The whole card moves when the
 * room is dragged by [handle] (none for "Other", which stays last).
 */
@Composable
private fun RoomCard(
    room: SortRoom,
    index: Int,
    count: Int,
    dragging: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onMoveRoom: ((Int) -> Unit)?,
    handle: Modifier?,
    actions: SortingActions,
    haptics: HapticFeedback,
    modifier: Modifier = Modifier,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "drag elevation")
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    val moves = if (onMoveRoom != null) moveActions(canMoveUp, canMoveDown, onMoveRoom) else emptyList()
    val devices = room.devices.size
    Card(
        shape = animatedGroupShape(index, count, dragging),
        colors = CardDefaults.cardColors(
            containerColor = if (dragging) colors.surfaceContainerHighest else colors.surfaceBright,
            contentColor = colors.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        modifier = modifier.padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = if (expanded) "Hide devices" else "Show devices", onClick = onToggle)
                    .semantics {
                        stateDescription = if (expanded) "Open" else "Closed"
                        customActions = moves
                    }
                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShapeIcon(
                    if (room.other) Icons.Rounded.MoreHoriz else Icons.Rounded.MeetingRoom,
                    MaterialShapes.Square.toShape(),
                    colors.secondaryContainer, colors.onSecondaryContainer,
                )
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text(room.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (devices == 1) "1 device" else "$devices devices") + if (room.other) " with no room" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.primary,
                    )
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.padding(end = if (handle == null) 16.dp else 0.dp).rotate(turn),
                )
            }
            if (handle != null) {
                DragHandle(room.label, moves, handle.padding(end = 4.dp))
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(RoomResize, expandFrom = Alignment.Top) + fadeIn(tween(200, delayMillis = 60)),
            exit = shrinkVertically(RoomResize, shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
        ) {
            RoomDevices(room, actions, haptics)
        }
    }
}

/** A room's devices, dragged into order inside the room only. */
@Composable
private fun RoomDevices(room: SortRoom, actions: SortingActions, haptics: HapticFeedback) {
    val list = room.devices
    ReorderableColumn(
        list = list,
        onSettle = { from, to ->
            val a = list.getOrNull(from)
            val b = list.getOrNull(to)
            if (a != null && b != null) actions.onMoveInRoom(a.ref, b.ref)
        },
        onMove = { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) },
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        modifier = Modifier.padding(bottom = 8.dp),
    ) { index, item, dragging ->
        key(item.ref) {
            ReorderableItem {
                SortRow(
                    icon = { ItemIcon(item) },
                    title = item.name,
                    label = item.label,
                    index = index,
                    count = list.size,
                    dragging = dragging,
                    onMove = { to -> list.getOrNull(to)?.let { actions.onMoveInRoom(item.ref, it.ref) } },
                    onRemove = { actions.onRemove(item) },
                    handle = Modifier.draggableHandle(
                        onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                        onDragStopped = { haptics.performHapticFeedback(HapticFeedbackType.GestureEnd) },
                    ),
                    inRoom = true,
                )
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
