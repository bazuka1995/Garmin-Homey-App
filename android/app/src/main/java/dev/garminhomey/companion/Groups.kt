package dev.garminhomey.companion

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

/** Group IDs start with this, so the watch can tell them from device IDs. */
const val GROUP_PREFIX = "g:"

fun isGroupId(id: String): Boolean = id.startsWith(GROUP_PREFIX)

/** What a group controls; [id] is what the watch is sent. */
enum class GroupType(val id: String, val label: String) {
    /** Lights, plugs and switches with onoff, dimmable or not. */
    ONOFF("onoff", "On/off"),
    /** Dimmable lights: onoff and dim. */
    DIM("dim", "Dimmer"),
    /** Blinds with a position (windowcoverings_set). */
    POSITION("position", "Position"),
    /** Blinds that only go up and down (windowcoverings_state). */
    UPDOWN("updown", "Up/down");

    /** Whether [device] can be in a group of this type. */
    fun fits(device: HomeyDevice): Boolean = when (this) {
        ONOFF -> device.hasOnOff
        DIM -> device.hasOnOff && device.dimmable
        POSITION -> device.kind == Kind.POSITION
        UPDOWN -> device.kind == Kind.UPDOWN
    }

    companion object {
        fun of(id: String): GroupType? = entries.firstOrNull { it.id == id }
    }
}

/** Devices made in the phone app to work as one. [memberIds] keep the order they were picked in. */
data class DeviceGroup(val id: String, val name: String, val type: GroupType, val memberIds: List<String>) {
    companion object {
        fun newId(): String = GROUP_PREFIX + UUID.randomUUID()
    }
}

/** The devices that can be in a group of [type], in the list's order. */
fun compatibleDevices(type: GroupType, devices: List<HomeyDevice>): List<HomeyDevice> = devices.filter { type.fits(it) }

/**
 * Which devices can be grouped together. The first device ticked in the
 * editor decides the family; the exact [GroupType] follows from the devices.
 */
enum class GroupFamily(
    /** "Only lights can join this group", in the editor. */
    val note: String,
) {
    /** Lights, plugs and switches with onoff. */
    LIGHTS("Only lights, plugs and switches can join this group"),
    /** Blinds with a position. */
    POSITION("Only blinds with a position can join this group"),
    /** Blinds that only go up and down. */
    UPDOWN("Only up/down blinds can join this group"),
}

/** The family a device can be grouped in, or null if it can't be in a group (sensors, thermostats). */
fun groupFamily(device: HomeyDevice): GroupFamily? = when {
    device.hasOnOff -> GroupFamily.LIGHTS
    device.kind == Kind.POSITION -> GroupFamily.POSITION
    device.kind == Kind.UPDOWN -> GroupFamily.UPDOWN
    else -> null
}

/** The family of a group of this type. */
val GroupType.family: GroupFamily
    get() = when (this) {
        GroupType.ONOFF, GroupType.DIM -> GroupFamily.LIGHTS
        GroupType.POSITION -> GroupFamily.POSITION
        GroupType.UPDOWN -> GroupFamily.UPDOWN
    }

/** Devices that can be in some group, in the list's order. */
fun groupableDevices(devices: List<HomeyDevice>): List<HomeyDevice> = devices.filter { groupFamily(it) != null }

/** The family the ticked devices decide: the first ticked (loaded, groupable) device's. Null when none is ticked. */
fun tickedFamily(tickedIds: List<String>, devices: List<HomeyDevice>): GroupFamily? {
    val byId = devices.associateBy { it.id }
    return tickedIds.firstNotNullOfOrNull { id -> byId[id]?.let { groupFamily(it) } }
}

/**
 * IDs of the devices that can be ticked now: with nothing ticked, every
 * groupable device; otherwise those of the first ticked device's family.
 * Ticked devices are always in it, so they can be unticked.
 */
fun selectableIds(tickedIds: List<String>, devices: List<HomeyDevice>): Set<String> {
    val family = tickedFamily(tickedIds, devices)
    return devices.filter { groupFamily(it)?.let { f -> family == null || f == family } == true || it.id in tickedIds }
        .mapTo(LinkedHashSet()) { it.id }
}

/**
 * The type of a group of the ticked devices: lights are [GroupType.DIM] when
 * every one is dimmable, else [GroupType.ONOFF]; blinds are POSITION or UPDOWN.
 * Only devices of the first one's family count. Null when none is ticked (or loaded).
 */
fun derivedGroupType(tickedIds: List<String>, devices: List<HomeyDevice>): GroupType? {
    val family = tickedFamily(tickedIds, devices) ?: return null
    return when (family) {
        GroupFamily.LIGHTS -> {
            val byId = devices.associateBy { it.id }
            val lights = tickedIds.mapNotNull { byId[it] }.filter { groupFamily(it) == GroupFamily.LIGHTS }
            if (lights.all { it.dimmable }) GroupType.DIM else GroupType.ONOFF
        }
        GroupFamily.POSITION -> GroupType.POSITION
        GroupFamily.UPDOWN -> GroupType.UPDOWN
    }
}

/**
 * After a successful load: each group's type again from its members, as their
 * capabilities can change (e.g. a light that lost its dimmer). A group with
 * no loaded members keeps its type.
 */
fun retypeGroups(groups: List<DeviceGroup>, loaded: List<HomeyDevice>): List<DeviceGroup> = groups.map { group ->
    val type = derivedGroupType(group.memberIds, loaded) ?: group.type
    if (type == group.type) group else group.copy(type = type)
}

/**
 * A group as it is now, from its loaded members.
 * [on]: any member on. [dim]: average brightness of the members that are on
 * (of all when none is). [percent]: average blind position. [state]: the
 * members' up/down state when they all agree, else null.
 */
data class GroupState(
    val members: List<HomeyDevice>,
    /** Members not loaded, or no longer the group's type. */
    val missing: Int,
    val on: Boolean,
    val onCount: Int,
    val dim: Int,
    val percent: Int,
    val state: String?,
) {
    /** Marked "Some devices are missing" on its card. */
    val incomplete: Boolean get() = missing > 0 || members.size < 2
}

fun groupState(group: DeviceGroup, devices: List<HomeyDevice>): GroupState {
    val byId = devices.associateBy { it.id }
    val members = group.memberIds.mapNotNull { id -> byId[id]?.takeIf { group.type.fits(it) } }
    val lit = members.filter { it.isOn }
    val dimFrom = lit.ifEmpty { members }
    val states = members.map { it.value as? String }.distinct()
    return GroupState(
        members = members,
        missing = group.memberIds.size - members.size,
        on = lit.isNotEmpty(),
        onCount = lit.size,
        dim = average(dimFrom.map { it.dimPercent }),
        percent = average(members.map { it.percent }),
        state = states.singleOrNull(),
    )
}

private fun average(values: List<Int>): Int = if (values.isEmpty()) 0 else values.average().roundToInt()

/**
 * After a successful load of every device: members whose ID Homey no longer
 * lists at all ([existing], before any filtering) are dropped. Members that
 * exist but can't be shown or changed type stay (shown as missing), so nothing
 * the user picked is lost by surprise. An empty list (Homey still starting)
 * prunes nothing.
 */
fun pruneGroups(groups: List<DeviceGroup>, existing: Set<String>): List<DeviceGroup> {
    if (existing.isEmpty()) return groups
    return groups.map { group -> group.copy(memberIds = group.memberIds.filter { it in existing }) }
}

/**
 * The group as one device, so its card looks and works like a device card:
 * on when any member is on, the average brightness or position.
 */
fun groupAsDevice(group: DeviceGroup, state: GroupState): HomeyDevice {
    val classes = state.members.map { it.deviceClass }.distinct()
    val deviceClass = classes.singleOrNull().orEmpty()
    return when (group.type) {
        GroupType.ONOFF -> HomeyDevice(group.id, group.name, "", Kind.TOGGLE, "onoff", state.on, deviceClass = deviceClass)
        GroupType.DIM -> HomeyDevice(
            group.id, group.name, "", Kind.TOGGLE, "onoff", state.on,
            extra = mapOf("dim" to state.dim / 100.0), deviceClass = deviceClass,
        )
        GroupType.POSITION -> HomeyDevice(group.id, group.name, "", Kind.POSITION, "windowcoverings_set", state.percent / 100.0)
        GroupType.UPDOWN -> HomeyDevice(group.id, group.name, "", Kind.UPDOWN, "windowcoverings_state", state.state ?: "idle")
    }
}

/** "2 lights · 1 on" (or "devices" when not all are lights). */
fun groupOnOffText(state: GroupState): String {
    val count = state.members.size
    val lights = state.members.isNotEmpty() && state.members.all { it.deviceClass == "light" }
    val noun = when {
        lights && count == 1 -> "light"
        lights -> "lights"
        count == 1 -> "device"
        else -> "devices"
    }
    return "$count $noun · ${state.onCount} on"
}

/** Groups as JSON for Settings: [{"id","name","type","members":[...]}]. */
fun groupsToJson(groups: List<DeviceGroup>): String {
    val array = JSONArray()
    groups.forEach { group ->
        array.put(
            JSONObject()
                .put("id", group.id)
                .put("name", group.name)
                .put("type", group.type.id)
                .put("members", JSONArray(group.memberIds)),
        )
    }
    return array.toString()
}

/** The reverse of [groupsToJson]; anything unreadable is skipped. */
fun groupsFromJson(text: String?): List<DeviceGroup> {
    if (text.isNullOrBlank()) return emptyList()
    return try {
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { isGroupId(it) } ?: return@mapNotNull null
            val type = GroupType.of(item.optString("type")) ?: return@mapNotNull null
            val members = item.optJSONArray("members")
            val ids = (0 until (members?.length() ?: 0)).mapNotNull { j -> members!!.optString(j).takeIf { it.isNotBlank() } }
            DeviceGroup(id, item.optString("name"), type, ids)
        }
    } catch (_: JSONException) {
        emptyList()
    }
}
