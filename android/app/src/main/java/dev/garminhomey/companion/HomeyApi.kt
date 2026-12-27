package dev.garminhomey.companion

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** [code] is Homey's HTTP status (e.g. 403), or 0 when there was no answer. */
class HomeyException(message: String, val code: Int = 0) : Exception(message)

/** Shown when the API key lacks the Flow permissions. */
const val FLOWS_FORBIDDEN =
    "Your API key can't see Flows. In my.homey.app, make a new key with View Flows and Start Flows allowed."

/** Shown when the API key can't list Homey's users. */
const val USERS_FORBIDDEN =
    "Your API key can't see who lives here. Make a new key with View users and View presence allowed to use this."

/** Shown when the API key can't change who's home. */
const val PRESENCE_FORBIDDEN =
    "Your API key can't change who's home. Make a new key with Change presence allowed."

/** Shown when the API key can't list devices. */
const val DEVICES_FORBIDDEN =
    "Your API key can't see devices. In my.homey.app, make a new key with View devices allowed."

/** Shown when the API key can't change a device. */
const val CONTROL_FORBIDDEN =
    "Your API key can't control devices. In my.homey.app, make a new key with Control devices allowed."

/** Any other "not allowed" (HTTP 403): the key is fine, a permission is missing. */
const val KEY_FORBIDDEN = "Your API key isn't allowed to do this. Check its permissions in Settings."

/** HTTP 401: the key itself is wrong or deleted. */
const val KEY_REJECTED = "Homey rejected the API key. Check it in Settings."

/** A Flow was sent off, but Homey's answer never came: it isn't sent again, or it could run twice. */
const val FLOW_UNSURE = "Homey didn't confirm the Flow. It may have started, so check before trying again."

/** HTTP 502 to 504: the cloud address answered, but it couldn't reach Homey. */
const val HOMEY_OFFLINE = "Homey is offline. Check that it's on and connected to the internet."

/** An answer that isn't Homey's JSON, e.g. a router's or proxy's page at that address. */
const val NOT_HOMEY = "That address didn't answer like a Homey. Check Homey's address in Settings."

/** [HomeyException.code] for an answer that wasn't JSON. */
const val NOT_JSON = -1

/**
 * Why Homey couldn't be reached, in plain words. Never Java's own message: it's
 * jargon, and can hold Homey's IP address or cloud ID.
 */
fun unreachableText(error: IOException?): String = when (error) {
    is SocketTimeoutException -> "Homey didn't answer in time. Check the connection, then try again."
    is SSLException -> "Couldn't make a secure connection to Homey. Check Homey's address in Settings."
    is UnknownHostException, is ConnectException, is NoRouteToHostException ->
        "Can't reach Homey. Check the phone's internet connection and Homey's address in Settings."
    else -> "Can't reach Homey. Check the connection, then try again."
}

/** Homey's answer as JSON, or [NOT_HOMEY] when it isn't JSON. */
internal fun homeyJson(text: String): JSONObject = try {
    JSONObject(text)
} catch (_: JSONException) {
    throw HomeyException(NOT_HOMEY, NOT_JSON)
}

/** Above this many devices, [HomeyApi.someDevices] reads the full list once rather than one by one. */
const val ONE_BY_ONE_MAX = 12

/**
 * Flows that loaded, and which kinds loaded: Advanced Flows can fail on their
 * own (older Homeys), and then a starred Advanced Flow mustn't be dropped.
 */
data class LoadedFlows(
    val flows: List<HomeyFlow>,
    val normalLoaded: Boolean,
    val advancedLoaded: Boolean,
    /**
     * Every Flow that exists, startable or not (a Flow turned off for a while
     * stays starred), keyed by (id, advanced), with its name.
     */
    val existing: Map<Pair<String, Boolean>, String> = flows.associate { (it.id to it.advanced) to it.name },
)

/**
 * Devices that loaded, and the ID of every device Homey listed, even ones the
 * app can't show (no capabilities yet, or only unknown ones). Groups are pruned
 * against [existing], so a device that's still starting up isn't dropped.
 * [zonesLoaded] is false when the rooms request failed (each device's zone is then "").
 */
data class LoadedDevices(val devices: List<HomeyDevice>, val existing: Set<String>, val zonesLoaded: Boolean = true)

/**
 * Homey Web API with an API key:
 *   GET /api/manager/devices/device/                        all devices
 *   GET /api/manager/devices/device/<id>                    one device (the widget)
 *   GET /api/manager/zones/zone/                            rooms, for grouping
 *   PUT /api/manager/devices/device/<id>/capability/<cap>   {"value": ...}
 *   GET /api/manager/flow/flow/, /advancedflow/, /flowfolder/   Flows and their folders
 *   POST /api/manager/flow/flow/<id>/trigger (or advancedflow)  {} starts a Flow
 *   GET /api/manager/sessions/session/me                    the key's own scopes
 *   GET /api/manager/users/user                             Homey's users (homey.user.readonly)
 *   GET /api/manager/users/user/<id>                        one user, with "present" (fallback)
 *   GET /api/manager/presence/<user id>/present             home or not (homey.presence.readonly)
 *   PUT /api/manager/presence/<user id>/present             {"value": true/false} (homey.presence)
 * Tries the local address first and falls back to the cloud address.
 */
class HomeyApi(private val settings: Settings) {

    /** Where to send requests and with which key, read once so one load never mixes two keys. */
    private class Connection(val urls: List<String>, val key: String)

    private fun connection(): Connection {
        val connection = Connection(settings.baseUrls(), settings.apiKey)
        if (connection.urls.isEmpty() || connection.key.isBlank()) {
            throw HomeyException("Add Homey's address and API key in Settings")
        }
        return connection
    }

    /**
     * Flows that can be started. Advanced Flows (missing on older Homeys) and
     * folders (only for grouping) are optional: whatever loads is shown.
     */
    suspend fun flows(): LoadedFlows = withContext(Dispatchers.IO) {
        val conn = connection()
        val flows = runCatching { homeyJson(request(conn, "GET", "/api/manager/flow/flow/")) }
        val advanced = runCatching { homeyJson(request(conn, "GET", "/api/manager/flow/advancedflow/")) }
        if (flows.isFailure && advanced.isFailure) {
            val error = flows.exceptionOrNull()
            if ((error as? HomeyException)?.code == 403) throw HomeyException(FLOWS_FORBIDDEN, 403)
            throw error ?: HomeyException("Couldn't load Flows")
        }
        val folders = runCatching { homeyJson(request(conn, "GET", "/api/manager/flow/flowfolder/")) }
        val normalJson = flows.getOrElse { JSONObject() }
        val advancedJson = advanced.getOrElse { JSONObject() }
        LoadedFlows(
            parseFlows(normalJson, advancedJson, folders.getOrElse { JSONObject() }),
            normalLoaded = flows.isSuccess,
            advancedLoaded = advanced.isSuccess,
            existing = existingFlows(normalJson, false) + existingFlows(advancedJson, true),
        )
    }

    suspend fun runFlow(flow: HomeyFlow) {
        withContext(Dispatchers.IO) {
            val kind = if (flow.advanced) "advancedflow" else "flow"
            try {
                request(connection(), "POST", "/api/manager/flow/$kind/${flow.id}/trigger", "{}")
            } catch (e: HomeyException) {
                when (e.code) {
                    403 -> throw HomeyException("Your API key can't start Flows. In my.homey.app, make a new key with Start Flows allowed.", 403)
                    // Deleted in Homey since the Flows were loaded.
                    404 -> throw HomeyException("${flow.name} is no longer in Homey. Tap refresh to update the Flows.", 404)
                    else -> throw e
                }
            }
        }
    }

    suspend fun devices(): LoadedDevices = withContext(Dispatchers.IO) {
        val conn = connection()
        val devices = try {
            homeyJson(request(conn, "GET", "/api/manager/devices/device/"))
        } catch (e: HomeyException) {
            if (e.code == 403) throw HomeyException(DEVICES_FORBIDDEN, 403)
            throw e
        }
        val zones = try {
            homeyJson(request(conn, "GET", "/api/manager/zones/zone/"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null // rooms are only for grouping; carry on without them
        }
        LoadedDevices(parseDevices(devices, zones ?: JSONObject()), existingDeviceIds(devices), zonesLoaded = zones != null)
    }

    /**
     * Only the devices with these [ids] (the widget's starred devices), without
     * rooms. Like the watch, it asks for each device on its own, since a big
     * Homey's full list is slow. With many IDs, or when Homey won't answer for
     * one device (an older Homey), it reads the full list once instead.
     * IDs Homey doesn't know are left out.
     */
    suspend fun someDevices(ids: List<String>): List<HomeyDevice> = withContext(Dispatchers.IO) {
        val wanted = ids.distinct()
        if (wanted.isEmpty()) return@withContext emptyList()
        val conn = connection()
        fun fullList(): List<HomeyDevice> {
            val all = try {
                homeyJson(request(conn, "GET", "/api/manager/devices/device/"))
            } catch (e: HomeyException) {
                if (e.code == 403) throw HomeyException(DEVICES_FORBIDDEN, 403)
                throw e
            }
            return parseDevices(all, JSONObject()).filter { it.id in wanted }
        }
        if (wanted.size > ONE_BY_ONE_MAX) return@withContext fullList()
        val found = mutableListOf<HomeyDevice>()
        var missing = 0
        for (id in wanted) {
            val json = try {
                homeyJson(request(conn, "GET", "/api/manager/devices/device/$id"))
            } catch (e: HomeyException) {
                when (e.code) {
                    404 -> { missing++; continue } // removed from Homey, or a wrong address
                    0, 401 -> throw e // no answer, or a wrong key
                    403 -> throw HomeyException(DEVICES_FORBIDDEN, 403)
                    else -> return@withContext fullList() // an older Homey, or not JSON
                }
            } catch (_: JSONException) {
                return@withContext fullList()
            }
            found += parseDevices(JSONObject().put(id, json), JSONObject())
        }
        // Every one "not found": more likely a wrong address than all of them
        // removed. The full list tells which: a wrong address fails there too.
        if (missing == wanted.size) return@withContext fullList()
        found
    }

    /** The key's scopes, or null if Homey didn't say. */
    suspend fun scopes(): List<String>? = withContext(Dispatchers.IO) {
        parseSessionScopes(homeyJson(request(connection(), "GET", "/api/manager/sessions/session/me")))
    }

    /** Homey's users, for "Who are you?". */
    suspend fun users(): List<HomeyUser> = withContext(Dispatchers.IO) {
        try {
            parseUsers(homeyJson(request(connection(), "GET", "/api/manager/users/user")))
        } catch (e: HomeyException) {
            if (e.code == 403) throw HomeyException(USERS_FORBIDDEN, 403)
            throw e
        }
    }

    /**
     * Whether [userId] is home, or null when Homey doesn't know. Like the
     * watch, it asks the presence manager (homey.presence.readonly) and, if
     * that gives no true/false, reads the user's "present" instead.
     */
    suspend fun present(userId: String): Boolean? = withContext(Dispatchers.IO) {
        val conn = connection()
        val direct = try {
            parsePresent(request(conn, "GET", "/api/manager/presence/$userId/present"))
        } catch (e: HomeyException) {
            if (e.code == 0) throw e // no answer: the user list won't answer either
            null
        }
        direct ?: try {
            parseUserPresent(homeyJson(request(conn, "GET", "/api/manager/users/user/$userId")))
        } catch (e: HomeyException) {
            if (e.code == 403) throw HomeyException(USERS_FORBIDDEN, 403)
            throw e
        }
    }

    /** Tells Homey whether [userId] is home (needs the homey.presence scope). */
    suspend fun setPresent(userId: String, present: Boolean) {
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("value", present).toString()
            try {
                request(connection(), "PUT", "/api/manager/presence/$userId/present", body)
            } catch (e: HomeyException) {
                if (e.code == 403) throw HomeyException(PRESENCE_FORBIDDEN, 403)
                throw e
            }
        }
    }

    /** [name] is the device's name, for the message when it's gone from Homey. */
    suspend fun setCapability(deviceId: String, capability: String, value: Any, name: String = "That device") {
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("value", value).toString()
            try {
                request(connection(), "PUT", "/api/manager/devices/device/$deviceId/capability/$capability", body)
            } catch (e: HomeyException) {
                when (e.code) {
                    403 -> throw HomeyException(CONTROL_FORBIDDEN, 403)
                    // Removed (or changed) in Homey since the list was loaded.
                    404 -> throw HomeyException("$name is no longer in Homey. Tap refresh to update the list.", 404)
                    else -> throw e
                }
            }
        }
    }

    private fun request(conn: Connection, method: String, path: String, body: String? = null): String {
        val urls = conn.urls
        val start = settings.preferredBase.coerceIn(0, urls.size - 1)
        var lastError: IOException? = null
        var offline: HomeyException? = null
        for (i in urls.indices) {
            val index = (start + i) % urls.size
            var connected = false
            try {
                val result = send(urls[index] + path, method, conn.key, body, onConnected = { connected = true })
                if (index != settings.preferredBase) settings.preferredBase = index
                return result
            } catch (e: IOException) {
                // Only a Flow is a POST. Homey may have it already, and a second one would start it again.
                if (connected && method == "POST") throw HomeyException(FLOW_UNSURE)
                lastError = e // couldn't reach this address: try the next one
            } catch (e: HomeyException) {
                // The cloud answers this way when it can't reach Homey; Homey itself may still answer at home.
                if (method != "GET" || e.code !in 502..504) throw e
                offline = e
            }
        }
        throw offline ?: HomeyException(unreachableText(lastError))
    }

    /** [onConnected] is called once the address answers, before anything is asked. */
    private fun send(url: String, method: String, key: String, body: String?, onConnected: () -> Unit): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 5_000 // short, so away from home the cloud is tried quickly
            conn.readTimeout = 20_000
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
            }
            conn.connect()
            onConnected()
            if (body != null) conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw HomeyException(
                    when (code) {
                        401 -> KEY_REJECTED
                        403 -> KEY_FORBIDDEN
                        404 -> "Not found: check Homey's address in Settings"
                        in 502..504 -> HOMEY_OFFLINE
                        else -> "Homey error $code"
                    },
                    code,
                )
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
