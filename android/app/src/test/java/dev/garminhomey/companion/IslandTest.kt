package dev.garminhomey.companion

import dev.garminhomey.companion.island.IslandControls
import dev.garminhomey.companion.island.IslandState
import dev.garminhomey.companion.island.islandLayout
import dev.garminhomey.companion.island.islandSummary
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.deviceRow
import dev.garminhomey.companion.widget.widgetRows
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Essentials Island: what the card and page show, and what a tap does, with a pretend Homey. */
class IslandTest {

    private val lamp = HomeyDevice("l1", "Lamp", "Living room", Kind.TOGGLE, "onoff", false, deviceClass = "light")
    private val fan = HomeyDevice("p1", "Fan", "Bedroom", Kind.TOGGLE, "onoff", true, deviceClass = "socket")
    private val blind = HomeyDevice("b1", "Blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.0)
    private val aqara = HomeyDevice("u1", "Bedroom blind", "Bedroom", Kind.UPDOWN, "windowcoverings_state", "down")
    private val shutter = HomeyDevice("c1", "Shutter", "Hall", Kind.TOGGLE, "windowcoverings_closed", true)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

    /** A pretend Homey: remembers what was sent, and can be told to wait, fail or lag. */
    private inner class Pretend(vararg start: HomeyDevice, picked: List<String> = start.map { it.id }) {
        val devices = start.associateBy { it.id }.toMutableMap()
        var picked = picked
        var groups = emptyList<DeviceGroup>()
        val sent = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, Any>>())
        val settled = java.util.Collections.synchronizedList(mutableListOf<WidgetRow>())
        @Volatile var failSend: String? = null
        @Volatile var failLoad: String? = null
        @Volatile var loads = 0
        /** The answer is read from [devices] first, then held back until this completes. */
        @Volatile var holdLoad: CompletableDeferred<Unit>? = null
        @Volatile var holdSend: CompletableDeferred<Unit>? = null
        /** A blind answers with its old position for this many reads. */
        @Volatile var lag = 0

        val controls = IslandControls(
            configured = { true },
            picked = { this.picked },
            groups = { groups },
            load = { ids ->
                loads++
                failLoad?.let { throw HomeyException(it) }
                val answer = synchronized(devices) { ids.mapNotNull { devices[it] } }
                holdLoad?.await()
                answer
            },
            send = { id, cap, value ->
                holdSend?.await()
                failSend?.let { throw HomeyException(it) }
                sent += Triple(id, cap, value)
                if (lag == 0) synchronized(devices) { devices[id] = devices.getValue(id).withValue(cap, value) }
            },
            saved = emptyList(),
            save = {},
            settled = { settled += it },
            scope = scope,
            blindReads = listOf(20, 20, 20),
        )

        fun row(id: String) = controls.state.value.rows.first { it.id == id }
        suspend fun until(what: (IslandState) -> Boolean) = withTimeout(5000) { controls.state.first(what) }
        suspend fun loaded() {
            controls.refresh()
            until { !it.loading && it.rows.size == picked.size }
        }
    }

    private fun row(device: HomeyDevice) = deviceRow(device)
    private fun state(vararg devices: HomeyDevice) = IslandState(devices.map(::deviceRow), configured = true, picked = devices.size)

    @Test
    fun switchesShareALineAndBlindsDont() {
        val lines = islandLayout(listOf(lamp, fan, lamp, blind, fan, aqara).map(::row))
        assertEquals(listOf(listOf("l1", "p1"), listOf("l1"), listOf("b1"), listOf("p1"), listOf("u1")), lines.map { l -> l.map { it.id } })
        assertTrue(islandLayout(emptyList()).isEmpty())
    }

    @Test
    fun cardSaysHowManyAreOn() {
        assertEquals("1 on", islandSummary(state(lamp, fan, blind)))
        assertEquals("All off", islandSummary(state(lamp, blind)))
        // A closed shutter is "on" to Homey, but it isn't something that's on.
        assertEquals("2 blinds", islandSummary(state(shutter, aqara)))
        assertEquals("Closed", islandSummary(state(aqara)))
    }

    @Test
    fun cardSaysWhatIsMissing() {
        assertEquals("Open the app to set up", islandSummary(IslandState()))
        assertEquals("Choose devices in the app", islandSummary(IslandState(configured = true)))
        assertEquals("No answer", islandSummary(IslandState(configured = true, picked = 2, error = "No answer")))
        assertFalse(IslandState(configured = true).hasPage)
        assertTrue(state(lamp).hasPage)
    }

    @Test
    fun readsTheChosenDevicesInOrder() = runBlocking {
        val homey = Pretend(lamp, fan, blind, picked = listOf("b1", "l1", "gone"))
        homey.controls.refresh()
        homey.until { it.rows.isNotEmpty() && !it.loading }
        assertEquals(listOf("b1", "l1"), homey.controls.state.value.rows.map { it.id })
        assertEquals(3, homey.controls.state.value.picked)
    }

    @Test
    fun tapShowsAtOnceThenIsSent() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.holdSend = CompletableDeferred()
        homey.controls.tap("l1", WidgetAction.TOGGLE)
        assertTrue(homey.row("l1").on)
        assertTrue(homey.sent.isEmpty())
        homey.holdSend!!.complete(Unit)
        withTimeout(5000) { while (homey.settled.isEmpty()) kotlinx.coroutines.delay(5) }
        assertEquals(listOf(Triple("l1", "onoff", true as Any)), homey.sent.toList())
        assertTrue(homey.row("l1").on)
        assertTrue(homey.settled.single().on) // passed on to the widget
    }

    @Test
    fun failedTapGoesBackAndSaysWhy() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.failSend = "Homey didn't answer"
        homey.controls.tap("l1", WidgetAction.TOGGLE)
        val state = homey.until { it.error != null }
        assertEquals("Couldn't change Lamp: Homey didn't answer", state.error)
        assertFalse(homey.row("l1").on)
        // Also when Homey can't be asked how it is now.
        homey.failLoad = "Offline"
        homey.holdSend = CompletableDeferred()
        homey.controls.tap("l1", WidgetAction.TOGGLE)
        assertNull(homey.controls.state.value.error)
        homey.holdSend!!.complete(Unit)
        homey.until { it.error != null }
        assertFalse(homey.row("l1").on)
    }

    @Test
    fun quickTapsGoInOrderAndTheLastOneWins() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.holdSend = CompletableDeferred()
        repeat(3) { homey.controls.tap("l1", WidgetAction.TOGGLE) }
        assertTrue(homey.row("l1").on)
        homey.holdSend!!.complete(Unit)
        withTimeout(5000) { while (homey.settled.isEmpty()) { assertTrue(homey.row("l1").on); kotlinx.coroutines.delay(2) } }
        assertEquals(listOf<Any>(true, false, true), homey.sent.map { it.third })
        assertTrue(homey.row("l1").on)
        assertEquals(1, homey.settled.size)
    }

    @Test
    fun aReadFromBeforeATapDoesntUndoIt() = runBlocking {
        val homey = Pretend(lamp, fan)
        homey.loaded()
        val hold = CompletableDeferred<Unit>()
        homey.holdLoad = hold
        val before = homey.loads
        homey.controls.refresh()
        withTimeout(5000) { while (homey.loads == before) kotlinx.coroutines.delay(2) }
        homey.holdLoad = null
        homey.controls.tap("l1", WidgetAction.TOGGLE)
        withTimeout(5000) { while (homey.settled.isEmpty()) kotlinx.coroutines.delay(2) }
        hold.complete(Unit)
        homey.until { !it.loading }
        assertTrue(homey.row("l1").on)
    }

    @Test
    fun otherDevicesChosenWhileReading() = runBlocking {
        val homey = Pretend(lamp, fan, picked = listOf("l1"))
        val hold = CompletableDeferred<Unit>()
        homey.holdLoad = hold
        homey.controls.refresh()
        withTimeout(5000) { while (homey.loads == 0) kotlinx.coroutines.delay(2) }
        homey.picked = listOf("p1")
        homey.controls.settingsChanged()
        hold.complete(Unit)
        homey.until { !it.loading }
        assertEquals(listOf("p1"), homey.controls.state.value.rows.map { it.id })
    }

    @Test
    fun anotherHomeyForgetsTheOldDevices() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.failLoad = "Offline"
        homey.controls.settingsChanged(otherHomey = true)
        assertTrue(homey.controls.state.value.rows.isEmpty())
        assertEquals("Offline", homey.until { it.error != null }.error)
    }

    @Test
    fun reorderingNeedsNoRead() = runBlocking {
        val homey = Pretend(lamp, fan)
        homey.loaded()
        val before = homey.loads
        homey.picked = listOf("p1", "l1")
        homey.controls.settingsChanged()
        assertEquals(listOf("p1", "l1"), homey.controls.state.value.rows.map { it.id })
        assertFalse(homey.controls.state.value.loading)
        assertEquals(before, homey.loads)
    }

    @Test
    fun blindSaysOpeningUntilItMoves() = runBlocking {
        val homey = Pretend(blind)
        homey.loaded()
        homey.lag = 1
        homey.controls.tap("b1", WidgetAction.OPEN)
        assertEquals("Opening…", homey.row("b1").status)
        val before = homey.loads
        withTimeout(5000) { while (homey.loads == before) kotlinx.coroutines.delay(1) }
        assertEquals("Opening…", homey.row("b1").status) // still says 0% open
        synchronized(homey.devices) { homey.devices["b1"] = blind.withValue("windowcoverings_set", 1.0) }
        homey.until { it.rows[0].status == "100% open" }
        assertEquals(1.0, homey.sent.single().third)
    }

    @Test
    fun blindThatNeverMovesShowsWhatHomeySays() = runBlocking {
        val homey = Pretend(blind)
        homey.loaded()
        homey.lag = 1
        homey.controls.tap("b1", WidgetAction.OPEN)
        homey.until { it.rows[0].status == "0% open" }
        Unit
    }

    @Test
    fun groupSendsToEveryMember() = runBlocking {
        val homey = Pretend(lamp, fan, picked = listOf("g:all"))
        homey.groups = listOf(DeviceGroup("g:all", "All", GroupType.ONOFF, listOf("l1", "p1")))
        homey.controls.refresh()
        homey.until { it.rows.isNotEmpty() && !it.loading }
        homey.controls.tap("g:all", WidgetAction.TOGGLE) // one is on: all off
        withTimeout(5000) { while (homey.settled.isEmpty()) kotlinx.coroutines.delay(5) }
        assertEquals(setOf("l1", "p1"), homey.sent.map { it.first }.toSet())
        assertEquals(setOf<Any>(false), homey.sent.map { it.third }.toSet())
    }

    @Test
    fun changesInTheAppAreTakenOver() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.controls.adopt(widgetRows(listOf("p1", "l1"), listOf(lamp.withValue("onoff", true), fan), emptyList()))
        assertTrue(homey.row("l1").on)
        assertEquals(1, homey.controls.state.value.rows.size) // the fan isn't chosen
        // Not while a tap here is on its way: that's newer.
        homey.holdSend = CompletableDeferred()
        homey.controls.tap("l1", WidgetAction.TOGGLE)
        homey.controls.adopt(listOf(row(lamp.withValue("onoff", true))))
        assertFalse(homey.row("l1").on)
        homey.holdSend!!.complete(Unit)
        Unit
    }

    @Test
    fun readingsCantBeTapped() = runBlocking {
        val homey = Pretend(blind)
        homey.loaded()
        homey.controls.tap("b1", WidgetAction.TOGGLE)
        homey.controls.tap("nothing", WidgetAction.OPEN)
        assertEquals("0% open", homey.row("b1").status)
        assertTrue(homey.sent.isEmpty())
    }
}

/** The Island's settings and what is sent to it, with Android's own classes. */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
@org.robolectric.annotation.Config(sdk = [35])
class IslandSettingsTest {
    private val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun idsAreKeptInOrderAndLimited() {
        val settings = Settings(context)
        assertTrue(settings.islandIds.isEmpty())
        settings.islandIds = listOf("b", "g:1", "b", "a")
        assertEquals(listOf("b", "g:1", "a"), Settings(context).islandIds)
        settings.islandIds = (1..12).map { "d$it" }
        assertEquals((1..ISLAND_MAX).map { "d$it" }, settings.islandIds)
    }

    @Test
    fun onlyACardIsSentNeverAPill() {
        val row = deviceRow(HomeyDevice("l1", "Lamp", "", Kind.TOGGLE, "onoff", true))
        val ready = dev.garminhomey.companion.island.islandPayload(IslandState(listOf(row), configured = true, picked = 1))
        assertTrue(ready.items.isEmpty())
        val card = ready.briefCards.single()
        assertEquals("1 on", card.subtitle)
        assertNull(card.onTap) // opens its page
        assertTrue(card.pageHeightDp!! > 0)
        // Nothing chosen yet: the card opens the app.
        val empty = dev.garminhomey.companion.island.islandPayload(IslandState(configured = true)).briefCards.single()
        assertNull(empty.pageHeightDp)
        assertEquals("open_app", empty.onTap?.type)
    }

    @Test
    fun onlyWhatCanBeSwitchedCanBeChosen() {
        val sensor = HomeyDevice("s", "Door", "Hall", Kind.SENSOR, "alarm_contact", true, extra = mapOf("alarm_contact" to true))
        val blind = HomeyDevice("u", "Blind", "Hall", Kind.UPDOWN, "windowcoverings_state", "up")
        val choices = dev.garminhomey.companion.ui.islandChoices(listOf(sensor, blind), listOf(DeviceGroup("g:1", "All", GroupType.UPDOWN, listOf("u"))))
        assertEquals(listOf("g:1", "u"), choices.map { it.id })
    }

    @Test
    fun movingStopsAtTheEnds() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), dev.garminhomey.companion.ui.moved(ids, 1, -1))
        assertEquals(ids, dev.garminhomey.companion.ui.moved(ids, 0, -1))
        assertEquals(ids, dev.garminhomey.companion.ui.moved(ids, 2, 1))
    }
}
