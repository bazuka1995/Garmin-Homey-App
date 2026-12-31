package dev.garminhomey.companion

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.garminhomey.companion.ui.Follower
import dev.garminhomey.companion.ui.HomeyFrame
import dev.garminhomey.companion.ui.HomeyTheme
import dev.garminhomey.companion.ui.LeftPaneTabs
import dev.garminhomey.companion.ui.Tab
import dev.garminhomey.companion.ui.bounce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the glass bar does. How it looks on the real screens is in [ScreenshotTest]. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class GlassBarTest {

    @get:Rule
    val compose = createComposeRule()

    private var tab by mutableStateOf(Tab.CONTROLS)
    private val told = mutableListOf<Tab>()
    private var sent = 0
    private var pressed = 0

    private fun show(start: Tab = Tab.CONTROLS, tabs: List<Tab> = Tab.entries, opacity: Float? = null) {
        tab = start
        compose.setContent {
            HomeyTheme(useSystemColours = false) {
                HomeyFrame(tab, { told += it; tab = it }, { sent++ }, tabs, opacity) { page ->
                    Box(Modifier.fillMaxSize().clickable { pressed++ }) {
                        Column { Text("Page ${page.label}"); Slider(0.5f, {}) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun node(t: Tab) = compose.onNode(hasText(t.label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    /** On [t] everywhere: the bar, the page and the app. */
    private fun assertOn(t: Tab) {
        compose.waitForIdle()
        assertEquals(t, tab)
        node(t).assertIsSelected()
        compose.onNodeWithText("Page ${t.label}").assertExists()
        Tab.entries.filter { it != t }.forEach { compose.onNodeWithText("Page ${it.label}").assertDoesNotExist() }
    }

    private fun drag(from: Tab, tabs: Float) {
        node(from).performTouchInput { down(center); repeat(20) { moveBy(Offset(width * tabs / 20, 0f), 30) }; advanceEventTime(200); up() }
    }

    @Test
    fun everyTabOpens() {
        show()
        Tab.entries.reversed().forEach { node(it).performClick(); assertOn(it) }
        assertEquals(Tab.entries.reversed(), told)
    }

    /** A second tap before the lens has arrived: the last one counts, and the app hears nothing of the tabs in between. */
    @Test
    fun theLastOfTwoQuickTapsCounts() {
        show()
        compose.mainClock.autoAdvance = false
        node(Tab.SETTINGS).performClick()
        compose.mainClock.advanceTimeBy(100)
        node(Tab.FLOWS).performClick()
        compose.mainClock.autoAdvance = true
        assertOn(Tab.FLOWS)
        assertEquals(listOf(Tab.SETTINGS, Tab.FLOWS), told)
    }

    @Test
    fun theLensCanBeDragged() {
        show()
        drag(Tab.CONTROLS, 2f); assertOn(Tab.SORTING)
        drag(Tab.SORTING, -1f); assertOn(Tab.FLOWS)
        // Let go too early: back to where it was.
        drag(Tab.FLOWS, .3f); assertOn(Tab.FLOWS)
        assertEquals(listOf(Tab.SORTING, Tab.FLOWS), told)
    }

    /** Taking hold of the lens while it's still on its way: it goes where the finger lets go, not where it was heading. */
    @Test
    fun aFingerTakesOverFromATap() {
        show()
        compose.mainClock.autoAdvance = false
        node(Tab.SETTINGS).performClick()
        compose.mainClock.advanceTimeBy(60)
        node(Tab.CONTROLS).performTouchInput { down(center); repeat(20) { moveBy(Offset(-width / 5f, 0f), 30) }; advanceEventTime(200); up() }
        compose.mainClock.autoAdvance = true
        assertOn(Tab.CONTROLS)
    }

    /** Back, or settings that were saved, change the tab without the bar. */
    @Test
    fun followsTheApp() {
        show(Tab.SETTINGS)
        tab = Tab.CONTROLS
        assertOn(Tab.CONTROLS)
        assertEquals(emptyList<Tab>(), told)
    }

    /** A swipe over a page could land on a slider and move a real blind, so it mustn't be how tabs change. */
    @Test
    fun swipingAPageChangesNothing() {
        show()
        compose.onRoot().performTouchInput { swipeLeft() }
        assertOn(Tab.CONTROLS)
    }

    @Test
    fun onlyTheLeftTabsWhenUnfolded() {
        show(Tab.FLOWS, LeftPaneTabs)
        assertOn(Tab.FLOWS)
        node(Tab.SETTINGS).assertDoesNotExist()
        drag(Tab.FLOWS, 1f); assertOn(Tab.SORTING)
    }

    @Test
    fun theWatchButtonSends() {
        show()
        compose.onNodeWithContentDescription("Send to watch").performClick()
        compose.waitForIdle()
        assertEquals(1, sent)
        assertOn(Tab.CONTROLS)
    }

    /** What fades away beside the bar can't be pressed by a tap that just misses it; the rest of the page can. */
    @Test
    fun aTapBesideTheBarPressesNothing() {
        show()
        for (x in listOf(8f, 600f, 1190f)) for (up in listOf(4f, 12f)) compose.onRoot().performTouchInput { click(Offset(x, height - up)) }
        compose.waitForIdle()
        assertEquals(0, pressed)
        compose.onRoot().performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(1, pressed)
    }

    @Test
    fun moving() {
        show()
        compose.mainClock.autoAdvance = false
        node(Tab.SORTING).performClick()
        repeat(4) { compose.mainClock.advanceTimeBy(90); compose.onRoot().captureRoboImage("build/outputs/roborazzi/glass-moving-$it.png") }
    }

    /** Before Android 13 the lens is only an outline. */
    @Test
    @Config(sdk = [31])
    fun withoutGlass() {
        show(Tab.FLOWS)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/glass-android-12.png")
    }

    /** The bar and the watch button work the same when they can be seen through. */
    @Test
    fun theSeeThroughBarWorksToo() {
        show(opacity = .4f)
        node(Tab.SORTING).performClick(); assertOn(Tab.SORTING)
        compose.onNodeWithContentDescription("Send to watch").performClick()
        compose.waitForIdle(); assertEquals(1, sent)
    }

    /** From 0 to [to]. How far it shot past, and when it stood still. */
    private fun flight(to: Float): Pair<Float, Float> {
        val f = Follower(0f)
        var t = 0f
        var most = 0f
        while (!f.isAt(to)) {
            t += .008f
            f.follow(to, .008f, false, bounce(to), 16f)
            most = maxOf(most, f.value - to)
            assertTrue(t < 3)
        }
        return most to t
    }

    @Test
    fun theLensShootsALittlePastAndSettles() {
        val (near, time) = flight(1f)
        assertTrue("$near", near in .1f..(.2f))
        assertTrue("$time", time in .5f..1.3f)
        val (far, _) = flight(3f)
        assertTrue("$far", far in .1f..(.3f))
    }
}
