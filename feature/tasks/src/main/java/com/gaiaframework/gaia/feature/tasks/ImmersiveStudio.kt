package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun StudioAction(
    label: String,
    icon: ImageVector,
    compact: Boolean,
    click: () -> Unit,
) {
    if (compact) {
        IconButton(onClick = click) { Icon(icon, contentDescription = label) }
    } else {
        TextButton(onClick = click) { Text(label) }
    }
}

@Composable
internal fun ImmersiveStudio(
    mode: MutableState<StudioMode>,
    canvas: @Composable (Modifier) -> Unit,
    tools: @Composable () -> Unit,
    inspect: @Composable () -> Unit,
    outcome: String?,
) {
    Box(Modifier.fillMaxSize()) {
        canvas(Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.TopCenter).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CanvasPalette {
                FilledTonalIconButton(onClick = { mode.value = StudioMode.Fullscreen }) {
                    Icon(Icons.Outlined.FullscreenExit, "Exit immersive mode")
                }
                Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) { tools() }
                IconButton(onClick = { mode.value = StudioMode.Inspecting }) {
                    Icon(Icons.Outlined.Tune, "Show inspector")
                }
            }
            if (outcome != null) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        "Choose a destination for $outcome",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (mode.value == StudioMode.Inspecting) {
        InspectorSheet(inspect) { mode.value = StudioMode.Immersive }
    }
}

@Composable
private fun CanvasPalette(content: @Composable RowScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun ImmersiveNavigation(
    selection: CanvasSelection,
    diagram: WorkflowDiagram,
    modifier: Modifier = Modifier,
) {
    val camera = selection.camera
    val current = diagram.nodes.find { it.id == selection.selected }
    val target = current ?: diagram.nodes.find { it.id == diagram.entry }
    Box(modifier.padding(12.dp)) {
        CanvasPalette {
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { camera.transform(camera.size / 2f, Offset.Zero, 0.8f) }) {
                    Icon(Icons.Outlined.Remove, "Zoom out")
                }
                ZoomPercentage(camera)
                IconButton(onClick = { camera.transform(camera.size / 2f, Offset.Zero, 1.25f) }) {
                    Icon(Icons.Outlined.Add, "Zoom in")
                }
                IconButton(onClick = { camera.fit(diagram.nodes, camera.size.x, camera.size.y, selection.connecting) }) {
                    Icon(Icons.Outlined.FitScreen, "Fit")
                }
                IconButton(
                    onClick = { target?.let { camera.center(it.position, camera.size.x, camera.size.y) } },
                    enabled = target != null,
                ) { Icon(Icons.Outlined.MyLocation, if (current == null) "Entry" else "Focus") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InspectorSheet(
    inspect: @Composable () -> Unit,
    close: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Inspector", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close inspector") }
        }
        HorizontalDivider()
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        ) { inspect() }
    }
}
