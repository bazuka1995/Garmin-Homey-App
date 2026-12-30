package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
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
 * own bar) and Settings on the right. On a foldable the split sits exactly on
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
