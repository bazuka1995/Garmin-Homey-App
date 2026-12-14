package dev.garminhomey.companion

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.garminhomey.companion.ui.canMakeGroup
import dev.garminhomey.companion.ui.glanceOptions
import dev.garminhomey.companion.ui.misfitMembers
import dev.garminhomey.companion.ui.starredText
import dev.garminhomey.companion.ui.lightsOnCount
import dev.garminhomey.companion.ui.warnCandidates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GroupsTest {

    private fun freshSettings(): Settings {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("homey", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        return Settings(context)
    }

    private val dimA = HomeyDevice("a", "Ceiling", "Living", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.6), deviceClass = "light")
    private val dimB = HomeyDevice("b", "Spots", "Living", Kind.TOGGLE, "onoff", false, extra = mapOf("dim" to 0.2), deviceClass = "light")
    private val plug = HomeyDevice("p", "Plug", "Kitchen", Kind.TOGGLE, "onoff", true, deviceClass = "socket")
    private val blind1 = HomeyDevice("s1", "Blind 1", "Living", Kind.POSITION, "windowcoverings_set", 0.2)
    private val blind2 = HomeyDevice("s2", "Blind 2", "Living", Kind.POSITION, "windowcoverings_set", 0.6)
    private val curtain = HomeyDevice("u", "Curtain", "Bed", Kind.UPDOWN, "windowcoverings_state", "up")
    private val curtain2 = HomeyDevice("u2", "Curtain 2", "Bed", Kind.UPDOWN, "windowcoverings_state", "down")
    private val sensor = HomeyDevice("t", "Temp", "Bed", Kind.SENSOR, "measure_temperature", 21.0, extra = mapOf("measure_temperature" to 21.0))
    private val closedToggle = HomeyDevice("c", "Shutter", "Bed", Kind.TOGGLE, "windowcoverings_closed", false)
    private val all = listOf(dimA, dimB, plug, blind1, blind2, curtain, curtain2, sensor, closedToggle)

    @Test
    fun families() {
        assertEquals(GroupFamily.LIGHTS, groupFamily(dimA))
        assertEquals(GroupFamily.LIGHTS, groupFamily(plug))
        assertEquals(GroupFamily.POSITION, groupFamily(blind1))
        assertEquals(GroupFamily.UPDOWN, groupFamily(curtain))
        assertNull(groupFamily(sensor))
        assertNull(groupFamily(closedToggle))
        assertEquals(listOf("a", "b", "p", "s1", "s2", "u", "u2"), groupableDevices(all).map { it.id })
    }

    @Test
    fun selectableFollowsTheFirstTick() {
        val groupable = setOf("a", "b", "p", "s1", "s2", "u", "u2")
        // Nothing ticked: every groupable device.
        assertEquals(groupable, selectableIds(emptyList(), all))
        // A light first: only lights, plugs and switches.
        assertEquals(setOf("a", "b", "p"), selectableIds(listOf("b"), all))
        // A position blind first.
        assertEquals(setOf("s1", "s2"), selectableIds(listOf("s2"), all))
        assertEquals(setOf("u", "u2"), selectableIds(listOf("u"), all))
        // Unticked again: all of them.
        assertEquals(groupable, selectableIds(listOf("b") - "b", all))
        // A ticked ID that didn't load doesn't decide; the first loaded one does.
        assertEquals(setOf("s1", "s2"), selectableIds(listOf("gone", "s1"), all))
        assertEquals(GroupFamily.POSITION, tickedFamily(listOf("gone", "s1"), all))
        assertNull(tickedFamily(listOf("gone"), all))
    }

    @Test
    fun derivedType() {
        assertNull(derivedGroupType(emptyList(), all))
        assertEquals(GroupType.DIM, derivedGroupType(listOf("a", "b"), all))
        assertEquals(GroupType.ONOFF, derivedGroupType(listOf("a", "p"), all))
        assertEquals(GroupType.ONOFF, derivedGroupType(listOf("p"), all))
        assertEquals(GroupType.POSITION, derivedGroupType(listOf("s1", "s2"), all))
        assertEquals(GroupType.UPDOWN, derivedGroupType(listOf("u", "u2"), all))
        // Other families' devices (shouldn't be ticked) don't count.
        assertEquals(GroupType.DIM, derivedGroupType(listOf("a", "s1", "b"), all))

        // On load the type follows the members: a light that lost its dimmer.
        val group = DeviceGroup("g:1", "Living", GroupType.DIM, listOf("a", "b"))
        val noDim = listOf(dimA, dimB.copy(extra = emptyMap()))
        assertEquals(GroupType.ONOFF, retypeGroups(listOf(group), noDim).single().type)
        assertEquals(group, retypeGroups(listOf(group), all).single())
        // Nothing loaded: kept.
        assertEquals(group, retypeGroups(listOf(group), emptyList()).single())
    }

    @Test
    fun newGroupNeedsTwoOfOneFamily() {
        assertFalse(canMakeGroup(listOf(dimA, blind1)))
        assertFalse(canMakeGroup(listOf(dimA, blind1, curtain, sensor)))
        assertTrue(canMakeGroup(listOf(dimA, plug)))
        assertTrue(canMakeGroup(listOf(dimA, blind1, blind2)))
        assertFalse(canMakeGroup(emptyList()))
    }

    @Test
    fun misfitsCanBeUnticked() {
        // A member that's now a sensor, and a blind in a lights group.
        assertEquals(listOf("t", "s1"), misfitMembers(listOf("a", "t", "s1", "gone"), all).map { it.id })
        assertEquals(emptyList<String>(), misfitMembers(listOf("a", "b"), all).map { it.id })
        // Only a sensor ticked: no family, the sensor still shows to untick.
        assertEquals(listOf("t"), misfitMembers(listOf("t"), all).map { it.id })
    }

    @Test
    fun starredTexts() {
        assertEquals("", starredText(0, 0))
        assertEquals("1 starred device", starredText(1, 0))
        assertEquals("2 starred groups", starredText(0, 2))
        assertEquals("1 starred device and 1 group", starredText(1, 1))
    }

    @Test
    fun compatibleByType() {
        assertEquals(listOf("a", "b", "p"), compatibleDevices(GroupType.ONOFF, all).map { it.id })
        assertEquals(listOf("a", "b"), compatibleDevices(GroupType.DIM, all).map { it.id })
        assertEquals(listOf("s1", "s2"), compatibleDevices(GroupType.POSITION, all).map { it.id })
        assertEquals(listOf("u", "u2"), compatibleDevices(GroupType.UPDOWN, all).map { it.id })
    }

    @Test
    fun stateMaths() {
        val lights = DeviceGroup("g:1", "Lights", GroupType.DIM, listOf("a", "b"))
        val s = groupState(lights, all)
        assertTrue(s.on)
        assertEquals(1, s.onCount)
        // Brightness of the lit ones only.
        assertEquals(60, s.dim)
        assertFalse(s.incomplete)

        // None on: average of all.
        val off = groupState(lights, listOf(dimA.copy(value = false), dimB))
        assertFalse(off.on)
        assertEquals(40, off.dim)

        val blinds = DeviceGroup("g:2", "Blinds", GroupType.POSITION, listOf("s1", "s2"))
        assertEquals(40, groupState(blinds, all).percent)
        assertEquals(40, groupAsDevice(blinds, groupState(blinds, all)).percent)

        val curtains = DeviceGroup("g:3", "Curtains", GroupType.UPDOWN, listOf("u", "u2"))
        assertNull(groupState(curtains, all).state)
        assertEquals("up", groupState(curtains, listOf(curtain, curtain2.copy(value = "up"))).state)

        // A member missing: still shown, marked incomplete, maths over the rest.
        val gone = DeviceGroup("g:4", "Blinds", GroupType.POSITION, listOf("s1", "s2", "zz"))
        val m = groupState(gone, all)
        assertEquals(1, m.missing)
        assertTrue(m.incomplete)
        assertEquals(40, m.percent)
        // Fewer than 2 members left: incomplete too.
        assertTrue(groupState(DeviceGroup("g:5", "One", GroupType.POSITION, listOf("s1")), all).incomplete)
        assertEquals("2 lights · 1 on", groupOnOffText(groupState(lights.copy(type = GroupType.ONOFF), all)))
        assertEquals("2 devices · 2 on", groupOnOffText(groupState(DeviceGroup("g:6", "Mix", GroupType.ONOFF, listOf("a", "p")), all)))
    }

    @Test
    fun pruneOnlyDropsGoneIds() {
        val ids = all.mapTo(HashSet()) { it.id }
        val groups = listOf(DeviceGroup("g:1", "Lights", GroupType.ONOFF, listOf("a", "zz", "p")))
        assertEquals(listOf("a", "p"), pruneGroups(groups, ids).single().memberIds)
        // The group itself stays even with one member left.
        assertEquals(listOf("a"), pruneGroups(listOf(groups[0].copy(memberIds = listOf("a", "zz"))), ids).single().memberIds)
        // An empty answer (Homey starting up) prunes nothing.
        assertEquals(groups, pruneGroups(groups, emptySet()))
    }

    @Test
    fun pruneKeepsDevicesHomeyListsButTheAppCantShow() {
        // "x" is still starting: no capabilitiesObj, so parseDevices skips it. "y" has only unknown capabilities.
        val json = org.json.JSONObject(
            """{
              "a": {"id": "a", "name": "Ceiling", "capabilitiesObj": {"onoff": {"value": true}}},
              "x": {"id": "x", "name": "Starting"},
              "y": {"id": "y", "name": "Odd", "capabilitiesObj": {"something_new": {"value": 1}}}
            }""",
        )
        val parsed = parseDevices(json, org.json.JSONObject())
        assertEquals(listOf("a"), parsed.map { it.id })
        val existing = existingDeviceIds(json)
        assertEquals(setOf("a", "x", "y"), existing)
        val group = DeviceGroup("g:1", "Lights", GroupType.ONOFF, listOf("a", "x", "y", "gone"))
        assertEquals(listOf("a", "x", "y"), pruneGroups(listOf(group), existing).single().memberIds)
    }

    @Test
    fun persistRoundTrip() {
        val settings = freshSettings()
        assertEquals(emptyList<DeviceGroup>(), settings.groups)
        val id = DeviceGroup.newId()
        assertTrue(isGroupId(id))
        val groups = listOf(
            DeviceGroup(id, "Down \"stairs\", all", GroupType.DIM, listOf("b", "a")),
            DeviceGroup("g:2", "Blinds", GroupType.POSITION, listOf("s1", "s2")),
        )
        settings.groups = groups
        assertEquals(groups, settings.groups)
        // Bad data is skipped, not a crash.
        assertEquals(emptyList<DeviceGroup>(), groupsFromJson("not json"))
        assertEquals(emptyList<DeviceGroup>(), groupsFromJson("""[{"id":"x","name":"n","type":"onoff","members":[]}]"""))
        assertEquals(emptyList<DeviceGroup>(), groupsFromJson("""[{"id":"g:1","name":"n","type":"?","members":[]}]"""))
    }

    @Test
    fun configMessageWithGroups() {
        val settings = freshSettings().apply {
            homeyAddress = "192.168.1.20"
            apiKey = "k"
            groups = listOf(
                DeviceGroup("g:1", "Lights", GroupType.DIM, listOf("a", "b")),
                DeviceGroup("g:2", "Blinds", GroupType.POSITION, listOf("s1", "s2")),
                DeviceGroup("g:3", "Not starred", GroupType.UPDOWN, listOf("u", "u2")),
            )
            favourites = listOf("g:2", "a", "g:1", "g:gone")
        }
        val message = watchConfig(settings, 0)
        // A starred ID whose group is gone isn't sent.
        assertEquals(arrayListOf("g:2", "a", "g:1"), message["favs"])
        assertEquals(
            arrayListOf<Any>(
                arrayListOf<Any>("g:2", "Blinds", "position", arrayListOf("s1", "s2")),
                arrayListOf<Any>("g:1", "Lights", "dim", arrayListOf("a", "b")),
            ),
            message["groups"],
        )
        // Members to load but not list: "a" is starred itself.
        assertEquals(arrayListOf("s1", "s2", "b"), message["extra"])
        assertTrue(message["extra"] is ArrayList<*>)
        assertTrue((message["groups"] as ArrayList<*>)[0] is ArrayList<*>)

        settings.favourites = listOf("a")
        val none = watchConfig(settings, 0)
        assertEquals(ArrayList<Any>(), none["groups"])
        assertEquals(ArrayList<Any>(), none["extra"])
    }

    @Test
    fun glanceAndWarnWithGroups() {
        val groups = listOf(
            DeviceGroup("g:1", "Lights", GroupType.DIM, listOf("a", "b")),
            DeviceGroup("g:2", "Blinds", GroupType.POSITION, listOf("s1", "s2")),
        )
        val favourites = listOf("g:1", "g:2", "p")
        val options = glanceOptions(favourites, all, groups)
        assertEquals(listOf("Lights", "Blinds", "Plug"), options.map { it.name })
        // Like the watch's Groups.glanceText: the dimmer group's lit members' brightness.
        assertEquals(listOf("On 60%", "40%", "On"), options.map { it.status })
        // The warning ignores group IDs: only the starred plug counts.
        assertEquals(listOf("p"), warnCandidates(favourites, all).map { it.id })
        assertEquals(1, lightsOnCount(all, favourites, emptyList()))
    }
}
