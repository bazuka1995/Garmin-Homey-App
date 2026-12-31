package dev.garminhomey.companion

import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.ui.GlanceGroup
import dev.garminhomey.companion.ui.BatteriesScreen
import dev.garminhomey.companion.ui.PresenceState
import dev.garminhomey.companion.ui.WatchDialog
import dev.garminhomey.companion.ui.WatchExtras
import dev.garminhomey.companion.ui.WatchExtrasGroup
import dev.garminhomey.companion.ui.temperatureOptions
import dev.garminhomey.companion.ui.GroupDraft
import dev.garminhomey.companion.ui.GroupEditor
import dev.garminhomey.companion.ui.GroupsSettings
import dev.garminhomey.companion.island.IslandLink
import dev.garminhomey.companion.island.IslandPage
import dev.garminhomey.companion.island.IslandState
import dev.garminhomey.companion.island.IslandTheme
import dev.garminhomey.companion.ui.IslandGroup
import dev.garminhomey.companion.ui.IslandSettings
import dev.garminhomey.companion.ui.islandChoices
import dev.garminhomey.companion.widget.widgetRows
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.garminhomey.companion.ui.LightSheet
import androidx.compose.ui.graphics.Color
import dev.garminhomey.companion.ui.Appearance
import dev.garminhomey.companion.ui.DevicesContent
import dev.garminhomey.companion.ui.FlowsContent
import dev.garminhomey.companion.ui.LeftPaneTabs
import dev.garminhomey.companion.ui.GlanceSettings
import dev.garminhomey.companion.ui.glanceOptions
import dev.garminhomey.companion.ui.glanceSummary
import dev.garminhomey.companion.ui.lightsOnCount
import dev.garminhomey.companion.ui.warnCandidates
import dev.garminhomey.companion.ui.WarnSettings
import dev.garminhomey.companion.ui.ThemeColours
import dev.garminhomey.companion.ui.HomeyFrame
import dev.garminhomey.companion.ui.HomeyTheme
import dev.garminhomey.companion.ui.SettingsDraft
import dev.garminhomey.companion.ui.SettingsScreen
import dev.garminhomey.companion.ui.SortingActions
import dev.garminhomey.companion.ui.SortingContent
import dev.garminhomey.companion.ui.sortItems
import dev.garminhomey.companion.ui.sortRooms
import dev.garminhomey.companion.ui.Tab
import dev.garminhomey.companion.ui.TwoPaneFrame
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the screens with sample data on the PC (no phone needed), in the
 * fallback colours (the phone uses its wallpaper colours instead).
 * Run: ./gradlew :app:recordRoborazziDebug  -> app/build/outputs/roborazzi/
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {

    private val sampleDevices = listOf(
        HomeyDevice("1", "Ceiling light", "Living room", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.6), deviceClass = "light"),
        HomeyDevice(
            "8", "Hue bulb", "Living room", Kind.TOGGLE, "onoff", true,
            extra = mapOf("dim" to 0.8, "light_hue" to 0.75, "light_saturation" to 0.7, "light_temperature" to 0.5, "light_mode" to "color"),
            deviceClass = "light",
        ),
        HomeyDevice(
            "9", "Front door", "Hallway", Kind.SENSOR, "alarm_contact", true,
            extra = mapOf("alarm_contact" to true, "measure_battery" to 76),
        ),
        HomeyDevice(
            "10", "Bedroom climate", "Bedroom", Kind.SENSOR, "measure_temperature", 21.5,
            extra = mapOf("measure_temperature" to 21.5, "measure_humidity" to 48, "measure_battery" to 9),
        ),
        HomeyDevice("2", "Floor lamp", "Living room", Kind.TOGGLE, "onoff", false, deviceClass = "light"),
        HomeyDevice("3", "Window blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.4, battery = mapOf("measure_battery" to 55)),
        HomeyDevice("11", "Door blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.6),
        HomeyDevice("4", "Bedside lamp", "Bedroom", Kind.TOGGLE, "onoff", false),
        HomeyDevice("5", "Curtains", "Bedroom", Kind.UPDOWN, "windowcoverings_state", "idle", battery = mapOf("alarm_battery" to true)),
        HomeyDevice("6", "Coffee machine", "Kitchen", Kind.TOGGLE, "onoff", true),
        HomeyDevice(
            "7", "Air conditioner", "Bedroom", Kind.THERMOSTAT, "target_temperature", 22.0,
            Climate(
                target = 22.0, min = 16.0, max = 30.0, step = 1.0, measured = 24.5,
                mode = EnumCap("thermostat_mode", "cool", listOf(Choice("heat", "Heat"), Choice("cool", "Cool"), Choice("auto", "Auto"))),
                fan = EnumCap("fan_speed", "low", listOf(Choice("low", "Low"), Choice("medium", "Medium"), Choice("high", "High"))),
                power = true,
            ),
        ),
    ).sortedWith(compareBy({ it.zone.lowercase() }, { it.name.lowercase() }))

    /** One on/off group (one light on, one off) and one blinds group. */
    private val sampleGroups = listOf(
        DeviceGroup("g:lamps", "Living room lamps", GroupType.ONOFF, listOf("1", "2")),
        DeviceGroup("g:blinds", "All blinds", GroupType.POSITION, listOf("3", "11")),
    )

    /** Phone colours off, so the colour picker shows, with the default cyan picked. */
    private val appearance = Appearance(false, DEFAULT_THEME_COLOUR, {}, {})

    /** Glance: the summary on top, the starred blind below. */
    private val starred = listOf("1", "3", "5", "8", "2")
    private val glance = GlanceSettings(
        lines = listOf(GLANCE_SUMMARY, "3"),
        options = glanceOptions(starred, sampleDevices),
        summary = glanceSummary(sampleDevices.filter { it.id in starred }),
        onLine = { _, _ -> },
    )

    /** The lights warning on, for "I'm away", with two starred lights on. */
    private val glanceWithWarning = glance.copy(
        warn = WarnSettings(
            on = true,
            devices = emptyList(),
            whenChoice = WARN_ME,
            user = "u1",
            candidates = warnCandidates(starred, sampleDevices),
            usersError = null,
            lightsOn = lightsOnCount(sampleDevices, starred, emptyList()),
            onOn = {},
            onDevices = {},
            onWhen = {},
        ),
    )

    /** On your watch: the home/away switch on, you picked, a temperature on the watch face. */
    private val watchExtras = WatchExtras(
        me = "u1",
        users = listOf(HomeyUser("u1", "Alex", present = true), HomeyUser("u2", "Sam")),
        usersLoading = false,
        usersError = null,
        warnNeedsMe = true,
        onMe = {},
        buzz = true,
        onBuzz = {},
        presence = true,
        onPresence = {},
        faceShow = FACE_TEMP,
        faceId = "10",
        deviceOptions = glanceOptions(starred, sampleDevices),
        tempOptions = temperatureOptions(sampleDevices),
        onFace = { _, _ -> },
    )

    /** A picked colour themes the whole app. */
    @Test
    fun pickedColour() {
        val purple = ThemeColours[3].argb
        val settings = Settings(ApplicationProvider.getApplicationContext()).apply { homeyAddress = "192.168.1.20" }
        captureRoboImage("build/outputs/roborazzi/picked-colour.png") {
            HomeyTheme(useSystemColours = false, seed = Color(purple)) {
                HomeyFrame(Tab.SETTINGS, {}, {}) {
                    SettingsScreen(SettingsDraft(settings), { _, _, _ -> }, {}, Appearance(false, purple, {}, {}), glance)
                }
            }
        }
    }

    @Composable
    private fun Devices(
        devices: List<HomeyDevice>,
        configured: Boolean,
        keyProblem: Boolean = false,
        groups: List<DeviceGroup> = emptyList(),
        presence: PresenceState? = null,
    ) {
        DevicesContent(
            devices = devices,
            favourites = listOf("1", "3", "5"),
            loading = false,
            configured = configured,
            message = null,
            onMessageShown = {},
            onRefresh = {},
            onSetUp = {},
            onWatch = {},
            onStar = {},
            onToggle = { _, _ -> },
            onPercent = { _, _ -> },
            onState = { _, _ -> },
            onClimate = { _, _, _ -> },
            onDim = { _, _ -> },
            onLight = { _, _ -> },
            keyProblem = keyProblem,
            groups = groups,
            presence = presence,
            lowBatteries = lowBatteryCount(devices),
            onBatteries = if (batteryLevels(devices).isEmpty()) null else ({}),
        )
    }

    @Test
    fun devices() {
        captureRoboImage("build/outputs/roborazzi/devices.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) {
                    Devices(sampleDevices, configured = true, keyProblem = true, groups = sampleGroups, presence = PresenceState(true, onChange = {}))
                }
            }
        }
    }

    /** Android's largest text on the folded screen: nothing may be cut off or pushed away. */
    @Test
    fun bigText() {
        RuntimeEnvironment.setFontScale(2f)
        captureRoboImage("build/outputs/roborazzi/devices-big-text.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) {
                    Devices(sampleDevices, configured = true, groups = sampleGroups, presence = PresenceState(true, onChange = {}))
                }
            }
        }
    }

    /** The bar can be seen through; in the middle, as the lens must show the bar there as well as at its ends. */
    @Test
    @Config(qualifiers = "w400dp-h850dp-xxhdpi")
    fun seeThroughBar() = seeThrough("glass-bar", .4f)

    @Test
    @Config(qualifiers = "w400dp-h850dp-night-xxhdpi")
    fun seeThroughBarDark() = seeThrough("glass-bar-dark", .4f)

    @Test
    @Config(qualifiers = "w400dp-h850dp-xxhdpi")
    fun seeThroughBarClear() = seeThrough("glass-bar-0", 0f)

    private fun seeThrough(name: String, opacity: Float) {
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.FLOWS, {}, {}, opacity = opacity) {
                    Devices(sampleDevices, configured = true, groups = sampleGroups, presence = PresenceState(true, onChange = {}))
                }
            }
        }
    }

    @Test
    fun seeThroughBarSettings() {
        val settings = Settings(ApplicationProvider.getApplicationContext()).apply { homeyAddress = "192.168.1.20" }
        captureRoboImage("build/outputs/roborazzi/settings-glass-bar.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.SETTINGS, {}, {}, opacity = .4f) {
                    SettingsScreen(SettingsDraft(settings), { _, _, _ -> }, {}, appearance.copy(glassBar = true), glance)
                }
            }
        }
    }

    /** The dark theme. */
    @Test
    @Config(qualifiers = "w400dp-h2400dp-night-xxhdpi")
    fun dark() {
        captureRoboImage("build/outputs/roborazzi/devices-dark.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) { Devices(sampleDevices, configured = true, keyProblem = true, groups = sampleGroups) }
            }
        }
    }

    /** Away, at the top of Controls. */
    @Test
    fun presenceAway() {
        captureRoboImage("build/outputs/roborazzi/presence-away.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) { Devices(sampleDevices, configured = true, presence = PresenceState(false, onChange = {})) }
            }
        }
    }

    /** Homey couldn't say whether you're home: no guess, tap to ask again. */
    @Test
    fun presenceFailed() {
        captureRoboImage("build/outputs/roborazzi/presence-failed.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) {
                    Devices(
                        sampleDevices, configured = true,
                        presence = PresenceState(null, onChange = {}, problem = "Couldn't ask Homey if you're home. Tap to try again."),
                    )
                }
            }
        }
    }

    /** Every device with a battery, lowest first, low ones in red. */
    @Test
    fun batteries() {
        captureRoboImage("build/outputs/roborazzi/batteries.png") {
            HomeyTheme(useSystemColours = false) {
                // Plus one just paired, with no reading yet: "Unknown", not "OK".
                val fresh = HomeyDevice("12", "Motion sensor", "Hallway", Kind.TOGGLE, "onoff", false, battery = mapOf("measure_battery" to null))
                BatteriesScreen(sampleDevices + fresh, complete = true, onBack = {})
            }
        }
    }

    /** The whole list didn't load: the note says so. */
    @Test
    fun batteriesPartial() {
        captureRoboImage("build/outputs/roborazzi/batteries-partial.png") {
            HomeyTheme(useSystemColours = false) {
                BatteriesScreen(sampleDevices.take(3), complete = false, onBack = {})
            }
        }
    }

    /**
     * On your watch, other states: the home/away switch just turned on with
     * nobody picked, and "A device or group" with none picked yet; then low batteries.
     */
    @Test
    @Config(qualifiers = "w400dp-h1300dp-xxhdpi")
    fun watchExtrasStates() {
        captureRoboImage("build/outputs/roborazzi/settings-watch-states.png") {
            HomeyTheme(useSystemColours = false) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(vertical = 16.dp),
                ) {
                    WatchExtrasGroup(watchExtras.copy(me = "", warnNeedsMe = false, faceShow = FACE_DEVICE, faceId = ""))
                    Spacer(Modifier.height(24.dp))
                    WatchExtrasGroup(watchExtras.copy(presence = false, warnNeedsMe = false, buzz = false, faceShow = FACE_BATTERY))
                }
            }
        }
    }

    /** Tall, so every sample device shows: lights, colour light, blinds and sensors. */
    @Test
    @Config(qualifiers = "w400dp-h2400dp-xxhdpi")
    fun allDevices() {
        captureRoboImage("build/outputs/roborazzi/devices-all.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) { Devices(sampleDevices, configured = true) }
            }
        }
    }

    @Test
    fun notSetUp() {
        captureRoboImage("build/outputs/roborazzi/not-set-up.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.CONTROLS, {}, {}) { Devices(emptyList(), configured = false) }
            }
        }
    }

    @Test
    fun flowsNoPermission() {
        captureRoboImage("build/outputs/roborazzi/flows-no-permission.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.FLOWS, {}, {}) { FlowsSample(emptyList(), running = emptySet(), error = FLOWS_FORBIDDEN) }
            }
        }
    }

    /** The Fold opened up: Controls (with its own bar) left, Settings right. */
    @Test
    @Config(qualifiers = "w820dp-h860dp-xxhdpi")
    fun unfolded() {
        val settings = Settings(ApplicationProvider.getApplicationContext()).apply {
            homeyAddress = "192.168.1.20"
            apiKey = "example-key"
        }
        captureRoboImage("build/outputs/roborazzi/unfolded.png") {
            HomeyTheme(useSystemColours = false) {
                TwoPaneFrame(
                    left = {
                        HomeyFrame(Tab.CONTROLS, {}, {}, tabs = LeftPaneTabs) { Devices(sampleDevices, configured = true) }
                    },
                    right = { SettingsScreen(draft = SettingsDraft(settings), onSave = { _, _, _ -> }, onWatch = {}, appearance = appearance, glance = glance) },
                )
            }
        }
    }

    /** Tall, so the whole page shows: the permissions warning on top, down to the lights warning. */
    @Test
    @Config(qualifiers = "w400dp-h3900dp-xxhdpi")
    fun settings() {
        val settings = Settings(ApplicationProvider.getApplicationContext()).apply {
            homeyAddress = "192.168.1.20"
            apiKey = "example-key"
        }
        captureRoboImage("build/outputs/roborazzi/settings.png") {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.SETTINGS, {}, {}) {
                    SettingsScreen(
                        draft = SettingsDraft(settings),
                        onSave = { _, _, _ -> },
                        onWatch = {},
                        appearance = appearance,
                        glance = glanceWithWarning,
                        missing = listOf(START_FLOWS, VIEW_PRESENCE, VIEW_USERS, VIEW_ZONES),
                        needed = neededPermissions(warnOn = true, warnWhen = WARN_ME),
                        groups = GroupsSettings(sampleGroups + DeviceGroup("g:old", "Hall", GroupType.ONOFF, listOf("4", "gone")), sampleDevices, {}, {}),
                        watch = watchExtras,
                        island = island,
                    )
                }
            }
        }
    }

    private val island = IslandSettings(
        link = IslandLink.NOT_ALLOWED,
        picked = listOf("1", "g:blinds", "6"),
        choices = islandChoices(sampleDevices, sampleGroups),
        knownNames = emptyMap(),
        onPick = {},
        onShown = {},
    )

    /** The page behind the Homey card, on the Island's black: after a failed tap, with lights, a plug and blinds. */
    @Test
    @Config(qualifiers = "w400dp-h600dp-xxhdpi")
    fun islandPage() {
        val rows = widgetRows(listOf("1", "2", "6", "g:lamps", "3", "5", "7", "off"), sampleDevices + sampleDevices.first { it.id == "7" }.let { it.copy(id = "off", name = "Thermostat").withValue("onoff", false) }, sampleGroups)
        captureRoboImage("build/outputs/roborazzi/island-page.png") {
            IslandTheme(Color(0xFFA8C7FA), dark = true) {
                Column(Modifier.background(Color.Black).padding(16.dp)) {
                    IslandPage(IslandState(rows, configured = true, picked = 8, error = "Couldn't change Floor lamp: Homey didn't answer"), { _, _ -> }, { _, _ -> }, { _, _ -> })
                }
            }
        }
    }

    /** Editing the lamps group: lights can be ticked, blinds and sensors are greyed out. */
    @Test
    @Config(qualifiers = "w400dp-h1000dp-xxhdpi")
    fun groupEditor() {
        captureRoboImage("build/outputs/roborazzi/group-editor.png") {
            HomeyTheme(useSystemColours = false) {
                // A member that became a sensor ("9") is listed apart so it can be unticked.
                val group = sampleGroups[0].copy(memberIds = sampleGroups[0].memberIds + "9")
                GroupEditor(GroupDraft().apply { open(group) }, group, sampleDevices, onSave = {}, onDelete = {}, onClose = {})
            }
        }
    }

    /**
     * The lights warning's other states: devices ticked by hand with the users
     * not allowed (away choices greyed out), "Choose…" with no starred lights,
     * then "I'm away" picked with a key that lacks View presence.
     */
    @Test
    @Config(qualifiers = "w400dp-h2800dp-xxhdpi")
    fun warnStates() {
        val warn = glanceWithWarning.warn!!
        val ticked = glanceWithWarning.copy(
            warn = warn.copy(
                devices = listOf("1"),
                whenChoice = WARN_ALWAYS,
                usersError = USERS_FORBIDDEN,
                usersForbidden = true,
            ),
        )
        val noLights = glanceWithWarning.copy(
            warn = warn.copy(devices = listOf("gone"), whenChoice = WARN_ALWAYS, candidates = emptyList()),
        )
        // The users loaded, but the key lacks View presence: away choices greyed out, with a hint.
        val noPresence = glanceWithWarning.copy(warn = warn.copy(awayScopesLack = true))
        captureRoboImage("build/outputs/roborazzi/settings-warn-states.png") {
            HomeyTheme(useSystemColours = false) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(vertical = 16.dp),
                ) {
                    GlanceGroup(ticked)
                    Spacer(Modifier.height(24.dp))
                    GlanceGroup(noLights)
                    Spacer(Modifier.height(24.dp))
                    GlanceGroup(noPresence)
                }
            }
        }
    }
}

private val sampleFlows = listOf(
    HomeyFlow("f1", "Good morning", "Morning", advanced = false),
    HomeyFlow("f2", "Coffee and news", "Morning", advanced = true),
    HomeyFlow("f3", "Open all blinds", "Morning", advanced = false),
    HomeyFlow("f4", "Leave home", "Away", advanced = true),
    HomeyFlow("f5", "Movie time", "", advanced = false),
).sortedWith(compareBy({ it.folder.isEmpty() }, { it.folder.lowercase() }, { it.name.lowercase() }))

@Composable
private fun FlowsSample(flows: List<HomeyFlow>, running: Set<String>, error: String? = null) {
    FlowsContent(
        flows = flows,
        running = running,
        started = setOf("f4"),
        loading = false,
        configured = true,
        error = error,
        message = null,
        onMessageShown = {},
        onRefresh = {},
        onSetUp = {},
        onRun = {},
        starred = listOf(StarredFlow("f4", "Leave home", true), StarredFlow("f1", "Good morning", false)),
        onStar = {},
    )
}

/**
 * The Flows screen with one Flow starting. Its spinner never stops, so the
 * clock is paused (otherwise the capture waits for the screen to settle forever).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class FlowsScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun flows() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.FLOWS, {}, {}) { FlowsSample(sampleFlows, running = setOf("f2")) }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/flows.png")
    }
}

/** The colour picker of a colour light, as a bottom sheet over the screen. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class LightSheetScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun lightSheet() {
        val bulb = HomeyDevice(
            "8", "Hue bulb", "Living room", Kind.TOGGLE, "onoff", true,
            extra = mapOf("dim" to 0.8, "light_hue" to 0.75, "light_saturation" to 0.7, "light_temperature" to 0.5, "light_mode" to "color"),
        )
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                LightSheet(bulb, onLight = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/light-sheet.png")
        // TalkBack says which slider it's on, not just a percentage.
        listOf("colour", "colour strength", "cool to warm").forEach { compose.onNodeWithContentDescription("Hue bulb $it").assertExists() }
    }

    /** "Send to watch" with big text and both notes: it scrolls, so the button stays on screen. */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun sendToWatchBigText() {
        RuntimeEnvironment.setFontScale(2f)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                WatchDialog(
                    GarminLink(context), Settings(context), starredCount = 6, flowCount = 2, groupCount = 1,
                    warnNote = USERS_FORBIDDEN, presenceNote = USERS_FORBIDDEN, onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/watch-dialog-big-text.png")
        compose.onAllNodes(hasScrollAction()).onFirst().assertExists()
    }

    /** The users didn't load: "Who are you?" offers to ask again, but not when the key isn't allowed to. */
    @Test
    fun usersCanBeAskedForAgain() {
        var asked = 0
        var retry by mutableStateOf<(() -> Unit)?>({ asked++ })
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                WatchExtrasGroup(
                    WatchExtras(
                        me = "", users = emptyList(), usersLoading = false, usersError = "Homey didn't answer", warnNeedsMe = true, onMe = {},
                        buzz = true, onBuzz = {}, presence = true, onPresence = {}, faceShow = FACE_BATTERY, faceId = "",
                        deviceOptions = emptyList(), tempOptions = emptyList(), onFace = { _, _ -> }, onRetryUsers = retry,
                    ),
                )
            }
        }
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, asked)
        retry = null
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }
}

/**
 * The Sorting tab: one list, and room folders with the rooms below. The
 * clock is paused like the Flows screenshot, so the capture doesn't wait on
 * animations.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h1200dp-xxhdpi")
class SortingScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val devices = listOf(
        HomeyDevice("1", "Ceiling light", "Living room", Kind.TOGGLE, "onoff", true, deviceClass = "light"),
        HomeyDevice("3", "Window blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.4),
        HomeyDevice("5", "Curtains", "Bedroom", Kind.UPDOWN, "windowcoverings_state", "idle"),
        HomeyDevice("6", "Coffee machine", "Kitchen", Kind.TOGGLE, "onoff", true),
        HomeyDevice("10", "Bedroom climate", "Bedroom", Kind.SENSOR, "measure_temperature", 21.5, extra = mapOf("measure_temperature" to 21.5)),
        HomeyDevice("12", "Garden lights", "", Kind.TOGGLE, "onoff", false, deviceClass = "light"),
    )
    private val groups = listOf(DeviceGroup("g:lamps", "Living room lamps", GroupType.ONOFF, listOf("1", "2")))
    private val flows = listOf(StarredFlow("f4", "Leave home", true), StarredFlow("f1", "Good morning", false))
    private val order = listOf("f:f1", "1", "g:lamps", "3", "6", "5", "10", "12", "f:f4")
    private val rooms = devices.associate { it.id to it.zone }.filterValues { it.isNotEmpty() }
    private val items = sortItems(order, devices, groups, flows)

    private fun capture(layout: String, file: String, open: Set<String> = emptySet(), toEnd: Boolean = false) {
        compose.mainClock.autoAdvance = false
        val listState = LazyListState()
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.SORTING, {}, {}) {
                    SortingContent(
                        items = items,
                        layout = layout,
                        rooms = sortRooms(listOf("Kitchen", "Living room", "Bedroom"), items, rooms),
                        actions = SortingActions(),
                        onControls = {},
                        openRooms = open,
                        listState = listState,
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        if (toEnd) {
            // As far down as it goes: the last row and the hint must clear the bar.
            compose.runOnUiThread { listState.requestScrollToItem(listState.layoutInfo.totalItemsCount - 1, 10_000) }
            compose.mainClock.advanceTimeBy(1_000)
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$file")
    }

    @Test
    fun sortingList() = capture(LAYOUT_LIST, "sorting-list.png")

    @Test
    fun sortingFolders() = capture(LAYOUT_FOLDERS, "sorting-folders.png", open = setOf("room:Living room"))

    /** A phone-sized screen scrolled to the end: nothing hides behind the floating bar. */
    @Test
    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    fun sortingListEnd() = capture(LAYOUT_LIST, "sorting-list-end.png", toEnd = true)

    @Test
    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    fun sortingFoldersEnd() = capture(LAYOUT_FOLDERS, "sorting-folders-end.png", open = setOf("other"), toEnd = true)

    /** One list shows every item and no rooms; room layouts show only Flows and groups at the top, then the rooms. */
    @Test
    fun sectionsFollowTheLayout() {
        var layout by mutableStateOf(LAYOUT_LIST)
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                SortingContent(
                    items = items,
                    layout = layout,
                    rooms = sortRooms(listOf("Kitchen", "Living room", "Bedroom"), items, rooms),
                    actions = SortingActions(),
                    onControls = {},
                )
            }
        }
        compose.onNodeWithText("Window blind").assertExists()
        compose.onNodeWithText("Rooms").assertDoesNotExist()
        layout = LAYOUT_FOLDERS
        compose.onNodeWithText("Rooms").assertExists()
        compose.onNodeWithText("Top of the list").assertExists()
        compose.onNodeWithText("Good morning").assertExists()
        // Devices sit in their rooms, which start closed.
        compose.onNodeWithText("Window blind").assertDoesNotExist()
        compose.onNodeWithText("Living room").performClick()
        compose.onNodeWithText("Window blind").assertExists()
        compose.onNodeWithText("Other").assertExists()
    }

    /** Android's largest text: the watch button stays on the screen, and the tabs keep their names for TalkBack. */
    @Test
    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    fun bigTextKeepsTheBarOnScreen() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            HomeyTheme(useSystemColours = false) { HomeyFrame(Tab.CONTROLS, {}, {}) {} }
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithContentDescription("Send to watch").fetchSemanticsNode()
        // Its place and size as laid out: boundsInRoot would already be cut off at the edge.
        assertTrue(button.positionInRoot.x + button.size.width <= screen.right)
        compose.onNodeWithText("Controls").assertExists()
    }

    /** TalkBack's "Move up" / "Move down" sit on nodes it focuses: the row's text and its handle. */
    @Test
    fun moveActionsForTalkBack() {
        val moves = mutableListOf<Pair<String, String>>()
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                SortingContent(
                    items = items,
                    layout = LAYOUT_LIST,
                    rooms = emptyList(),
                    actions = SortingActions(onMoveItem = { a, b -> moves += a to b }),
                    onControls = {},
                )
            }
        }
        fun actions(node: SemanticsNodeInteraction) =
            node.fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }
        val text = actions(compose.onNodeWithText("Window blind"))
        val handle = actions(compose.onNodeWithContentDescription("Drag to move Window blind"))
        assertEquals(listOf("Move up", "Move down"), text.map { it.label })
        assertEquals(listOf("Move up", "Move down"), handle.map { it.label })
        compose.runOnIdle {
            assertTrue(text.first { it.label == "Move up" }.action())
            assertTrue(handle.first { it.label == "Move down" }.action())
        }
        // Window blind ("3") is after the lamps group and before the coffee machine.
        assertEquals(listOf("3" to "g:lamps", "3" to "6"), moves)
        // The first row can only move down.
        assertEquals(listOf("Move down"), actions(compose.onNodeWithText("Good morning")).map { it.label })
    }

    /** In a room, Move up / Move down stay inside the room; rooms move among rooms, "Other" not at all. */
    @Test
    fun roomMovesForTalkBack() {
        val inRoom = mutableListOf<Pair<String, String>>()
        val roomMoves = mutableListOf<Pair<String, String>>()
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                SortingContent(
                    items = items,
                    layout = LAYOUT_FOLDERS,
                    rooms = sortRooms(listOf("Kitchen", "Living room", "Bedroom"), items, rooms),
                    actions = SortingActions(onMoveInRoom = { a, b -> inRoom += a to b }, onMoveRoom = { a, b -> roomMoves += a to b }),
                    onControls = {},
                    openRooms = setOf("room:Living room"),
                )
            }
        }
        fun actions(node: SemanticsNodeInteraction) =
            node.fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }
        // Ceiling light is first in Living room, whatever comes before it in the whole list.
        val light = actions(compose.onNodeWithContentDescription("Drag to move Ceiling light"))
        assertEquals(listOf("Move down"), light.map { it.label })
        val room = actions(compose.onNodeWithContentDescription("Drag to move Living room"))
        assertEquals(listOf("Move up", "Move down"), room.map { it.label })
        compose.runOnIdle {
            assertTrue(light.first().action())
            assertTrue(room.first { it.label == "Move up" }.action())
        }
        assertEquals(listOf("1" to "3"), inRoom)
        assertEquals(listOf("Living room" to "Kitchen"), roomMoves)
        compose.onNodeWithContentDescription("Drag to move Other").assertDoesNotExist()
    }

    /** "Sort A–Z" sorts at once and offers Undo in a snackbar. */
    @Test
    fun sortAZWithUndo() {
        var sorted = 0
        var undone = 0
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                SortingContent(
                    items = items,
                    layout = LAYOUT_LIST,
                    rooms = emptyList(),
                    actions = SortingActions(onSortAZ = { sorted++ }, onUndoSort = { undone++ }),
                    onControls = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Sort A to Z").performClick()
        compose.onNodeWithText("Sorted A–Z").assertExists()
        assertEquals(1, sorted)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(1, undone)
    }

    @Test
    fun sortingEmpty() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(Tab.SORTING, {}, {}) {
                    SortingContent(emptyList(), LAYOUT_LIST, emptyList(), SortingActions(), onControls = {})
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/sorting-empty.png")
    }
}

/** Choosing devices for the Island: a dialog, so its own compose rule. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class IslandPickerTest {

    @get:Rule
    val compose = createComposeRule()

    private val devices = (1..10).map { HomeyDevice("$it", "Lamp $it", "Living room", Kind.TOGGLE, "onoff", false, deviceClass = "light") }

    @Test
    fun ticksChooseUpToTheLimit() {
        var picked by mutableStateOf((1..7).map { "$it" })
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    IslandGroup(IslandSettings(IslandLink.CONNECTED, picked, islandChoices(devices, emptyList()), emptyMap(), { picked = it }, {}))
                }
            }
        }
        compose.onNodeWithContentDescription("Remove Lamp 1").performClick()
        assertEquals((2..7).map { "$it" }, picked)
        compose.onNodeWithContentDescription("Move Lamp 3 up").performClick()
        assertEquals(listOf("3", "2", "4", "5", "6", "7"), picked)
        compose.onNodeWithText("Choose").performClick()
        compose.onNodeWithText("Lamp 1").performClick()
        compose.onNodeWithText("Lamp 8").performClick()
        assertEquals(listOf("3", "2", "4", "5", "6", "7", "1", "8"), picked)
        captureScreenRoboImage("build/outputs/roborazzi/island-picker.png")
        compose.onNodeWithText("8 of 8 chosen").assertExists()
    }
}
