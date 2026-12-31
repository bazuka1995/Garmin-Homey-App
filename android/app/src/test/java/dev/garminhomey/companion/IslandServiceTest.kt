package dev.garminhomey.companion

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Looper
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sameerasw.island.sdk.DecodedPayload
import com.sameerasw.island.sdk.HostInfo
import com.sameerasw.island.sdk.IIslandHost
import com.sameerasw.island.sdk.IIslandProvider
import com.sameerasw.island.sdk.IslandCodec
import dev.garminhomey.companion.island.IslandHome
import dev.garminhomey.companion.island.IslandLink
import dev.garminhomey.companion.island.IslandService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBinder
import org.robolectric.shadows.ShadowSigningInfo

/** The connection itself, with a pretend Essentials on the other end. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class IslandServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val published = mutableListOf<DecodedPayload>()
    private val requests = mutableListOf<Pair<String, String>>()

    private val essentials = object : IIslandHost.Stub() {
        override fun publish(schema: Int, json: String, assets: Bundle) {
            published += IslandCodec.decode(schema, json, assets)!!
        }
        override fun request(itemKey: String, type: String, args: Bundle) {
            requests += itemKey to type
        }
        override fun snapshot(itemKey: String, bitmap: Bitmap) = Unit
    }

    private fun install(name: String, uid: Int) {
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        Shadow.extract<ShadowSigningInfo>(signing).setSignatures(arrayOf(Signature("abcd")))
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = name
            signingInfo = signing
        })
        shadowOf(context.packageManager).setPackagesForUid(uid, name)
    }

    private fun connect(): IIslandProvider {
        val service = Robolectric.buildService(IslandService::class.java).create().get()
        return IIslandProvider.Stub.asInterface(service.onBind(Intent()))
    }

    @Before
    fun callers() {
        install("com.sameerasw.essentials", 20001)
        install("com.example.other", 20002)
    }

    @Test
    fun essentialsGetsTheCardOnceAllowed() {
        val provider = connect()
        ShadowBinder.setCallingUid(20001)
        assertEquals(IslandLink.NOT_ALLOWED, IslandHome.link(context))
        provider.attach(essentials, HostInfo("com.sameerasw.essentials").toBundle())
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(published.isEmpty()) // not allowed yet

        assertTrue(provider.grantHost())
        assertEquals(IslandLink.CONNECTED, IslandHome.link(context))
        provider.attach(essentials, HostInfo("com.sameerasw.essentials").toBundle())
        shadowOf(Looper.getMainLooper()).idle()
        val card = published.last().payload.briefCards.single()
        assertEquals("Homey", card.title)
        assertTrue(published.last().payload.items.isEmpty())
        assertNotNull(published.last().assets[card.iconId])

        // Every touch is answered, or the Island opens the app instead.
        provider.onSurfaceTouch("brief.homey", MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0))
        assertEquals(listOf("brief.homey" to "keep_alive"), requests)
    }

    /** Since the end of 2026 the Island is an app of its own, and Essentials only one of the apps in it. */
    @Test
    fun theIslandAppCountsOnceInstalled() {
        val provider = connect()
        ShadowBinder.setCallingUid(20001)
        assertTrue(provider.grantHost())
        install("com.sameerasw.island", 20003)
        assertEquals(IslandLink.NOT_ALLOWED, IslandHome.link(context))

        ShadowBinder.setCallingUid(20003)
        assertTrue(provider.grantHost())
        assertEquals(IslandLink.CONNECTED, IslandHome.link(context))
        provider.attach(essentials, HostInfo("com.sameerasw.island").toBundle())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Homey", published.last().payload.briefCards.single().title)
    }

    @Test
    fun otherAppsGetNothing() {
        val provider = connect()
        ShadowBinder.setCallingUid(20002)
        assertFalse(provider.grantHost())
        provider.attach(essentials, HostInfo("com.sameerasw.essentials").toBundle())
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(published.isEmpty())
    }
}
