package dev.garminhomey.companion

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.garminhomey.companion.ui.formatTemperature
import dev.garminhomey.companion.ui.glanceOptions
import dev.garminhomey.companion.ui.glanceStatus
import dev.garminhomey.companion.ui.groupGlanceStatus
import dev.garminhomey.companion.ui.sortItems
import dev.garminhomey.companion.widget.WidgetAction
import dev.garminhomey.companion.widget.WidgetIcon
import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.WidgetStore
import dev.garminhomey.companion.widget.settledAfter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLHandshakeException

/** The phone's glance texts must match the watch's (Devices.mc / Groups.mc), and errors must read plainly. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReviewFixesTest {

    private fun sensor(vararg readings: Pair<String, Any?>) =
        HomeyDevice("s", "Sensor", "", Kind.SENSOR, readings.first().first, readings.first().second, extra = mapOf(*readings))

    @Test
    fun sensorGlanceLikeWatchSensorLabel() {
        assertEquals("21.5° · 48%", glanceStatus(sensor("measure_temperature" to 21.5, "measure_humidity" to 48, "measure_battery" to 80)))
        assertEquals("Open · Low battery", glanceStatus(sensor("alarm_contact" to true, "alarm_battery" to true)))
        assertEquals("No motion · Low battery", glanceStatus(sensor("alarm_motion" to false, "measure_battery" to 9)))
        // The battery level only when there's nothing else to say.
        assertEquals("Battery 80%", glanceStatus(sensor("measure_battery" to 80)))
        assertEquals("No readings", glanceStatus(sensor("measure_temperature" to null)))
        // A whole number has no decimals, like the watch's Devices.temperature.
        assertEquals("21°", glanceStatus(sensor("measure_temperature" to 21.0)))
    }

    @Test
    fun temperatureLikeWatch() {
        val before = Locale.getDefault()
        try {
            // Dutch writes 21,5; the watch always writes 21.5.
            Locale.setDefault(Locale.forLanguageTag("nl-NL"))
            assertEquals("21.5°", formatTemperature(21.5, 0.5))
            assertEquals("22°", formatTemperature(21.5, 1.0))
            assertEquals("--", formatTemperature(null, 0.5))
            assertEquals("-5°", formatTemperature(-5.0, 0.1))
            assertEquals("-5.5°", formatTemperature(-5.5, 0.1))
        } finally {
            Locale.setDefault(before)
        }
        val unknown = HomeyDevice(
            "t", "Radiator", "", Kind.THERMOSTAT, "target_temperature", null,
            Climate(null, 5.0, 30.0, 0.5, null, null, null, null),
        )
        assertEquals("--", glanceStatus(unknown))
    }

    @Test
    fun groupGlanceLikeWatchGroupsGlanceText() {
        val a = HomeyDevice("a", "Ceiling", "", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.6))
        val b = HomeyDevice("b", "Spots", "", Kind.TOGGLE, "onoff", false, extra = mapOf("dim" to 0.2))
        val c = HomeyDevice("c", "Lamp", "", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.8))
        val onoff = DeviceGroup("g:1", "Lights", GroupType.ONOFF, listOf("a", "b"))
        assertEquals("1/2 on", groupGlanceStatus(onoff, listOf(a, b)))
        assertEquals("On", groupGlanceStatus(onoff, listOf(a, c)))
        assertEquals("Off", groupGlanceStatus(onoff, listOf(b)))
        // Dimmer group: the average brightness of the lit members (60 and 80), not of all three.
        val dim = DeviceGroup("g:2", "Dimmers", GroupType.DIM, listOf("a", "b", "c"))
        assertEquals("On 70%", groupGlanceStatus(dim, listOf(a, b, c)))
        assertEquals("Off", groupGlanceStatus(dim, listOf(b)))
        val blinds = DeviceGroup("g:3", "Blinds", GroupType.POSITION, listOf("p", "q"))
        val p = HomeyDevice("p", "P", "", Kind.POSITION, "windowcoverings_set", 0.2)
        val q = HomeyDevice("q", "Q", "", Kind.POSITION, "windowcoverings_set", null)
        assertEquals("20%", groupGlanceStatus(blinds, listOf(p, q)))
        assertEquals("", groupGlanceStatus(blinds, listOf(q)))
        val updown = DeviceGroup("g:4", "Curtains", GroupType.UPDOWN, listOf("u", "v"))
        val u = HomeyDevice("u", "U", "", Kind.UPDOWN, "windowcoverings_state", "up")
        assertEquals("Open", groupGlanceStatus(updown, listOf(u, u.copy(id = "v"))))
        assertEquals("", groupGlanceStatus(updown, listOf(u, u.copy(id = "v", value = "down"))))

        // No members loaded: the watch shows the group's bare name, so the preview does too.
        val options = glanceOptions(listOf("g:1"), emptyList(), listOf(onoff))
        assertTrue(options.single().loaded)
        assertEquals("", options.single().status)
    }

    @Test
    fun loadedListKeepsChangesOnTheirWay() {
        val lamp = HomeyDevice("1", "Lamp", "", Kind.TOGGLE, "onoff", false, extra = mapOf("dim" to 0.3))
        val blind = HomeyDevice("2", "Blind", "", Kind.POSITION, "windowcoverings_set", 0.0)
        val merged = listOf(lamp, blind).withValues(mapOf(("1" to "onoff") to true, ("1" to "dim") to 0.8, ("9" to "onoff") to true))
        assertTrue(merged[0].isOn)
        assertEquals(80, merged[0].dimPercent)
        assertEquals(blind, merged[1])
        assertEquals(listOf(lamp), listOf(lamp).withValues(emptyMap()))
    }

    @Test
    fun plainErrorTexts() {
        val timeout = unreachableText(SocketTimeoutException("failed to connect to /192.0.2.1 (port 443) after 5000ms"))
        assertEquals("Homey didn't answer in time. Check the connection, then try again.", timeout)
        val noHost = unreachableText(UnknownHostException("Unable to resolve host \"example.connect.athom.com\""))
        assertTrue(noHost.startsWith("Can't reach Homey."))
        assertTrue(unreachableText(ConnectException("refused")).startsWith("Can't reach Homey."))
        assertTrue(unreachableText(SSLHandshakeException("bad cert")).contains("secure connection"))
        assertTrue(unreachableText(null).startsWith("Can't reach Homey."))
        // Never Java's own message: it can hold the Homey's address.
        for (text in listOf(timeout, noHost, unreachableText(IOException("192.0.2.1")))) {
            assertFalse(text, text.contains("192.0.2.1") || text.contains("athom"))
        }

        assertEquals("1", homeyJson("""{"a":1}""").optString("a"))
        try {
            homeyJson("<!DOCTYPE html><html></html>")
            fail("not JSON")
        } catch (e: HomeyException) {
            assertEquals(NOT_HOMEY, e.message)
            assertEquals(NOT_JSON, e.code)
        }
    }

    @Test
    fun twoFailedWidgetTapsGoBackToWhatHomeyHas() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val lamp = WidgetRow("l", "Lamp", WidgetKind.SWITCH, WidgetIcon.LIGHT, "Off", capability = "onoff", targets = listOf("l"))
        WidgetStore.update(context) { it.copy(rows = listOf(lamp)) }
        val (first, one) = WidgetStore.tap(context, "l", WidgetAction.TOGGLE)!!
        val (second, two) = WidgetStore.tap(context, "l", WidgetAction.TOGGLE)!!
        assertTrue(second.on)
        // The first fails: the second is still on its way, so nothing changes yet.
        assertNull(WidgetStore.tapDone(context, one, first, WidgetAction.TOGGLE, null, "Offline"))
        assertFalse(WidgetStore.current(context).rows.single().on)
        assertEquals(lamp, WidgetStore.tapDone(context, two, second, WidgetAction.TOGGLE, null, "Offline"))
        assertEquals(lamp, WidgetStore.current(context).rows.single())
        // The first arrives and the second doesn't: on.
        val (third, three) = WidgetStore.tap(context, "l", WidgetAction.TOGGLE)!!
        val (fourth, four) = WidgetStore.tap(context, "l", WidgetAction.TOGGLE)!!
        WidgetStore.tapDone(context, three, third, WidgetAction.TOGGLE, null, null)
        WidgetStore.tapDone(context, four, fourth, WidgetAction.TOGGLE, null, "Offline")
        assertTrue(WidgetStore.current(context).rows.single().on)
        assertEquals("Offline", WidgetStore.current(context).error)
    }

    @Test
    fun sortingSaysWhichDevicesHomeyNoLongerHas() {
        val lamp = HomeyDevice("a", "Lamp", "", Kind.TOGGLE, "onoff", true)
        val order = listOf("a", "b", "c")
        // Not known yet, then "b" still starting up and "c" removed.
        assertEquals(listOf("Device", "Device", "Device"), sortItems(order, listOf(lamp), emptyList(), emptyList()).map { it.label })
        assertEquals(
            listOf("Device", "Device", "Not in Homey any more"),
            sortItems(order, listOf(lamp), emptyList(), emptyList(), existing = setOf("a", "b")).map { it.label },
        )
    }

    @Test
    fun widgetSettlesWhenNotReadBack() {
        val blind = WidgetRow("b", "Blind", WidgetKind.BLIND, WidgetIcon.BLIND, "40% open", capability = "windowcoverings_set", targets = listOf("b"))
        assertEquals("Open", blind.settledAfter(WidgetAction.OPEN).status)
        assertEquals("Closed", blind.settledAfter(WidgetAction.CLOSE).status)
        val group = WidgetRow("g:1", "Lights", WidgetKind.SWITCH, WidgetIcon.LIGHT, "2 lights · 0 on", capability = "onoff", targets = listOf("a", "b"), group = true)
        val on = group.settledAfter(WidgetAction.TOGGLE)
        assertEquals("All on", on.status)
        assertTrue(on.on)
        assertEquals("All off", on.settledAfter(WidgetAction.TOGGLE).status)
        val lamp = WidgetRow("l", "Lamp", WidgetKind.SWITCH, WidgetIcon.LIGHT, "Off", capability = "onoff", targets = listOf("l"))
        assertEquals("On", lamp.settledAfter(WidgetAction.TOGGLE).status)
    }
}
