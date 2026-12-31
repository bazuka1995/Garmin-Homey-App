package dev.garminhomey.companion

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.garminhomey.companion.ui.GroupDraft
import dev.garminhomey.companion.ui.SettingsDraft
import dev.garminhomey.companion.ui.sortItems
import dev.garminhomey.companion.island.IslandHome
import dev.garminhomey.companion.widget.WidgetStore
import dev.garminhomey.companion.widget.mergeWidgetRows
import dev.garminhomey.companion.widget.widgetRows
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class HomeyViewModel(app: Application) : AndroidViewModel(app) {

    val settings = Settings(app)
    private val api = HomeyApi(settings)

    /** The link to the watch. Kept here so folding or unfolding the phone doesn't restart it. */
    val garmin = GarminLink(app).also { it.start() }

    /** What's typed in Settings but not saved yet; kept here so it survives tab switches and folding. */
    val draft = SettingsDraft(settings)

    /** The group editor's open group, name and ticks; kept here for the same reason. */
    val groupDraft = GroupDraft()

    override fun onCleared() {
        garmin.stop()
    }

    var devices by mutableStateOf<List<HomeyDevice>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    /** Homey's whole device list has loaded at least once (the Batteries screen says when not). */
    var devicesComplete by mutableStateOf(false)
        private set
    /** Every device ID in Homey's last whole list, even ones the app can't show; null until it has loaded. */
    var homeyIds by mutableStateOf<Set<String>?>(null)
        private set
    /** The last device load got the rooms too; when not, the saved rooms are kept. */
    private var zonesLoaded = false
    /** Short message for a snackbar, e.g. an error. Cleared once shown. */
    var message by mutableStateOf<String?>(null)
    var favourites by mutableStateOf(settings.favourites)
        private set

    var useSystemColours by mutableStateOf(settings.useSystemColours)
        private set
    var themeColour by mutableStateOf(settings.themeColour)
        private set

    fun setSystemColours(on: Boolean) {
        useSystemColours = on
        settings.useSystemColours = on
        widgetColoursChanged()
    }

    fun pickThemeColour(argb: Int) {
        themeColour = argb
        settings.themeColour = argb
        widgetColoursChanged()
    }

    var glassBar by mutableStateOf(settings.glassBar)
        private set
    var barOpacity by mutableStateOf(settings.barOpacity)
        private set

    fun showGlassBar(on: Boolean) {
        glassBar = on
        settings.glassBar = on
    }

    fun pickBarOpacity(percent: Int) {
        barOpacity = percent
        settings.barOpacity = percent
    }

    /** The home-screen widget follows the app's colours. */
    private fun widgetColoursChanged() {
        viewModelScope.launch { WidgetStore.coloursChanged(getApplication()) }
    }

    /**
     * Each load takes a ticket; only the newest ticket's answer is used. Saving
     * new settings cancels the loads under way and takes new tickets, so an
     * answer for the old key can't overwrite the new one.
     */
    private var devicesTicket = 0
    private var devicesJob: Job? = null

    /** When the last device load started (SystemClock.elapsedRealtime), for [refreshIfStale]. */
    private var lastLoadAt = 0L

    /**
     * Back in the foreground: load again if the last load is over a minute old
     * and none is running, so the widget isn't sent an old list. Quiet: no
     * snackbar if it fails (the list stays as it was).
     */
    fun refreshIfStale() {
        if (!settings.isConfigured || loading) return
        if (lastLoadAt != 0L && SystemClock.elapsedRealtime() - lastLoadAt < STALE_MS) return
        refresh(quiet = true)
    }

    fun refresh() = refresh(quiet = false)

    private fun refresh(quiet: Boolean) {
        devicesJob?.cancel()
        val ticket = ++devicesTicket
        loading = true
        val startedAt = SystemClock.elapsedRealtime()
        lastLoadAt = startedAt
        // Home or away changes (and others can change it): ask on every refresh,
        // on its own, so the card works even when the devices don't load.
        loadPresence()
        devicesJob = viewModelScope.launch {
            try {
                val result = api.devices()
                if (ticket != devicesTicket) return@launch
                // Homey may have answered before a change the user just made reached
                // it: keep showing that change rather than the older value.
                val loaded = result.devices.withValues(changesSince(startedAt, result.devices))
                devices = loaded
                devicesComplete = true
                homeyIds = result.existing.ifEmpty { null }
                zonesLoaded = result.zonesLoaded
                // Every device loaded: members Homey no longer lists leave their groups.
                // Their types follow their members' capabilities, which can change.
                saveGroups(retypeGroups(pruneGroups(groups, result.existing), loaded))
                saveDeviceRooms()
                syncWidget(loaded = true)
                checkKey()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != devicesTicket) return@launch
                val text = e.message ?: "Something went wrong"
                if (!quiet) message = text
                syncWidget(error = text)
                // Reached Homey but not allowed: the key's permissions say why.
                if ((e as? HomeyException)?.code == 403) checkKey()
            } finally {
                if (ticket == devicesTicket) loading = false
            }
        }
    }

    fun saveSettings(address: String, homeyId: String, apiKey: String) {
        val otherHomey = address != settings.homeyAddress || homeyId != settings.homeyId || apiKey != settings.apiKey
        settings.homeyAddress = address
        settings.homeyId = homeyId
        settings.apiKey = apiKey
        settings.preferredBase = 0
        draft.reset(settings)
        if (otherHomey) {
            // Maybe another Homey: its devices aren't these. Until they load,
            // nothing may send the old IDs with the new key (the widget included).
            devices = emptyList()
            devicesComplete = false
            homeyIds = null
            zonesLoaded = false
            sending.clear()
            confirmed.clear()
            readBacks.values.forEach { it.cancel() }
            readBacks.clear()
        }
        // The widget shows "Open Homey to set up" until there's an address and key.
        syncWidget(reset = otherHomey)
        // Forget what the old key could do and see.
        scopesJob?.cancel()
        scopesTicket++
        grantedScopes = null
        usersJob?.cancel()
        usersTicket++
        users = emptyList()
        usersError = null
        usersForbidden = false
        usersLoading = false
        // Nor whether you're home: refresh() asks again.
        forgetPresence()
        refresh()
        // Another Homey or key may have other users: check the saved "Who are you?"
        // now, even if devices don't load.
        if (usersWanted) loadUsers()
        // A new key may see different Flows: load them again if they were open.
        flowsJob?.cancel()
        flowsTicket++
        flowsLoading = false
        flows = emptyList()
        flowsError = null
        if (flowsWanted) loadFlows()
    }

    /** The key's scopes from Homey; null until known, or if Homey didn't say. */
    var grantedScopes by mutableStateOf<List<String>?>(null)
        private set
    private var scopesTicket = 0
    private var scopesJob: Job? = null

    /**
     * Permissions the key lacks for what the app does, required ones first.
     * Empty when they're all there, or when the scopes couldn't be read.
     */
    val keyMissing: List<Permission>
        get() {
            val granted = grantedScopes ?: return emptyList()
            val missing = missingPermissions(granted, keyNeeded)
            // Only optional ones missing: nothing to warn about.
            return if (missing.all { it.optional }) emptyList() else missing
        }

    /** Every permission the app uses with the current settings, for the missing-permissions card. */
    val keyNeeded: List<Permission>
        get() = neededPermissions(warnOn, warnWhen, presenceOn)

    /** Something uses Homey's users: the lights warning, or the home/away switch. */
    private val usersWanted: Boolean
        get() = warnOn || presenceOn

    /** Reads the key's scopes, and Homey's users when "Who are you?" needs them. */
    private fun checkKey() {
        scopesJob?.cancel()
        val ticket = ++scopesTicket
        scopesJob = viewModelScope.launch {
            try {
                val scopes = api.scopes()
                if (ticket == scopesTicket) grantedScopes = scopes
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Couldn't tell: show no warning rather than a wrong one.
            }
        }
        if (usersWanted && users.isEmpty()) loadUsers()
    }

    /** Homey's users, for "Who are you?". */
    var users by mutableStateOf<List<HomeyUser>>(emptyList())
        private set
    var usersLoading by mutableStateOf(false)
        private set
    /** Why the users couldn't be loaded, e.g. the key isn't allowed. */
    var usersError by mutableStateOf<String?>(null)
        private set
    /** Homey said no to the users list: the key lacks View users. */
    var usersForbidden by mutableStateOf(false)
        private set
    private var usersTicket = 0
    private var usersJob: Job? = null

    /**
     * The key can't see who's home: Homey said no to the users list, or the key
     * lacks View presence or View users. Then the away choices can't work.
     */
    val awayBlocked: Boolean get() = usersForbidden || awayScopesLack

    /** The key's permissions are known and lack View presence or View users. */
    val awayScopesLack: Boolean
        get() = grantedScopes?.let { missingPermissions(it, listOf(VIEW_PRESENCE, VIEW_USERS)).isNotEmpty() } == true

    /**
     * Why "I'm away" or "Everyone is away" can't work now, or null when it can
     * (or isn't picked). Then the watch is sent "Always" instead, and the watch
     * dialog says why.
     */
    val awayProblem: String?
        get() {
            if (!warnOn || warnWhen == WARN_ALWAYS) return null
            return when {
                awayBlocked ->
                    "Your API key can't see who's home, so the watch will warn about lights whenever they're on."
                warnWhen == WARN_ME && meUser.isBlank() ->
                    "Pick who you are under On your watch in Settings. Until then the watch warns about lights whenever they're on."
                else -> null
            }
        }

    /** Why the watch won't show the home/away switch, or null. */
    val presenceProblem: String?
        get() = if (presenceOn && meUser.isBlank()) {
            "Pick who you are under On your watch in Settings to show the home/away switch."
        } else null

    fun loadUsers() {
        if (!settings.isConfigured || usersLoading) return
        val ticket = ++usersTicket
        usersLoading = true
        usersJob = viewModelScope.launch {
            try {
                val loaded = api.users()
                if (ticket != usersTicket) return@launch
                users = loaded
                usersError = null
                usersForbidden = false
                // The saved user isn't on this Homey (e.g. after switching Homey): pick again.
                if (meUser.isNotEmpty() && loaded.none { it.id == meUser }) pickMe("")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != usersTicket) return@launch
                usersError = e.message ?: "Couldn't load Homey's users"
                usersForbidden = (e as? HomeyException)?.code == 403
            } finally {
                if (ticket == usersTicket) usersLoading = false
            }
        }
    }

    var warnOn by mutableStateOf(settings.warnOn)
        private set
    var warnDevices by mutableStateOf(settings.warnDevices)
        private set
    var warnWhen by mutableStateOf(settings.warnWhen)
        private set
    fun pickWarnOn(on: Boolean) {
        warnOn = on
        settings.warnOn = on
        if (on && users.isEmpty()) loadUsers()
    }

    /** "Who are you?": shared by the lights warning and the home/away switch. */
    var meUser by mutableStateOf(settings.meUser)
        private set

    fun pickMe(id: String) {
        if (id == meUser) return
        meUser = id
        settings.meUser = id
        // Someone else: whether they're home is another question.
        forgetPresence()
        loadPresence()
    }

    /** The watch vibrates when done. */
    var buzz by mutableStateOf(settings.buzz)
        private set

    fun pickBuzz(on: Boolean) {
        buzz = on
        settings.buzz = on
    }

    /** The home/away switch, on the watch and on top of Controls. */
    var presenceOn by mutableStateOf(settings.presenceOn)
        private set

    fun pickPresenceOn(on: Boolean) {
        presenceOn = on
        settings.presenceOn = on
        if (on) {
            if (users.isEmpty()) loadUsers()
            loadPresence()
        }
    }

    /** What the watch face data field shows, and the device it shows ("" for lights on). */
    var faceShow by mutableStateOf(settings.faceShow)
        private set
    var faceId by mutableStateOf(settings.faceId)
        private set

    fun pickFace(show: String, id: String) {
        if (show !in FACE_CHOICES) return
        faceShow = show
        faceId = if (faceNeedsId(show)) id else ""
        settings.faceShow = faceShow
        settings.faceId = faceId
    }

    /** You're home (true) or away (false); null until Homey says. */
    var meHome by mutableStateOf<Boolean?>(null)
        private set
    /** Asking Homey whether you're home. */
    var presenceLoading by mutableStateOf(false)
        private set
    /** Why Homey couldn't say whether you're home; the card shows it rather than guess. */
    var meHomeError by mutableStateOf<String?>(null)
        private set

    /** Same idea as [devicesTicket]; a home/away change also takes one, so an older answer can't undo it. */
    private var presenceTicket = 0
    private var presenceJob: Job? = null

    /** The home/away value being sent to Homey, or null when nothing is on its way. */
    private var presenceSending: Boolean? = null
    private var presenceCount = 0
    /** While a change is on its way: what Homey is known to have, to go back to if it fails. */
    private var presenceHas: Boolean? = null
    /** One at a time, in order, so a quick second tap can't reach Homey first. */
    private val presenceLock = Mutex()

    /** Someone else, or another Homey: what's on its way says nothing about them. */
    private fun forgetPresence() {
        presenceJob?.cancel()
        presenceTicket++
        presenceLoading = false
        presenceCount++
        presenceSending = null
        presenceHas = null
        meHome = null
        meHomeError = null
    }

    /** Asks Homey whether you're home, for the card on Controls. */
    fun loadPresence() {
        val me = meUser
        if (!settings.isConfigured || !presenceOn || me.isBlank()) return
        presenceJob?.cancel()
        val ticket = ++presenceTicket
        presenceLoading = true
        presenceJob = viewModelScope.launch {
            try {
                val home = api.present(me)
                if (ticket != presenceTicket || me != meUser) return@launch
                // A change on its way wins over what Homey had a moment ago.
                presenceHas = home
                meHome = presenceSending ?: home
                meHomeError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != presenceTicket || me != meUser) return@launch
                meHomeError = if ((e as? HomeyException)?.code == 403) {
                    e.message
                } else {
                    "Couldn't ask Homey if you're home. Tap to try again."
                }
            } finally {
                if (ticket == presenceTicket) presenceLoading = false
            }
        }
    }

    /**
     * Tells Homey you're home or away. Shown straight away; if Homey refuses,
     * goes back to what Homey has, unless a newer change is on its way.
     */
    fun setPresent(present: Boolean) {
        val me = meUser
        if (me.isBlank()) return
        if (presenceSending == null) presenceHas = meHome
        val send = ++presenceCount
        presenceSending = present
        // An answer asked for before this change is out of date: drop it.
        presenceJob?.cancel()
        presenceTicket++
        presenceLoading = false
        meHome = present
        meHomeError = null
        viewModelScope.launch {
            presenceLock.withLock {
                if (send != presenceCount) return@withLock // a newer tap is waiting: it sends instead
                try {
                    api.setPresent(me, present)
                    if (me == meUser) presenceHas = present
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (send == presenceCount) meHome = presenceHas
                    message = e.message ?: "Couldn't tell Homey"
                } finally {
                    if (send == presenceCount) {
                        presenceSending = null
                        // A refresh asked while this was on its way may bring the old answer: ask again.
                        if (presenceLoading) loadPresence()
                    }
                }
            }
        }
    }

    /** Empty means every starred device that switches on and off. */
    fun pickWarnDevices(ids: List<String>) {
        warnDevices = ids
        settings.warnDevices = ids
    }

    fun pickWarnWhen(choice: String) {
        if (choice !in WARN_CHOICES) return
        warnWhen = choice
        settings.warnWhen = choice
        if (choice != WARN_ALWAYS && users.isEmpty()) loadUsers()
    }

    var flows by mutableStateOf<List<HomeyFlow>>(emptyList())
        private set
    var flowsLoading by mutableStateOf(false)
        private set
    /** Why no Flows could be loaded, shown on the Flows screen. */
    var flowsError by mutableStateOf<String?>(null)
        private set
    /** Flows being started now, and those just started (for a brief check mark). */
    var runningFlows by mutableStateOf<Set<String>>(emptySet())
        private set
    var startedFlows by mutableStateOf<Set<String>>(emptySet())
        private set
    private var flowsWanted = false

    /** The Flows tab was opened: load once; refresh loads again. */
    fun openFlows() {
        if (!flowsWanted) {
            flowsWanted = true
            loadFlows()
        }
    }

    /** Same idea as [devicesTicket]: only the newest Flows load counts. */
    private var flowsTicket = 0
    private var flowsJob: Job? = null

    fun loadFlows() {
        flowsWanted = true
        if (!settings.isConfigured || flowsLoading) return
        val ticket = ++flowsTicket
        flowsLoading = true
        flowsJob = viewModelScope.launch {
            try {
                val loaded = api.flows()
                if (ticket != flowsTicket) return@launch
                flows = loaded.flows
                flowsError = null
                saveStarredFlows(pruneStarredFlows(starredFlows, loaded))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket != flowsTicket) return@launch
                val text = e.message ?: "Couldn't load Flows"
                if (flows.isEmpty()) flowsError = text else message = text
            } finally {
                if (ticket == flowsTicket) flowsLoading = false
            }
        }
    }

    /** Each run of a Flow gets a number, so an older run can't clear a newer run's "Started". */
    private var runCount = 0
    private val latestRun = mutableMapOf<String, Int>()

    fun runFlow(flow: HomeyFlow) {
        if (flow.id in runningFlows) return // a second tap while it's starting
        runningFlows = runningFlows + flow.id
        val run = ++runCount
        latestRun[flow.id] = run
        viewModelScope.launch {
            try {
                api.runFlow(flow)
                message = "Started ${flow.name}"
                startedFlows = startedFlows + flow.id
                runningFlows = runningFlows - flow.id
                delay(2_000)
                if (latestRun[flow.id] == run) startedFlows = startedFlows - flow.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Couldn't start ${flow.name}"
                if (latestRun[flow.id] == run) startedFlows = startedFlows - flow.id
            } finally {
                // Not a newer run's, started while this one still showed its check mark.
                if (latestRun[flow.id] == run) runningFlows = runningFlows - flow.id
            }
        }
    }

    /** Flows starred for the watch, in starred order. */
    var starredFlows by mutableStateOf(settings.starredFlows)
        private set

    private fun saveStarredFlows(list: List<StarredFlow>) {
        if (list == starredFlows) return
        starredFlows = list
        settings.starredFlows = list
        syncOrder()
    }

    /** Takes a Flow off the watch (the remove button on the Sorting tab). */
    fun unstarFlow(flowId: String) {
        saveStarredFlows(starredFlows.filterNot { it.id == flowId })
    }

    fun toggleStarFlow(flow: HomeyFlow) {
        val starred = starredFlows.any { it.matches(flow) }
        saveStarredFlows(
            if (starred) starredFlows.filterNot { it.matches(flow) }
            else starredFlows + StarredFlow(flow.id, flow.name, flow.advanced)
        )
    }

    fun setOn(device: HomeyDevice, on: Boolean) = change(device, on)

    fun setPercent(device: HomeyDevice, percent: Int) = change(device, percent / 100.0)

    fun setState(device: HomeyDevice, state: String) = change(device, state)

    /** Thermostat: target temperature, mode, fan speed or power ([cap] is the capability). */
    fun setClimate(device: HomeyDevice, cap: String, value: Any) = change(device, value, cap)

    /** A light's brightness, 0..100. */
    fun setDim(device: HomeyDevice, percent: Int) = change(device, percent / 100.0, "dim")

    /**
     * A light's colour or white temperature: several capabilities at once
     * (e.g. light_hue, light_saturation and light_mode), sent one after another
     * in the order given.
     */
    fun setLight(device: HomeyDevice, values: Map<String, Any>) = changeAll(device, values)

    /** Shows the change straight away, and undoes it if Homey refuses. */
    private fun change(device: HomeyDevice, value: Any, cap: String = device.capability) =
        changeAll(device, mapOf(cap to value))

    /** Device groups made in Settings, in the order they were made. */
    var groups by mutableStateOf(settings.groups)
        private set

    private fun saveGroups(list: List<DeviceGroup>) {
        if (list == groups) return
        val changed = list.filter { it !in groups }.map { it.id }
        groups = list
        settings.groups = list
        // A deleted group leaves the Island too.
        val left = islandIds.filter { id -> !isGroupId(id) || list.any { it.id == id } }
        if (left != islandIds) pickIsland(left)
        syncOrder()
        syncWidget(changed = changed)
    }

    /** Adds [group], or replaces the group with its ID. A new group is starred, so it goes to the watch. */
    fun saveGroup(group: DeviceGroup) {
        val isNew = groups.none { it.id == group.id }
        saveGroups(if (groups.any { it.id == group.id }) groups.map { if (it.id == group.id) group else it } else groups + group)
        if (isNew && group.id !in favourites) toggleFavourite(group.id)
    }

    fun deleteGroup(id: String) {
        // Unstar it first, which also takes it off the glance.
        if (id in favourites) toggleFavourite(id)
        saveGroups(groups.filterNot { it.id == id })
    }

    /** Switches every member of a group on or off. */
    fun setGroupOn(group: DeviceGroup, on: Boolean) = changeGroup(group, mapOf("onoff" to on))

    /** Brightness of every member, 0..100. */
    fun setGroupDim(group: DeviceGroup, percent: Int) = changeGroup(group, mapOf("dim" to percent / 100.0))

    /** Position of every blind, 0..100. */
    fun setGroupPercent(group: DeviceGroup, percent: Int) = changeGroup(group, mapOf("windowcoverings_set" to percent / 100.0))

    /** Open ("up") or close ("down") every blind. */
    fun setGroupState(group: DeviceGroup, state: String) = changeGroup(group, mapOf("windowcoverings_state" to state))

    /**
     * Sends to every loaded member at once. Each member has its own ordered
     * queue and undo, so one failing doesn't undo the others.
     */
    private fun changeGroup(group: DeviceGroup, values: Map<String, Any>) {
        groupState(group, devices).members.forEach { member ->
            changeAll(member, values, failText = "Couldn't change ${member.name}")
        }
    }

    /**
     * One capability with changes on their way: the newest change's number and
     * [value], and what Homey is known to have (to undo to if the newest change fails).
     */
    private class Sending(var latest: Int, var homeyHas: Any?, var value: Any?)

    /** A change Homey accepted, and when (SystemClock.elapsedRealtime). */
    private class Confirmed(val value: Any?, val at: Long)

    private var sendCount = 0
    private val sending = mutableMapOf<Pair<String, String>, Sending>()

    /**
     * Changes Homey accepted lately, kept until a device load that started
     * after them has landed: a load that started before may not have them.
     */
    private val confirmed = mutableMapOf<Pair<String, String>, Confirmed>()

    /**
     * For a device load that started at [startedAt] and brought [loaded]:
     * the changes it may not have, i.e. those Homey accepted since it started
     * and those still on their way (newest last, so they win). Forgets
     * confirmed changes it does have, and takes its values as what Homey has
     * for changes still on their way (to undo to if they fail).
     */
    private fun changesSince(startedAt: Long, loaded: List<HomeyDevice>): Map<Pair<String, String>, Any?> {
        confirmed.entries.removeAll { it.value.at < startedAt }
        val byId = loaded.associateBy { it.id }
        sending.forEach { (key, entry) -> byId[key.first]?.let { entry.homeyHas = it.climateOrValue(key.second) } }
        return confirmed.mapValues { it.value.value } + sending.mapValues { it.value.value }
    }

    /** Per device, a [readBack] that's waiting or under way. */
    private val readBacks = mutableMapOf<String, Job>()

    /**
     * A moment after a change, asks Homey how a dimmable light or a thermostat
     * is now, like the watch does: dimming can switch a light on, and a mode or
     * fan speed can follow the power. Not blinds: they're still moving then.
     * Quiet when it fails, and dropped when anything newer happens.
     */
    private fun readBack(id: String) {
        val device = devices.firstOrNull { it.id == id } ?: return
        if (!device.dimmable && device.kind != Kind.THERMOSTAT) return
        readBacks.remove(id)?.cancel()
        readBacks[id] = viewModelScope.launch {
            delay(READ_BACK_MS)
            val ticket = devicesTicket
            val fresh = try {
                api.someDevices(listOf(id)).firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            if (ticket != devicesTicket) return@launch
            // It comes without its room.
            showDevice(id) { fresh.copy(zone = it.zone) }
        }
    }

    /** One at a time per device, in order, so an older value can't land after a newer one. */
    private val deviceLocks = mutableMapOf<String, Mutex>()

    /** [failText] replaces Homey's error in the snackbar, e.g. to name a group's member. */
    private fun changeAll(device: HomeyDevice, values: Map<String, Any>, failText: String? = null) {
        if (values.isEmpty()) return
        // This change is newer than anything being read now.
        readBacks.remove(device.id)?.cancel()
        val current = devices.firstOrNull { it.id == device.id }
        val send = ++sendCount
        for ((cap, value) in values) {
            val entry = sending.getOrPut(device.id to cap) { Sending(send, current?.climateOrValue(cap), value) }
            entry.latest = send
            entry.value = value
        }
        values.forEach { (cap, value) -> update(device.id, cap, value) }
        val lock = deviceLocks.getOrPut(device.id) { Mutex() }
        viewModelScope.launch {
            lock.withLock {
                // Capabilities of this change that haven't reached Homey yet.
                val left = values.keys.toMutableList()
                try {
                    for ((cap, value) in values) {
                        val entry = sending[device.id to cap]
                        // A newer change to this capability is queued: it sends instead.
                        if (entry == null || entry.latest != send) {
                            left.remove(cap)
                            continue
                        }
                        api.setCapability(device.id, cap, value, device.name)
                        left.remove(cap)
                        entry.homeyHas = value
                        confirmed[device.id to cap] = Confirmed(value, SystemClock.elapsedRealtime())
                        if (entry.latest == send) sending.remove(device.id to cap)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Undo only what didn't reach Homey, and only if nothing newer is on its way.
                    for (cap in left) {
                        val entry = sending[device.id to cap] ?: continue
                        if (entry.latest != send) continue
                        update(device.id, cap, entry.homeyHas)
                        sending.remove(device.id to cap)
                    }
                    message = failText ?: e.message ?: "Couldn't change ${device.name}"
                }
                if (sending.keys.none { it.first == device.id }) readBack(device.id)
            }
        }
    }

    private fun HomeyDevice.climateOrValue(cap: String): Any? {
        if (cap in extra) return extra[cap]
        val c = climate ?: return value
        return when {
            cap == "target_temperature" -> c.target
            cap == "onoff" -> c.power
            c.mode != null && cap == c.mode.capability -> c.mode.value
            c.fan != null && cap == c.fan.capability -> c.fan.value
            else -> value
        }
    }

    private fun update(id: String, cap: String, value: Any?) = showDevice(id) { it.withValue(cap, value) }

    private fun showDevice(id: String, change: (HomeyDevice) -> HomeyDevice) {
        devices = devices.map { if (it.id == id) change(it) else it }
        // The device's row, and the rows of starred groups it's in.
        syncWidget(changed = groups.filter { id in it.memberIds }.map { it.id } + id)
    }

    /**
     * A widget write is waiting: a load finished ([widgetLoaded]) or failed
     * ([widgetError]), settings moved to another Homey ([widgetReset]), or
     * these rows changed in the app ([widgetChanged]).
     */
    private var widgetJob: Job? = null
    private var widgetLoaded = false
    private var widgetError: String? = null
    private var widgetReset = false
    private val widgetChanged = mutableSetOf<String>()

    /**
     * Shows the starred devices as the app has them on the home-screen widget.
     * Changes (a slider dragged, several group members) are gathered for a
     * moment and written once. A full load writes every row; otherwise only
     * the rows the app changed ([changed] IDs) are written, and the widget's
     * other rows stay, since a widget tap or refresh may be newer than the
     * app's list. Before the full list has loaded, only the set-up state and
     * an error are written. [reset] empties the widget (another Homey).
     */
    private fun syncWidget(loaded: Boolean = false, error: String? = null, changed: Collection<String> = emptyList(), reset: Boolean = false) {
        if (loaded) {
            widgetLoaded = true
            widgetError = null
        }
        if (error != null) widgetError = error
        if (reset) {
            widgetReset = true
            widgetLoaded = false
            widgetError = null
        }
        widgetChanged += changed
        val now = loaded || error != null || reset
        if (reset) IslandHome.controls(getApplication()).settingsChanged(otherHomey = true)
        widgetJob?.cancel()
        widgetJob = viewModelScope.launch {
            if (!now) delay(500)
            // The Island gets the same: every row after a load, otherwise what changed here.
            if (devicesComplete) {
                val rows = widgetRows(islandIds, devices, groups)
                IslandHome.controls(getApplication()).adopt(if (widgetLoaded) rows else rows.filter { it.id in widgetChanged })
            }
            WidgetStore.update(getApplication()) { old ->
                // Read here, inside the store's lock, so a cancelled write loses nothing.
                val wasLoaded = widgetLoaded
                val problem = widgetError
                val wasReset = widgetReset
                val changedIds = widgetChanged.toSet()
                widgetLoaded = false
                widgetError = null
                widgetReset = false
                widgetChanged.clear()
                val base = if (wasReset) old.copy(rows = emptyList(), updatedAt = 0, error = null) else old
                val rows = when {
                    !devicesComplete -> base.rows
                    wasLoaded -> widgetRows(favourites, devices, groups)
                    else -> mergeWidgetRows(base.rows, widgetRows(favourites, devices, groups), changedIds)
                }
                base.copy(
                    rows = rows,
                    updatedAt = if (wasLoaded) System.currentTimeMillis() else base.updatedAt,
                    error = when {
                        problem != null -> problem
                        wasLoaded -> null
                        else -> base.error
                    },
                )
            }
        }
    }

    /** The devices and groups in the Essentials Island, in order. */
    var islandIds by mutableStateOf(settings.islandIds)
        private set

    fun pickIsland(ids: List<String>) {
        settings.islandIds = ids
        islandIds = settings.islandIds
        val island = IslandHome.controls(getApplication())
        // What's loaded shows at once; only the rest has to be read.
        val known = island.state.value.rows.map { it.id }
        if (devicesComplete) island.adopt(widgetRows(islandIds - known.toSet(), devices, groups))
        island.settingsChanged()
    }

    /** Whether Essentials is there and may show Homey. */
    var islandLink by mutableStateOf(IslandHome.link(app))
        private set

    fun checkIsland() {
        islandLink = IslandHome.link(getApplication())
    }

    /** Names for chosen devices that haven't loaded here. */
    val islandNames: Map<String, String>
        get() = IslandHome.controls(getApplication()).state.value.rows.associate { it.id to it.name }

    fun toggleFavourite(id: String) {
        val unstarring = id in favourites
        favourites = if (unstarring) favourites - id else favourites + id
        settings.favourites = favourites
        syncOrder()
        saveDeviceRooms()
        syncWidget(changed = listOf(id))
        // An unstarred device can't stay on the glance: the watch won't load it.
        if (unstarring && id in glanceLines) {
            glanceLines = glanceLines.map { if (it == id) GLANCE_NONE else it }
            settings.glanceLines = glanceLines
        }
        // Nor can the lights warning watch it.
        if (unstarring && id in warnDevices) pickWarnDevices(warnDevices - id)
        // Nor can the watch face show it (a temperature can be any device, so it stays).
        if (unstarring && faceShow == FACE_DEVICE && faceId == id) pickFace(FACE_DEVICE, "")
    }

    /** What the watch glance shows, top line then bottom line. */
    var glanceLines by mutableStateOf(settings.glanceLines)
        private set

    fun setGlanceLine(index: Int, choice: String) {
        if (index !in 0..1) return
        glanceLines = glanceLines.toMutableList().also { it[index] = choice }
        settings.glanceLines = glanceLines
    }

    /** The Sorting tab: the item order, the room order and the layout. */
    val sorting = WatchSorting(settings, refs = { watchRefs(favourites, groups, starredFlows) }, deviceRooms = { deviceRooms })

    /** Everything on the watch, in the order picked on the Sorting tab. */
    val watchOrder: List<String>
        get() = sorting.order

    /** Saves the order with new stars added at the end and unstarred ones dropped. */
    private fun syncOrder() = sorting.sync()

    /** The room of each starred device, kept in Settings for the watch's rooms. */
    var deviceRooms by mutableStateOf(settings.deviceRooms)
        private set

    private fun saveDeviceRooms() {
        // Until devices load, keep what's saved (rooms of new stars come with the next load).
        val rooms = updatedDeviceRooms(deviceRooms, favourites, devices, zonesLoaded)
        if (rooms == deviceRooms) return
        deviceRooms = rooms
        settings.deviceRooms = rooms
    }

    /** "Sort A–Z" on the Sorting tab, by the names it shows. */
    fun sortWatchAZ() {
        val names = sortItems(watchOrder, devices, groups, starredFlows).associate { it.ref to it.name }
        sorting.sortAZ { names[it] ?: it }
    }

    // Last, so every property above is set up before the first load starts.
    init {
        // Groups made before new groups were starred by themselves: star them once,
        // so they show on Sorting and the watch.
        if (!settings.groupsStarred) {
            val missing = groups.map { it.id }.filter { it !in favourites }
            if (missing.isNotEmpty()) {
                favourites = favourites + missing
                settings.favourites = favourites
            }
            settings.groupsStarred = true
        }
        // Someone who never sorted: fix the order they have now, so new stars go at the end.
        syncOrder()
        if (settings.isConfigured) refresh()
    }
}

/** Coming back to the app reloads devices if the last load is older than this. */
private const val STALE_MS = 60_000L

/** After a change, a light or thermostat is asked how it is this much later: what follows from the change takes a moment. */
private const val READ_BACK_MS = 2_000L
