package dev.garminhomey.companion

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.garminhomey.companion.ui.lightsOnCount
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WatchConfigTest {

    private fun freshSettings(): Settings {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("homey", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        return Settings(context)
    }

    @Test
    fun scopeHierarchy() {
        assertTrue(scopeGranted(listOf("homey"), "homey.device.readonly"))
        assertTrue(scopeGranted(listOf("homey.device"), "homey.device.control"))
        assertTrue(scopeGranted(listOf("homey.device.readonly"), "homey.device.readonly"))
        assertFalse(scopeGranted(listOf("homey.device.readonly"), "homey.device.control"))
        assertFalse(scopeGranted(listOf("homey.device"), "homey.flow.start"))
        // A name that only starts the same isn't a parent.
        assertFalse(scopeGranted(listOf("homey.dev"), "homey.device.readonly"))
        assertFalse(scopeGranted(emptyList(), "homey.zone.readonly"))

        val always = neededPermissions(warnOn = true, warnWhen = WARN_ALWAYS)
        assertEquals(emptyList<Permission>(), missingPermissions(listOf("homey"), always))
        assertEquals(
            listOf(VIEW_FLOWS, START_FLOWS, VIEW_ZONES),
            missingPermissions(listOf("homey.device"), always),
        )
        assertEquals(
            listOf(CONTROL_DEVICES, START_FLOWS),
            missingPermissions(listOf("homey.device.readonly", "homey.flow.readonly", "homey.zone.readonly"), always),
        )
        // Presence and users only for the away choices.
        val away = neededPermissions(warnOn = true, warnWhen = WARN_ME)
        assertEquals(
            listOf(VIEW_PRESENCE, VIEW_USERS),
            missingPermissions(listOf("homey.device", "homey.flow", "homey.zone"), away),
        )
        assertEquals(
            emptyList<Permission>(),
            missingPermissions(listOf("homey.device", "homey.flow", "homey.zone"), neededPermissions(false, WARN_ALL)),
        )
        assertTrue(VIEW_ZONES.optional)
    }

    @Test
    fun sessionScopesAndUsers() {
        val session = JSONObject("""{"id":"s","type":"pat","scopes":["homey.device","homey.flow.start"],"intersectedScopes":["homey.device"]}""")
        assertEquals(listOf("homey.device"), parseSessionScopes(session))
        assertEquals(listOf("homey"), parseSessionScopes(JSONObject("""{"scopes":["homey"]}""")))
        assertNull(parseSessionScopes(JSONObject("""{"id":"s"}""")))

        val users = JSONObject(
            """{"u2":{"id":"u2","name":"Zoë","enabled":true},"u1":{"id":"u1","name":"Adam"},"u3":{"id":"u3","name":"Old","enabled":false}}""",
        )
        assertEquals(listOf(HomeyUser("u1", "Adam"), HomeyUser("u2", "Zoë")), parseUsers(users))
    }

    @Test
    fun starredFlowsPersistAndPrune() {
        val settings = freshSettings()
        assertEquals(emptyList<StarredFlow>(), settings.starredFlows)
        val starred = listOf(
            StarredFlow("f2", "Leave, home", true),
            StarredFlow("f1", "Good \"morning\"", false),
            StarredFlow("f3", "Gone", false),
        )
        settings.starredFlows = starred
        assertEquals(starred, settings.starredFlows)

        val loaded = LoadedFlows(
            listOf(HomeyFlow("f1", "Good morning", "", false), HomeyFlow("f2", "Leave home", "", true)),
            normalLoaded = true,
            advancedLoaded = true,
        )
        assertEquals(
            listOf(StarredFlow("f2", "Leave home", true), StarredFlow("f1", "Good morning", false)),
            pruneStarredFlows(starred, loaded),
        )
        // Advanced Flows didn't load: keep the starred one as it was.
        val noAdvanced = LoadedFlows(listOf(HomeyFlow("f1", "Good morning", "", false)), normalLoaded = true, advancedLoaded = false)
        assertEquals(
            listOf(StarredFlow("f2", "Leave, home", true), StarredFlow("f1", "Good morning", false)),
            pruneStarredFlows(starred, noAdvanced),
        )
        // Turned off (so not in the startable list) but still there: stays starred.
        val raw = JSONObject("""{"f1":{"id":"f1","name":"Morning","enabled":false,"triggerable":true}}""")
        val off = LoadedFlows(
            parseFlows(raw, JSONObject(), JSONObject()),
            normalLoaded = true,
            advancedLoaded = true,
            existing = existingFlows(raw, false),
        )
        assertEquals(emptyList<HomeyFlow>(), off.flows)
        assertEquals(listOf(StarredFlow("f1", "Morning", false)), pruneStarredFlows(starred, off))
        // Same ID, other kind: not the same Flow.
        assertFalse(StarredFlow("f1", "x", true).matches(HomeyFlow("f1", "x", "", false)))
    }

    @Test
    fun warnPersists() {
        val settings = freshSettings()
        assertFalse(settings.warnOn)
        assertEquals(emptyList<String>(), settings.warnDevices)
        assertEquals(WARN_ALWAYS, settings.warnWhen)
        assertEquals("", settings.meUser)

        settings.warnOn = true
        settings.warnDevices = listOf("d1", "d2")
        settings.warnWhen = WARN_ME
        settings.meUser = "user-1"
        assertTrue(settings.warnOn)
        assertEquals(listOf("d1", "d2"), settings.warnDevices)
        assertEquals(WARN_ME, settings.warnWhen)
        assertEquals("user-1", settings.meUser)

        settings.warnWhen = "sometimes"
        assertEquals(WARN_ALWAYS, settings.warnWhen)
    }

    @Test
    fun configMessage() {
        val settings = freshSettings().apply {
            homeyAddress = "192.168.1.20"
            homeyId = "abc"
            apiKey = "k"
            favourites = listOf("d1", "d2")
            glanceLines = listOf(GLANCE_SUMMARY, "d2")
            starredFlows = listOf(StarredFlow("f1", "Morning", false), StarredFlow("a1", "Away", true))
            warnOn = true
            warnDevices = listOf("d1")
            warnWhen = WARN_ME
            meUser = "u1"
        }
        val message = watchConfig(settings, 0x00D8F5)
        assertEquals(
            setOf(
                "type", "url", "cloud", "key", "favs", "groups", "extra", "glance", "accent", "flows", "warn",
                "buzz", "presence", "comp", "order", "layout",
            ),
            message.keys,
        )
        assertEquals("config", message["type"])
        assertEquals("192.168.1.20", message["url"])
        assertEquals("abc", message["cloud"])
        assertEquals("k", message["key"])
        assertEquals(arrayListOf("d1", "d2"), message["favs"])
        assertEquals(arrayListOf(GLANCE_SUMMARY, "d2"), message["glance"])
        assertEquals(0x00D8F5, message["accent"])
        val flows = message["flows"] as ArrayList<*>
        assertEquals(arrayListOf<Any>(arrayListOf<Any>("f1", "Morning", false), arrayListOf<Any>("a1", "Away", true)), flows)
        assertTrue(flows[0] is ArrayList<*>)
        val warn = message["warn"] as HashMap<*, *>
        assertEquals(hashMapOf<String, Any>("on" to true, "devices" to arrayListOf("d1"), "when" to "me", "user" to "u1"), warn)
        assertTrue(warn["devices"] is ArrayList<*>)

        // The user is only sent for "I'm away"; no starred Flows is an empty list.
        settings.warnWhen = WARN_ALL
        settings.starredFlows = emptyList()
        val other = watchConfig(settings, 0)
        assertEquals("", (other["warn"] as HashMap<*, *>)["user"])
        assertEquals("all", (other["warn"] as HashMap<*, *>)["when"])
        assertEquals(ArrayList<Any>(), other["flows"])

        // Away choices that can't work: the watch is told "always".
        assertEquals("always", (watchConfig(settings, 0, awayWorks = false)["warn"] as HashMap<*, *>)["when"])
        settings.warnWhen = WARN_ME
        settings.meUser = ""
        val nobody = watchConfig(settings, 0)["warn"] as HashMap<*, *>
        assertEquals("always", nobody["when"])
        assertEquals("", nobody["user"])
    }

    @Test
    fun meUserMigrates() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = context.getSharedPreferences("homey", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().putString("warnUser", "u7").commit()
        assertEquals("u7", Settings(context).meUser)
        assertFalse(prefs.contains("warnUser"))
        // Once moved, it stays moved, and a later pick isn't overwritten.
        Settings(context).meUser = "u8"
        assertEquals("u8", Settings(context).meUser)
        // Both present (shouldn't happen): the shared one wins.
        prefs.edit().putString("warnUser", "old").commit()
        assertEquals("u8", Settings(context).meUser)
    }

    @Test
    fun watchExtrasPersistAndSend() {
        val settings = freshSettings()
        assertTrue(settings.buzz)
        assertFalse(settings.presenceOn)
        assertEquals(FACE_LIGHTS, settings.faceShow)
        assertEquals("", settings.faceId)

        val defaults = watchConfig(settings, 0)
        assertEquals(true, defaults["buzz"])
        assertEquals(hashMapOf<String, Any>("on" to false, "user" to ""), defaults["presence"])
        assertEquals(hashMapOf<String, Any>("show" to "lights", "id" to ""), defaults["comp"])

        // Switch on with nobody picked: the watch keeps it off.
        settings.presenceOn = true
        assertEquals(false, (watchConfig(settings, 0)["presence"] as HashMap<*, *>)["on"])
        settings.meUser = "u1"
        settings.buzz = false
        val on = watchConfig(settings, 0)
        assertEquals(false, on["buzz"])
        assertEquals(hashMapOf<String, Any>("on" to true, "user" to "u1"), on["presence"])
        // The user is sent even with the switch off (the lights warning may use it).
        settings.presenceOn = false
        assertEquals(hashMapOf<String, Any>("on" to false, "user" to "u1"), watchConfig(settings, 0)["presence"])

        // A device with nothing picked falls back to lights on.
        settings.faceShow = FACE_DEVICE
        assertEquals(hashMapOf<String, Any>("show" to "lights", "id" to ""), watchConfig(settings, 0)["comp"])
        settings.faceId = "d2"
        assertEquals(hashMapOf<String, Any>("show" to "device", "id" to "d2"), watchConfig(settings, 0)["comp"])
        settings.faceShow = FACE_TEMP
        settings.faceId = "t1"
        assertEquals(hashMapOf<String, Any>("show" to "temp", "id" to "t1"), watchConfig(settings, 0)["comp"])
        // Lights on never sends an ID.
        settings.faceShow = FACE_LIGHTS
        assertEquals(hashMapOf<String, Any>("show" to "lights", "id" to ""), watchConfig(settings, 0)["comp"])
        settings.faceShow = "clock"
        assertEquals(FACE_LIGHTS, settings.faceShow)
    }

    @Test
    fun compLowBatteries() {
        val settings = freshSettings()
        // Low batteries needs no device, and never sends one (even if one was picked before).
        settings.faceShow = FACE_BATTERY
        assertEquals(FACE_BATTERY, settings.faceShow)
        assertEquals(hashMapOf<String, Any>("show" to "battery", "id" to ""), watchConfig(settings, 0)["comp"])
        settings.faceId = "d2"
        assertEquals(hashMapOf<String, Any>("show" to "battery", "id" to ""), watchConfig(settings, 0)["comp"])
        assertFalse(faceNeedsId(FACE_BATTERY))
        assertTrue(faceNeedsId(FACE_TEMP))
        // The choices on the phone: no home/away one.
        assertEquals(
            listOf(FACE_LIGHTS, FACE_TEMP, FACE_DEVICE, FACE_BATTERY),
            dev.garminhomey.companion.ui.FaceChoices.map { it.first },
        )
    }

    @Test
    fun orderDerivePruneAppend() {
        val groups = listOf(DeviceGroup("g:a", "Lamps", GroupType.ONOFF, listOf("d1")))
        val flows = listOf(StarredFlow("f1", "Morning", false), StarredFlow("a1", "Away", true))
        // Never sorted: devices and groups in starred order, then Flows; a lost group is left out.
        val refs = watchRefs(listOf("d2", "g:a", "g:gone", "d1"), groups, flows)
        assertEquals(listOf("d2", "g:a", "d1", "f:f1", "f:a1"), refs)
        assertEquals(refs, reconcileOrder(null, refs))
        // Sorted: kept, unstarred ones dropped, new stars at the end.
        val saved = listOf("f:a1", "d1", "gone", "d2", "f:f1")
        assertEquals(
            listOf("f:a1", "d1", "d2", "f:f1", "g:a"),
            reconcileOrder(saved, refs),
        )
        assertEquals(listOf("d3"), reconcileOrder(emptyList(), listOf("d3")))
        // A drag.
        assertEquals(listOf("b", "c", "a"), moveRef(listOf("a", "b", "c"), "a", "c"))
        assertEquals(listOf("c", "a", "b"), moveRef(listOf("a", "b", "c"), "c", "a"))
        assertEquals(listOf("a", "b"), moveRef(listOf("a", "b"), "a", "x"))
        // Rooms of starred devices, saved ones kept for devices that didn't load.
        val devices = listOf(
            HomeyDevice("d1", "Lamp", "Living room", Kind.TOGGLE, "onoff", false),
            HomeyDevice("d2", "Blind", "", Kind.POSITION, "windowcoverings_set", 0.5),
            HomeyDevice("d9", "Other", "Hall", Kind.TOGGLE, "onoff", false),
        )
        assertEquals(
            mapOf("d1" to "Living room", "d3" to "Kitchen"),
            updatedDeviceRooms(mapOf("d3" to "Kitchen", "d1" to "Old", "d4" to "Gone"), listOf("d1", "d2", "d3", "g:a"), devices),
        )
        // The rooms request failed (every zone ""): the saved rooms all stay.
        val noZones = listOf(
            HomeyDevice("d1", "Lamp", "", Kind.TOGGLE, "onoff", false),
            HomeyDevice("d2", "Blind", "", Kind.POSITION, "windowcoverings_set", 0.5),
        )
        assertEquals(
            mapOf("d1" to "Living room", "d2" to "Kitchen"),
            updatedDeviceRooms(
                mapOf("d1" to "Living room", "d2" to "Kitchen", "d4" to "Gone"),
                listOf("d1", "d2"), noZones, zonesLoaded = false,
            ),
        )
    }

    @Test
    fun roomCalledOtherIsRenamed() {
        // The watch adds its own "Other" for devices with no room.
        val layout = watchLayout(LAYOUT_HEADINGS, listOf("d1", "d2", "d3"), null, mapOf("d1" to "Other", "d2" to "Kitchen"))
        assertEquals(
            listOf(listOf("Other room", listOf("d1")), listOf("Kitchen", listOf("d2"))),
            layout["rooms"],
        )
        assertEquals("other", watchRoomName("other"))
    }

    @Test
    fun orderAndLayoutPersist() {
        val settings = freshSettings()
        assertNull(settings.watchOrder)
        assertNull(settings.roomOrder)
        assertEquals(LAYOUT_LIST, settings.listLayout)
        assertEquals(emptyMap<String, String>(), settings.deviceRooms)
        settings.watchOrder = listOf("f:1", "d,1", "g:x")
        settings.roomOrder = listOf("Kitchen", "Living room")
        settings.listLayout = LAYOUT_FOLDERS
        settings.deviceRooms = mapOf("d1" to "Kitchen", "d2" to "")
        assertEquals(listOf("f:1", "d,1", "g:x"), settings.watchOrder)
        assertEquals(listOf("Kitchen", "Living room"), settings.roomOrder)
        assertEquals(LAYOUT_FOLDERS, settings.listLayout)
        assertEquals(mapOf("d1" to "Kitchen"), settings.deviceRooms)
        settings.listLayout = "grid"
        assertEquals(LAYOUT_LIST, settings.listLayout)
        settings.watchOrder = null
        assertNull(settings.watchOrder)
    }

    @Test
    fun configOrderAndLayout() {
        val settings = freshSettings().apply {
            favourites = listOf("d1", "d2", "g:a", "d3", "d4")
            groups = listOf(DeviceGroup("g:a", "Lamps", GroupType.ONOFF, listOf("d1", "d5")))
            starredFlows = listOf(StarredFlow("f1", "Morning", false))
            deviceRooms = mapOf("d1" to "Living room", "d2" to "Kitchen", "d3" to "Living room", "d5" to "Hall")
        }
        // Never sorted, one list.
        val first = watchConfig(settings, 0)
        assertEquals(arrayListOf("d1", "d2", "g:a", "d3", "d4", "f:f1"), first["order"])
        assertTrue(first["order"] is ArrayList<*>)
        assertEquals(hashMapOf<String, Any>("mode" to "list", "rooms" to ArrayList<Any>()), first["layout"])

        // Sorted, with a ref that is no longer starred.
        settings.watchOrder = listOf("f:f1", "d3", "gone", "g:a", "d4", "d1", "d2")
        assertEquals(arrayListOf("f:f1", "d3", "g:a", "d4", "d1", "d2"), watchConfig(settings, 0)["order"])

        // An old saved "Room headings" goes as folders; rooms in order of their first
        // device, devices in item order; d4 has no room (the watch puts it under Other),
        // d5 isn't starred.
        settings.listLayout = LAYOUT_HEADINGS
        assertEquals(LAYOUT_FOLDERS, settings.listLayout)
        val headings = watchConfig(settings, 0)["layout"] as HashMap<*, *>
        assertEquals("folders", headings["mode"])
        assertEquals(
            arrayListOf<Any>(
                arrayListOf<Any>("Living room", arrayListOf("d3", "d1")),
                arrayListOf<Any>("Kitchen", arrayListOf("d2")),
            ),
            headings["rooms"],
        )
        assertTrue((headings["rooms"] as ArrayList<*>)[0] is ArrayList<*>)

        // Room folders, rooms in the picked order (a room no longer used is dropped).
        settings.listLayout = LAYOUT_FOLDERS
        settings.roomOrder = listOf("Attic", "Kitchen")
        val folders = watchConfig(settings, 0)["layout"] as HashMap<*, *>
        assertEquals("folders", folders["mode"])
        assertEquals(
            arrayListOf<Any>(
                arrayListOf<Any>("Kitchen", arrayListOf("d2")),
                arrayListOf<Any>("Living room", arrayListOf("d3", "d1")),
            ),
            folders["rooms"],
        )

        // Back to one list: no rooms sent.
        settings.listLayout = LAYOUT_LIST
        assertEquals(ArrayList<Any>(), (watchConfig(settings, 0)["layout"] as HashMap<*, *>)["rooms"])
    }

    @Test
    fun presenceScopes() {
        val base = listOf("homey.device", "homey.flow", "homey.zone")
        // The home/away switch needs to change presence and see users.
        val presence = neededPermissions(warnOn = false, warnWhen = WARN_ALWAYS, presenceOn = true)
        assertEquals(listOf(CHANGE_PRESENCE, VIEW_USERS), missingPermissions(base, presence))
        // "homey.presence" also covers View presence, so the warning's away choice adds nothing more.
        val both = neededPermissions(warnOn = true, warnWhen = WARN_ME, presenceOn = true)
        assertEquals(both.distinct(), both)
        assertFalse(VIEW_PRESENCE in both)
        assertEquals(emptyList<Permission>(), missingPermissions(base + "homey.presence" + "homey.user.readonly", both))
        // View presence alone isn't enough to change it.
        assertEquals(listOf(CHANGE_PRESENCE), missingPermissions(base + "homey.presence.readonly" + "homey.user", presence))
        // Off: neither is needed.
        assertEquals(emptyList<Permission>(), missingPermissions(base, neededPermissions(false, WARN_ALWAYS, presenceOn = false)))
    }

    @Test
    fun usersPresence() {
        val users = parseUsers(
            JSONObject("""{"u1":{"id":"u1","name":"Adam","present":true},"u2":{"id":"u2","name":"Bo","present":false},"u3":{"id":"u3","name":"Cy","present":null}}"""),
        )
        assertEquals(listOf(true, false, null), users.map { it.present })
    }

    @Test
    fun presentAnswer() {
        // GET /api/manager/presence/<id>/present: the docs only say "any".
        assertEquals(true, parsePresent("true"))
        assertEquals(false, parsePresent(" false\n"))
        assertEquals(true, parsePresent("\"true\""))
        assertEquals(false, parsePresent("""{"value":false}"""))
        assertEquals(true, parsePresent("""{"present":true}"""))
        assertEquals(null, parsePresent("null"))
        assertEquals(null, parsePresent(""))
        assertEquals(null, parsePresent("""{"value":null}"""))
        // The fallback: one user's "present".
        assertEquals(true, parseUserPresent(JSONObject("""{"id":"u1","present":true}""")))
        assertEquals(null, parseUserPresent(JSONObject("""{"id":"u1"}""")))
    }

    @Test
    fun batteriesSortAndFilter() {
        fun dev(id: String, name: String, battery: Map<String, Any?>, kind: Kind = Kind.TOGGLE) =
            HomeyDevice(id, name, "Room", kind, "onoff", false, battery = battery)
        val devices = listOf(
            dev("a", "Lamp", emptyMap()),
            dev("b", "Blind", mapOf("measure_battery" to 80)),
            dev("c", "Lock", mapOf("measure_battery" to 9.6)),
            dev("d", "Remote", mapOf("alarm_battery" to true)),
            dev("e", "Smoke", mapOf("alarm_battery" to false)),
            dev("f", "Door", mapOf("measure_battery" to 40, "alarm_battery" to true)),
            dev("g", "New", mapOf("measure_battery" to null)),
            // A sensor's battery as one of its readings.
            HomeyDevice("h", "Motion", "Hall", Kind.SENSOR, "alarm_motion", false, extra = mapOf("alarm_motion" to false, "measure_battery" to 14)),
        )
        val levels = batteryLevels(devices)
        assertEquals(listOf("c", "h", "f", "d", "b", "g", "e"), levels.map { it.device.id })
        assertEquals(listOf(true, true, true, true, false, false, false), levels.map { it.low })
        assertEquals(10, levels[0].percent)
        // No reading yet: listed as unknown, not OK.
        assertEquals(listOf("g"), levels.filterNot { it.known }.map { it.device.id })
        assertEquals(4, lowBatteryCount(devices))
        assertEquals(0, lowBatteryCount(listOf(dev("x", "x", emptyMap()))))
    }

    @Test
    fun batteryParsedForEveryKind() {
        val json = JSONObject(
            """{"b1":{"id":"b1","name":"Blind","zone":"z","capabilitiesObj":{"windowcoverings_set":{"value":0.5},"measure_battery":{"value":55}}},
               "l1":{"id":"l1","name":"Lamp","zone":"z","capabilitiesObj":{"onoff":{"value":true}}}}""",
        )
        val devices = parseDevices(json, JSONObject())
        assertEquals(mapOf("measure_battery" to 55), devices.first { it.id == "b1" }.battery)
        assertEquals(emptyMap<String, Any?>(), devices.first { it.id == "l1" }.battery)
        assertEquals(listOf("b1"), batteryLevels(devices).map { it.device.id })
    }

    @Test
    fun lightsOnCounting() {
        val lamp = HomeyDevice("1", "Lamp", "", Kind.TOGGLE, "onoff", true, deviceClass = "light")
        val plug = HomeyDevice("2", "Plug", "", Kind.TOGGLE, "onoff", true, deviceClass = "socket")
        val fan = HomeyDevice("3", "Fan", "", Kind.TOGGLE, "onoff", true, deviceClass = "fan")
        val off = HomeyDevice("4", "Off lamp", "", Kind.TOGGLE, "onoff", false, deviceClass = "light")
        val unstarred = HomeyDevice("5", "Hall", "", Kind.TOGGLE, "onoff", true, deviceClass = "light")
        val all = listOf(lamp, plug, fan, off, unstarred)
        val starred = listOf("1", "2", "3", "4")
        // None chosen: every starred device with onoff, the fan too, like the watch.
        assertEquals(3, lightsOnCount(all, starred, emptyList()))
        assertEquals(0, lightsOnCount(all, emptyList(), emptyList()))
        assertEquals(1, lightsOnCount(all, starred, listOf("3", "4")))
    }
}
