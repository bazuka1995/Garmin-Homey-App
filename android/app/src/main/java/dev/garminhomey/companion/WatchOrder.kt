package dev.garminhomey.companion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A starred Flow's ref in the watch order: "f:" and its ID (the watch's ListPlan reads the same). */
const val FLOW_REF_PREFIX = "f:"

fun flowRef(flowId: String): String = FLOW_REF_PREFIX + flowId

fun isFlowRef(ref: String): Boolean = ref.startsWith(FLOW_REF_PREFIX)

/**
 * Everything that is sent to the watch, in starred order: starred devices and
 * groups (a group ID whose group is gone is left out), then starred Flows.
 * Also the order for someone who never sorted.
 */
fun watchRefs(favourites: List<String>, groups: List<DeviceGroup>, flows: List<StarredFlow>): List<String> {
    val groupIds = groups.mapTo(HashSet()) { it.id }
    return (favourites.filter { !isGroupId(it) || it in groupIds } + flows.map { flowRef(it.id) }).distinct()
}

/**
 * The saved order brought up to date with [current]: refs no longer there are
 * dropped, new ones go at the end. With nothing saved, [current] as it is.
 */
fun reconcileOrder(saved: List<String>?, current: List<String>): List<String> {
    if (saved == null) return current.distinct()
    val now = current.toSet()
    val kept = saved.filter { it in now }.distinct()
    val keptSet = kept.toSet()
    return kept + current.filter { it !in keptSet }.distinct()
}

/** Moves [from] to where [to] is, as a drag does; unchanged if either isn't in the list. */
fun moveRef(list: List<String>, from: String, to: String): List<String> {
    val i = list.indexOf(from)
    val j = list.indexOf(to)
    if (i < 0 || j < 0 || i == j) return list
    return list.toMutableList().apply { add(j, removeAt(i)) }
}

/** The starred devices in [order] (no groups or Flows). */
fun orderedDeviceIds(order: List<String>): List<String> = order.filter { !isGroupId(it) && !isFlowRef(it) }

/** Rooms that have starred devices, in the order their first device comes in [order]. */
fun roomsInOrder(order: List<String>, deviceRooms: Map<String, String>): List<String> =
    orderedDeviceIds(order).mapNotNull { deviceRooms[it]?.takeIf { room -> room.isNotBlank() } }.distinct()

/**
 * The watch's "layout": the mode and, for headings or folders, each room in
 * the picked room order with its starred devices in item order. Devices with
 * no known room are left out (the watch puts them under "Other").
 */
fun watchLayout(mode: String, order: List<String>, savedRooms: List<String>?, deviceRooms: Map<String, String>): HashMap<String, Any> {
    val safeMode = mode.takeIf { it in LAYOUT_CHOICES } ?: LAYOUT_LIST
    val rooms = ArrayList<Any>()
    if (safeMode != LAYOUT_LIST) {
        val devices = orderedDeviceIds(order)
        reconcileOrder(savedRooms, roomsInOrder(order, deviceRooms)).forEach { room ->
            rooms.add(arrayListOf<Any>(watchRoomName(room), ArrayList(devices.filter { deviceRooms[it] == room })))
        }
    }
    return hashMapOf("mode" to safeMode, "rooms" to rooms)
}

/** The watch's own room for devices in no room (ListPlan.OTHER). */
private const val WATCH_OTHER = "Other"

/** A Homey room called "Other" is renamed, so the watch doesn't show it twice with its own Other. */
fun watchRoomName(room: String): String = if (room == WATCH_OTHER) "Other room" else room

/**
 * The rooms of the starred devices among [devices], keeping saved rooms of
 * devices that didn't load. When the rooms didn't load ([zonesLoaded] false,
 * every zone is then ""), the saved rooms are all kept.
 */
fun updatedDeviceRooms(
    saved: Map<String, String>,
    favourites: List<String>,
    devices: List<HomeyDevice>,
    zonesLoaded: Boolean = true,
): Map<String, String> {
    val starred = favourites.filterNot { isGroupId(it) }.toSet()
    val loaded = if (zonesLoaded) devices.filter { it.id in starred }.associate { it.id to it.zone } else emptyMap()
    return starred.mapNotNull { id ->
        val room = if (id in loaded) loaded[id] else saved[id]
        room?.takeIf { it.isNotBlank() }?.let { id to it }
    }.toMap()
}

/** A Flow or a group: in room layouts these come first on the watch, above the rooms. */
fun isTopRef(ref: String): Boolean = isFlowRef(ref) || isGroupId(ref)

/** A starred device's room, or "" for none (the watch's "Other"). */
fun roomOf(deviceId: String, deviceRooms: Map<String, String>): String = deviceRooms[deviceId]?.takeIf { it.isNotBlank() } ?: ""

/**
 * A drag inside one section: [from] moves to where [to] is among the refs
 * [inSection] picks, and every other ref keeps its place (the section's refs
 * only swap places with each other). Unchanged unless both are in the section.
 */
fun moveInSection(order: List<String>, from: String, to: String, inSection: (String) -> Boolean): List<String> {
    if (from == to || from !in order || to !in order || !inSection(from) || !inSection(to)) return order
    val slots = order.indices.filter { inSection(order[it]) }
    val moved = moveRef(slots.map { order[it] }, from, to)
    return order.toMutableList().apply { slots.forEachIndexed { i, slot -> this[slot] = moved[i] } }
}

/** A drag among the Flows and groups at the top of a room layout. */
fun moveTopRef(order: List<String>, from: String, to: String): List<String> = moveInSection(order, from, to, ::isTopRef)

/**
 * A drag inside one room (or among the devices with no room): the room's
 * devices swap places in [order], which is what sets their order in the
 * watch's "rooms". Devices in different rooms don't move.
 */
fun moveInRoom(order: List<String>, from: String, to: String, deviceRooms: Map<String, String>): List<String> {
    if (isTopRef(from) || isTopRef(to)) return order
    val room = roomOf(from, deviceRooms)
    if (roomOf(to, deviceRooms) != room) return order
    return moveInSection(order, from, to) { !isTopRef(it) && roomOf(it, deviceRooms) == room }
}

/** The refs of [inSection] sorted by [comparator], each section ref taking a place the section already had. */
fun sortInSection(order: List<String>, comparator: Comparator<String>, inSection: (String) -> Boolean): List<String> {
    val slots = order.indices.filter { inSection(order[it]) }
    val sorted = slots.map { order[it] }.sortedWith(comparator)
    return order.toMutableList().apply { slots.forEachIndexed { i, slot -> this[slot] = sorted[i] } }
}

/**
 * Compares names as people expect: case doesn't matter and numbers count as
 * numbers, so "Lamp 2" comes before "Lamp 10".
 */
val NaturalOrder: Comparator<String> = Comparator { a, b ->
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            val si = i
            val sj = j
            while (i < a.length && a[i].isDigit()) i++
            while (j < b.length && b[j].isDigit()) j++
            val na = a.substring(si, i).trimStart('0')
            val nb = b.substring(sj, j).trimStart('0')
            if (na.length != nb.length) return@Comparator na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return@Comparator c
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return@Comparator c
            i++
            j++
        }
    }
    val rest = (a.length - i) - (b.length - j)
    if (rest != 0) rest else a.compareTo(b)
}

/** The item order and room order after "Sort A–Z". */
data class SortedOrders(val order: List<String>, val rooms: List<String>)

/**
 * "Sort A–Z" for what the layout shows: one list sorts every item by name;
 * room layouts sort the Flows and groups at the top, the rooms, and the
 * devices inside each room (each keeping the places its section had, so the
 * other orders stay as they were).
 */
fun sortedAZ(
    mode: String,
    order: List<String>,
    roomOrder: List<String>,
    deviceRooms: Map<String, String>,
    name: (String) -> String,
): SortedOrders {
    val byName = Comparator<String> { a, b -> NaturalOrder.compare(name(a), name(b)) }
    if (mode !in LAYOUT_CHOICES || mode == LAYOUT_LIST) return SortedOrders(order.sortedWith(byName), roomOrder)
    var sorted = sortInSection(order, byName, ::isTopRef)
    val rooms = order.filterNot(::isTopRef).map { roomOf(it, deviceRooms) }.distinct()
    rooms.forEach { room -> sorted = sortInSection(sorted, byName) { !isTopRef(it) && roomOf(it, deviceRooms) == room } }
    return SortedOrders(sorted, roomOrder.sortedWith(NaturalOrder))
}

/**
 * The Sorting tab's saved state: the item order, the room order and the
 * layout, with every change saved in [settings] at once. [refs] gives what is
 * on the watch now (starred devices, groups and Flows) and [deviceRooms] the
 * room of each starred device; both are read each time, so new stars come in
 * at the end and unstarred ones drop out.
 */
class WatchSorting(
    private val settings: Settings,
    private val refs: () -> List<String>,
    private val deviceRooms: () -> Map<String, String>,
) {
    /** The order as saved; null until first saved (see [reconcileOrder]). */
    private var savedOrder by mutableStateOf(settings.watchOrder)
    private var savedRooms by mutableStateOf(settings.roomOrder)

    /** One list, room headings or room folders. */
    var layout by mutableStateOf(settings.listLayout)
        private set

    /** Everything on the watch, in the order picked. */
    val order: List<String>
        get() = reconcileOrder(savedOrder, refs())

    /** Rooms with starred devices, in the order picked. */
    val roomOrder: List<String>
        get() = reconcileOrder(savedRooms, roomsInOrder(order, deviceRooms()))

    /** What "Undo" after "Sort A–Z" goes back to; null when there's nothing to undo. */
    var undo: SortedOrders? by mutableStateOf(null)
        private set

    /** Saves the order with new stars added at the end and unstarred ones dropped. */
    fun sync() {
        val now = order
        if (now != savedOrder) saveOrder(now)
    }

    fun pickLayout(mode: String) {
        if (mode !in LAYOUT_CHOICES) return
        layout = mode
        settings.listLayout = mode
    }

    /** A drag in one list: [from] moves to where [to] was. */
    fun moveItem(from: String, to: String) = moved { saveOrder(moveRef(order, from, to)) }

    /** A drag among the Flows and groups above the rooms. */
    fun moveTop(from: String, to: String) = moved { saveOrder(moveTopRef(order, from, to)) }

    /** A drag inside one room (or among the devices with no room). */
    fun moveInRoom(from: String, to: String) = moved { saveOrder(dev.garminhomey.companion.moveInRoom(order, from, to, deviceRooms())) }

    fun moveRoom(from: String, to: String) = moved { saveRooms(moveRef(roomOrder, from, to)) }

    /** A drag after "Sort A–Z" clears its Undo, so Undo can't throw the drag away. */
    private fun moved(save: () -> Unit) {
        undo = null
        save()
    }

    /** "Sort A–Z" for the current layout; [name] names a ref. */
    fun sortAZ(name: (String) -> String) {
        val before = SortedOrders(order, roomOrder)
        val sorted = sortedAZ(layout, before.order, before.rooms, deviceRooms(), name)
        undo = before
        saveOrder(sorted.order)
        saveRooms(sorted.rooms)
    }

    /** Puts back the orders from before the last "Sort A–Z". */
    fun undoSort() {
        val before = undo ?: return
        undo = null
        // Stars changed since then are brought up to date when read.
        saveOrder(before.order)
        saveRooms(before.rooms)
    }

    private fun saveOrder(list: List<String>) {
        if (list == savedOrder) return
        savedOrder = list
        settings.watchOrder = list
    }

    private fun saveRooms(list: List<String>) {
        if (list == savedRooms) return
        savedRooms = list
        settings.roomOrder = list
    }
}
