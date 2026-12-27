package dev.garminhomey.companion

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Calls to a pretend Homey on this computer: which address gets them, and what the app shows around a change. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class HomeyCallsTest {

    private val servers = mutableListOf<HttpServer>()
    private val threads = Executors.newCachedThreadPool()
    private val app: Application = ApplicationProvider.getApplicationContext()

    /** An address that answers with [answer]; [asked] gets "GET /path" and so on. */
    private fun address(asked: MutableList<String> = CopyOnWriteArrayList(), answer: (HttpExchange, String) -> Unit): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = threads
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            asked += exchange.requestMethod + " " + exchange.requestURI.path
            exchange.use { answer(it, body) }
        }
        server.start()
        servers += server
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun HttpExchange.say(code: Int, text: String) {
        val bytes = text.toByteArray()
        sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    private fun settings(first: String, second: String = "") = Settings(app).apply {
        homeyAddress = first
        homeyId = second
        apiKey = "test"
        preferredBase = 0
    }

    @After
    fun stop() {
        servers.forEach { it.stop(0) }
        threads.shutdownNow()
    }

    private val lamp = """{"id":"l1","name":"Lamp","capabilitiesObj":{"onoff":{"value":true},"dim":{"value":0.5}}}"""

    @Test
    fun aFlowThatMayHaveStartedIsntSentToTheOtherAddress() {
        // Homey takes the Flow, but the connection drops before it answers.
        val home = address { exchange, _ -> exchange.close() }
        val cloudAsked = CopyOnWriteArrayList<String>()
        val cloud = address(cloudAsked) { exchange, _ -> exchange.say(200, "{}") }
        try {
            runBlocking { HomeyApi(settings(home, cloud)).runFlow(HomeyFlow("f1", "Coffee", "", false)) }
            fail("it isn't known whether it started")
        } catch (e: HomeyException) {
            assertEquals(FLOW_UNSURE, e.message)
        }
        assertEquals(emptyList<String>(), cloudAsked)
    }

    @Test
    fun aFlowIsSentToTheOtherAddressWhenTheFirstIsntThere() {
        val cloudAsked = CopyOnWriteArrayList<String>()
        val cloud = address(cloudAsked) { exchange, _ -> exchange.say(200, "{}") }
        // Nothing listens on port 1.
        val settings = settings("http://127.0.0.1:1", cloud)
        runBlocking { HomeyApi(settings).runFlow(HomeyFlow("f1", "Coffee", "", false)) }
        assertEquals(listOf("POST /api/manager/flow/flow/f1/trigger"), cloudAsked)
        assertEquals(1, settings.preferredBase)
    }

    @Test
    fun whenTheCloudCantReachHomeyTheHomeAddressIsTried() {
        val home = address { exchange, _ -> exchange.say(200, lamp) }
        val cloud = address { exchange, _ -> exchange.say(503, "") }
        val settings = settings(home, cloud).apply { preferredBase = 1 }
        assertEquals("Lamp", runBlocking { HomeyApi(settings).someDevices(listOf("l1")) }.single().name)
        assertEquals(0, settings.preferredBase)
        // Neither works: say that Homey is offline, not that the phone is.
        settings.homeyAddress = "http://127.0.0.1:1"
        settings.preferredBase = 1
        try {
            runBlocking { HomeyApi(settings).someDevices(listOf("l1")) }
            fail("offline")
        } catch (e: HomeyException) {
            assertEquals(HOMEY_OFFLINE, e.message)
        }
    }

    /** Lets the app's own work go on, its delays included, until [done]. */
    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(1000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (done()) return
            Thread.sleep(5)
        }
        fail("never: $what")
    }

    @Test
    fun aLightSwitchedOnByItsDimmerIsShownOn() {
        val on = java.util.concurrent.atomic.AtomicBoolean(false)
        val home = address { exchange, _ ->
            val light = """{"id":"l1","name":"Lamp","zone":"z","capabilitiesObj":{"onoff":{"value":${on.get()}},"dim":{"value":0.8}}}"""
            val path = exchange.requestURI.path
            when {
                exchange.requestMethod == "PUT" -> { on.set(true); exchange.say(200, "{}") }
                path.endsWith("/devices/device/") -> exchange.say(200, """{"l1":$light}""")
                path.endsWith("/devices/device/l1") -> exchange.say(200, light)
                path.endsWith("/zones/zone/") -> exchange.say(200, """{"z":{"name":"Hall"}}""")
                else -> exchange.say(200, "{}")
            }
        }
        settings(home)
        val vm = HomeyViewModel(app)
        waitFor("devices") { vm.devices.isNotEmpty() && !vm.loading }
        assertFalse(vm.devices.single().isOn)
        vm.setDim(vm.devices.single(), 80)
        waitFor("read again") { vm.devices.single().isOn }
        assertEquals("Hall", vm.devices.single().zone)
    }

    @Test
    fun twoFailedPresenceTapsGoBackToWhatHomeyHas() {
        val holds = listOf(CountDownLatch(1), CountDownLatch(1))
        val puts = CopyOnWriteArrayList<String>()
        val home = address { exchange, body ->
            val path = exchange.requestURI.path
            when {
                exchange.requestMethod == "PUT" -> {
                    puts += JSONObject(body).get("value").toString()
                    holds[puts.size - 1].await(10, TimeUnit.SECONDS)
                    exchange.say(500, "")
                }
                path.endsWith("/present") -> exchange.say(200, "true")
                else -> exchange.say(200, "{}")
            }
        }
        settings(home).apply { meUser = "u1"; presenceOn = true }
        val vm = HomeyViewModel(app)
        waitFor("home") { vm.meHome == true }
        vm.setPresent(false)
        waitFor("sent") { puts.size == 1 }
        vm.setPresent(true)
        holds[0].countDown()
        // One at a time, in order: the second goes once the first has failed.
        waitFor("sent too") { puts.size == 2 && vm.message != null }
        assertEquals(listOf("false", "true"), puts)
        vm.message = null
        holds[1].countDown()
        waitFor("failed too") { vm.message != null }
        // Home, as Homey has it, not the "away" the second tap was made on.
        assertEquals(true, vm.meHome)
    }
}
