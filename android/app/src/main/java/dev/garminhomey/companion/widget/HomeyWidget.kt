package dev.garminhomey.companion.widget

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.Switch
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders as material3Colours
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.materialkolor.dynamicColorScheme
import dev.garminhomey.companion.MainActivity
import dev.garminhomey.companion.R
import java.util.Date

/**
 * The home-screen widget: the starred devices and groups, in star order, with
 * a switch or Open and Close. It draws from [WidgetStore], never from the
 * app's screen, so it works with the app closed.
 */
class HomeyWidget internal constructor(
    /** False only for the PC screenshots: Robolectric can't draw a widget's scrolling list. */
    private val scrolling: Boolean,
) : GlanceAppWidget() {

    constructor() : this(scrolling = true)

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val startColours = WidgetStore.colours(context)
        val start = WidgetStore.current(context)
        provideContent {
            val snapshot by WidgetStore.changes.collectAsState()
            // Read here, not before provideContent, so a colour change in Settings
            // redraws a running widget too.
            val colours by WidgetStore.colourChanges.collectAsState()
            val chosen = colours ?: startColours
            val seeded = remember(chosen) {
                if (chosen.useSystemColours && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) null
                else seededColours(chosen.themeColour)
            }
            GlanceTheme(colors = seeded ?: GlanceTheme.colors) {
                WidgetContent(snapshot ?: start, scrolling)
            }
        }
    }
}

/** Colours built from the colour picked in Settings, as in the app (phone colours off, or before Android 12). */
private fun seededColours(argb: Int): ColorProviders = material3Colours(
    light = dynamicColorScheme(seedColor = Color(argb), isDark = false),
    dark = dynamicColorScheme(seedColor = Color(argb), isDark = true),
)

class HomeyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HomeyWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetWorker.schedule(context)
        WidgetWorker.refreshNow(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetWorker.cancel(context)
    }
}

/** A refresh after this long is taken as stuck (the phone stopped it), and "Updating…" goes. */
private const val REFRESH_STUCK_MS = 2 * 60 * 1000L

private val openApp: Action get() = actionStartActivity<MainActivity>()

@Composable
fun WidgetContent(snapshot: WidgetSnapshot, scrolling: Boolean = true) {
    val colors = GlanceTheme.colors
    Scaffold(
        backgroundColor = colors.widgetBackground,
        horizontalPadding = 12.dp,
        titleBar = { if (snapshot.configured) Header(snapshot) },
    ) {
        when {
            !snapshot.configured -> Message(
                title = "Open Homey to set up",
                detail = "Tap here, then add Homey's address and API key.",
            )
            snapshot.rows.isEmpty() -> Column(GlanceModifier.fillMaxSize()) {
                ErrorLine(snapshot.error)
                Message(
                    title = when {
                        snapshot.starred == 0 -> "No starred devices"
                        snapshot.updatedAt == 0L -> "Not loaded yet"
                        else -> "Starred devices not found"
                    },
                    detail = if (snapshot.starred == 0) "Tap here, then star devices in Controls."
                    else "Tap refresh, or open Homey.",
                )
            }
            scrolling -> LazyColumn(GlanceModifier.fillMaxSize()) {
                if (snapshot.error != null) item { ErrorLine(snapshot.error) }
                items(snapshot.rows) { row -> SpacedRow(row) }
            }
            else -> Column(GlanceModifier.fillMaxSize()) {
                ErrorLine(snapshot.error)
                snapshot.rows.forEach { SpacedRow(it) }
            }
        }
    }
}

@Composable
private fun Header(snapshot: WidgetSnapshot) {
    val colors = GlanceTheme.colors
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val refreshing = snapshot.refreshingSince > 0 && now - snapshot.refreshingSince < REFRESH_STUCK_MS
    val line = when {
        refreshing -> "Updating…"
        snapshot.updatedAt > 0 -> "Updated " + DateFormat.getTimeFormat(context).format(Date(snapshot.updatedAt))
        else -> "Not updated yet"
    }
    Row(
        GlanceModifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            ImageProvider(R.drawable.widget_home),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.primary),
            modifier = GlanceModifier.size(24.dp),
        )
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.defaultWeight().clickable(openApp)) {
            Text("Homey", style = TextStyle(color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text(line, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)
        }
        CircleIconButton(
            imageProvider = ImageProvider(R.drawable.widget_refresh),
            contentDescription = "Refresh",
            onClick = actionRunCallback<RefreshAction>(),
            backgroundColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
        )
    }
}

@Composable
private fun ErrorLine(error: String?) {
    if (error == null) return
    val colors = GlanceTheme.colors
    Text(
        error,
        style = TextStyle(color = colors.error, fontSize = 12.sp),
        maxLines = 2,
        modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
    )
}

/** Centred text that opens the app when tapped. */
@Composable
private fun Message(title: String, detail: String) {
    val colors = GlanceTheme.colors
    Column(
        GlanceModifier.fillMaxSize().clickable(openApp).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            ImageProvider(R.drawable.widget_home),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.primary),
            modifier = GlanceModifier.size(32.dp),
        )
        Spacer(GlanceModifier.height(8.dp))
        Text(
            title,
            style = TextStyle(color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        )
        Text(
            detail,
            style = TextStyle(color = colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

internal fun iconFor(icon: WidgetIcon): Int = when (icon) {
    WidgetIcon.LIGHT -> R.drawable.widget_light
    WidgetIcon.PLUG -> R.drawable.widget_plug
    WidgetIcon.BLIND -> R.drawable.widget_blind
    WidgetIcon.THERMOSTAT -> R.drawable.widget_thermostat
    WidgetIcon.SENSOR -> R.drawable.widget_sensor
}

@Composable
private fun SpacedRow(row: WidgetRow) {
    Column(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) { RowCard(row) }
}

/** One device or group: icon, name and status (tap opens the app), then its controls. */
@Composable
private fun RowCard(row: WidgetRow) {
    val colors = GlanceTheme.colors
    val lit = row.kind == WidgetKind.SWITCH && row.on
    val back = if (lit) colors.secondaryContainer else colors.surfaceVariant
    val front = if (lit) colors.onSecondaryContainer else colors.onSurfaceVariant
    val canControl = row.targets.isNotEmpty()
    Row(
        GlanceModifier.fillMaxWidth().cornerRadius(20.dp).background(back).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            ImageProvider(iconFor(row.icon)),
            contentDescription = null,
            colorFilter = ColorFilter.tint(if (lit) colors.primary else front),
            modifier = GlanceModifier.size(22.dp),
        )
        Spacer(GlanceModifier.width(10.dp))
        Column(
            GlanceModifier.defaultWeight().clickable(openApp).semantics { contentDescription = "${row.name}, ${row.status}" },
        ) {
            Text(
                row.name,
                style = TextStyle(color = if (lit) colors.onSecondaryContainer else colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Text(
                row.status,
                style = TextStyle(color = if (row.alert) colors.error else front, fontSize = 12.sp),
                maxLines = 1,
            )
        }
        when {
            !canControl -> Unit
            row.kind == WidgetKind.SWITCH -> Switch(
                checked = row.on,
                onCheckedChange = control(row, WidgetAction.TOGGLE),
                modifier = GlanceModifier.semantics { contentDescription = row.name },
            )
            row.kind == WidgetKind.BLIND -> {
                // Open first, as in the app and on the watch.
                Pill("Open", "Open ${row.name}", control(row, WidgetAction.OPEN))
                Spacer(GlanceModifier.width(6.dp))
                Pill("Close", "Close ${row.name}", control(row, WidgetAction.CLOSE))
            }
            else -> Unit
        }
    }
}

/** A small rounded button. */
@Composable
private fun Pill(text: String, description: String, onClick: Action) {
    val colors = GlanceTheme.colors
    Box(
        GlanceModifier.cornerRadius(16.dp).background(colors.primaryContainer).clickable(onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TextStyle(color = colors.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

private val RowKey = ActionParameters.Key<String>("row")
private val ActionKey = ActionParameters.Key<String>("action")

private fun control(row: WidgetRow, action: WidgetAction): Action =
    actionRunCallback<ControlAction>(actionParametersOf(RowKey to row.id, ActionKey to action.id))

/** The refresh button: shows "Updating…" and reads the starred devices from Homey. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetStore.update(context) { it.copy(refreshingSince = System.currentTimeMillis()) }
        WidgetWorker.refreshNow(context)
    }
}

/** A switch, Open or Close: shown straight away, then sent by [WidgetWorker]. */
class ControlAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val rowId = parameters[RowKey] ?: return
        val action = WidgetAction.of(parameters[ActionKey]) ?: return
        val (before, number) = WidgetStore.tap(context, rowId, action) ?: return
        WidgetWorker.send(context, before, action, number)
    }
}
