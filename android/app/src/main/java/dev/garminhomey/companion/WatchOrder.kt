package dev.garminhomey.companion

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
