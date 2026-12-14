package dev.garminhomey.companion

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasTextEqualTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.garminhomey.companion.widget.HomeyWidget
import dev.garminhomey.companion.widget.WidgetColours
import dev.garminhomey.companion.widget.WidgetContent
import dev.garminhomey.companion.widget.WidgetSnapshot
import dev.garminhomey.companion.widget.WidgetStore
import dev.garminhomey.companion.widget.widgetRows
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widget's layout (Glance unit tests), and pictures of it in build/outputs/roborazzi/. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class WidgetLayoutTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val devices = listOf(
        HomeyDevice("l1", "Ceiling light", "Living room", Kind.TOGGLE, "onoff", true, extra = mapOf("dim" to 0.6), deviceClass = "light"),
        HomeyDevice("l2", "Floor lamp", "Living room", Kind.TOGGLE, "onoff", false, extra = mapOf("dim" to 0.3), deviceClass = "light"),
        HomeyDevice("p1", "Coffee machine", "Kitchen", Kind.TOGGLE, "onoff", false, deviceClass = "socket"),
        HomeyDevice("b1", "Window blind", "Living room", Kind.POSITION, "windowcoverings_set", 0.4),
        HomeyDevice("u1", "Bedroom blind", "Bedroom", Kind.UPDOWN, "windowcoverings_state", "down"),
        HomeyDevice(
            "s1", "Front door", "Hallway", Kind.SENSOR, "alarm_contact", true,
            extra = mapOf("alarm_contact" to true, "measure_battery" to 76),
        ),
        HomeyDevice(
            "s2", "Bedroom climate", "Bedroom", Kind.SENSOR, "measure_temperature", 21.5,
            extra = mapOf("measure_temperature" to 21.5, "measure_humidity" to 48),
        ),
    )
    private val groups = listOf(DeviceGroup("g:lights", "Downstairs", GroupType.DIM, listOf("l1", "l2")))
    private val favourites = listOf("g:lights", "l1", "b1", "u1", "s2", "s1", "p1")

    private val loaded = WidgetSnapshot(
        rows = widgetRows(favourites, devices, groups),
        updatedAt = 1_765_000_000_000,
        configured = true,
        starred = favourites.size,
    )

    @Test
    fun showsStarredDevices() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(320.dp, 400.dp))
        provideComposable { WidgetContent(loaded) }
        onNode(hasTextEqualTo("Homey")).assertExists()
        onNode(hasText("Updated ")).assertExists()
        onNode(hasText("Downstairs")).assertExists()
        onNode(hasText("2 lights · 1 on")).assertExists()
        onNode(hasText("Window blind")).assertExists()
        onNode(hasText("40% open")).assertExists()
        onNode(hasText("21.5° · 48%")).assertExists()
        onNode(hasText("Open Homey to set up")).assertDoesNotExist()
    }

    @Test
    fun showsError() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(320.dp, 400.dp))
        provideComposable { WidgetContent(loaded.copy(error = "Homey didn't answer in time. Check the connection, then try again.")) }
        onNode(hasText("Homey didn't answer in time. Check the connection, then try again.")).assertExists()
        onNode(hasText("Window blind")).assertExists()
    }

    @Test
    fun notSetUp() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 180.dp))
        provideComposable { WidgetContent(WidgetSnapshot()) }
        onNode(hasText("Open Homey to set up")).assertExists()
        onNode(hasTextEqualTo("Homey")).assertDoesNotExist()
    }

    @Test
    fun nothingStarred() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 180.dp))
        provideComposable { WidgetContent(WidgetSnapshot(configured = true, starred = 0)) }
        onNode(hasText("No starred devices")).assertExists()
    }

    /** A colour change in Settings reaches a running widget, which reads [WidgetStore.colourChanges]. */
    @Test
    fun followsColourChanges() {
        val settings = Settings(context)
        settings.useSystemColours = true
        settings.themeColour = 0xFF3366CC.toInt()
        assertEquals(WidgetColours(true, 0xFF3366CC.toInt()), WidgetStore.colours(context))

        settings.useSystemColours = false
        settings.themeColour = 0xFFCC6633.toInt()
        runBlocking { WidgetStore.coloursChanged(context) }
        assertEquals(WidgetColours(false, 0xFFCC6633.toInt()), WidgetStore.colourChanges.value)
    }

    /** Draws the real widget (as the home screen would) from a saved snapshot. */
    private fun picture(name: String, snapshot: WidgetSnapshot, size: DpSize, configured: Boolean) {
        val settings = Settings(context)
        settings.homeyAddress = if (configured) "192.168.1.20" else ""
        settings.apiKey = if (configured) "test-only" else ""
        settings.favourites = if (configured) favourites else emptyList()
        settings.useSystemColours = false
        val views = runBlocking {
            WidgetStore.update(context) { snapshot }
            HomeyWidget(scrolling = false).compose(context, size = size)
        }
        // Roborazzi draws views inside an activity, like a home screen holds the widget.
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val density = activity.resources.displayMetrics.density
        val width = (size.width.value * density).toInt()
        val height = (size.height.value * density).toInt()
        val frame = FrameLayout(activity)
        frame.setBackgroundColor(0xFF5B6B7A.toInt()) // a plain wallpaper
        frame.setPadding(24, 24, 24, 24)
        val view = views.apply(activity, frame)
        frame.addView(view, FrameLayout.LayoutParams(width, height))
        activity.setContentView(frame, FrameLayout.LayoutParams(width + 48, height + 48))
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(width + 48, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height + 48, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, width + 48, height + 48)
        frame.captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun widgetPictures() {
        picture("widget", loaded, DpSize(320.dp, 420.dp), configured = true)
        picture("widget-error", loaded.copy(error = "Homey didn't answer in time. Check the connection, then try again."), DpSize(320.dp, 260.dp), configured = true)
        picture("widget-not-set-up", WidgetSnapshot(), DpSize(250.dp, 180.dp), configured = false)
        // The narrowest the widget can be resized to (minResizeWidth): blind rows must still fit.
        picture("widget-narrowest", loaded, DpSize(narrowest, 420.dp), configured = true)
    }

    /** minResizeWidth in res/xml/homey_widget_info.xml. */
    private val narrowest = 250.dp
}
