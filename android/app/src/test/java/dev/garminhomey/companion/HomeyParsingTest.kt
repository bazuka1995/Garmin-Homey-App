package dev.garminhomey.companion

import dev.garminhomey.companion.ui.formatTemperature
import dev.garminhomey.companion.ui.glanceStatus
import dev.garminhomey.companion.ui.sensorReadings
import dev.garminhomey.companion.ui.statusText
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeyParsingTest {

    @Test
    fun localAddressFromIp() {
        assertEquals("https://192-168-1-20.homey.homeylocal.com", localUrl("192.168.1.20"))
        assertEquals("https://example.homey.app", localUrl(" https://example.homey.app/ "))
        assertNull(localUrl("   "))
    }

    @Test
    fun cloudAddressFromId() {
        assertEquals("https://5f2a0c9e1b2d.connect.athom.com", cloudUrl("5f2a0c9e1b2d"))
        assertNull(cloudUrl(""))
    }

    @Test
    fun cloudAddressFromWhatWasPasted() {
        val id = "5f2a0c9e1b2d3c4e5f6a7b8c"
        val address = "https://$id.connect.athom.com"
        for (pasted in listOf(id, " $id ", "/$id/", "homeys/$id", "my.homey.app/homeys/$id/devices", "https://my.homey.app/homeys/$id", address)) {
            assertEquals(pasted, address, cloudUrl(pasted))
        }
        assertEquals("https://example.homey.app", cloudUrl("https://example.homey.app/"))
        assertNull(cloudUrl(" / "))
    }

    @Test
    fun aDeviceReadAgainKeepsItsRoom() {
        val old = HomeyDevice("t", "Heating", "Bedroom", Kind.SENSOR, "x", 1)
        val fresh = old.copy(zone = "", value = 2)
        assertEquals(old.copy(value = 2), old.readAgain(fresh))
    }

    @Test
    fun devicesAreGroupedByRoomAndSorted() {
        val zones = JSONObject(
            """{"z1": {"id": "z1", "name": "Living room"}, "z2": {"id": "z2", "name": "Bedroom"}}"""
        )
        val devices = JSONObject(
            """
            {
              "a": {"id": "a", "name": "Window blind", "zone": "z1",
                    "capabilitiesObj": {"windowcoverings_set": {"value": 0.4}, "onoff": {"value": false}}},
              "b": {"id": "b", "name": "lamp", "zone": "z1", "capabilitiesObj": {"onoff": {"value": true}}},
              "c": {"id": "c", "name": "Thermometer", "zone": "z2",
                    "capabilitiesObj": {"measure_temperature": {"value": 21}}},
              "d": {"id": "d", "name": "Curtain", "zone": "z2",
                    "capabilitiesObj": {"windowcoverings_state": {"value": null}}}
            }
            """
        )

        val list = parseDevices(devices, zones)

        // The thermometer has nothing to control, so it's a read-only sensor.
        assertEquals(listOf("Curtain", "Thermometer", "lamp", "Window blind"), list.map { it.name })
        assertEquals(listOf("Bedroom", "Bedroom", "Living room", "Living room"), list.map { it.zone })
        assertEquals(Kind.UPDOWN, list[0].kind)
        assertNull(list[0].value)
        assertEquals(Kind.SENSOR, list[1].kind)
        assertEquals(Kind.TOGGLE, list[2].kind)
        assertEquals(true, list[2].isOn)
        assertFalse(list[2].dimmable)
        assertEquals(Kind.POSITION, list[3].kind)
        assertEquals(40, list[3].percent)
    }

    @Test
    fun dimmableAndColourLights() {
        val devices = JSONObject(
            """
            {
              "d": {"id": "d", "name": "Dimmer", "capabilitiesObj": {"onoff": {"value": true}, "dim": {"value": 0.6}}},
              "c": {"id": "c", "name": "Colour bulb", "capabilitiesObj": {"onoff": {"value": false}, "dim": {"value": 1},
                    "light_hue": {"value": 0.5}, "light_saturation": {"value": 0.8},
                    "light_temperature": {"value": null}, "light_mode": {"value": "color"}}},
              "w": {"id": "w", "name": "White bulb", "capabilitiesObj": {"onoff": {"value": true},
                    "light_temperature": {"value": 0.2}}}
            }
            """
        )

        val (colour, dimmer, white) = parseDevices(devices, JSONObject())

        assertEquals(Kind.TOGGLE, dimmer.kind)
        assertTrue(dimmer.dimmable)
        assertEquals(60, dimmer.dimPercent)
        assertFalse(dimmer.hasColour)
        assertEquals("On · 60%", statusText(dimmer))
        // The watch's Devices.shortStatus for a DIMMER: "On 60%".
        assertEquals("On 60%", glanceStatus(dimmer))
        assertEquals("Off", glanceStatus(dimmer.withValue("onoff", false)))
        // Brightness not known yet: just "On", like the watch.
        assertEquals("On", glanceStatus(dimmer.withValue("dim", null)))

        assertTrue(colour.hasColour)
        assertTrue(colour.hasTemperature)
        assertNull(colour.number("light_temperature"))
        assertEquals("Off", statusText(colour))

        assertFalse(white.hasColour)
        assertTrue(white.hasTemperature)
        assertFalse(white.dimmable)

        // Changing brightness keeps the device's on/off value.
        val brighter = dimmer.withValue("dim", 0.9)
        assertEquals(90, brighter.dimPercent)
        assertTrue(brighter.isOn)
    }

    @Test
    fun sensorsAreReadOnly() {
        val devices = JSONObject(
            """
            {
              "t": {"id": "t", "name": "Climate sensor", "capabilitiesObj": {
                    "measure_temperature": {"value": 21.5}, "measure_humidity": {"value": 48}, "measure_battery": {"value": 80}}},
              "door": {"id": "door", "name": "Door", "capabilitiesObj": {
                    "alarm_contact": {"value": true}, "alarm_battery": {"value": true}}},
              "m": {"id": "m", "name": "Hall motion", "capabilitiesObj": {
                    "alarm_motion": {"value": false}, "measure_battery": {"value": 9}}},
              "plug": {"id": "plug", "name": "Plug", "capabilitiesObj": {
                    "onoff": {"value": true}, "measure_power": {"value": 5}, "measure_temperature": {"value": 30}}},
              "th": {"id": "th", "name": "Radiator", "capabilitiesObj": {
                    "target_temperature": {"value": 20}, "measure_temperature": {"value": 19}, "measure_battery": {"value": 50}}}
            }
            """
        )

        val byName = parseDevices(devices, JSONObject()).associateBy { it.name }

        val climate = byName.getValue("Climate sensor")
        assertEquals(Kind.SENSOR, climate.kind)
        assertEquals(
            listOf(formatTemperature(21.5, 0.1), "48%", "Battery 80%"),
            sensorReadings(climate).map { it.text },
        )
        assertEquals(listOf(false, false, true), sensorReadings(climate).map { it.minor })

        val door = byName.getValue("Door")
        assertEquals(Kind.SENSOR, door.kind)
        assertEquals(listOf("Open", "Low battery"), sensorReadings(door).map { it.text })
        assertTrue(sensorReadings(door).all { it.alert })

        val motion = byName.getValue("Hall motion")
        assertEquals(listOf("No motion", "Low battery"), sensorReadings(motion).map { it.text })
        assertEquals(listOf(false, true), sensorReadings(motion).map { it.alert })

        // Not sensors: something to switch, or a thermostat.
        assertEquals(Kind.TOGGLE, byName.getValue("Plug").kind)
        assertEquals(Kind.THERMOSTAT, byName.getValue("Radiator").kind)
    }

    @Test
    fun blindLooks() {
        fun at(percent: Int) = blindLook(HomeyDevice("b", "Blind", "", Kind.POSITION, "windowcoverings_set", percent / 100.0))
        assertEquals(BlindLook.CLOSED, at(0))
        assertEquals(BlindLook.CLOSED, at(15))
        assertEquals(BlindLook.HALF, at(16))
        assertEquals(BlindLook.HALF, at(50))
        assertEquals(BlindLook.HALF, at(84))
        assertEquals(BlindLook.OPEN, at(85))
        assertEquals(BlindLook.OPEN, at(100))

        fun closed(value: Boolean) = blindLook(HomeyDevice("c", "Blind", "", Kind.TOGGLE, "windowcoverings_closed", value))
        assertEquals(BlindLook.CLOSED, closed(true))
        assertEquals(BlindLook.OPEN, closed(false))

        fun state(value: String?) = blindLook(HomeyDevice("u", "Blind", "", Kind.UPDOWN, "windowcoverings_state", value))
        assertEquals(BlindLook.CLOSED, state("down"))
        assertEquals(BlindLook.OPEN, state("up"))
        assertEquals(BlindLook.HALF, state("idle"))
        assertEquals(BlindLook.HALF, state(null))

        assertNull(blindLook(HomeyDevice("l", "Lamp", "", Kind.TOGGLE, "onoff", true)))
    }

    @Test
    fun flowsThatCanBeStartedAreGroupedByFolder() {
        val folders = JSONObject(
            """{"f1": {"id": "f1", "name": "Morning", "parent": null}, "f2": {"id": "f2", "name": "Away"}}"""
        )
        val flows = JSONObject(
            """
            {
              "1": {"id": "1", "name": "Wake up", "enabled": true, "triggerable": true, "folder": "f1", "broken": false},
              "2": {"id": "2", "name": "Motion light", "enabled": true, "triggerable": false, "folder": "f1"},
              "3": {"id": "3", "name": "Old flow", "enabled": false, "triggerable": true, "folder": null},
              "4": {"id": "4", "name": "Movie time", "enabled": true, "triggerable": true, "folder": null},
              "5": {"id": "5", "name": "Lost folder", "triggerable": true, "folder": "gone"},
              "6": {"name": "No id", "triggerable": true},
              "7": {"id": "7", "name": "No trigger info", "enabled": true}
            }
            """
        )
        val advanced = JSONObject(
            """
            {
              "a1": {"id": "a1", "name": "Leave home", "enabled": true, "triggerable": true, "folder": "f2"},
              "a2": {"id": "a2", "name": "Alarm", "enabled": true, "triggerable": false, "folder": "f2"},
              "a3": {"id": "a3", "name": "coffee", "enabled": true, "triggerable": true, "folder": "f1"}
            }
            """
        )

        val list = parseFlows(flows, advanced, folders)

        assertEquals(
            listOf("Leave home", "coffee", "Wake up", "Lost folder", "Movie time", "No id"),
            list.map { it.name },
        )
        assertEquals(listOf("Away", "Morning", "Morning", "", "", ""), list.map { it.folder })
        assertEquals(listOf(true, true, false, false, false, false), list.map { it.advanced })
        assertEquals("6", list.last().id)
    }

    @Test
    fun flowsLoadWithoutFoldersOrAdvancedFlows() {
        val flows = JSONObject("""{"1": {"id": "1", "name": "Movie time", "enabled": true, "triggerable": true, "folder": "f1"}}""")

        val list = parseFlows(flows, JSONObject(), JSONObject())

        assertEquals(listOf(HomeyFlow("1", "Movie time", "", false)), list)
    }

    @Test
    fun thermostatWithModeFanAndPower() {
        val devices = JSONObject(
            """
            {"t": {"id": "t", "name": "Air conditioner", "capabilitiesObj": {
              "onoff": {"type": "boolean", "value": true},
              "target_temperature": {"type": "number", "value": 22, "min": 16, "max": 30, "step": 1},
              "measure_temperature": {"type": "number", "value": 24.5},
              "thermostat_mode": {"type": "enum", "value": "cool", "values": [
                {"id": "heat", "title": "Heat"}, {"id": "cool", "title": {"en": "Cool", "nl": "Koelen"}}]},
              "fan_speed": {"type": "enum", "value": "low", "values": [
                {"id": "low", "title": "Low"}, {"id": "medium", "title": "Medium"}, {"id": "high", "title": "High"}]}
            }}}
            """
        )

        val ac = parseDevices(devices, JSONObject()).single()
        val c = ac.climate!!

        assertEquals(Kind.THERMOSTAT, ac.kind)
        assertEquals(22.0, c.target!!, 0.0)
        assertEquals(16.0, c.min, 0.0)
        assertEquals(1.0, c.step, 0.0)
        assertEquals(24.5, c.measured!!, 0.0)
        assertEquals(true, c.power)
        assertEquals("Cool", c.mode!!.currentTitle)
        assertEquals("fan_speed", c.fan!!.capability)
        assertEquals(listOf("Low", "Medium", "High"), c.fan.options.map { it.title })

        val changed = ac.withValue("fan_speed", "high").withValue("target_temperature", 21)
        assertEquals("High", changed.climate!!.fan!!.currentTitle)
        assertEquals(21.0, changed.climate.target!!, 0.0)
    }

    /** The phone tidies untitled modes; the glance preview names them as the watch does. */
    @Test
    fun modeTitlesOnThePhoneAndTheWatch() {
        val devices = JSONObject(
            """
            {"t": {"id": "t", "name": "Thermostat", "capabilitiesObj": {
              "target_temperature": {"type": "number", "value": 21},
              "thermostat_mode": {"type": "enum", "value": "auto", "values": [
                {"id": "auto"}, {"id": "heat", "title": {"nl": "Verwarmen"}}, {"id": "cool", "title": {"en": "Cool"}}]}
            }}}
            """
        )

        val t = parseDevices(devices, JSONObject()).single()
        val mode = t.climate!!.mode!!

        assertEquals(listOf("Auto", "Verwarmen", "Cool"), mode.options.map { it.title })
        assertEquals(listOf("auto", "heat", "Cool"), mode.options.map { it.watchTitle })
        assertEquals("Auto", mode.currentTitle)
        assertEquals("auto", mode.currentWatchTitle)
        assertEquals("21° · auto", dev.garminhomey.companion.ui.glanceStatus(t))
    }
}
