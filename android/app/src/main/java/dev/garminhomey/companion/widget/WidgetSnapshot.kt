package dev.garminhomey.companion.widget

import dev.garminhomey.companion.Choice
import dev.garminhomey.companion.Climate
import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.EnumCap
import dev.garminhomey.companion.GroupType
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.Kind
import dev.garminhomey.companion.groupAsDevice
import dev.garminhomey.companion.groupOnOffText
import dev.garminhomey.companion.groupState
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.nextTarget
import dev.garminhomey.companion.ui.formatTemperature
import dev.garminhomey.companion.ui.sensorReadings
import dev.garminhomey.companion.ui.statusText
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What a widget row offers: a switch, Open and Close, or only a reading. */
enum class WidgetKind { SWITCH, BLIND, READING }

/** The picture at the start of a widget row. */
enum class WidgetIcon { LIGHT, PLUG, BLIND, THERMOSTAT, SENSOR }

/** A tap on a widget control. */
enum class WidgetAction(val id: String) {
    TOGGLE("toggle"), OPEN("open"), CLOSE("close");

    companion object {
        fun of(id: String?): WidgetAction? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One starred device or group on the widget, as it was last seen. Only what
 * the widget shows and needs to send: never the API key.
 */
data class WidgetRow(
    val id: String,
    val name: String,
    val kind: WidgetKind,
    val icon: WidgetIcon,
    /** The line under the name: "On · 60%", "40% open", "21.5° · 48%". */
    val status: String,
    /** A switch row: on (a group: any member on). */
    val on: Boolean = false,
    /** What a tap changes: onoff, windowcoverings_set, windowcoverings_state or windowcoverings_closed; "" for readings. */
    val capability: String = "",
    /** The devices a tap changes: the device itself, or a group's loaded members. Empty: nothing to control. */
    val targets: List<String> = emptyList(),
    val group: Boolean = false,
    /** The status is a warning (door open, motion, low battery): shown in the error colour. */
    val alert: Boolean = false,
    /** A thermostat's controls, for the Essentials Island; the widget only shows its [status]. */
    val climate: RowClimate? = null,
)

/** What a thermostat's row in the Essentials Island shows and changes. */
data class RowClimate(
    val target: Double?,
    val min: Double,
    val max: Double,
    val step: Double,
    val measured: Double?,
    /** Runs: it has power, and its mode isn't "off". */
    val on: Boolean,
    /** It has a power switch (onoff). */
    val canSwitch: Boolean,
    /** "Cool", "Heat"...; null when it has none, or that's "off". */
    val mode: String?,
    /** Its fan speed, if it has one to choose. */
    val fan: EnumCap? = null,
) {
    /** "Now 25.5° · Cool" */
    val status: String
        get() = listOfNotNull(
            measured?.let { "Now ${formatTemperature(it, 0.1)}" },
            if (!on) "Off" else mode ?: if (canSwitch) "On" else null,
        ).joinToString(" · ").ifEmpty { "Thermostat" }

    fun next(steps: Int): Double = nextTarget(target, measured, min, max, step, steps)
}

/** The speeds to choose from. Off and Auto are left out on purpose: the user has no use for them here. */
private val FAN_SPEEDS = setOf("low", "medium", "high")

private fun fanSpeeds(fan: EnumCap): EnumCap? = fan
    .copy(options = fan.options.filter { it.id.lowercase() in FAN_SPEEDS || it.title.lowercase() in FAN_SPEEDS })
    .takeIf { it.options.isNotEmpty() }

private fun rowClimate(climate: Climate): RowClimate {
    val off = climate.mode?.value.equals("off", ignoreCase = true)
    return RowClimate(
        target = climate.target,
        min = climate.min,
        max = climate.max,
        step = climate.step,
        measured = climate.measured,
        on = climate.power != false && !off,
        canSwitch = climate.power != null,
        mode = if (off) null else climate.mode?.currentTitle,
        fan = climate.fan?.let(::fanSpeeds),
    )
}

/** Everything the widget shows, saved so it can draw without the app or Homey. */
data class WidgetSnapshot(
    val rows: List<WidgetRow> = emptyList(),
    /** When Homey last answered, in ms since 1970; 0 = never. */
    val updatedAt: Long = 0,
    /** The last problem, e.g. "Can't reach Homey"; null when the last try worked. */
    val error: String? = null,
    /** When a refresh started (0 = none running), for "Updating…". */
    val refreshingSince: Long = 0,
    /** The app has Homey's address and API key. */
    val configured: Boolean = false,
    /** How many devices and groups are starred, loaded or not. */
    val starred: Int = 0,
)

/**
 * The widget's rows: the starred devices and groups ([favourites]) in star
 * order. Starred devices that aren't in [devices] (not loaded, or gone from
 * Homey) are left out; a group with no loaded members stays, without controls.
 */
fun widgetRows(favourites: List<String>, devices: List<HomeyDevice>, groups: List<DeviceGroup>): List<WidgetRow> {
    val byId = devices.associateBy { it.id }
    val groupsById = groups.associateBy { it.id }
    return favourites.distinct().mapNotNull { id ->
        if (isGroupId(id)) groupsById[id]?.let { groupRow(it, devices) } else byId[id]?.let { deviceRow(it) }
    }
}

/**
 * The app's rows ([fresh], in star order), but where the app didn't change a
 * row (its ID isn't in [changed]) the widget's own row ([old]) stays: a widget
 * tap or refresh since the app last loaded may be newer than the app's list.
 */
fun mergeWidgetRows(old: List<WidgetRow>, fresh: List<WidgetRow>, changed: Set<String>): List<WidgetRow> {
    val oldById = old.associateBy { it.id }
    return fresh.map { row -> if (row.id in changed) row else oldById[row.id] ?: row }
}

fun deviceRow(device: HomeyDevice): WidgetRow {
    val base = WidgetRow(device.id, device.name, WidgetKind.READING, WidgetIcon.SENSOR, statusText(device), targets = listOf(device.id))
    return when (device.kind) {
        Kind.TOGGLE -> if (device.capability == "onoff") {
            base.copy(
                kind = WidgetKind.SWITCH,
                icon = if (device.deviceClass == "light") WidgetIcon.LIGHT else WidgetIcon.PLUG,
                on = device.isOn,
                capability = "onoff",
            )
        } else {
            // windowcoverings_closed: true is closed.
            base.copy(kind = WidgetKind.BLIND, icon = WidgetIcon.BLIND, on = device.isOn, capability = device.capability)
        }
        Kind.POSITION, Kind.UPDOWN -> base.copy(kind = WidgetKind.BLIND, icon = WidgetIcon.BLIND, capability = device.capability)
        Kind.THERMOSTAT -> {
            val climate = device.climate
            val step = climate?.step ?: 0.5
            base.copy(
                icon = WidgetIcon.THERMOSTAT,
                status = thermostatStatus(climate?.measured, climate?.target, step),
                targets = emptyList(),
                climate = climate?.let(::rowClimate),
            )
        }
        Kind.SENSOR -> {
            val readings = sensorReadings(device).filterNot { it.minor }
            base.copy(
                icon = if ("measure_temperature" in device.extra) WidgetIcon.THERMOSTAT else WidgetIcon.SENSOR,
                status = readings.joinToString(" · ") { it.text }.ifEmpty { "No readings yet" },
                alert = readings.any { it.alert },
                targets = emptyList(),
            )
        }
    }
}

private fun thermostatStatus(measured: Double?, target: Double?, step: Double): String {
    val set = "Set to ${formatTemperature(target, step)}"
    return measured?.let { "${formatTemperature(it, 0.1)} · $set" } ?: set
}

/** The row with its thermostat changed, and the widget's text with it. */
fun WidgetRow.withClimate(climate: RowClimate): WidgetRow =
    copy(climate = climate, status = thermostatStatus(climate.measured, climate.target, climate.step))

fun groupRow(group: DeviceGroup, devices: List<HomeyDevice>): WidgetRow {
    val state = groupState(group, devices)
    val asDevice = groupAsDevice(group, state)
    val targets = state.members.map { it.id }
    val lights = group.type == GroupType.ONOFF || group.type == GroupType.DIM
    val status = when {
        targets.isEmpty() -> "Devices missing"
        lights -> groupOnOffText(state)
        else -> statusText(asDevice)
    }
    return WidgetRow(
        id = group.id,
        name = group.name,
        kind = if (lights) WidgetKind.SWITCH else WidgetKind.BLIND,
        icon = if (lights) WidgetIcon.LIGHT else WidgetIcon.BLIND,
        status = status,
        on = state.on,
        capability = asDevice.capability,
        targets = targets,
        group = true,
    )
}

/**
 * The value a tap sends to every target, or null when the row can't do it.
 * A switch flips: a group that's partly on ([WidgetRow.on] is any member on)
 * goes all off, like the group card in the app.
 */
fun widgetCommand(row: WidgetRow, action: WidgetAction): Any? {
    if (row.targets.isEmpty()) return null
    return when (action) {
        WidgetAction.TOGGLE -> if (row.kind == WidgetKind.SWITCH) !row.on else null
        WidgetAction.OPEN, WidgetAction.CLOSE -> {
            if (row.kind != WidgetKind.BLIND) return null
            val open = action == WidgetAction.OPEN
            when (row.capability) {
                "windowcoverings_set" -> if (open) 1.0 else 0.0
                "windowcoverings_state" -> if (open) "up" else "down"
                "windowcoverings_closed" -> !open
                else -> null
            }
        }
    }
}

/** The row as shown straight after a tap, before Homey answers. */
fun WidgetRow.afterAction(action: WidgetAction): WidgetRow = when (action) {
    WidgetAction.TOGGLE -> {
        val nowOn = !on
        val text = when {
            group && nowOn -> "Turning all on…"
            group -> "Turning all off…"
            nowOn -> "On"
            else -> "Off"
        }
        copy(on = nowOn, status = text, alert = false)
    }
    WidgetAction.OPEN -> copy(status = "Opening…", alert = false, on = if (capability == "windowcoverings_closed") false else on)
    WidgetAction.CLOSE -> copy(status = "Closing…", alert = false, on = if (capability == "windowcoverings_closed") true else on)
}

/**
 * The row once a tap reached Homey but Homey couldn't be asked how it is now:
 * where it went ("Open", "All on"), not "Opening…" until the next refresh.
 */
fun WidgetRow.settledAfter(action: WidgetAction): WidgetRow {
    val moving = afterAction(action)
    val text = when (action) {
        WidgetAction.TOGGLE -> when {
            group && moving.on -> "All on"
            group -> "All off"
            else -> moving.status
        }
        WidgetAction.OPEN -> "Open"
        WidgetAction.CLOSE -> "Closed"
    }
    return moving.copy(status = text)
}

/**
 * How a row is once a tap on it reached Homey: [fresh] (Homey's answer), or
 * where it went when Homey couldn't be asked. A blind may still report its old
 * position at first ([had]); that would stay on the widget until the next
 * refresh, so then too it's where the blind went.
 */
fun rowAfterSend(before: WidgetRow, action: WidgetAction, had: WidgetRow, fresh: WidgetRow?): WidgetRow = when {
    fresh == null -> before.settledAfter(action)
    action != WidgetAction.TOGGLE && fresh.status == had.status && !fresh.isAtEnd(action) -> fresh.settledAfter(action)
    else -> fresh
}

/** The blind is where Open or Close takes it. */
internal fun WidgetRow.isAtEnd(action: WidgetAction): Boolean =
    status in if (action == WidgetAction.OPEN) setOf("Open", "100% open") else setOf("Closed", "0% open")

/**
 * The rows once a refresh lands. [fresh] is what Homey said, [before] the rows
 * when it was asked and [now] those of this moment. A row that changed in the
 * meantime, or had a tap on its way ([busy]), is newer than Homey's answer and
 * stays as it is; one that's gone stays gone, and one that's new stays.
 */
fun refreshedRows(fresh: List<WidgetRow>, before: List<WidgetRow>, now: List<WidgetRow>, busy: Set<String>): List<WidgetRow> {
    val old = before.associateBy { it.id }
    val current = now.associateBy { it.id }
    val ids = fresh.mapTo(HashSet()) { it.id }
    return fresh.mapNotNull { if (it.id !in busy && current[it.id] == old[it.id]) it else current[it.id] } +
        now.filter { it.id !in ids && it.id !in old }
}

fun WidgetSnapshot.withRow(row: WidgetRow): WidgetSnapshot =
    copy(rows = rows.map { if (it.id == row.id) row else it })

fun WidgetRow.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("kind", kind.name)
    .put("icon", icon.name)
    .put("status", status)
    .put("on", on)
    .put("cap", capability)
    .put("targets", JSONArray(targets))
    .put("group", group)
    .put("alert", alert)
    .put("climate", climate?.toJson())

private fun RowClimate.toJson(): JSONObject = JSONObject()
    .put("target", target)
    .put("min", min)
    .put("max", max)
    .put("step", step)
    .put("measured", measured)
    .put("on", on)
    .put("canSwitch", canSwitch)
    .put("mode", mode)
    .put("fan", fan?.toJson())

private fun EnumCap.toJson(): JSONObject = JSONObject()
    .put("cap", capability)
    .put("value", value)
    .put("options", JSONArray(options.map { JSONObject().put("id", it.id).put("title", it.title).put("watch", it.watchTitle) }))

private fun enumCapFromJson(item: JSONObject): EnumCap {
    val options = item.optJSONArray("options")
    return EnumCap(
        capability = item.optString("cap"),
        value = item.optString("value").takeIf { it.isNotEmpty() },
        options = (0 until (options?.length() ?: 0)).mapNotNull { i ->
            options!!.optJSONObject(i)?.let { Choice(it.optString("id"), it.optString("title"), it.optString("watch")) }
        },
    )
}

private fun rowClimateFromJson(item: JSONObject): RowClimate {
    fun number(key: String) = item.optDouble(key).takeUnless { it.isNaN() }
    return RowClimate(
        target = number("target"),
        min = number("min") ?: 5.0,
        max = number("max") ?: 35.0,
        step = number("step")?.takeIf { it > 0 } ?: 0.5,
        measured = number("measured"),
        on = item.optBoolean("on"),
        canSwitch = item.optBoolean("canSwitch"),
        mode = item.optString("mode").takeIf { it.isNotEmpty() },
        fan = item.optJSONObject("fan")?.let(::enumCapFromJson),
    )
}

fun widgetRowFromJson(item: JSONObject): WidgetRow? {
    val id = item.optString("id").takeIf { it.isNotBlank() } ?: return null
    val kind = WidgetKind.entries.firstOrNull { it.name == item.optString("kind") } ?: return null
    val icon = WidgetIcon.entries.firstOrNull { it.name == item.optString("icon") } ?: WidgetIcon.SENSOR
    val targets = item.optJSONArray("targets")
    return WidgetRow(
        id = id,
        name = item.optString("name"),
        kind = kind,
        icon = icon,
        status = item.optString("status"),
        on = item.optBoolean("on"),
        capability = item.optString("cap"),
        targets = (0 until (targets?.length() ?: 0)).mapNotNull { i -> targets!!.optString(i).takeIf { it.isNotBlank() } },
        group = item.optBoolean("group"),
        alert = item.optBoolean("alert"),
        climate = item.optJSONObject("climate")?.let(::rowClimateFromJson),
    )
}

fun WidgetSnapshot.toJson(): String {
    val array = JSONArray()
    rows.forEach { array.put(it.toJson()) }
    return JSONObject()
        .put("rows", array)
        .put("updatedAt", updatedAt)
        .put("error", error ?: JSONObject.NULL)
        .put("refreshingSince", refreshingSince)
        .put("configured", configured)
        .put("starred", starred)
        .toString()
}

/** The reverse of [toJson]; anything unreadable gives an empty snapshot or skips that row. */
fun widgetSnapshotFromJson(text: String?): WidgetSnapshot {
    if (text.isNullOrBlank()) return WidgetSnapshot()
    return try {
        val json = JSONObject(text)
        val rows = json.optJSONArray("rows")
        WidgetSnapshot(
            rows = (0 until (rows?.length() ?: 0)).mapNotNull { i -> rows!!.optJSONObject(i)?.let { widgetRowFromJson(it) } },
            updatedAt = json.optLong("updatedAt"),
            error = if (json.isNull("error")) null else json.optString("error").ifBlank { null },
            refreshingSince = json.optLong("refreshingSince"),
            configured = json.optBoolean("configured"),
            starred = json.optInt("starred"),
        )
    } catch (_: JSONException) {
        WidgetSnapshot()
    }
}
