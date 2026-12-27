package dev.garminhomey.companion.island

import dev.garminhomey.companion.widget.WidgetKind
import dev.garminhomey.companion.widget.WidgetRow

/** What the Island shows: the chosen devices and groups as last seen. */
data class IslandState(
    val rows: List<WidgetRow> = emptyList(),
    /** The app has Homey's address and API key. */
    val configured: Boolean = false,
    /** How many devices and groups are chosen, loaded or not. */
    val picked: Int = 0,
    val loading: Boolean = false,
    /** The last problem; null when the last try worked. */
    val error: String? = null,
) {
    /** There's something to open: until then a tap on the card opens the app. */
    val hasPage: Boolean get() = configured && picked > 0
}

/** The line under "Homey" on the card. */
fun islandSummary(state: IslandState): String {
    val switches = state.rows.filter { it.kind == WidgetKind.SWITCH }
    val thermostats = state.rows.mapNotNull { it.climate }.filter { it.canSwitch }
    val on = switches.count { it.on } + thermostats.count { it.on }
    val blinds = state.rows.count { it.kind == WidgetKind.BLIND }
    return when {
        !state.configured -> "Open the app to set up"
        state.picked == 0 -> "Choose devices in the app"
        state.rows.isEmpty() -> if (state.loading) "Updating…" else state.error ?: "Tap to open"
        on > 0 -> "$on on"
        switches.isNotEmpty() || thermostats.isNotEmpty() -> "All off"
        state.rows.size == 1 -> state.rows[0].status
        blinds == state.rows.size -> "$blinds blinds"
        else -> "${state.rows.size} devices"
    }
}

/**
 * The page's lines, in the chosen order: switches next to each other share a
 * line in twos, a blind or thermostat has one of its own (it needs room for its buttons).
 */
fun islandLayout(rows: List<WidgetRow>): List<List<WidgetRow>> {
    val lines = mutableListOf<List<WidgetRow>>()
    for (row in rows) {
        val last = lines.lastOrNull()
        if (row.kind == WidgetKind.SWITCH && last?.size == 1 && last[0].kind == WidgetKind.SWITCH) {
            lines[lines.size - 1] = last + row
        } else {
            lines += listOf(row)
        }
    }
    return lines
}
