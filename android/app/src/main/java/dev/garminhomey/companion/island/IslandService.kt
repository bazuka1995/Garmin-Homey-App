package dev.garminhomey.companion.island

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.sameerasw.island.sdk.BriefCardPayload
import com.sameerasw.island.sdk.HostInfo
import com.sameerasw.island.sdk.IslandAction
import com.sameerasw.island.sdk.IslandActionType
import com.sameerasw.island.sdk.IslandHostHandle
import com.sameerasw.island.sdk.IslandPayload
import com.sameerasw.island.sdk.IslandSurfaceKey
import com.sameerasw.island.sdk.compose.ComposeIslandProviderService
import com.sameerasw.island.sdk.compose.islandSnapshot
import dev.garminhomey.companion.DEFAULT_THEME_COLOUR
import dev.garminhomey.companion.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val CARD = "homey"
private const val ICON = "home"

/** What the Island gets: one card in the Brief and nothing else, so no pill ever shows. */
internal fun islandPayload(state: IslandState) = IslandPayload(
    briefCards = listOf(
        BriefCardPayload(
            key = CARD,
            title = "Homey",
            subtitle = islandSummary(state),
            iconId = ICON,
            pageHeightDp = if (state.hasPage) islandPageHeight(state.rows) else null,
            onTap = if (state.hasPage) null else IslandAction(IslandActionType.OPEN_APP),
        ),
    ),
)

/**
 * Homey in the Essentials Island. Essentials (or its separate Island app)
 * connects to this while the Island runs, once the user has allowed it there;
 * the SDK refuses everyone else.
 */
class IslandService : ComposeIslandProviderService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var publishing: Job? = null
    private val controls by lazy { IslandHome.controls(this) }
    private val pageKey = IslandSurfaceKey.brief(CARD)

    /** Called again for each host that connects, from a binder thread. */
    override fun onAttached(host: IslandHostHandle, info: HostInfo) {
        controls.refresh() // the number on the card
        scope.launch {
            publishing?.cancel()
            publishing = launch {
                val icon = mapOf(ICON to homeIcon())
                controls.state.map(::islandPayload).distinctUntilChanged().collect { host.publish(it, icon) }
            }
        }
    }

    override fun onHostDetached() {
        super.onHostDetached()
        scope.launch { publishing?.cancel() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun hasExpandedContent(itemKey: String) = itemKey == pageKey && controls.state.value.hasPage

    /**
     * The Island opens the app when a touch gets no answer within about a third
     * of a second, so every touch is answered; this also keeps the page open.
     */
    override fun onSurfaceTouch(itemKey: String, event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) host?.keepAlive(itemKey)
        super.onSurfaceTouch(itemKey, event)
    }

    @Composable
    override fun ExpandedContent(itemKey: String) {
        val state by controls.state.collectAsState()
        val info = hostInfoState.value
        LaunchedEffect(Unit) { controls.refresh() } // each time the page opens
        val density = LocalDensity.current
        val side = with(density) { (info?.expandedPaddingPx ?: 0).toDp() }.takeIf { it > 0.dp }?.coerceIn(8.dp, 32.dp) ?: 16.dp
        IslandTheme(Color(info?.accent ?: DEFAULT_THEME_COLOUR), info?.darkTheme ?: true) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(align = Alignment.Top, unbounded = true)
                    .onSizeChanged { host?.resize(itemKey, it.height) }
                    .islandSnapshot { host?.snapshot(itemKey, it) }
                    .padding(horizontal = side)
                    .padding(bottom = 12.dp),
            ) {
                // Room for the camera.
                Spacer(Modifier.height(with(density) { (info?.cameraClearancePx ?: 0).toDp() }.coerceAtLeast(12.dp)))
                IslandPage(state, controls::tap, controls::nudge, controls::fan)
            }
        }
    }

    private fun homeIcon(): Bitmap {
        val bitmap = createBitmap(96, 96)
        ContextCompat.getDrawable(this, R.drawable.widget_home)!!.mutate().run {
            setTint(android.graphics.Color.WHITE)
            setBounds(0, 0, 96, 96)
            draw(Canvas(bitmap))
        }
        return bitmap
    }
}
