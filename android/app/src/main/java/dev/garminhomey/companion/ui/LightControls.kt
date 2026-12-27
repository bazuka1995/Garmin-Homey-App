package dev.garminhomey.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.HomeyDevice
import kotlinx.coroutines.delay

/** How long a slider must rest before its value is sent to Homey. */
const val SEND_DELAY_MS = 400L

/**
 * Holds the latest value of a slider being dragged and sends it once the
 * slider has rested [SEND_DELAY_MS] (or the delay given to [rememberDebounced]),
 * or straight away on [flush] (finger lifted). So a drag is one change for
 * Homey, not fifty.
 */
@Stable
class Debounced<T : Any>(private val send: State<(T) -> Unit>) {
    var pending by mutableStateOf<T?>(null)
        private set

    fun offer(value: T) {
        pending = value
    }

    fun flush() {
        val value = pending ?: return
        pending = null
        send.value(value)
    }
}

@Composable
fun <T : Any> rememberDebounced(delayMs: Long = SEND_DELAY_MS, send: (T) -> Unit): Debounced<T> {
    val latest = rememberUpdatedState(send)
    val debounced = remember { Debounced(latest) }
    LaunchedEffect(debounced.pending) {
        if (debounced.pending != null) {
            delay(delayMs)
            debounced.flush()
        }
    }
    // Scrolled away or closed before the wait ended: send it anyway.
    DisposableEffect(debounced) {
        onDispose { debounced.flush() }
    }
    return debounced
}

private val CoolWhite = Color(0xFFDCEBFF)
private val WarmWhite = Color(0xFFFFC37A)

/** White light from cool (0) to warm (1), as Homey's light_temperature. */
fun whiteFor(temperature: Float): Color = lerp(CoolWhite, WarmWhite, temperature.coerceIn(0f, 1f))

/** The colour a light is set to, from its hue, saturation, temperature and mode; null if it has none. */
fun lightColour(device: HomeyDevice): Color? {
    val hue = device.number("light_hue")
    val saturation = device.number("light_saturation")
    val temperature = device.number("light_temperature")
    val mode = device.extra["light_mode"] as? String
    return when {
        device.hasTemperature && (mode == "temperature" || !device.hasColour) -> whiteFor(temperature?.toFloat() ?: 0.5f)
        device.hasColour -> Color.hsv(((hue ?: 0.0) * 360).toFloat().coerceIn(0f, 360f), (saturation ?: 0.0).toFloat().coerceIn(0f, 1f), 1f)
        else -> null
    }
}

/** A quick pick: a colour (hue, saturation) or a white (temperature). */
private data class Preset(val label: String, val hue: Float? = null, val saturation: Float = 1f, val temperature: Float? = null)

private val ColourPresets = listOf(
    Preset("Red", hue = 0f),
    Preset("Orange", hue = 30f / 360),
    Preset("Yellow", hue = 55f / 360),
    Preset("Green", hue = 120f / 360),
    Preset("Blue", hue = 225f / 360),
    Preset("Purple", hue = 275f / 360),
    Preset("Pink", hue = 320f / 360),
)
private val WhitePresets = listOf(Preset("Warm white", temperature = 0.85f), Preset("Cool white", temperature = 0.1f))

/**
 * The small round button on a light's card, filled with the light's colour.
 * It takes 48 dp, as a near miss would switch the light.
 */
@Composable
fun ColourButton(colour: Color, onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "Colour") {
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(32.dp)
            .clip(CircleShape)
            .background(colour)
            .border(2.dp, LocalContentColor.current.copy(alpha = 0.35f), CircleShape)
            .clickable(role = Role.Button, onClickLabel = "Change colour", onClick = onClick)
            .semantics { contentDescription = label },
    )
}

/**
 * The colour picker for one light: hue on a rainbow, saturation, and warm or
 * cool white if the light has it, plus quick colours. Changes are sent as the
 * sliders rest. [onLight] gets the capabilities to set, in order.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LightSheet(device: HomeyDevice, onLight: (Map<String, Any>) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hasMode = "light_mode" in device.extra
    // What the sheet shows; starts from the device and then follows the sliders.
    var hue by remember { mutableStateOf(device.number("light_hue")?.toFloat() ?: 0f) }
    var saturation by remember { mutableStateOf(device.number("light_saturation")?.toFloat() ?: 1f) }
    var temperature by remember { mutableStateOf(device.number("light_temperature")?.toFloat() ?: 0.5f) }
    var white by remember {
        mutableStateOf(device.hasTemperature && ((device.extra["light_mode"] as? String) == "temperature" || !device.hasColour))
    }
    val shown = if (white) whiteFor(temperature) else Color.hsv(hue * 360, saturation, 1f)

    fun colourValues(): Map<String, Any> = buildMap {
        put("light_hue", hue.toDouble())
        put("light_saturation", saturation.toDouble())
        if (hasMode) put("light_mode", "color")
    }
    fun whiteValues(): Map<String, Any> = buildMap {
        put("light_temperature", temperature.toDouble())
        if (hasMode) put("light_mode", "temperature")
    }
    val send = rememberDebounced<Map<String, Any>>(send = onLight)

    val hueSlider = remember { SliderState(hue * 360, 0, 0f..360f) }
    val saturationSlider = remember { SliderState(saturation * 100, 0, 0f..100f) }
    val temperatureSlider = remember { SliderState(temperature * 100, 0, 0f..100f) }

    ModalBottomSheet(
        onDismissRequest = {
            send.flush()
            onDismiss()
        },
        // Opens straight to full height: no half-open stop.
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(shown))
                Column(Modifier.padding(start = 16.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (white) "White light" else "Colour",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            if (device.hasColour) {
                SliderLabel("Colour")
                Slider(
                    state = hueSlider,
                    modifier = Modifier.semantics { contentDescription = "${device.name} colour" },
                    onValueChange = {
                        hueSlider.value = it
                        hue = it / 360
                        white = false
                        send.offer(colourValues())
                    },
                    onValueChangeFinished = { send.flush() },
                    track = { RainbowTrack() },
                )
                SliderLabel("Strength")
                Slider(
                    state = saturationSlider,
                    modifier = Modifier.semantics { contentDescription = "${device.name} colour strength" },
                    onValueChange = {
                        saturationSlider.value = it
                        saturation = it / 100
                        white = false
                        send.offer(colourValues())
                    },
                    onValueChangeFinished = { send.flush() },
                    track = { GradientTrack(listOf(Color.White, Color.hsv(hue * 360, 1f, 1f))) },
                )
            }
            if (device.hasTemperature) {
                SliderLabel("Cool to warm")
                Slider(
                    state = temperatureSlider,
                    modifier = Modifier.semantics { contentDescription = "${device.name} cool to warm" },
                    onValueChange = {
                        temperatureSlider.value = it
                        temperature = it / 100
                        white = true
                        send.offer(whiteValues())
                    },
                    onValueChangeFinished = { send.flush() },
                    track = { GradientTrack(listOf(CoolWhite, WarmWhite)) },
                )
            }

            SliderLabel("Quick picks")
            val presets = buildList {
                // Without a temperature capability, white is a colour with no saturation.
                if (device.hasTemperature || device.hasColour) addAll(WhitePresets)
                if (device.hasColour) addAll(ColourPresets)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                presets.forEach { preset ->
                    val colour = preset.temperature?.let { whiteFor(it) } ?: Color.hsv((preset.hue ?: 0f) * 360, preset.saturation, 1f)
                    PresetChip(preset.label, colour) {
                        if (preset.temperature != null && device.hasTemperature) {
                            temperature = preset.temperature
                            temperatureSlider.value = temperature * 100
                            white = true
                            send.offer(whiteValues())
                        } else {
                            hue = preset.hue ?: 0f
                            // A white pick on a colour-only light: no saturation.
                            saturation = if (preset.temperature != null) 0f else preset.saturation
                            hueSlider.value = hue * 360
                            saturationSlider.value = saturation * 100
                            white = false
                            send.offer(colourValues())
                        }
                        send.flush()
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
    )
}

private val Rainbow = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color.hsv(it, 1f, 1f) }

@Composable
private fun RainbowTrack() = GradientTrack(Rainbow)

@Composable
private fun GradientTrack(colours: List<Color>) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(16.dp)
            .clip(CircleShape)
            .background(Brush.horizontalGradient(colours)),
    )
}

@Composable
private fun PresetChip(label: String, colour: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(4.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colour)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
    }
}
