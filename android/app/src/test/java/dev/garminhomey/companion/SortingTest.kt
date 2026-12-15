package dev.garminhomey.companion

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.garminhomey.companion.ui.SortItem
import dev.garminhomey.companion.ui.SortKind
import dev.garminhomey.companion.ui.SortRoom
import dev.garminhomey.companion.ui.sameSection
import dev.garminhomey.companion.ui.sortRooms
import dev.garminhomey.companion.ui.topItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Sorting tab's orders: moves inside sections, "Sort A–Z" and Undo, and what the watch gets. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SortingTest {

    private val rooms = mapOf("d1" to "Living room", "d2" to "Kitchen", "d3" to "Living room", "d5" to "Living room")
    private val names = mapOf(
        "f:f1" to "Morning", "g:a" to "all lamps", "d1" to "Sofa lamp", "d2" to "Kettle",
        "d3" to "Lamp 10", "d4" to "Garden", "d5" to "Lamp 2", "f:f2" to "away",
    )

    private fun freshSettings(): Settings {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("homey", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        return Settings(context)
    }

    @Test
    fun naturalOrder() {
        val sorted = listOf("lamp 10", "Lamp 2", "apple", "Lamp 1", "lamp 02b", "Zebra", "äb").sortedWith(NaturalOrder)
        assertEquals(listOf("apple", "Lamp 1", "Lamp 2", "lamp 02b", "lamp 10", "Zebra", "äb"), sorted)
        assertTrue(NaturalOrder.compare("a", "A") != 0)
        assertEquals(0, NaturalOrder.compare("Kettle", "Kettle"))
    }

    @Test
    fun movesStayInTheirSection() {
        val order = listOf("f:f1", "d1", "g:a", "d2", "d3", "d4", "d5")
        // Flows and groups swap places with each other; devices don't move.
        assertEquals(listOf("g:a", "d1", "f:f1", "d2", "d3", "d4", "d5"), moveTopRef(order, "f:f1", "g:a"))
        assertEquals(order, moveTopRef(order, "f:f1", "d1"))
        // Inside Living room (d1, d3, d5): d5 goes first; Kitchen and the rest stay where they are.
        assertEquals(listOf("f:f1", "d5", "g:a", "d2", "d1", "d4", "d3"), moveInRoom(order, "d5", "d1", rooms))
        assertEquals(listOf("f:f1", "d3", "g:a", "d2", "d1", "d4", "d5"), moveInRoom(order, "d1", "d3", rooms))
        // Different rooms, or a group: nothing moves.
        assertEquals(order, moveInRoom(order, "d1", "d2", rooms))
        assertEquals(order, moveInRoom(order, "d1", "g:a", rooms))
        assertEquals(order, moveInRoom(order, "d1", "gone", rooms))
        // d4 has no room: it shares "Other" only with other devices without one.
        assertEquals(listOf("d6", "g:x", "d4"), moveInRoom(listOf("d4", "g:x", "d6"), "d6", "d4", rooms))
    }

    @Test
    fun dragKeysOnlyMatchTheirSection() {
        assertTrue(sameSection("item:d1", "item:g:a"))
        assertTrue(sameSection("top:f:f1", "top:g:a"))
        assertTrue(sameSection("room:Kitchen", "room:Living room"))
        assertFalse(sameSection("top:g:a", "item:d1"))
        assertFalse(sameSection("room:Kitchen", "top:g:a"))
        assertFalse(sameSection("room:Kitchen", "other"))
        assertFalse(sameSection("layout", "listTitle"))
        assertFalse(sameSection("item:d1", null))
        assertFalse(sameSection(null, null))
    }

    @Test
    fun roomsAndTopForTheScreen() {
        val items = listOf("f:f1", "d1", "g:a", "d2", "d3", "d4").map { ref ->
            SortItem(ref, names.getValue(ref), if (ref.startsWith("f:")) SortKind.FLOW else if (ref.startsWith("g:")) SortKind.GROUP else SortKind.DEVICE)
        }
        assertEquals(listOf("f:f1", "g:a"), topItems(items).map { it.ref })
        val shown = sortRooms(listOf("Kitchen", "Living room", "Attic"), items, rooms)
        assertEquals(listOf("room:Kitchen", "room:Living room", "other"), shown.map { it.key })
        assertEquals(listOf("d1", "d3"), shown[1].devices.map { it.ref })
        assertEquals(listOf("d4"), shown[2].devices.map { it.ref })
        assertEquals("Other", shown[2].label)
        assertEquals("Other room", SortRoom("Other", emptyList()).label)
    }

    @Test
    fun sortAZEachLayout() {
        val order = listOf("f:f1", "d1", "g:a", "d2", "d3", "d4", "d5", "f:f2")
        val roomOrder = listOf("Living room", "Kitchen")
        val name = { ref: String -> names.getValue(ref) }
        // One list: everything by name.
        val list = sortedAZ(LAYOUT_LIST, order, roomOrder, rooms, name)
        assertEquals(listOf("g:a", "f:f2", "d4", "d2", "d5", "d3", "f:f1", "d1"), list.order)
        assertEquals(roomOrder, list.rooms)
        // Room layouts: Flows and groups among themselves, devices inside each room, and the rooms.
        val byRoom = sortedAZ(LAYOUT_FOLDERS, order, roomOrder, rooms, name)
        assertEquals(listOf("g:a", "d5", "f:f2", "d2", "d3", "d4", "d1", "f:f1"), byRoom.order)
        assertEquals(listOf("Kitchen", "Living room"), byRoom.rooms)
        assertEquals(byRoom, sortedAZ(LAYOUT_HEADINGS, order, roomOrder, rooms, name))
    }

    @Test
    fun sortUndoAndWatchConfig() {
        val settings = freshSettings().apply {
            favourites = listOf("d1", "d2", "g:a", "d3", "d4", "d5")
            groups = listOf(DeviceGroup("g:a", "all lamps", GroupType.ONOFF, listOf("d1")))
            starredFlows = listOf(StarredFlow("f1", "Morning", false))
            deviceRooms = rooms
        }
        var favs = settings.favourites
        val sorting = WatchSorting(
            settings,
            refs = { watchRefs(favs, settings.groups, settings.starredFlows) },
            deviceRooms = { settings.deviceRooms },
        )
        sorting.sync()
        assertEquals(listOf("d1", "d2", "g:a", "d3", "d4", "d5", "f:f1"), settings.watchOrder)
        sorting.pickLayout(LAYOUT_FOLDERS)

        // A drag inside Living room changes the device order the watch gets for that room.
        sorting.moveInRoom("d5", "d1")
        val layout = watchConfig(settings, 0)["layout"] as HashMap<*, *>
        assertEquals(
            arrayListOf<Any>(
                arrayListOf<Any>("Living room", arrayListOf("d5", "d1", "d3")),
                arrayListOf<Any>("Kitchen", arrayListOf("d2")),
            ),
            layout["rooms"],
        )
        // The other items keep their places in the order.
        assertEquals(arrayListOf("d5", "d2", "g:a", "d1", "d4", "d3", "f:f1"), watchConfig(settings, 0)["order"])

        // Sort A–Z, then Undo puts both orders back.
        val before = sorting.order to sorting.roomOrder
        sorting.sortAZ { names.getValue(it) }
        assertEquals(listOf("Kitchen", "Living room"), settings.roomOrder)
        assertEquals(listOf("d5", "d2", "g:a", "d3", "d4", "d1", "f:f1"), settings.watchOrder)
        assertTrue(sorting.undo != null)
        sorting.undoSort()
        assertNull(sorting.undo)
        assertEquals(before, sorting.order to sorting.roomOrder)
        assertEquals(before.first, settings.watchOrder)

        // A drag after a sort clears Undo, so Undo can't throw the drag away.
        sorting.sortAZ { names.getValue(it) }
        sorting.moveRoom("Living room", "Kitchen")
        assertNull(sorting.undo)
        assertEquals(listOf("Living room", "Kitchen"), sorting.roomOrder)

        // Switching layouts keeps both orders.
        val kept = sorting.order to sorting.roomOrder
        sorting.pickLayout(LAYOUT_LIST)
        sorting.pickLayout(LAYOUT_HEADINGS) // no longer offered: it becomes folders
        assertEquals(LAYOUT_FOLDERS, sorting.layout)
        assertEquals(kept, sorting.order to sorting.roomOrder)

        // A new star goes at the end, an unstarred one drops out, and it persists.
        favs = favs - "d2" + "d6"
        sorting.sync()
        assertEquals(kept.first.filter { it != "d2" } + "d6", settings.watchOrder)
        val reopened = WatchSorting(settings, refs = { watchRefs(favs, settings.groups, settings.starredFlows) }, deviceRooms = { settings.deviceRooms })
        assertEquals(LAYOUT_FOLDERS, reopened.layout)
        assertEquals(settings.watchOrder, reopened.order)
        assertEquals(listOf("Living room"), reopened.roomOrder)
    }
}
