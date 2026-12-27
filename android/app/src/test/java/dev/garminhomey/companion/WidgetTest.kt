package dev.garminhomey.companion

import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetIcon
import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.WidgetSnapshot
import dev.garminhomey.companion.widget.afterAction
import dev.garminhomey.companion.widget.mergeWidgetRows
import dev.garminhomey.companion.widget.refreshedRows
import dev.garminhomey.companion.widget.rowAfterSend
import dev.garminhomey.companion.widget.toJson
import dev.garminhomey.companion.widget.widgetCommand
import dev.garminhomey.companion.widget.widgetRows
import dev.garminhomey.companion.widget.widgetSnapshotFromJson
import dev.garminhomey.companion.widget.withRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The home-screen widget's rows: built from devices and groups, and what a tap sends. */
class WidgetTest {

    private val light = HomeyDevice("l1", "Ceiling light", "Living room", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.6), deviceClass = "light")
    private val lamp = HomeyDevice("l2", "Floor lamp", "Living room", Kind.TOGGLE, "onoff", false, extra = mapOf("dim" to 0.3), deviceClass = "light")
    private val plug = HomeyDevice("p1", "Coffee", "Kitchen", Kind.TOGGLE, "onoff", false, deviceClass = "socket")
    private val blind = HomeyDevice("b1", "Window blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.4)
    private val blind2 = HomeyDevice("b2", "Door blind", "Living room", Kind.POSITION, "windowcoverings_set", 1.0)
    private val aqara = HomeyDevice("u1", "Bedroom blind", "Bedroom", Kind.UPDOWN, "windowcoverings_state", "down")
    private val shutter = HomeyDevice("c1", "Shutter", "Hall", Kind.TOGGLE, "windowcoverings_closed", true)
    private val door = HomeyDevice(
        "s1", "Front door", "Hallway", Kind.SENSOR, "alarm_contact", true,
        extra = mapOf("alarm_contact" to true, "measure_battery" to 76),
    )
    private val climate = HomeyDevice(
        "s2", "Bedroom climate", "Bedroom", Kind.SENSOR, "measure_temperature", 21.5,
        extra = mapOf("measure_temperature" to 21.5, "measure_humidity" to 48, "measure_battery" to 9),
    )
    private val thermostat = HomeyDevice(
        "t1", "Heating", "Living room", Kind.THERMOSTAT, "target_temperature", 21.0,
        climate = Climate(21.0, 5.0, 30.0, 0.5, 19.5, null, null, null),
    )
    private val devices = listOf(light, lamp, plug, blind, blind2, aqara, shutter, door, climate, thermostat)

    private val lights = DeviceGroup("g:lights", "Downstairs", GroupType.DIM, listOf("l1", "l2"))
    private val blinds = DeviceGroup("g:blinds", "All blinds", GroupType.POSITION, listOf("b1", "b2"))
    private val gone = DeviceGroup("g:gone", "Old lights", GroupType.ONOFF, listOf("x1", "x2"))
    private val groups = listOf(lights, blinds, gone)

    @Test
    fun rowsFollowStarOrder() {
        val favourites = listOf("b1", "g:lights", "s2", "missing", "l1", "t1", "g:gone", "p1", "g:unknown", "l1")
        val rows = widgetRows(favourites, devices, groups)
        // Unloaded devices and unknown groups are left out; a repeated star shows once.
        assertEquals(listOf("b1", "g:lights", "s2", "l1", "t1", "g:gone", "p1"), rows.map { it.id })
    }

    @Test
    fun appWritesOnlyWhatItChanged() {
        // The widget turned l2 on since the app loaded; the app still has it off.
        val widget = widgetRows(listOf("l1", "l2", "b1"), devices, groups)
            .map { if (it.id == "l2") it.copy(on = true, status = "On") else it }
        // In the app: l1 switched off, p1 starred, b1 unstarred.
        val app = widgetRows(listOf("l1", "l2", "p1"), devices.map { if (it.id == "l1") it.withValue("onoff", false) else it }, groups)
        val merged = mergeWidgetRows(widget, app, setOf("l1", "p1", "b1")).associateBy { it.id }
        assertEquals(listOf("l1", "l2", "p1"), merged.keys.toList())
        assertFalse(merged.getValue("l1").on) // changed in the app
        assertTrue(merged.getValue("l2").on) // the widget's newer state stays
        assertEquals("Coffee", merged.getValue("p1").name) // newly starred: the app's row
    }

    @Test
    fun rowsKindsAndReadings() {
        val rows = widgetRows(listOf("l1", "l2", "p1", "b1", "u1", "c1", "s1", "s2", "t1"), devices, groups).associateBy { it.id }

        rows.getValue("l1").let {
            assertEquals(WidgetKind.SWITCH, it.kind)
            assertEquals(WidgetIcon.LIGHT, it.icon)
            assertTrue(it.on)
            assertEquals("On · 60%", it.status)
            assertEquals("onoff", it.capability)
            assertEquals(listOf("l1"), it.targets)
        }
        assertEquals("Off", rows.getValue("l2").status)
        assertEquals(WidgetIcon.PLUG, rows.getValue("p1").icon)

        rows.getValue("b1").let {
            assertEquals(WidgetKind.BLIND, it.kind)
            assertEquals("40% open", it.status)
            assertEquals("windowcoverings_set", it.capability)
        }
        assertEquals("Closed", rows.getValue("u1").status)
        assertEquals("windowcoverings_state", rows.getValue("u1").capability)
        rows.getValue("c1").let {
            assertEquals(WidgetKind.BLIND, it.kind)
            assertEquals("Closed", it.status)
        }

        rows.getValue("s1").let {
            assertEquals(WidgetKind.READING, it.kind)
            assertEquals(WidgetIcon.SENSOR, it.icon)
            assertEquals("Open", it.status) // the battery % is small print, left out
            assertTrue(it.alert)
            assertTrue(it.targets.isEmpty())
        }
        rows.getValue("s2").let {
            assertEquals(WidgetIcon.THERMOSTAT, it.icon)
            assertEquals("21.5° · 48% · Low battery", it.status)
            assertTrue(it.alert)
        }
        rows.getValue("t1").let {
            assertEquals(WidgetKind.READING, it.kind)
            assertEquals("19.5° · Set to 21°", it.status)
            assertNull(widgetCommand(it, WidgetAction.TOGGLE))
        }
    }

    @Test
    fun groupRows() {
        val rows = widgetRows(listOf("g:lights", "g:blinds", "g:gone"), devices, groups).associateBy { it.id }
        rows.getValue("g:lights").let {
            assertEquals(WidgetKind.SWITCH, it.kind)
            assertTrue(it.group)
            assertTrue(it.on) // one of two is on
            assertEquals("2 lights · 1 on", it.status)
            assertEquals(listOf("l1", "l2"), it.targets)
        }
        rows.getValue("g:blinds").let {
            assertEquals(WidgetKind.BLIND, it.kind)
            assertEquals("70% open", it.status) // average of 40 and 100
            assertEquals("windowcoverings_set", it.capability)
        }
        rows.getValue("g:gone").let {
            assertEquals("Devices missing", it.status)
            assertTrue(it.targets.isEmpty())
            assertNull(widgetCommand(it, WidgetAction.TOGGLE))
        }
    }

    @Test
    fun groupToggleDecision() {
        // Partly on: the switch turns every member off, like the app's group card.
        val partly = widgetRows(listOf("g:lights"), devices, groups).single()
        assertEquals(false, widgetCommand(partly, WidgetAction.TOGGLE))
        // All off: every member on.
        val allOff = widgetRows(listOf("g:lights"), devices.map { if (it.id == "l1") it.withValue("onoff", false) else it }, groups).single()
        assertFalse(allOff.on)
        assertEquals(true, widgetCommand(allOff, WidgetAction.TOGGLE))
        // All on: off.
        val allOn = widgetRows(listOf("g:lights"), devices.map { if (it.id == "l2") it.withValue("onoff", true) else it }, groups).single()
        assertEquals(false, widgetCommand(allOn, WidgetAction.TOGGLE))
        // A switch can't open or close.
        assertNull(widgetCommand(partly, WidgetAction.OPEN))
    }

    @Test
    fun blindCommands() {
        val rows = widgetRows(listOf("b1", "u1", "c1", "g:blinds"), devices, groups).associateBy { it.id }
        assertEquals(1.0, widgetCommand(rows.getValue("b1"), WidgetAction.OPEN))
        assertEquals(0.0, widgetCommand(rows.getValue("b1"), WidgetAction.CLOSE))
        assertEquals("up", widgetCommand(rows.getValue("u1"), WidgetAction.OPEN))
        assertEquals("down", widgetCommand(rows.getValue("u1"), WidgetAction.CLOSE))
        assertEquals(false, widgetCommand(rows.getValue("c1"), WidgetAction.OPEN))
        assertEquals(true, widgetCommand(rows.getValue("c1"), WidgetAction.CLOSE))
        assertEquals(1.0, widgetCommand(rows.getValue("g:blinds"), WidgetAction.OPEN))
        assertNull(widgetCommand(rows.getValue("b1"), WidgetAction.TOGGLE))
    }

    @Test
    fun shownStraightAway() {
        val rows = widgetRows(listOf("l2", "g:lights", "b1", "c1"), devices, groups).associateBy { it.id }
        rows.getValue("l2").afterAction(WidgetAction.TOGGLE).let {
            assertTrue(it.on)
            assertEquals("On", it.status)
        }
        rows.getValue("g:lights").afterAction(WidgetAction.TOGGLE).let {
            assertFalse(it.on)
            assertEquals("Turning all off…", it.status)
        }
        assertEquals("Opening…", rows.getValue("b1").afterAction(WidgetAction.OPEN).status)
        assertFalse(rows.getValue("c1").afterAction(WidgetAction.OPEN).on)
    }

    @Test
    fun aRefreshKeepsWhatIsNewer() {
        fun row(id: String, status: String) =
            WidgetRow(id, id, WidgetKind.SWITCH, WidgetIcon.LIGHT, status, on = status == "On", capability = "onoff", targets = listOf(id))
        val before = listOf(row("a", "Off"), row("b", "Off"), row("c", "Off"), row("d", "Off"))
        val fresh = listOf(row("a", "On"), row("b", "Off"), row("c", "Off"), row("d", "On"))
        // Nothing happened meanwhile: Homey's answer.
        assertEquals(fresh, refreshedRows(fresh, before, before, emptySet()))
        // "b" was tapped meanwhile, "c" was being sent when Homey was asked, "d" was unstarred and "e" starred.
        val now = listOf(row("a", "Off"), row("b", "On"), row("c", "On"), row("e", "On"))
        assertEquals(
            listOf(row("a", "On"), row("b", "On"), row("c", "On"), row("e", "On")),
            refreshedRows(fresh, before.map { if (it.id == "c") row("c", "On") else it }, now, setOf("c")),
        )
        // Removed from Homey: gone here too.
        assertEquals(fresh.take(3), refreshedRows(fresh.take(3), before, before, emptySet()))
    }

    @Test
    fun aBlindShowsWhereItGoesUntilItReportsIt() {
        fun blind(status: String) =
            WidgetRow("b", "Blind", WidgetKind.BLIND, WidgetIcon.BLIND, status, capability = "windowcoverings_set", targets = listOf("b"))
        val closed = blind("0% open")
        // Homey hasn't heard from it yet: not "0% open" until the next refresh.
        assertEquals("Open", rowAfterSend(closed, WidgetAction.OPEN, closed, closed).status)
        assertEquals("35% open", rowAfterSend(closed, WidgetAction.OPEN, closed, blind("35% open")).status)
        assertEquals("100% open", rowAfterSend(blind("100% open"), WidgetAction.OPEN, blind("100% open"), blind("100% open")).status)
        assertEquals("Open", rowAfterSend(closed, WidgetAction.OPEN, closed, null).status)
    }

    @Test
    fun snapshotJsonRoundTrip() {
        val rows = widgetRows(listOf("l1", "g:lights", "b1", "s2", "t1"), devices, groups)
        val snapshot = WidgetSnapshot(rows, updatedAt = 1_765_000_000_000, error = "Can't reach Homey", refreshingSince = 5, configured = true, starred = 6)
        assertEquals(snapshot, widgetSnapshotFromJson(snapshot.toJson()))
        assertEquals(WidgetSnapshot(), widgetSnapshotFromJson("not json"))
        assertEquals(WidgetSnapshot(), widgetSnapshotFromJson(null))
        // The saved snapshot never holds the API key, only what's shown and the device IDs.
        assertFalse("key" in snapshot.toJson().lowercase())

        val changed = snapshot.withRow(rows[0].copy(on = false, status = "Off"))
        assertEquals("Off", changed.rows[0].status)
        assertEquals(rows.drop(1), changed.rows.drop(1))
    }
}
