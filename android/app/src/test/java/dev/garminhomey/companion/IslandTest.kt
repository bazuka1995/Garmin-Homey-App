package dev.garminhomey.companion

import dev.garminhomey.companion.island.IslandControls
import dev.garminhomey.companion.island.IslandState
import dev.garminhomey.companion.island.islandLayout
import dev.garminhomey.companion.island.islandSummary
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.deviceRow
import dev.garminhomey.companion.widget.toJson
import dev.garminhomey.companion.widget.widgetRowFromJson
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

    private val aircon = HomeyDevice(
        "t1", "Thermostat", "Living room", Kind.THERMOSTAT, "target_temperature", 23.0,
        climate = Climate(23.0, 16.0, 24.0, 0.5, 25.5, EnumCap("thermostat_mode", "cool", listOf(Choice("off", "Off"), Choice("cool", "Cool"))),
            EnumCap("fan_speed", "auto", listOf("off", "low", "medium", "high", "auto").map { Choice(it, it.replaceFirstChar(Char::uppercase)) }), false),
    )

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
            targetWait = 60,
            climateRead = 20,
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
    fun twoTapsThatBothFailGoBackToWhatHomeyHas() = runBlocking {
        val homey = Pretend(lamp)
        homey.loaded()
        homey.failSend = "Offline"
        homey.failLoad = "Offline"
        homey.holdSend = CompletableDeferred()
        repeat(2) { homey.controls.tap("l1", WidgetAction.TOGGLE) }
        homey.holdSend!!.complete(Unit)
        homey.until { it.error != null }
        // Still off: the second tap was made on a row that already said "on".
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

    private fun Pretend.climate() = row("t1").climate!!
    private suspend fun Pretend.finished(count: Int = 1) = withTimeout(5000) { while (settled.size < count) kotlinx.coroutines.delay(2) }

    @Test
    fun thermostatSaysHowItIs() {
        val off = row(aircon).climate!!
        assertEquals("Now 25.5° · Off", off.status)
        assertEquals("Now 25.5° · Cool", row(aircon.withValue("onoff", true)).climate!!.status)
        // On, but its mode is off.
        val modeOff = row(aircon.withValue("onoff", true).withValue("thermostat_mode", "off")).climate!!
        assertFalse(modeOff.on)
        assertEquals("Now 25.5° · Off", modeOff.status)
        assertEquals("All off", islandSummary(state(aircon)))
        assertEquals("1 on", islandSummary(state(aircon.withValue("onoff", true), blind)))
        // A plain heating thermostat has nothing to switch.
        val plain = HomeyDevice("t2", "Heating", "", Kind.THERMOSTAT, "target_temperature", 21.0, climate = Climate(21.0, 5.0, 30.0, 0.5, 19.5, null, null, null))
        assertEquals("Now 19.5°", row(plain).climate!!.status)
        assertEquals("2 devices", islandSummary(state(plain, blind)))
        assertEquals(2, islandLayout(listOf(aircon, plain).map(::row)).size)
    }

    @Test
    fun quickTemperatureTapsSendOnlyTheLast() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        repeat(5) { homey.controls.nudge("t1", 1) } // stops at 24
        assertEquals(24.0, homey.climate().target!!, 0.0)
        homey.controls.nudge("t1", -1)
        assertEquals(23.5, homey.climate().target!!, 0.0)
        assertTrue(homey.sent.isEmpty())
        homey.finished()
        assertEquals(listOf(Triple("t1", "target_temperature", 23.5 as Any)), homey.sent.toList())
        assertEquals(23.5, homey.climate().target!!, 0.0)
        assertEquals("25.5° · Set to 23.5°", homey.settled.single().status) // what the widget shows
    }

    @Test
    fun thermostatSwitchesAndKeepsANewTarget() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        homey.controls.nudge("t1", -1)
        homey.controls.tap("t1", WidgetAction.TOGGLE)
        assertTrue(homey.climate().on)
        assertEquals(22.5, homey.climate().target!!, 0.0)
        homey.finished()
        assertEquals(setOf<Pair<String, Any>>("onoff" to true, "target_temperature" to 22.5), homey.sent.map { it.second to it.third }.toSet())
        assertTrue(homey.climate().on)
        assertEquals(22.5, homey.climate().target!!, 0.0)
        assertEquals("Now 25.5° · Cool", homey.climate().status)
        assertEquals(1, homey.settled.size)
    }

    @Test
    fun failedTemperatureGoesBackToTheFirstAndSaysWhy() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        homey.failSend = "Homey didn't answer"
        homey.failLoad = "Offline"
        repeat(2) { homey.controls.nudge("t1", -1) }
        assertEquals("Couldn't change Thermostat: Homey didn't answer", homey.until { it.error != null }.error)
        assertEquals(23.0, homey.climate().target!!, 0.0)
        // The next one works, and the message goes.
        homey.failSend = null
        homey.controls.nudge("t1", -1)
        assertNull(homey.controls.state.value.error)
        homey.finished(2)
        assertEquals(22.5, homey.climate().target!!, 0.0) // sent, though Homey can't be asked
    }

    @Test
    fun onlyTheUsefulFanSpeedsAreOffered() {
        val fan = row(aircon).climate!!.fan!!
        assertEquals(listOf("low", "medium", "high"), fan.options.map { it.id })
        assertEquals("auto", fan.value) // so none is filled
        // Homey's IDs can be numbers; then the names say which is which.
        val numbered = EnumCap("fan_mode", "2", listOf(Choice("0", "Auto"), Choice("1", "Low"), Choice("2", "High")))
        val other = aircon.copy(climate = aircon.climate!!.copy(fan = numbered))
        assertEquals(listOf("1", "2"), row(other).climate!!.fan!!.options.map { it.id })
        val none = aircon.copy(climate = aircon.climate!!.copy(fan = numbered.copy(options = listOf(Choice("0", "Auto")))))
        assertNull(row(none).climate!!.fan)
    }

    @Test
    fun fanSpeedIsSentWithTheOtherChanges() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        homey.controls.fan("t1", "auto") // not offered
        homey.controls.tap("t1", WidgetAction.TOGGLE)
        homey.controls.nudge("t1", -1)
        homey.controls.fan("t1", "high")
        homey.controls.fan("t1", "high") // already is
        assertEquals("high", homey.climate().fan!!.value)
        homey.finished()
        assertEquals(
            listOf<Pair<String, Any>>("onoff" to true, "fan_speed" to "high", "target_temperature" to 22.5),
            homey.sent.map { it.second to it.third },
        )
        assertEquals("high", homey.climate().fan!!.value)
        assertTrue(homey.climate().on)
        assertEquals(1, homey.settled.size)
        // One that fails goes back.
        homey.failSend = "Homey didn't answer"
        homey.controls.fan("t1", "low")
        homey.until { it.error != null }
        assertEquals("high", homey.climate().fan!!.value)
    }

    @Test
    fun aReadDuringTemperatureTapsDoesntUndoThem() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        homey.controls.nudge("t1", -1)
        homey.controls.refresh()
        homey.until { !it.loading }
        assertEquals(22.5, homey.climate().target!!, 0.0)
        homey.finished()
        assertEquals(22.5, homey.climate().target!!, 0.0)
    }

    @Test
    fun aTemperatureForTheOldHomeyIsntSentToAnother() = runBlocking {
        val homey = Pretend(aircon)
        homey.loaded()
        homey.controls.nudge("t1", -1)
        homey.controls.settingsChanged(otherHomey = true)
        kotlinx.coroutines.delay(200)
        assertTrue(homey.sent.isEmpty())
        assertEquals(23.0, homey.climate().target!!, 0.0)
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
        val thermostat = HomeyDevice("t", "Heating", "Hall", Kind.THERMOSTAT, "target_temperature", 21.0, climate = Climate(21.0, 5.0, 30.0, 0.5, null, null, null, null))
        assertEquals(listOf("t"), dev.garminhomey.companion.ui.islandChoices(listOf(sensor, thermostat), emptyList()).map { it.id })
    }

    @Test
    fun thermostatRowsAreSaved() {
        for (power in listOf(true, null)) {
            val climate = Climate(21.5, 5.0, 30.0, 0.5, null, EnumCap("thermostat_mode", "heat", listOf(Choice("heat", "Heat"))),
                EnumCap("fan_speed", if (power == null) null else "low", listOf(Choice("low", "Low"))), power)
            val row = deviceRow(HomeyDevice("t", "Heating", "Hall", Kind.THERMOSTAT, "target_temperature", 21.5, climate = climate))
            assertEquals(row, widgetRowFromJson(org.json.JSONObject(row.toJson().toString())))
        }
    }

    @Test
    fun movingStopsAtTheEnds() {
        val ids = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), dev.garminhomey.companion.ui.moved(ids, 1, -1))
        assertEquals(ids, dev.garminhomey.companion.ui.moved(ids, 0, -1))
        assertEquals(ids, dev.garminhomey.companion.ui.moved(ids, 2, 1))
    }
}
