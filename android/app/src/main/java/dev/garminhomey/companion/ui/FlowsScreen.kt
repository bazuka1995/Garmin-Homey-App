package dev.garminhomey.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.HomeyFlow
import dev.garminhomey.companion.HomeyViewModel
import dev.garminhomey.companion.StarredFlow
import dev.garminhomey.companion.matches

@Composable
fun FlowsScreen(vm: HomeyViewModel, onSetUp: (() -> Unit)?) {
    LaunchedEffect(Unit) { vm.openFlows() }
    FlowsContent(
        flows = vm.flows,
        running = vm.runningFlows,
        started = vm.startedFlows,
        loading = vm.flowsLoading,
        configured = vm.settings.isConfigured,
        error = vm.flowsError,
        message = vm.message,
        onMessageShown = { vm.message = null },
        onRefresh = vm::loadFlows,
        onSetUp = onSetUp,
        onRun = vm::runFlow,
        starred = vm.starredFlows,
        onStar = vm::toggleStarFlow,
    )
}

/** The Flow list itself, without the view model, so it can be previewed and tested. */
@Composable
fun FlowsContent(
    flows: List<HomeyFlow>,
    running: Set<String>,
    started: Set<String>,
    loading: Boolean,
    configured: Boolean,
    error: String?,
    message: String?,
    onMessageShown: () -> Unit,
    onRefresh: () -> Unit,
    /** Opens Settings; null when Settings is already on screen beside this one. */
    onSetUp: (() -> Unit)?,
    onRun: (HomeyFlow) -> Unit,
    /** Flows starred for the watch. */
    starred: List<StarredFlow> = emptyList(),
    onStar: (HomeyFlow) -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = MaterialTheme.colorScheme

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = colors.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Flows") },
                subtitle = {
                    if (flows.isNotEmpty()) {
                        Text("${flows.size} ${if (flows.size == 1) "flow" else "flows"} you can start")
                    }
                },
                actions = {
                    FilledTonalIconButton(onClick = onRefresh, enabled = configured) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfaceContainer,
                    scrolledContainerColor = colors.surfaceContainer,
                ),
                scrollBehavior = scroll,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = BottomBarSpace - 24.dp)) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                flows.isEmpty() && loading -> LoadingIndicator(Modifier.align(Alignment.Center).size(72.dp))
                flows.isEmpty() -> FlowsEmptyState(configured, error, onSetUp, Modifier.align(Alignment.Center))
                else -> FlowList(flows, running, started, loading, onRun, starred, onStar)
            }
        }
    }
}

@Composable
private fun FlowList(
    flows: List<HomeyFlow>,
    running: Set<String>,
    started: Set<String>,
    loading: Boolean,
    onRun: (HomeyFlow) -> Unit,
    starred: List<StarredFlow>,
    onStar: (HomeyFlow) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
    ) {
        item(key = "progress") {
            Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(8.dp)) {
                if (loading) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        flows.groupBy { it.folder }.forEach { (folder, inFolder) ->
            item(key = "folder:$folder") { SectionTitle(folder.ifBlank { "Other" }) }
            itemsIndexed(inFolder, key = { _, it -> (if (it.advanced) "a:" else "f:") + it.id }) { index, flow ->
                FlowCard(
                    flow = flow,
                    index = index,
                    count = inFolder.size,
                    running = flow.id in running,
                    started = flow.id in started,
                    onRun = { onRun(flow) },
                    starred = starred.any { it.matches(flow) },
                    onStar = { onStar(flow) },
                    modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                )
            }
        }
        item(key = "footer") {
            Text(
                "Only Flows that start with “This Flow is started” can be run from here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun FlowCard(
    flow: HomeyFlow,
    index: Int,
    count: Int,
    running: Boolean,
    started: Boolean,
    onRun: () -> Unit,
    starred: Boolean,
    onStar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // Normal Flows in the secondary colour on a cookie, Advanced Flows in tertiary on a flower.
    val (icon, shape) = if (flow.advanced) Icons.Rounded.AccountTree to MaterialShapes.Flower
    else Icons.Rounded.Bolt to MaterialShapes.Cookie9Sided
    val iconBack = if (flow.advanced) colors.tertiaryContainer else colors.secondaryContainer
    val iconFront = if (flow.advanced) colors.onTertiaryContainer else colors.onSecondaryContainer

    Card(
        shape = groupShape(index, count),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceBright, contentColor = colors.onSurface),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeIcon(icon, shape.toShape(), iconBack, iconFront)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text(flow.name, style = MaterialTheme.typography.titleMedium)
                if (flow.advanced) {
                    Text(
                        "Advanced Flow",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.tertiary,
                    )
                }
            }
            RunButton(running, started, onRun)
            IconButton(onClick = onStar) {
                Icon(
                    if (starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = if (starred) "Remove from watch" else "Show on watch",
                    tint = if (starred) colors.primary else LocalContentColor.current.copy(alpha = 0.6f),
                )
            }
        }
    }
}

/** Run, a spinner while Homey starts the Flow, then a check for a moment. */
@Composable
private fun RunButton(running: Boolean, started: Boolean, onRun: () -> Unit) {
    val size = Modifier.size(ButtonDefaults.IconSize)
    val inner: @Composable () -> Unit = {
        when {
            running -> LoadingIndicator(size, color = LocalContentColor.current)
            started -> Icon(Icons.Rounded.Check, contentDescription = null, modifier = size)
            else -> Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = size)
        }
        Text(if (started) "Started" else "Run", modifier = Modifier.padding(start = 8.dp))
    }
    val width = Modifier.widthIn(min = 112.dp)
    if (started) {
        Button(onClick = onRun, modifier = width) { inner() }
    } else {
        // Stays enabled while running so it doesn't flash grey; the view model ignores a second tap.
        FilledTonalButton(onClick = onRun, modifier = width) { inner() }
    }
}

@Composable
private fun FlowsEmptyState(configured: Boolean, error: String?, onSetUp: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.padding(32.dp).padding(bottom = BottomBarSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ShapeIcon(
            if (error != null) Icons.Rounded.Lock else Icons.Rounded.AccountTree,
            MaterialShapes.SoftBurst.toShape(),
            container = colors.tertiaryContainer,
            content = colors.onTertiaryContainer,
            size = 96.dp,
        )
        Text(
            when {
                !configured -> "Connect your Homey"
                error != null -> "Can't load Flows"
                else -> "No Flows to start"
            },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            when {
                !configured && onSetUp == null -> "Add Homey's address and an API key in Settings, on the right."
                !configured -> "Add Homey's address and an API key to get started."
                error != null -> error
                else -> "Only Flows that start with “This Flow is started” can be run from here. Add that card to a Flow in the Homey app, then tap refresh."
            },
            textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant,
        )
        if (!configured && onSetUp != null) {
            Button(onClick = onSetUp, modifier = Modifier.padding(top = 8.dp)) { Text("Open settings") }
        }
    }
}
