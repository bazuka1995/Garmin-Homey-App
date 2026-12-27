package dev.garminhomey.companion.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

enum class Tab(val label: String, val icon: ImageVector) {
    CONTROLS("Controls", Icons.Rounded.Home),
    FLOWS("Flows", Icons.Rounded.AccountTree),
    SORTING("Sorting", Icons.AutoMirrored.Rounded.Sort),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

/** The tabs of the left pane when unfolded: Settings has the right pane to itself. */
val LeftPaneTabs = listOf(Tab.CONTROLS, Tab.FLOWS, Tab.SORTING)

/** Wide enough for both screens side by side, e.g. a Fold's inner screen. */
val TwoPaneMinWidth = 600.dp

/**
 * Two screens at once: Controls, Flows or Sorting on the left (a [HomeyFrame] with its
 * own pill) and Settings on the right. On a foldable the split sits exactly on
 * the hinge, so neither screen crosses it; elsewhere it's down the middle.
 */
@Composable
fun TwoPaneFrame(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val hinge = currentWindowAdaptiveInfoV2().windowPosture.hingeList.firstOrNull { it.isVertical }
        val leftWidth: Dp
        val gap: Dp
        if (hinge != null && hinge.bounds.left > 0f && hinge.bounds.right < constraints.maxWidth) {
            leftWidth = with(density) { hinge.bounds.left.toDp() }
            gap = with(density) { hinge.bounds.width.toDp() }
        } else {
            leftWidth = maxWidth / 2
            gap = 0.dp
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(leftWidth).fillMaxHeight()) { left() }
            Spacer(Modifier.width(gap))
            Box(Modifier.weight(1f).fillMaxHeight()) { right() }
        }
    }
}

/**
 * The whole app frame: the current tab's screen, fading between tabs, with
 * the floating pill over the bottom.
 */
@Composable
fun HomeyFrame(
    tab: Tab,
    onTab: (Tab) -> Unit,
    onSendToWatch: () -> Unit,
    tabs: List<Tab> = Tab.entries,
    screen: @Composable (Tab) -> Unit,
) {
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
            label = "tab",
        ) { current -> screen(current) }
        HomeyBottomBar(
            selected = tab,
            onSelect = onTab,
            onSendToWatch = onSendToWatch,
            tabs = tabs,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        )
    }
}

/**
 * The floating pill at the bottom: the [tabs], and a "Send to watch" button
 * beside it. The selected tab sits in a lighter pill with its name.
 */
@Composable
fun HomeyBottomBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onSendToWatch: () -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<Tab> = Tab.entries,
) {
    // Room for every icon plus the longest label, so the pill never changes
    // size (and, being centred, never shifts) when the tab changes.
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val widestLabel = with(LocalDensity.current) {
        tabs.maxOf { measurer.measure(it.label, labelStyle, maxLines = 1).size.width }.toDp()
    }
    val iconsWidth = TabItemWidth * tabs.size + TabSpacing * (tabs.size - 1)
    val labelledWidth = iconsWidth + LabelGap + widestLabel + 2.dp
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // With big text or on a narrow screen the pill and the watch button would
        // run off both sides: only icons then.
        val labels = labelledWidth + AroundTabs <= maxWidth
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            floatingActionButton = {
                FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = onSendToWatch) {
                    Icon(Icons.Rounded.Watch, contentDescription = "Send to watch")
                }
            },
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(TabSpacing, Alignment.CenterHorizontally),
                modifier = Modifier.width(if (labels) labelledWidth else iconsWidth),
            ) {
                tabs.forEach { tab ->
                    TabItem(tab, selected = tab == selected, label = labels, onClick = { onSelect(tab) })
                }
            }
        }
    }
}

/** A tab without its label: 14 dp padding, the 24 dp icon, 14 dp padding. */
private val TabItemWidth = 52.dp
private val TabSpacing = 4.dp
private val LabelGap = 8.dp
/** What the pill adds beside its tabs: its own padding, the gap and the watch button. */
private val AroundTabs = 80.dp

@Composable
private fun TabItem(tab: Tab, selected: Boolean, label: Boolean, onClick: () -> Unit) {
    // The same smooth curve for the label growing and shrinking (no spring
    // overshoot), so the old and new labels trade width in step.
    val spatial = tween<IntSize>(durationMillis = 250, easing = FastOutSlowInEasing)
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (selected) colors.primary else colors.primaryContainer.copy(alpha = 0f),
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tab container",
    )
    val content by animateColorAsState(
        if (selected) colors.onPrimary else colors.onPrimaryContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tab content",
    )
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = container,
        contentColor = content,
        modifier = Modifier.height(48.dp).semantics { role = Role.Tab },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp),
        ) {
            Icon(tab.icon, contentDescription = if (selected && label) null else tab.label, modifier = Modifier.size(24.dp))
            AnimatedVisibility(
                visible = selected && label,
                enter = fadeIn() + expandHorizontally(spatial),
                exit = fadeOut() + shrinkHorizontally(spatial),
            ) {
                Text(
                    tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = LabelGap),
                )
            }
        }
    }
}
