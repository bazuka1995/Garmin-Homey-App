package dev.garminhomey.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorDoor
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.LOW_BATTERY
import kotlin.math.roundToInt

/**
 * One reading of a sensor, e.g. "21.5°" or "Open". [alert] readings (door
 * open, motion, low battery) are coloured; a [minor] one (battery %) is small.
 */
data class Reading(val capability: String, val text: String, val alert: Boolean = false, val minor: Boolean = false)

/** A sensor's readings, in the order they're shown. Missing values are left out. */
fun sensorReadings(device: HomeyDevice): List<Reading> {
    val out = mutableListOf<Reading>()
    device.number("measure_temperature")?.let { out += Reading("measure_temperature", formatTemperature(it, 0.1)) }
    device.number("measure_humidity")?.let { out += Reading("measure_humidity", "${it.roundToInt()}%") }
    (device.extra["alarm_contact"] as? Boolean)?.let {
        out += Reading("alarm_contact", if (it) "Open" else "Closed", alert = it)
    }
    (device.extra["alarm_motion"] as? Boolean)?.let {
        out += Reading("alarm_motion", if (it) "Motion" else "No motion", alert = it)
    }
    val battery = device.number("measure_battery")?.roundToInt()
    val low = device.extra["alarm_battery"] == true || (battery != null && battery < LOW_BATTERY)
    when {
        low -> out += Reading("battery", "Low battery", alert = true)
        battery != null -> out += Reading("measure_battery", "Battery $battery%", minor = true)
    }
    return out
}

/** The sensor's picture, from what it measures. */
fun sensorIcon(device: HomeyDevice): ImageVector = when {
    "alarm_contact" in device.extra -> Icons.Rounded.SensorDoor
    "alarm_motion" in device.extra -> Icons.AutoMirrored.Rounded.DirectionsWalk
    "measure_temperature" in device.extra -> Icons.Rounded.DeviceThermostat
    "measure_humidity" in device.extra -> Icons.Rounded.WaterDrop
    "alarm_battery" in device.extra || "measure_battery" in device.extra -> Icons.Rounded.BatteryAlert
    else -> Icons.Rounded.Sensors
}

/** The main readings as coloured pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorChips(readings: List<Reading>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        readings.filterNot { it.minor }.forEach { reading ->
            val back = if (reading.alert) colors.tertiary else colors.secondaryContainer
            val front = if (reading.alert) colors.onTertiary else colors.onSecondaryContainer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clip(CircleShape).background(back).padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (reading.capability == "battery") {
                    Icon(Icons.Rounded.BatteryAlert, contentDescription = null, tint = front, modifier = Modifier.size(16.dp).padding(end = 2.dp))
                }
                Text(reading.text, style = MaterialTheme.typography.labelLarge, color = front)
            }
        }
    }
}
