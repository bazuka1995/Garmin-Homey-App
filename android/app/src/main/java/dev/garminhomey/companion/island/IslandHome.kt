package dev.garminhomey.companion.island

import android.content.Context
import android.content.pm.PackageManager
import com.sameerasw.island.sdk.HostGrantStore
import com.sameerasw.island.sdk.IslandSchema
import dev.garminhomey.companion.HomeyApi
import dev.garminhomey.companion.Settings
import dev.garminhomey.companion.widget.WidgetRow
import dev.garminhomey.companion.widget.WidgetStore
import dev.garminhomey.companion.widget.toJson
import dev.garminhomey.companion.widget.widgetRowFromJson
import dev.garminhomey.companion.widget.withRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONException

/** The one [IslandControls] that the Island, the app and the widget share, with the real Homey behind it. */
object IslandHome {
    private const val PREFS = "island"
    private const val ROWS = "rows"

    private var shared: IslandControls? = null

    @Synchronized
    fun controls(context: Context): IslandControls = shared ?: make(context.applicationContext).also { shared = it }

    private fun make(context: Context): IslandControls {
        val settings = Settings(context)
        val api = HomeyApi(settings)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return IslandControls(
            configured = { settings.isConfigured },
            picked = { settings.islandIds },
            groups = { settings.groups },
            load = { api.someDevices(it) },
            send = { id, capability, value -> api.setCapability(id, capability, value) },
            saved = rowsFromJson(prefs.getString(ROWS, null)),
            save = { rows -> prefs.edit().putString(ROWS, JSONArray(rows.map { it.toJson() }).toString()).apply() },
            settled = { row ->
                if (WidgetStore.current(context).rows.any { it.id == row.id }) {
                    WidgetStore.update(context) { it.withRow(row) }
                }
            },
            // Not the service's own: a tap must reach Homey even if the Island closes first.
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }

    private fun rowsFromJson(text: String?): List<WidgetRow> = try {
        val array = JSONArray(text ?: "[]")
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(::widgetRowFromJson) }
    } catch (_: JSONException) {
        emptyList()
    }

    /**
     * Whether the Island is installed and allowed to show Homey. It moved from Essentials into an app of its own, so
     * where that is installed only that one counts: what Essentials was allowed before says nothing any more.
     */
    fun link(context: Context): IslandLink {
        val host = listOf(IslandSchema.ISLAND_HOST_PACKAGE, IslandSchema.DEFAULT_HOST_PACKAGE)
            .firstOrNull { isInstalled(context, it) } ?: return IslandLink.NOT_INSTALLED
        return if (HostGrantStore(context).isAuthorized(host)) IslandLink.CONNECTED else IslandLink.NOT_ALLOWED
    }

    private fun isInstalled(context: Context, name: String) = try {
        context.packageManager.getPackageInfo(name, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

enum class IslandLink { NOT_INSTALLED, NOT_ALLOWED, CONNECTED }
