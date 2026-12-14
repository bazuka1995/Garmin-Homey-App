package dev.garminhomey.companion.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import dev.garminhomey.companion.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/**
 * The widget's saved [WidgetSnapshot], shared by the app, the widget's taps
 * and the refresh worker. One change at a time; every change is saved, shown
 * to a running widget through [changes], and redraws the widgets.
 */
object WidgetStore {
    private const val PREFS = "widget"
    private const val SNAPSHOT = "snapshot"
    /** Per row, the number of its newest tap: an older tap's undo mustn't hide a newer one. */
    private const val TAPS = "taps"

    private val lock = Mutex()
    private val state = MutableStateFlow<WidgetSnapshot?>(null)

    /** The snapshot as it changes; null until first read. */
    val changes: StateFlow<WidgetSnapshot?> = state.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Fresh from Settings each time: whether the app is set up, and how many are starred. */
    private fun withSettings(context: Context, snapshot: WidgetSnapshot): WidgetSnapshot {
        val settings = Settings(context.applicationContext)
        return snapshot.copy(configured = settings.isConfigured, starred = settings.favourites.size)
    }

    private fun read(context: Context): WidgetSnapshot =
        state.value ?: withSettings(context, widgetSnapshotFromJson(prefs(context).getString(SNAPSHOT, null)))

    /** The snapshot now. */
    suspend fun current(context: Context): WidgetSnapshot = lock.withLock {
        read(context).also { state.value = it }
    }

    /** Changes the snapshot, saves it and redraws the widgets. */
    suspend fun update(context: Context, change: (WidgetSnapshot) -> WidgetSnapshot): WidgetSnapshot {
        val updated = lock.withLock { save(context, withSettings(context, change(read(context)))) }
        redraw(context)
        return updated
    }

    private fun save(context: Context, snapshot: WidgetSnapshot): WidgetSnapshot {
        prefs(context).edit().putString(SNAPSHOT, snapshot.toJson()).apply()
        state.value = snapshot
        return snapshot
    }

    /**
     * A tap on a row's control: shows the change straight away and numbers the
     * tap. Returns the row as it was and the tap's number, or null when the row
     * is gone or can't do [action].
     */
    suspend fun tap(context: Context, rowId: String, action: WidgetAction): Pair<WidgetRow, Long>? {
        val result = lock.withLock {
            val snapshot = read(context)
            val row = snapshot.rows.firstOrNull { it.id == rowId } ?: return@withLock null
            if (widgetCommand(row, action) == null) return@withLock null
            val taps = taps(context)
            val number = (taps.optLong(rowId) + 1)
            prefs(context).edit().putString(TAPS, taps.put(rowId, number).toString()).apply()
            save(context, withSettings(context, snapshot.withRow(row.afterAction(action)).copy(error = null)))
            row to number
        }
        if (result != null) redraw(context)
        return result
    }

    /**
     * After a tap was sent: shows [row] (Homey's answer, or the row as it was
     * before when Homey couldn't be asked) and [error], unless a newer tap on
     * the row is on its way.
     */
    suspend fun tapDone(context: Context, number: Long, row: WidgetRow?, error: String?) {
        val changed = lock.withLock {
            val id = row?.id ?: return@withLock false
            if (taps(context).optLong(id) != number) return@withLock false
            val snapshot = read(context)
            val rows = if (snapshot.rows.any { it.id == id }) snapshot.withRow(row) else snapshot
            save(context, withSettings(context, rows.copy(error = error)))
            true
        }
        if (changed) redraw(context)
    }

    private fun taps(context: Context): JSONObject = try {
        JSONObject(prefs(context).getString(TAPS, null) ?: "{}")
    } catch (_: JSONException) {
        JSONObject()
    }

    private val colourState = MutableStateFlow<WidgetColours?>(null)

    /** The colours chosen in Settings as they change; null until first read. */
    val colourChanges: StateFlow<WidgetColours?> = colourState.asStateFlow()

    /** The colours chosen in Settings now, fresh from Settings. */
    fun colours(context: Context): WidgetColours {
        val settings = Settings(context.applicationContext)
        return WidgetColours(settings.useSystemColours, settings.themeColour).also { colourState.value = it }
    }

    /**
     * "Phone colours" or the picked colour changed in Settings: a running
     * widget picks them up through [colourChanges], a stopped one on redraw.
     */
    suspend fun coloursChanged(context: Context) {
        colours(context)
        redraw(context)
    }

    /** Redraws every Homey widget; nothing happens when none is on the home screen. */
    suspend fun redraw(context: Context) {
        try {
            HomeyWidget().updateAll(context.applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No widget host (e.g. in tests): nothing to redraw.
        }
    }
}

/** Settings' "Phone colours" switch and picked colour, which the widget follows like the app. */
data class WidgetColours(val useSystemColours: Boolean, val themeColour: Int)
