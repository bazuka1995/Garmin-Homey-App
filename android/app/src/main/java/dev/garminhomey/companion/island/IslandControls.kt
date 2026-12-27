package dev.garminhomey.companion.island

import dev.garminhomey.companion.DeviceGroup
import dev.garminhomey.companion.HomeyDevice
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.widget.RowClimate
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.afterAction
import dev.garminhomey.companion.widget.isAtEnd
import dev.garminhomey.companion.widget.settledAfter
import dev.garminhomey.companion.widget.widgetCommand
import dev.garminhomey.companion.widget.widgetRows
import dev.garminhomey.companion.widget.withClimate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The devices chosen for the Essentials Island: how they are now, and what a
 * tap does. Nothing here is Android's, so it's tested with a pretend Homey;
 * [IslandHome] makes the real one.
 */
class IslandControls(
    private val configured: () -> Boolean,
    /** The chosen device and group IDs, in order. */
    private val picked: () -> List<String>,
    private val groups: () -> List<DeviceGroup>,
    private val load: suspend (ids: List<String>) -> List<HomeyDevice>,
    private val send: suspend (deviceId: String, capability: String, value: Any) -> Unit,
    saved: List<WidgetRow>,
    private val save: (List<WidgetRow>) -> Unit,
    /** A row after a tap here was sent, for the home-screen widget. */
    private val settled: suspend (WidgetRow) -> Unit,
    private val scope: CoroutineScope,
    /** Waits before each look at a blind that was told to move: it takes a while, and may report its old position at first. */
    private val blindReads: List<Long> = listOf(2_000, 4_000, 8_000, 8_000),
    /** How long − and + must rest before the new target goes to Homey: 18° to 22° is one change, not eight. */
    private val targetWait: Long = 800,
    /** Wait before a thermostat is read again: its mode may follow its power a little later. */
    private val climateRead: Long = 2_000,
) {
    private val lock = Any()
    private val changes = MutableStateFlow(
        IslandState(inOrder(saved, picked()), configured = configured(), picked = picked().size),
    )
    val state: StateFlow<IslandState> = changes.asStateFlow()

    /** Goes up when a row gets something newer than a read that's still running. */
    private val versions = mutableMapOf<String, Int>()
    /** Taps per row that aren't finished yet. */
    private val busy = mutableMapOf<String, Int>()
    /** Per row: its taps reach Homey in the order they were made. */
    private val queues = mutableMapOf<String, Mutex>()
    /** Goes up when the settings change, so a read for the old ones is done again. */
    private var generation = 0
    /** Goes up with another Homey: changes made for the old one mustn't go to it. */
    private var homeyNumber = 0
    /** Per row with changes that aren't finished: how Homey has it, as far as known. */
    private val homeyHas = mutableMapOf<String, WidgetRow>()
    /** Per thermostat: the last − or +, which sends the target for those before it. */
    private val nudges = mutableMapOf<String, Int>()
    /** Per thermostat: why one of its unfinished changes failed. */
    private val climateErrors = mutableMapOf<String, String>()

    /** Asks Homey how the chosen devices are now; nothing if that's already going on. */
    fun refresh() {
        synchronized(lock) {
            val ready = configured() && picked().isNotEmpty()
            if (!ready || changes.value.loading) return
            changes.value = changes.value.copy(loading = true)
        }
        scope.launch {
            // Again while the settings change under it.
            do { val done = readOnce() } while (!done)
        }
    }

    /** False when the settings changed while Homey was asked, so the answer is no use. */
    private suspend fun readOnce(): Boolean {
        val started: Int
        val ids: List<String>
        val known: Map<String, Int>
        synchronized(lock) {
            started = generation
            ids = picked()
            known = versions.toMap()
        }
        var problem: String? = null
        val fresh = try {
            read(ids)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.message ?: "Couldn't reach Homey"
            null
        }
        synchronized(lock) {
            if (started != generation) return false
            val now = changes.value
            if (fresh == null) {
                changes.value = now.copy(loading = false, error = problem)
                return true
            }
            // A tap since the read started, or one still on its way, is newer.
            val current = now.rows.associateBy { it.id }
            val rows = fresh.map { row ->
                val newer = (busy[row.id] ?: 0) > 0 || versions[row.id] != known[row.id]
                if (newer) current[row.id] ?: row else row
            }
            show(now.copy(loading = false, error = null), rows)
        }
        return true
    }

    private suspend fun read(ids: List<String>): List<WidgetRow> {
        val groups = groups()
        val members = groups.associate { it.id to it.memberIds }
        val devices = load(ids.flatMap { if (isGroupId(it)) members[it].orEmpty() else listOf(it) }.distinct())
        return widgetRows(ids, devices, groups)
    }

    /** A tap on the page: shown straight away, then sent. */
    fun tap(id: String, action: WidgetAction) {
        if (switchClimate(id, action)) return
        val before: WidgetRow
        val value: Any
        val number: Int
        val queue: Mutex
        synchronized(lock) {
            before = changes.value.rows.firstOrNull { it.id == id } ?: return
            value = widgetCommand(before, action) ?: return
            number = (versions[id] ?: 0) + 1
            versions[id] = number
            // The row itself may already show an earlier tap that's still on its way.
            if ((busy[id] ?: 0) == 0) homeyHas[id] = before
            busy[id] = (busy[id] ?: 0) + 1
            queue = queues.getOrPut(id) { Mutex() }
            show(changes.value.copy(error = null), listOf(before.afterAction(action)), merge = true)
        }
        // Undispatched: it joins the queue before the next tap can.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val failure = queue.withLock {
                    sendTo(before.targets, before.capability, value).also {
                        if (it == null) synchronized(lock) { homeyHas[id] = before.settledAfter(action) }
                    }
                }
                when {
                    failure != null -> {
                        val error = "Couldn't change ${before.name}: ${failure.message ?: "no answer"}"
                        finish(number, readRow(id) ?: synchronized(lock) { homeyHas[id] } ?: before, error)
                    }
                    action == WidgetAction.TOGGLE -> finish(number, readRow(id) ?: before.settledAfter(action))
                    else -> followBlind(number, before, action)
                }
            } finally {
                synchronized(lock) { busy[id] = (busy[id] ?: 1) - 1 }
            }
        }
    }

    /** A tap on a thermostat's row: on or off. False when it isn't a thermostat. */
    private fun switchClimate(id: String, action: WidgetAction): Boolean = synchronized(lock) {
        val climate = changes.value.rows.firstOrNull { it.id == id }?.climate ?: return false
        if (action == WidgetAction.TOGGLE && climate.canSwitch) {
            val on = !climate.on
            changeClimate(id, "onoff", on, nudge = null) { it.copy(on = on) }
        }
        true
    }

    /** − (-1) or + (1) on a thermostat: shown straight away, sent once the taps stop. */
    fun nudge(id: String, steps: Int): Unit = synchronized(lock) {
        val climate = changes.value.rows.firstOrNull { it.id == id }?.climate ?: return
        val target = climate.next(steps)
        if (target == climate.target) return
        val number = (nudges[id] ?: 0) + 1
        nudges[id] = number
        changeClimate(id, "target_temperature", target, number) { it.copy(target = target) }
    }

    /** One of a thermostat's fan speeds, by its option's ID. */
    fun fan(id: String, speed: String): Unit = synchronized(lock) {
        val fan = changes.value.rows.firstOrNull { it.id == id }?.climate?.fan ?: return
        if (speed == fan.value || fan.options.none { it.id == speed }) return
        changeClimate(id, fan.capability, speed, nudge = null) { it.copy(fan = it.fan?.copy(value = speed)) }
    }

    /**
     * Shows and sends one change to a thermostat. Power, target and fan can all
     * be on their way: the last to finish reads the thermostat and shows how it
     * ended, for all of them. Call it inside [lock].
     */
    private fun changeClimate(id: String, capability: String, value: Any, nudge: Int?, change: (RowClimate) -> RowClimate) {
        val before = changes.value.rows.first { it.id == id }
        val homey = homeyNumber
        if ((busy[id] ?: 0) == 0) {
            homeyHas[id] = before
            climateErrors.remove(id)
        }
        versions[id] = (versions[id] ?: 0) + 1
        busy[id] = (busy[id] ?: 0) + 1
        val queue = queues.getOrPut(id) { Mutex() }
        show(changes.value.copy(error = null), listOf(before.withClimate(change(before.climate!!))), merge = true)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var last: Int? = null
            try {
                if (nudge != null) delay(targetWait)
                // A later − or + sends the target instead.
                val wanted = synchronized(lock) { homey == homeyNumber && (nudge == null || nudges[id] == nudge) }
                if (wanted) {
                    val failure = queue.withLock { sendTo(listOf(id), capability, value) }
                    synchronized(lock) {
                        if (homey != homeyNumber) return@synchronized
                        if (failure != null) climateErrors[id] = failure.message ?: "no answer"
                        else homeyHas[id]?.let { homeyHas[id] = it.withClimate(change(it.climate!!)) }
                    }
                    if (failure == null) delay(climateRead)
                }
            } finally {
                synchronized(lock) {
                    val left = (busy[id] ?: 1) - 1
                    busy[id] = left
                    if (left == 0 && homey == homeyNumber) {
                        // A read that started before now may not have the change.
                        val newest = (versions[id] ?: 0) + 1
                        versions[id] = newest
                        last = newest
                    }
                }
            }
            val number = last ?: return@launch
            val known: WidgetRow
            val error: String?
            synchronized(lock) {
                known = homeyHas[id] ?: before
                error = climateErrors[id]?.let { "Couldn't change ${before.name}: $it" }
            }
            finish(number, readRow(id) ?: known, error)
        }
    }

    /** Every target gets the change, even when one fails; the first failure is returned. */
    private suspend fun sendTo(targets: List<String>, capability: String, value: Any): Exception? {
        var failure: Exception? = null
        for (target in targets) {
            try {
                send(target, capability, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        return failure
    }

    /** "Opening…" stays until the blind reports something new, or it's clear that it won't. */
    private suspend fun followBlind(number: Int, before: WidgetRow, action: WidgetAction) {
        var seen: WidgetRow? = null
        for (wait in blindReads) {
            delay(wait)
            if (!isNewest(before.id, number)) return
            val row = readRow(before.id) ?: continue
            seen = row
            if (row.isAtEnd(action)) break
            if (row.status != before.status) finish(number, row)
        }
        finish(number, seen ?: before.settledAfter(action))
    }

    private fun isNewest(id: String, number: Int) = synchronized(lock) { versions[id] == number }

    private suspend fun readRow(id: String): WidgetRow? = try {
        read(listOf(id)).firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Shows how a tap ended, unless the row was tapped again since. */
    private suspend fun finish(number: Int, row: WidgetRow, error: String? = null) {
        synchronized(lock) {
            if (versions[row.id] != number) return
            show(changes.value.copy(error = error), listOf(row), merge = true)
        }
        settled(row)
    }

    /** Rows the app or the widget knows better, because something was changed there. */
    fun adopt(rows: List<WidgetRow>) = synchronized(lock) {
        val wanted = picked().toSet()
        val newer = rows.filter { it.id in wanted && (busy[it.id] ?: 0) == 0 }
        if (newer.isEmpty()) return@synchronized
        newer.forEach { versions[it.id] = (versions[it.id] ?: 0) + 1 }
        show(changes.value, newer, merge = true)
    }

    /** Other devices were chosen, or their order changed, or the app has [otherHomey] (or another key). */
    fun settingsChanged(otherHomey: Boolean = false) {
        val missing = synchronized(lock) {
            generation++
            val ids = picked()
            val now = changes.value
            // Taps still on their way are for the old one: they mustn't show any more.
            if (otherHomey) homeyNumber++
            if (otherHomey) now.rows.forEach { versions[it.id] = (versions[it.id] ?: 0) + 1 }
            show(now.copy(configured = configured(), picked = ids.size, error = null), if (otherHomey) emptyList() else now.rows)
            changes.value.rows.size < ids.size
        }
        if (missing) refresh()
    }

    /**
     * Shows [base] with [rows] in the chosen order, in one go; with [merge] the
     * other rows stay. Call it inside [lock].
     */
    private fun show(base: IslandState, rows: List<WidgetRow>, merge: Boolean = false) {
        val all = if (merge) base.rows.filter { old -> rows.none { it.id == old.id } } + rows else rows
        val ordered = inOrder(all, picked())
        val changed = ordered != changes.value.rows
        changes.value = base.copy(rows = ordered)
        if (changed) save(ordered)
    }

    private fun inOrder(rows: List<WidgetRow>, ids: List<String>): List<WidgetRow> {
        val byId = rows.associateBy { it.id }
        return ids.distinct().mapNotNull { byId[it] }
    }
}
