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
    /** A tap that hasn't ended after this long is taken as lost. */
    private const val TAP_LOST_MS = 2 * 60 * 1000L

    private val lock = Mutex()
    private val state = MutableStateFlow<WidgetSnapshot?>(null)

    /** The snapshot as it changes; null until first read. */
    val changes: StateFlow<WidgetSnapshot?> = state.asStateFlow()

    /**
     * Per row with a tap on its way: how Homey has it as far as known, which is
     * what a failed tap goes back to (the row itself already shows the tap), and
     * when the last tap was made. Lost when the app is stopped; then a failed
     * tap goes back to the row it was made on.
     */
    private class OnItsWay(var row: WidgetRow, var at: Long)
    private val onTheirWay = mutableMapOf<String, OnItsWay>()

    /** The rows, and which have a tap on its way, just before Homey is asked for a refresh; for [refreshed]. */
    class Before internal constructor(internal val rows: List<WidgetRow>, internal val busy: Set<String>)

    suspend fun beforeRefresh(context: Context): Before = lock.withLock {
        // A tap that never ended (the phone stopped it) mustn't hold its row forever.
        val now = System.currentTimeMillis()
        onTheirWay.entries.removeAll { now - it.value.at > TAP_LOST_MS }
        Before(read(context).rows, onTheirWay.keys.toSet())
    }

    /** Homey's answer to a refresh: [rows], except where something newer happened since [before]. */
    suspend fun refreshed(context: Context, before: Before, rows: List<WidgetRow>) {
        update(context) {
            it.copy(
                rows = refreshedRows(rows, before.rows, it.rows, before.busy),
                updatedAt = System.currentTimeMillis(), error = null, refreshingSince = 0,
            )
        }
    }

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
            val now = System.currentTimeMillis()
            onTheirWay.getOrPut(rowId) { OnItsWay(row, now) }.at = now
            save(context, withSettings(context, snapshot.withRow(row.afterAction(action)).copy(error = null)))
            row to number
        }
        if (result != null) redraw(context)
        return result
    }

    /**
     * After a tap was sent ([before] is the row it was made on): shows how the
     * row is now and [error] (null when it worked), unless a newer tap on the
     * row is on its way. [fresh] is Homey's answer; when Homey couldn't be asked
     * it's null, and a failed tap goes back to how Homey had the row. Returns
     * the row shown, or null when a newer tap goes first.
     */
    suspend fun tapDone(context: Context, number: Long, before: WidgetRow, action: WidgetAction, fresh: WidgetRow?, error: String?): WidgetRow? {
        val shown = lock.withLock {
            val id = before.id
            val had = onTheirWay[id]?.row ?: before
            val row = if (error == null) rowAfterSend(before, action, had, fresh) else fresh ?: had
            if (taps(context).optLong(id) != number) {
                onTheirWay[id]?.row = row
                return@withLock null
            }
            onTheirWay.remove(id)
            val snapshot = read(context)
            val rows = if (snapshot.rows.any { it.id == id }) snapshot.withRow(row) else snapshot
            save(context, withSettings(context, rows.copy(error = error)))
            row
        }
        if (shown != null) redraw(context)
        return shown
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
