package dev.garminhomey.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Homey connection details and the devices starred for the watch.
 * Stored in the app's private storage; backups are turned off in the manifest.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("homey", Context.MODE_PRIVATE)

    /** Homey's local IP address (e.g. 192.168.1.20) or a full https:// address. */
    var homeyAddress: String
        get() = prefs.getString("homeyAddress", "").orEmpty()
        set(value) = prefs.edit().putString("homeyAddress", value.trim()).apply()

    /** Optional Homey ID, for reaching Homey through the cloud away from home. */
    var homeyId: String
        get() = prefs.getString("homeyId", "").orEmpty()
        set(value) = prefs.edit().putString("homeyId", value.trim()).apply()

    var apiKey: String
        get() = prefs.getString("apiKey", "").orEmpty()
        set(value) = prefs.edit().putString("apiKey", value.trim()).apply()

    /** Device and group IDs shown on the watch, in watch order. */
    var favourites: List<String>
        get() = prefs.getString("favourites", "").orEmpty().split(',').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString("favourites", value.joinToString(",")).apply()

    /** Device and group IDs in the Essentials Island, in order; at most [ISLAND_MAX]. */
    var islandIds: List<String>
        get() = stringList(prefs.getString("islandIds", null)).orEmpty().distinct().take(ISLAND_MAX)
        set(value) = putStringList("islandIds", value.distinct().take(ISLAND_MAX))

    /** Whether groups made before new groups were starred by themselves have been starred (once). */
    var groupsStarred: Boolean
        get() = prefs.getBoolean("groupsStarred", false)
        set(value) = prefs.edit().putBoolean("groupsStarred", value).apply()

    /** Index into [baseUrls] of the address that answered last time. */
    var preferredBase: Int
        get() = prefs.getInt("preferredBase", 0)
        set(value) = prefs.edit().putInt("preferredBase", value).apply()

    /** Use the phone's Material You (wallpaper) colours rather than [themeColour]. */
    var useSystemColours: Boolean
        get() = prefs.getBoolean("useSystemColours", true)
        set(value) = prefs.edit().putBoolean("useSystemColours", value).apply()

    /** The colour picked in Settings, as ARGB; the app's cyan by default. */
    var themeColour: Int
        get() = prefs.getInt("themeColour", DEFAULT_THEME_COLOUR)
        set(value) = prefs.edit().putInt("themeColour", value).apply()

    /** The bar with the tabs is frosted glass too, with this much of its own colour, in percent. */
    var glassBar: Boolean
        get() = prefs.getBoolean("glassBar", false)
        set(value) = prefs.edit().putBoolean("glassBar", value).apply()

    var barOpacity: Int
        get() = prefs.getInt("barOpacity", 40)
        set(value) = prefs.edit().putInt("barOpacity", value).apply()

    /**
     * What the watch glance shows: always 2 entries, top line then bottom line.
     * Each is [GLANCE_SUMMARY], [GLANCE_NONE] or a starred device's ID.
     * Stored one per line ('\n' can't appear in an ID).
     */
    var glanceLines: List<String>
        get() {
            val saved = prefs.getString("glanceLines", null) ?: return DEFAULT_GLANCE
            val lines = saved.split('\n')
            return List(2) { lines.getOrElse(it) { GLANCE_NONE }.trim() }
        }
        set(value) {
            val lines = List(2) { value.getOrElse(it) { GLANCE_NONE }.replace("\n", "").trim() }
            prefs.edit().putString("glanceLines", lines.joinToString("\n")).apply()
        }

    /** Flows starred for the watch, in starred order. Names are kept so they show without loading Flows. */
    var starredFlows: List<StarredFlow>
        get() {
            val saved = prefs.getString("starredFlows", null) ?: return emptyList()
            return try {
                val array = JSONArray(saved)
                (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    StarredFlow(id, item.optString("name"), item.optBoolean("advanced"))
                }
            } catch (_: JSONException) {
                emptyList()
            }
        }
        set(value) {
            val array = JSONArray()
            value.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("advanced", it.advanced)) }
            prefs.edit().putString("starredFlows", array.toString()).apply()
        }

    /** Device groups made in the app. A starred group's ID is in [favourites]. */
    var groups: List<DeviceGroup>
        get() = groupsFromJson(prefs.getString("groups", null))
        set(value) = prefs.edit().putString("groups", groupsToJson(value)).apply()

    /** The watch warns when lights are left on. */
    var warnOn: Boolean
        get() = prefs.getBoolean("warnOn", false)
        set(value) = prefs.edit().putBoolean("warnOn", value).apply()

    /** Device IDs the warning watches; empty means every starred device that switches on and off. */
    var warnDevices: List<String>
        get() = prefs.getString("warnDevices", "").orEmpty().split(',').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString("warnDevices", value.joinToString(",")).apply()

    /** When to warn: [WARN_ALWAYS], [WARN_ME] or [WARN_ALL]. */
    var warnWhen: String
        get() = prefs.getString("warnWhen", WARN_ALWAYS).takeIf { it in WARN_CHOICES } ?: WARN_ALWAYS
        set(value) = prefs.edit().putString("warnWhen", value.takeIf { it in WARN_CHOICES } ?: WARN_ALWAYS).apply()

    /**
     * The Homey user ID of the person using this app ("Who are you?"), or "".
     * Used by the lights warning's [WARN_ME] and by the home/away switch.
     */
    var meUser: String
        get() = prefs.getString("meUser", "").orEmpty()
        set(value) = prefs.edit().putString("meUser", value.trim()).apply()

    /** The watch vibrates when a change or Flow is done. */
    var buzz: Boolean
        get() = prefs.getBoolean("buzz", true)
        set(value) = prefs.edit().putBoolean("buzz", value).apply()

    /** The watch shows a home/away switch for [meUser]. */
    var presenceOn: Boolean
        get() = prefs.getBoolean("presenceOn", false)
        set(value) = prefs.edit().putBoolean("presenceOn", value).apply()

    /**
     * The order of everything on the watch (Sorting tab): device IDs, group IDs
     * ("g:...") and Flow refs ("f:<flow id>"). Null until first saved; then
     * [reconcileOrder] derives it from the starred order.
     */
    var watchOrder: List<String>?
        get() = stringList(prefs.getString("watchOrder", null))
        set(value) = putStringList("watchOrder", value)

    /** How the watch lists things: [LAYOUT_LIST] or [LAYOUT_FOLDERS] (see [layoutChoice]). */
    var listLayout: String
        get() = layoutChoice(prefs.getString("listLayout", LAYOUT_LIST))
        set(value) = prefs.edit().putString("listLayout", layoutChoice(value)).apply()

    /** Room names in the order picked on the Sorting tab; null until first saved. */
    var roomOrder: List<String>?
        get() = stringList(prefs.getString("roomOrder", null))
        set(value) = putStringList("roomOrder", value)

    /**
     * The Homey room (zone name) of each starred device, saved when devices
     * load, so the watch can be sent its rooms even before they load again.
     * Devices with no known room aren't in it.
     */
    var deviceRooms: Map<String, String>
        get() {
            val saved = prefs.getString("deviceRooms", null) ?: return emptyMap()
            return try {
                val obj = JSONObject(saved)
                obj.keys().asSequence().mapNotNull { id -> obj.optString(id).takeIf { it.isNotBlank() }?.let { id to it } }.toMap()
            } catch (_: JSONException) {
                emptyMap()
            }
        }
        set(value) {
            val obj = JSONObject()
            value.forEach { (id, room) -> if (room.isNotBlank()) obj.put(id, room) }
            prefs.edit().putString("deviceRooms", obj.toString()).apply()
        }

    private fun stringList(saved: String?): List<String>? {
        saved ?: return null
        return try {
            val array = JSONArray(saved)
            (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotEmpty() } }
        } catch (_: JSONException) {
            null
        }
    }

    private fun putStringList(key: String, value: List<String>?) {
        if (value == null) {
            prefs.edit().remove(key).apply()
        } else {
            val array = JSONArray()
            value.forEach { array.put(it) }
            prefs.edit().putString(key, array.toString()).apply()
        }
    }

    /** What the watch face data field shows: [FACE_LIGHTS], [FACE_DEVICE], [FACE_TEMP] or [FACE_BATTERY]. */
    var faceShow: String
        get() = prefs.getString("faceShow", FACE_LIGHTS).takeIf { it in FACE_CHOICES } ?: FACE_LIGHTS
        set(value) = prefs.edit().putString("faceShow", value.takeIf { it in FACE_CHOICES } ?: FACE_LIGHTS).apply()

    /** The device (or group) the watch face shows, for [FACE_DEVICE] and [FACE_TEMP]; "" if none. */
    var faceId: String
        get() = prefs.getString("faceId", "").orEmpty()
        set(value) = prefs.edit().putString("faceId", value.trim()).apply()

    init {
        // Before "Who are you?" was shared, it lived in the lights warning as "warnUser".
        if (prefs.contains("warnUser")) {
            val old = prefs.getString("warnUser", "").orEmpty()
            prefs.edit().apply {
                if (!prefs.contains("meUser")) putString("meUser", old.trim())
                remove("warnUser")
            }.apply()
        }
    }

    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && baseUrls().isNotEmpty()

    /** Addresses to try, local first. Same rules as the watch app. */
    fun baseUrls(): List<String> = listOfNotNull(localUrl(homeyAddress), cloudUrl(homeyId))
}

/** A starred Flow: enough to show it and start it from the watch. */
data class StarredFlow(val id: String, val name: String, val advanced: Boolean)

/** Lights-on warning: always, only when I'm away, or only when everyone is away. */
const val WARN_ALWAYS = "always"
const val WARN_ME = "me"
const val WARN_ALL = "all"
val WARN_CHOICES = listOf(WARN_ALWAYS, WARN_ME, WARN_ALL)

/** What the watch face data field shows: lights on, one device, a temperature, or low batteries. */
const val FACE_LIGHTS = "lights"
const val FACE_DEVICE = "device"
const val FACE_TEMP = "temp"
const val FACE_BATTERY = "battery"
val FACE_CHOICES = listOf(FACE_LIGHTS, FACE_DEVICE, FACE_TEMP, FACE_BATTERY)

/** Whether a watch face choice shows one picked device. */
fun faceNeedsId(show: String): Boolean = show == FACE_DEVICE || show == FACE_TEMP

/**
 * How the watch lists things: one list, or a folder per room ("By room").
 * "headings" (a heading per room) is still understood by the watch, but the
 * phone no longer offers it: a saved "headings" reads as folders.
 */
const val LAYOUT_LIST = "list"
const val LAYOUT_HEADINGS = "headings"
const val LAYOUT_FOLDERS = "folders"
val LAYOUT_CHOICES = listOf(LAYOUT_LIST, LAYOUT_FOLDERS)

/** [mode] as one of [LAYOUT_CHOICES]: headings become folders, anything unknown one list. */
fun layoutChoice(mode: String?): String = when {
    mode == LAYOUT_HEADINGS -> LAYOUT_FOLDERS
    mode != null && mode in LAYOUT_CHOICES -> mode
    else -> LAYOUT_LIST
}

/** Glance line choices; any other value is a device ID. */
const val GLANCE_SUMMARY = "summary"
const val GLANCE_NONE = ""
val DEFAULT_GLANCE = listOf(GLANCE_SUMMARY, GLANCE_NONE)

/** The most devices and groups the Island's page shows: more wouldn't fit without scrolling. */
const val ISLAND_MAX = 8

/** Cyan from the app icon. */
const val DEFAULT_THEME_COLOUR = 0xFF00D8F5.toInt()

private val ipAddress =Regex("""\d{1,3}(\.\d{1,3}){3}""")

/** "192.168.1.20" -> https://192-168-1-20.homey.homeylocal.com (Homey's local HTTPS address). */
fun localUrl(input: String): String? {
    val text = input.trim().trimEnd('/')
    return when {
        text.isEmpty() -> null
        "://" in text -> text
        ipAddress.matches(text) -> "https://${text.replace('.', '-')}.homey.homeylocal.com"
        else -> "https://$text"
    }
}

/** "<homey id>" -> https://<homey id>.connect.athom.com */
fun cloudUrl(input: String): String? {
    val text = input.trim().trimEnd('/')
    return when {
        text.isEmpty() -> null
        "://" in text -> text
        '.' !in text -> "https://$text.connect.athom.com"
        else -> "https://$text"
    }
}
