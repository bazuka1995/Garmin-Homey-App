package dev.garminhomey.companion

import org.json.JSONArray
import org.json.JSONObject

/** One API key permission: Homey's scope id and the name my.homey.app shows for it. */
data class Permission(val scope: String, val title: String, val optional: Boolean = false)

val VIEW_DEVICES = Permission("homey.device.readonly", "View devices")
val CONTROL_DEVICES = Permission("homey.device.control", "Control devices")
val VIEW_ZONES = Permission("homey.zone.readonly", "View zones", optional = true)
val VIEW_FLOWS = Permission("homey.flow.readonly", "View Flows")
val START_FLOWS = Permission("homey.flow.start", "Start Flows")
val VIEW_PRESENCE = Permission("homey.presence.readonly", "View presence")
val VIEW_USERS = Permission("homey.user.readonly", "View users")
/** PUT /api/manager/presence/<user id>/present. Also covers [VIEW_PRESENCE] (scopes are a tree). */
val CHANGE_PRESENCE = Permission("homey.presence", "Change presence")

/**
 * What the app uses. Presence and users only matter when the lights warning
 * depends on who's home, or with the home/away switch ([presenceOn]), which
 * reads and changes your presence (Change presence covers View presence) and
 * needs the users list for "Who are you?".
 */
fun neededPermissions(warnOn: Boolean, warnWhen: String, presenceOn: Boolean = false): List<Permission> {
    val away = warnOn && warnWhen != WARN_ALWAYS
    val presence = when {
        presenceOn -> listOf(CHANGE_PRESENCE)
        away -> listOf(VIEW_PRESENCE)
        else -> emptyList()
    }
    val users = if (away || presenceOn) listOf(VIEW_USERS) else emptyList()
    return listOf(VIEW_DEVICES, CONTROL_DEVICES, VIEW_FLOWS, START_FLOWS) + presence + users + VIEW_ZONES
}

/**
 * Scopes are a tree: "homey" grants everything, "homey.device" grants
 * homey.device.readonly and homey.device.control, and so on.
 */
fun scopeGranted(granted: Collection<String>, scope: String): Boolean =
    granted.any { it == scope || scope.startsWith("$it.") }

/** The [needed] permissions that [granted] doesn't cover, in the same order. */
fun missingPermissions(granted: Collection<String>, needed: List<Permission>): List<Permission> =
    needed.filterNot { scopeGranted(granted, it.scope) }

/**
 * The key's scopes from GET /api/manager/sessions/session/me, or null when
 * the answer has none. Prefers "intersectedScopes" (what the key may do for
 * this user) and falls back to "scopes".
 */
fun parseSessionScopes(session: JSONObject): List<String>? {
    fun read(name: String): List<String>? {
        val array: JSONArray = session.optJSONArray(name) ?: return null
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
            .takeIf { it.isNotEmpty() }
    }
    return read("intersectedScopes") ?: read("scopes")
}

/** A Homey user, for "Who are you?"; [present] is null when Homey doesn't know. */
data class HomeyUser(val id: String, val name: String, val present: Boolean? = null)

/** GET /api/manager/users/user: users keyed by ID, sorted by name. */
fun parseUsers(users: JSONObject): List<HomeyUser> =
    users.keys().asSequence().mapNotNull { key ->
        val user = users.optJSONObject(key) ?: return@mapNotNull null
        if (!user.optBoolean("enabled", true)) return@mapNotNull null
        val name = user.opt("name").takeUnless { it == JSONObject.NULL }?.toString().orEmpty()
        HomeyUser(user.optString("id").ifBlank { key }, name.ifBlank { "Unnamed user" }, user.opt("present") as? Boolean)
    }.sortedBy { it.name.lowercase() }.toList()

/**
 * The answer to GET /api/manager/presence/<id>/present. The docs only say
 * "any", so this takes a bare true/false (perhaps quoted) or an object with
 * "value" or "present". Null when it's none of those.
 */
fun parsePresent(text: String): Boolean? {
    val t = text.trim().removeSurrounding("\"")
    if (t == "true") return true
    if (t == "false") return false
    val json = runCatching { JSONObject(t) }.getOrNull() ?: return null
    return (json.opt("value") ?: json.opt("present")) as? Boolean
}

/** GET /api/manager/users/user/<id>: that user's "present", or null when Homey doesn't know. */
fun parseUserPresent(user: JSONObject): Boolean? = user.opt("present") as? Boolean
