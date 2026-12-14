package dev.garminhomey.companion

import kotlin.math.roundToInt

/**
 * One device's battery: its level in % (null if it only says low or OK) and
 * whether it's low. [known] is false when Homey has no reading yet (e.g. a
 * sensor just paired), so the app says "Unknown" rather than "OK".
 */
data class BatteryLevel(val device: HomeyDevice, val percent: Int?, val low: Boolean, val known: Boolean = true)

/** The battery capabilities of [device]: its own, or a sensor's readings. */
private fun batteryCaps(device: HomeyDevice): Map<String, Any?> =
    device.battery.ifEmpty { device.extra.filterKeys { it in BATTERY_CAPS } }

/**
 * Every device with measure_battery or alarm_battery: low ones first, then
 * the lowest level first; devices without a level come after those with one.
 * Low means below [LOW_BATTERY]% or alarm_battery on.
 */
fun batteryLevels(devices: List<HomeyDevice>): List<BatteryLevel> =
    devices.mapNotNull { device ->
        val caps = batteryCaps(device)
        if (caps.isEmpty()) return@mapNotNull null
        val percent = (caps["measure_battery"] as? Number)?.toDouble()?.roundToInt()?.coerceIn(0, 100)
        val low = caps["alarm_battery"] == true || (percent != null && percent < LOW_BATTERY)
        BatteryLevel(device, percent, low, known = percent != null || caps["alarm_battery"] is Boolean)
    }.sortedWith(
        compareBy<BatteryLevel>({ !it.low }, { it.percent ?: 101 }, { it.device.name.lowercase() }),
    )

/** How many devices have a low battery, for the badge on the Controls top bar. */
fun lowBatteryCount(devices: List<HomeyDevice>): Int = batteryLevels(devices).count { it.low }
