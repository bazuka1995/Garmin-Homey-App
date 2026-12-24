package dev.garminhomey.companion

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice

/** The watch app's ID from watch/manifest.xml. */
const val WATCH_APP_ID = "3e7df91b15cf45fcbc9f0136a88dae3e"

const val NO_ANSWER = "No answer from the watch. Check it's connected to the phone in Garmin Connect " +
    "(and not plugged into a computer), that Homey is open on it, then try again."

data class Watch(val device: IQDevice, val name: String, val connected: Boolean)

/**
 * The settings message for the watch (its PhoneLink.mc reads exactly these keys).
 * Only plain HashMaps, ArrayLists, Strings, Booleans and Ints: what the
 * Connect IQ SDK can send.
 */
fun watchConfig(settings: Settings, accent: Int, awayWorks: Boolean = true): HashMap<String, Any> {
    val flows = ArrayList<Any>(settings.starredFlows.map { arrayListOf<Any>(it.id, it.name, it.advanced) })
    // "I'm away" with nobody picked, or a key that can't see who's home: the
    // watch couldn't tell, so it warns always instead.
    val warnWhen = settings.warnWhen.let {
        if (it != WARN_ALWAYS && (!awayWorks || (it == WARN_ME && settings.meUser.isBlank()))) WARN_ALWAYS else it
    }
    val warn = hashMapOf<String, Any>(
        "on" to settings.warnOn,
        "devices" to ArrayList(settings.warnDevices),
        "when" to warnWhen,
        "user" to if (warnWhen == WARN_ME) settings.meUser else "",
    )
    // The home/away switch needs to know who you are; without that it stays off.
    val me = settings.meUser
    val presence = hashMapOf<String, Any>(
        "on" to (settings.presenceOn && me.isNotBlank()),
        "user" to me,
    )
    // A device or temperature with nothing picked shows lights on instead.
    val faceId = settings.faceId
    val face = if (faceNeedsId(settings.faceShow) && faceId.isBlank()) FACE_LIGHTS else settings.faceShow
    val comp = hashMapOf<String, Any>(
        "show" to face,
        "id" to if (faceNeedsId(face)) faceId else "",
    )
    // Starred groups, in starred order. A group ID left in the favourites
    // without its group (shouldn't happen) isn't sent at all.
    val favourites = settings.favourites
    val groupsById = settings.groups.associateBy { it.id }
    val starredGroups = favourites.filter { isGroupId(it) }.mapNotNull { groupsById[it] }
    val favs = favourites.filter { !isGroupId(it) || it in groupsById }
    val groups = ArrayList<Any>(
        starredGroups.map { arrayListOf<Any>(it.id, it.name, it.type.id, ArrayList(it.memberIds)) },
    )
    // Members the watch must load for its groups but not list on their own.
    val extra = ArrayList(
        starredGroups.flatMap { it.memberIds }.distinct().filter { it !in favourites },
    )
    // The Sorting tab's order of exactly what is sent (favs and flows), and the look.
    val order = reconcileOrder(settings.watchOrder, watchRefs(favourites, settings.groups, settings.starredFlows))
    val layout = watchLayout(settings.listLayout, order, settings.roomOrder, settings.deviceRooms)
    return hashMapOf(
        "type" to "config",
        "url" to settings.homeyAddress,
        "cloud" to cleanHomeyId(settings.homeyId),
        "key" to settings.apiKey,
        "favs" to ArrayList(favs),
        "groups" to groups,
        "extra" to extra,
        "glance" to ArrayList(settings.glanceLines),
        "accent" to accent,
        "flows" to flows,
        "warn" to warn,
        "buzz" to settings.buzz,
        "presence" to presence,
        "comp" to comp,
        "order" to ArrayList(order),
        "layout" to layout,
    )
}

/**
 * Sends settings to the watch app through the Garmin Connect app, using
 * Garmin's Connect IQ Mobile SDK. The watch app must be open to receive them.
 *
 * Lives in the view model with the application context, so folding or
 * unfolding the phone (which recreates the screen) doesn't restart the SDK or
 * drop a send that's under way.
 */
class GarminLink(context: Context) {

    private val context = context.applicationContext
    private val connectIQ: ConnectIQ = ConnectIQ.getInstance(this.context, ConnectIQ.IQConnectType.WIRELESS)
    private val watchApp = IQApp(WATCH_APP_ID)

    /** Counts requests, so a late answer or timeout from an older one is ignored. */
    private val requests = AtomicInteger(0)

    var ready by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    /**
     * What the last Send or Open on watch said ("Sending…", then the answer),
     * for the watch dialog. Kept here, not in the dialog, so folding or
     * unfolding the phone mid-send still shows the answer.
     */
    var result by mutableStateOf<String?>(null)
        private set

    /** The watch dialog closed: forget the result, and drop an answer still to come. */
    fun clearResult() {
        requests.incrementAndGet()
        result = null
    }

    fun start() {
        // false: no Garmin pop-ups from the SDK (they need an activity); the
        // watch dialog shows the problem instead.
        connectIQ.initialize(context, false, object : ConnectIQ.ConnectIQListener {
            override fun onSdkReady() {
                ready = true
                problem = null
            }

            override fun onInitializeError(status: ConnectIQ.IQSdkErrorStatus) {
                ready = false
                problem = when (status) {
                    ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED -> "Garmin Connect isn't installed"
                    ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED -> "Garmin Connect needs updating"
                    else -> "Garmin Connect isn't responding"
                }
            }

            override fun onSdkShutDown() {
                ready = false
            }
        })
    }

    fun stop() {
        try {
            connectIQ.unregisterAllForEvents()
            connectIQ.shutdown(context)
        } catch (_: Exception) {
            // already shut down
        }
    }

    /** Watches paired with Garmin Connect. */
    fun watches(): List<Watch> = try {
        connectIQ.knownDevices.orEmpty().map { device ->
            val status = try {
                connectIQ.getDeviceStatus(device)
            } catch (_: Exception) {
                IQDevice.IQDeviceStatus.UNKNOWN
            }
            Watch(device, device.friendlyName ?: "Garmin watch", status == IQDevice.IQDeviceStatus.CONNECTED)
        }
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Shows [waiting] as the [result], then the answer. Garmin's SDK sometimes
     * never answers when the watch can't be reached (e.g. Bluetooth is off, or
     * the watch is plugged into a computer). This takes the first answer only,
     * or [NO_ANSWER] after 15 seconds. Only the newest request reports: Garmin
     * keeps one listener per watch, so a newer Send replaces an older one,
     * whose timeout would otherwise overwrite the newer result.
     */
    private fun answerOnce(waiting: String): (String) -> Unit {
        val id = requests.incrementAndGet()
        result = waiting
        val done = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        fun deliver(message: String) {
            if (done.compareAndSet(false, true) && id == requests.get()) result = message
        }
        val timeout = Runnable { deliver(NO_ANSWER) }
        handler.postDelayed(timeout, 15_000)
        return { message ->
            handler.removeCallbacks(timeout)
            handler.post { deliver(message) }
        }
    }

    /** Asks the watch to open the Homey app (the watch shows a prompt to confirm). */
    fun openOnWatch(watch: Watch) {
        val onResult = answerOnce("Opening…")
        try {
            connectIQ.openApplication(watch.device, watchApp) { _, _, status ->
                onResult(
                    when (status) {
                        ConnectIQ.IQOpenApplicationStatus.PROMPT_SHOWN_ON_DEVICE -> "Confirm on your watch"
                        ConnectIQ.IQOpenApplicationStatus.APP_IS_ALREADY_RUNNING -> "Homey is already open on the watch"
                        ConnectIQ.IQOpenApplicationStatus.APP_IS_NOT_INSTALLED -> "Homey isn't installed on ${watch.name}"
                        else -> "Couldn't open Homey. Open it on the watch instead."
                    }
                )
            }
        } catch (_: Exception) {
            onResult("Garmin Connect isn't ready")
        }
    }

    /**
     * The app's colour for the watch, as 0xRRGGBB. With phone colours on, a
     * bright shade of the Material You accent (the watch screen is black);
     * otherwise the colour picked in Settings.
     */
    private fun watchAccent(settings: Settings): Int {
        val argb = if (settings.useSystemColours && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getColor(android.R.color.system_accent1_300)
        } else {
            settings.themeColour
        }
        return argb and 0xFFFFFF
    }

    /**
     * Sends the Homey settings and starred devices; [result] gets a short message.
     * [awayWorks] is false when the away choices of the lights warning can't work.
     */
    fun sendSettings(watch: Watch, settings: Settings, awayWorks: Boolean) {
        val onResult = answerOnce("Sending…")
        val message = watchConfig(settings, watchAccent(settings), awayWorks)
        try {
            connectIQ.sendMessage(watch.device, watchApp, message) { _, _, status ->
                onResult(
                    when (status) {
                        ConnectIQ.IQMessageStatus.SUCCESS -> "Sent to ${watch.name}"
                        ConnectIQ.IQMessageStatus.FAILURE_DEVICE_NOT_CONNECTED -> "${watch.name} isn't connected"
                        ConnectIQ.IQMessageStatus.FAILURE_MESSAGE_TOO_LARGE -> "Too many starred devices or Flows"
                        else -> "Couldn't send. Is Homey open on the watch?"
                    }
                )
            }
        } catch (_: Exception) {
            onResult("Garmin Connect isn't ready")
        }
    }
}
