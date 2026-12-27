package dev.garminhomey.companion

import org.json.JSONObject
import kotlin.math.roundToInt

enum class Kind {
    /** onoff, or windowcoverings_closed: true / false */
    TOGGLE,
    /** windowcoverings_set: 0.0 (closed) to 1.0 (open) */
    POSITION,
    /** windowcoverings_state: "up" / "idle" / "down" */
    UPDOWN,
    /** target_temperature, plus mode, fan and power when the device has them: see [Climate] */
    THERMOSTAT,
    /** Nothing to control, only readings: temperature, humidity, contact, motion, battery */
    SENSOR,
}

/** Capabilities a TOGGLE light can have besides onoff. */
val LIGHT_CAPS = listOf("dim", "light_hue", "light_saturation", "light_temperature", "light_mode")

/** Read-only capabilities that make a device a [Kind.SENSOR], in the order they're shown. */
val SENSOR_CAPS = listOf("measure_temperature", "measure_humidity", "alarm_contact", "alarm_motion", "measure_battery", "alarm_battery")

/** Battery capabilities: a level in % and a low-battery alarm. */
val BATTERY_CAPS = listOf("measure_battery", "alarm_battery")

/** Below this battery %, a sensor says "Low battery". */
const val LOW_BATTERY = 15

/** A blind at or below this % open looks closed; at or above 100 minus this, open. */
const val BLIND_EDGE = 15

enum class BlindLook { CLOSED, HALF, OPEN }

/** Which of the three blind pictures a device gets, or null when it isn't a blind. */
fun blindLook(device: HomeyDevice): BlindLook? = when {
    device.kind == Kind.POSITION -> blindLookFor(device.percent)
    device.kind == Kind.TOGGLE && device.capability == "windowcoverings_closed" ->
        if (device.isOn) BlindLook.CLOSED else BlindLook.OPEN
    device.kind == Kind.UPDOWN -> when (device.value) {
        "down" -> BlindLook.CLOSED
        "up" -> BlindLook.OPEN
        else -> BlindLook.HALF
    }
    else -> null
}

/** The blind picture for a position, 0..100 % open. */
fun blindLookFor(percent: Int): BlindLook = when {
    percent <= BLIND_EDGE -> BlindLook.CLOSED
    percent >= 100 - BLIND_EDGE -> BlindLook.OPEN
    else -> BlindLook.HALF
}

/**
 * One option of a Homey "enum" capability, e.g. id "heat", title "Heat".
 * [watchTitle] is the name the watch shows (Devices.enumCap in the watch app):
 * the English title or the bare id, with no capitalising.
 */
data class Choice(val id: String, val title: String, val watchTitle: String = title)

/** A Homey enum capability (mode, fan speed): its id, current value and options. */
data class EnumCap(val capability: String, val value: String?, val options: List<Choice>) {
    val currentTitle: String? get() = options.firstOrNull { it.id == value }?.title ?: value
    /** The current option as the watch names it (watch Devices.enumTitle), for the glance preview. */
    val currentWatchTitle: String? get() = options.firstOrNull { it.id == value }?.watchTitle ?: value
}

/** Everything a thermostat or air conditioner card needs. */
data class Climate(
    val target: Double?,
    val min: Double,
    val max: Double,
    val step: Double,
    val measured: Double?,
    /** thermostat_mode, or the device's own mode capability (heat, cool...) */
    val mode: EnumCap?,
    /** the device's fan speed capability (low, medium, high...) */
    val fan: EnumCap?,
    /** onoff, if the device has it */
    val power: Boolean?,
)

/** The target after [steps] taps on − (negative) or +, from [shown]: in whole steps, inside the thermostat's range. */
fun nextTarget(shown: Double?, measured: Double?, min: Double, max: Double, step: Double, steps: Int): Double {
    val start = shown ?: measured ?: ((min + max) / 2)
    return ((start + steps * step).coerceIn(min, max) / step).roundToInt() * step
}

data class HomeyDevice(
    val id: String,
    val name: String,
    val zone: String,
    val kind: Kind,
    val capability: String,
    val value: Any?,
    val climate: Climate? = null,
    /**
     * Other capabilities the card shows, by id: a light's dim, hue, saturation,
     * temperature and mode, or a sensor's readings. A key with a null value
     * means the device has the capability but Homey has no value yet.
     */
    val extra: Map<String, Any?> = emptyMap(),
    /** Homey's device class, e.g. "light", "socket" (a plug) or "sensor"; "" if unknown. */
    val deviceClass: String = "",
    /**
     * measure_battery (0..100) and alarm_battery, whichever the device has,
     * whatever its kind (a blind or thermostat can run on batteries too).
     */
    val battery: Map<String, Any?> = emptyMap(),
) {
    val isOn: Boolean get() = value == true

    /** Can be switched on and off. */
    val hasOnOff: Boolean get() = kind == Kind.TOGGLE && capability == "onoff"

    /** Blind position as 0..100. */
    val percent: Int
        get() = ((value as? Number)?.toDouble()?.times(100)?.roundToInt() ?: 0).coerceIn(0, 100)

    /** A light with a brightness level. */
    val dimmable: Boolean get() = kind == Kind.TOGGLE && "dim" in extra

    /** Brightness as 0..100. */
    val dimPercent: Int get() = number("dim")?.times(100)?.roundToInt()?.coerceIn(0, 100) ?: 0

    /** A light whose colour can be picked. */
    val hasColour: Boolean get() = kind == Kind.TOGGLE && "light_hue" in extra && "light_saturation" in extra

    /** A light that can be made warmer or cooler white. */
    val hasTemperature: Boolean get() = kind == Kind.TOGGLE && "light_temperature" in extra

    /** One of [extra] as a number, or null. */
    fun number(cap: String): Double? = (extra[cap] as? Number)?.toDouble()

    /** A copy with one capability changed, e.g. after the user set it. */
    fun withValue(cap: String, newValue: Any?): HomeyDevice {
        if (cap in extra) {
            return copy(extra = extra + (cap to newValue), value = if (cap == capability) newValue else value)
        }
        val c = climate ?: return if (cap == capability) copy(value = newValue) else this
        val updated = when {
            cap == "target_temperature" -> c.copy(target = (newValue as? Number)?.toDouble())
            cap == "onoff" -> c.copy(power = newValue as? Boolean)
            c.mode != null && cap == c.mode.capability -> c.copy(mode = c.mode.copy(value = newValue as? String))
            c.fan != null && cap == c.fan.capability -> c.copy(fan = c.fan.copy(value = newValue as? String))
            else -> c
        }
        return copy(climate = updated, value = if (cap == capability) newValue else value)
    }
}

/**
 * The list with [values] put on top, keyed by (device ID, capability): e.g.
 * changes the user made that a freshly loaded list may not have yet.
 */
fun List<HomeyDevice>.withValues(values: Map<Pair<String, String>, Any?>): List<HomeyDevice> {
    if (values.isEmpty()) return this
    val byDevice = values.entries.groupBy({ it.key.first }, { it.key.second to it.value })
    return map { device ->
        byDevice[device.id]?.fold(device) { d, (cap, value) -> d.withValue(cap, value) } ?: device
    }
}

/** The ID of every device in Homey's device list, whether or not [parseDevices] keeps it. */
fun existingDeviceIds(devices: JSONObject): Set<String> =
    devices.keys().asSequence()
        .mapTo(HashSet()) { key -> devices.optJSONObject(key)?.optString("id", key)?.ifBlank { key } ?: key }

/**
 * Keeps the devices the apps can control, sorted by room then name.
 * Uses the same rules as the watch app.
 */
fun parseDevices(devices: JSONObject, zones: JSONObject): List<HomeyDevice> {
    val zoneNames = zones.keys().asSequence()
        .associateWith { zones.optJSONObject(it)?.optString("name").orEmpty() }

    val list = mutableListOf<HomeyDevice>()
    for (key in devices.keys()) {
        val device = devices.optJSONObject(key) ?: continue
        val caps = device.optJSONObject("capabilitiesObj") ?: continue
        val id = device.optString("id", key)
        val name = device.optString("name", "Device")
        val zone = zoneNames[device.optString("zone")].orEmpty()

        fun value(cap: String): Any? =
            caps.optJSONObject(cap)?.opt("value")?.takeUnless { it == JSONObject.NULL }

        val deviceClass = device.optString("class")
        val battery = BATTERY_CAPS.filter { caps.has(it) }.associateWith { value(it) }
        fun make(kind: Kind, cap: String, value: Any?) =
            HomeyDevice(id, name, zone, kind, cap, value, deviceClass = deviceClass, battery = battery)

        list += when {
            // Blinds first: some blinds also have an on/off capability.
            caps.has("windowcoverings_set") -> make(Kind.POSITION, "windowcoverings_set", value("windowcoverings_set"))
            caps.has("windowcoverings_state") -> make(Kind.UPDOWN, "windowcoverings_state", value("windowcoverings_state"))
            // Thermostats and air conditioners before on/off: many have onoff too.
            caps.has("target_temperature") -> {
                val climate = parseClimate(caps)
                make(Kind.THERMOSTAT, "target_temperature", climate.target).copy(climate = climate)
            }
            caps.has("onoff") -> make(Kind.TOGGLE, "onoff", value("onoff") == true)
                .copy(extra = LIGHT_CAPS.filter { caps.has(it) }.associateWith { value(it) })
            caps.has("windowcoverings_closed") -> make(Kind.TOGGLE, "windowcoverings_closed", value("windowcoverings_closed") == true)
            // Only readings left: a sensor, shown read-only.
            SENSOR_CAPS.any { caps.has(it) } -> {
                val readings = SENSOR_CAPS.filter { caps.has(it) }.associateWith { value(it) }
                val first = readings.keys.first()
                make(Kind.SENSOR, first, readings[first]).copy(extra = readings)
            }
            else -> continue
        }
    }
    return list.sortedWith(compareBy({ it.zone.lowercase() }, { it.name.lowercase() }))
}

/**
 * Target temperature with its range, the measured temperature, and the mode and
 * fan capabilities. Mode is Homey's standard thermostat_mode if present; fan
 * speed has no standard id, so it's the first enum capability with "fan" in its
 * id (fan_speed, fan_mode, thermostat_fan_mode...), and the same for a mode.
 */
fun parseClimate(caps: JSONObject): Climate {
    val target = caps.optJSONObject("target_temperature")
    fun number(obj: JSONObject?, key: String): Double? =
        obj?.opt(key)?.takeUnless { it == JSONObject.NULL }?.let { (it as? Number)?.toDouble() }

    val enums = caps.keys().asSequence().filter { caps.optJSONObject(it)?.optString("type") == "enum" }.toList()
    val modeId = if ("thermostat_mode" in enums) "thermostat_mode"
    else enums.firstOrNull { "mode" in it && "fan" !in it }
    val fanId = enums.firstOrNull { "fan" in it }

    return Climate(
        target = number(target, "value"),
        min = number(target, "min") ?: 5.0,
        max = number(target, "max") ?: 35.0,
        step = number(target, "step")?.takeIf { it > 0 } ?: 0.5,
        measured = number(caps.optJSONObject("measure_temperature"), "value"),
        mode = modeId?.let { enumCap(caps, it) },
        fan = fanId?.let { enumCap(caps, it) },
        power = if (caps.has("onoff")) caps.optJSONObject("onoff")?.optBoolean("value") else null,
    )
}

private fun enumCap(caps: JSONObject, id: String): EnumCap {
    val obj = caps.getJSONObject(id)
    val values = obj.optJSONArray("values")
    val options = (0 until (values?.length() ?: 0)).mapNotNull { i ->
        val option = values!!.optJSONObject(i) ?: return@mapNotNull null
        val optionId = option.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val title = option.opt("title")
        Choice(
            optionId,
            titleOf(title) ?: optionId.replaceFirstChar { it.uppercase() },
            watchTitleOf(title) ?: optionId,
        )
    }
    val value = obj.opt("value")?.takeUnless { it == JSONObject.NULL }?.toString()
    return EnumCap(id, value, options)
}

/** Homey titles are a string, or translations like {"en": "Heat", "nl": "Warm"}. */
private fun titleOf(title: Any?): String? = when (title) {
    is String -> title.takeIf { it.isNotBlank() }
    is JSONObject -> title.optString("en").takeIf { it.isNotBlank() }
        ?: title.keys().asSequence().firstOrNull()?.let { title.optString(it) }
    else -> null
}

/** The title as the watch reads it: a string, or the "en" translation; nothing else. */
private fun watchTitleOf(title: Any?): String? = when (title) {
    is String -> title
    is JSONObject -> title.opt("en") as? String
    else -> null
}
