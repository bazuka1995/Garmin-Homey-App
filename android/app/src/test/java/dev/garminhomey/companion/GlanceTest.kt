package dev.garminhomey.companion

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.garminhomey.companion.ui.glanceOptions
import dev.garminhomey.companion.ui.glanceStatus
import dev.garminhomey.companion.ui.glanceSummary
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GlanceTest {

    private fun freshSettings(): Settings {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("homey", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        return Settings(context)
    }

    @Test
    fun glanceLinesDefaultAndRoundTrip() {
        val settings = freshSettings()
        assertEquals(listOf(GLANCE_SUMMARY, GLANCE_NONE), settings.glanceLines)

        settings.glanceLines = listOf(GLANCE_NONE, "a1b2-c3")
        assertEquals(listOf(GLANCE_NONE, "a1b2-c3"), settings.glanceLines)

        // Always exactly 2 lines.
        settings.glanceLines = listOf("x")
        assertEquals(listOf("x", GLANCE_NONE), settings.glanceLines)
        settings.glanceLines = listOf("x", "y", "z")
        assertEquals(listOf("x", "y"), settings.glanceLines)
    }

    @Test
    fun glanceTexts() {
        val lamp = HomeyDevice("1", "Lamp", "", Kind.TOGGLE, "onoff", true)
        val blind = HomeyDevice("2", "Blind", "", Kind.POSITION, "windowcoverings_set", 0.4)
        val ac = HomeyDevice(
            "3", "Aircon", "", Kind.THERMOSTAT, "target_temperature", 22.0,
            Climate(22.0, 16.0, 30.0, 1.0, 24.5, EnumCap("thermostat_mode", "cool", listOf(Choice("cool", "Cool"))), null, true),
        )
        assertEquals("On", glanceStatus(lamp))
        assertEquals("40%", glanceStatus(blind))
        assertEquals("22° · Cool", glanceStatus(ac))
        // Same wording as the watch's Devices.shortStatus.
        assertEquals("22° · Off", glanceStatus(ac.copy(climate = ac.climate!!.copy(power = false))))
        val curtain = HomeyDevice("4", "Curtain", "", Kind.UPDOWN, "windowcoverings_state", "idle")
        assertEquals("", glanceStatus(curtain))
        assertEquals("Closed", glanceStatus(curtain.copy(value = "down")))
        assertEquals("1 on, blind 40%", glanceSummary(listOf(lamp, blind, ac)))
        assertEquals(listOf("Blind", "Unknown device"), glanceOptions(listOf("2", "9"), listOf(lamp, blind)).map { it.name })
    }
}
