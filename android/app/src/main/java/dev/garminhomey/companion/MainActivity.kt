package dev.garminhomey.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.garminhomey.companion.ui.Appearance
import dev.garminhomey.companion.ui.BatteriesScreen
import dev.garminhomey.companion.ui.WatchExtras
import dev.garminhomey.companion.ui.temperatureOptions
import dev.garminhomey.companion.ui.DevicesScreen
import dev.garminhomey.companion.ui.FlowsScreen
import dev.garminhomey.companion.ui.LeftPaneTabs
import dev.garminhomey.companion.ui.GlanceSettings
import dev.garminhomey.companion.ui.GroupsSettings
import dev.garminhomey.companion.ui.glanceOptions
import dev.garminhomey.companion.ui.glanceSummary
import dev.garminhomey.companion.ui.lightsOnCount
import dev.garminhomey.companion.ui.warnCandidates
import dev.garminhomey.companion.ui.WarnSettings
import dev.garminhomey.companion.ui.HomeyFrame
import dev.garminhomey.companion.ui.HomeyTheme
import dev.garminhomey.companion.ui.IslandSettings
import dev.garminhomey.companion.ui.islandChoices
import dev.garminhomey.companion.ui.SettingsScreen
import dev.garminhomey.companion.ui.SortingScreen
import dev.garminhomey.companion.ui.Tab
import dev.garminhomey.companion.ui.TwoPaneFrame
import dev.garminhomey.companion.ui.TwoPaneMinWidth
import dev.garminhomey.companion.ui.WatchDialog

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: HomeyViewModel = viewModel()
            HomeyTheme(useSystemColours = vm.useSystemColours, seed = Color(vm.themeColour)) {
                HomeyApp(vm)
            }
        }
    }
}

@Composable
fun HomeyApp(vm: HomeyViewModel) {
    val garmin = vm.garmin
    // Back in the app: reload devices if the list is over a minute old.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshIfStale() }
    // Not set up yet: start on Settings.
    var tab by rememberSaveable { mutableStateOf(if (vm.settings.isConfigured) Tab.CONTROLS else Tab.SETTINGS) }
    var showWatch by rememberSaveable { mutableStateOf(false) }
    // The Batteries screen, opened from the battery button on Controls.
    var showBatteries by rememberSaveable { mutableStateOf(false) }
    val batteries: @Composable () -> Unit = {
        BatteriesScreen(vm.devices, complete = vm.devicesComplete, onBack = { showBatteries = false })
    }

    BoxWithConstraints {
        if (maxWidth >= TwoPaneMinWidth) {
            // Unfolded: Controls, Flows or Sorting left of the fold (picked in its own bar), Settings right of it.
            val left = if (tab in LeftPaneTabs) tab else Tab.CONTROLS
            BackHandler(enabled = left != Tab.CONTROLS) { tab = Tab.CONTROLS }
            TwoPaneFrame(
                left = {
                    if (showBatteries) {
                        batteries()
                    } else {
                        HomeyFrame(tab = left, onTab = { tab = it }, onSendToWatch = { showWatch = true }, tabs = LeftPaneTabs, opacity = vm.seeThrough) { current ->
                            when (current) {
                                Tab.FLOWS -> FlowsScreen(vm = vm, onSetUp = null)
                                Tab.SORTING -> SortingScreen(vm = vm, onControls = { tab = Tab.CONTROLS })
                                else -> DevicesScreen(
                                    vm = vm,
                                    onSetUp = null,
                                    onWatch = { showWatch = true },
                                    onBatteries = { showBatteries = true },
                                )
                            }
                        }
                    }
                },
                right = {
                    SettingsScreen(
                        draft = vm.draft,
                        onSave = { address, homeyId, apiKey -> vm.saveSettings(address, homeyId, apiKey) },
                        onWatch = { showWatch = true },
                        appearance = vm.appearance(),
                        glance = vm.glance(),
                        missing = vm.keyMissing,
                        needed = vm.keyNeeded,
                        groups = vm.groupsSettings(),
                        watch = vm.watchExtras(),
                        island = vm.islandSettings(),
                    )
                },
            )
        } else if (showBatteries) {
            batteries()
        } else {
            OnePane(vm, tab, { tab = it }, { showWatch = true }, { showBatteries = true })
        }
    }

    if (showWatch) {
        WatchDialog(
            garmin = garmin,
            settings = vm.settings,
            starredCount = vm.favourites.count { !isGroupId(it) },
            flowCount = vm.starredFlows.size,
            groupCount = vm.favourites.count { id -> vm.groups.any { it.id == id } },
            warnNote = vm.awayProblem,
            presenceNote = vm.presenceProblem,
            onDismiss = { showWatch = false },
        )
    }
}

private fun HomeyViewModel.groupsSettings() = GroupsSettings(groups, devices, ::saveGroup, ::deleteGroup, groupDraft)

private fun HomeyViewModel.islandSettings() =
    IslandSettings(islandLink, islandIds, islandChoices(devices, groups), islandNames, ::pickIsland, ::checkIsland)

private fun HomeyViewModel.appearance() =
    Appearance(useSystemColours, themeColour, ::setSystemColours, ::pickThemeColour, glassBar, barOpacity, ::showGlassBar, ::pickBarOpacity)

/** Of the see-through bar; null for a solid one. */
private val HomeyViewModel.seeThrough get() = (barOpacity / 100f).takeIf { glassBar }

/** The watch loads only the starred devices when there are any, so the summary is over those. */
private fun HomeyViewModel.glance(): GlanceSettings {
    val shown = if (favourites.isEmpty()) devices else devices.filter { it.id in favourites }
    val warn = WarnSettings(
        on = warnOn,
        devices = warnDevices,
        whenChoice = warnWhen,
        user = meUser,
        candidates = warnCandidates(favourites, devices),
        usersError = usersError,
        lightsOn = lightsOnCount(devices, favourites, warnDevices),
        onOn = ::pickWarnOn,
        onDevices = ::pickWarnDevices,
        onWhen = ::pickWarnWhen,
        usersForbidden = usersForbidden,
        awayScopesLack = awayScopesLack,
        onRetryUsers = ::loadUsers,
    )
    return GlanceSettings(glanceLines, glanceOptions(favourites, devices, groups), glanceSummary(shown), ::setGlanceLine, warn)
}

private fun HomeyViewModel.watchExtras() = WatchExtras(
    me = meUser,
    users = users,
    usersLoading = usersLoading,
    usersError = usersError,
    warnNeedsMe = warnOn && warnWhen == WARN_ME,
    onMe = ::pickMe,
    buzz = buzz,
    onBuzz = ::pickBuzz,
    presence = presenceOn,
    onPresence = ::pickPresenceOn,
    faceShow = faceShow,
    faceId = faceId,
    deviceOptions = glanceOptions(favourites, devices, groups),
    tempOptions = temperatureOptions(devices),
    onFace = ::pickFace,
    onRetryUsers = if (usersForbidden) null else ::loadUsers,
)

/** Folded or a normal phone: one screen at a time, picked in the bar. */
@Composable
private fun OnePane(vm: HomeyViewModel, tab: Tab, setTab: (Tab) -> Unit, onWatch: () -> Unit, onBatteries: () -> Unit) {
    // Back from Flows, Sorting or Settings goes to Controls, like most tabbed apps.
    BackHandler(enabled = tab != Tab.CONTROLS && vm.settings.isConfigured) { setTab(Tab.CONTROLS) }

    HomeyFrame(tab = tab, onTab = setTab, onSendToWatch = onWatch, opacity = vm.seeThrough) { current ->
        when (current) {
            Tab.CONTROLS -> DevicesScreen(
                vm = vm,
                onSetUp = { setTab(Tab.SETTINGS) },
                onWatch = onWatch,
                onKeyProblem = { setTab(Tab.SETTINGS) },
                onBatteries = onBatteries,
            )
            Tab.FLOWS -> FlowsScreen(vm = vm, onSetUp = { setTab(Tab.SETTINGS) })
            Tab.SORTING -> SortingScreen(vm = vm, onControls = { setTab(Tab.CONTROLS) })
            Tab.SETTINGS -> SettingsScreen(
                draft = vm.draft,
                onSave = { address, homeyId, apiKey ->
                    vm.saveSettings(address, homeyId, apiKey)
                    setTab(Tab.CONTROLS)
                },
                onWatch = onWatch,
                appearance = vm.appearance(),
                glance = vm.glance(),
                missing = vm.keyMissing,
                needed = vm.keyNeeded,
                groups = vm.groupsSettings(),
                watch = vm.watchExtras(),
                island = vm.islandSettings(),
            )
        }
    }
}
