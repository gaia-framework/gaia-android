package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.RunInspection
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InspectionSheet(
    state: InspectionState,
    controller: RunInspectorController,
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val wide = with(density) { window.width.toDp() >= 840.dp * fontScale.coerceAtLeast(1f) }
    if (wide) {
        Dialog(onDismissRequest = controller::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                Modifier.padding(28.dp).widthIn(max = 1120.dp).fillMaxSize(),
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                InspectorContent(state, controller, true)
            }
        }
    } else {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = state.conversation != null)
        val scope = rememberCoroutineScope()
        ModalBottomSheet(
            onDismissRequest = controller::close,
            sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            InspectorContent(
                state,
                controller,
                false,
                if (sheet.hasPartiallyExpandedState && sheet.currentValue != SheetValue.Expanded) {
                    { scope.launch { sheet.expand() } }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun InspectorContent(
    state: InspectionState,
    controller: RunInspectorController,
    wide: Boolean,
    expand: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            state.previous?.let { label ->
                IconButton(onClick = controller::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, label) }
            }
            Text(
                if (state.overview) "Conversation" else "Run inspector",
                Modifier.weight(1f).padding(start = 6.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (expand != null) {
                IconButton(onClick = expand) { Icon(Icons.Outlined.UnfoldMore, "Expand inspector") }
            }
            IconButton(onClick = controller::refresh, enabled = !state.busy) {
                Icon(Icons.Outlined.Refresh, if (state.overview) "Refresh conversation" else "Refresh run")
            }
            IconButton(onClick = controller::close) { Icon(Icons.Outlined.Close, "Close inspector") }
        }

        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        if (state.notice != null) {
            Text(
                state.notice,
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        state.conversation?.let { ConversationInspector(it, state, controller, wide) }
        InspectorPages(state, controller, wide)
    }
}

@Composable
private fun InspectorPages(
    state: InspectionState,
    controller: RunInspectorController,
    wide: Boolean,
) {
    // Keep the parent viewport while a child is open. Popping a run drops its layout.
    state.path.forEach { id ->
        key(id) {
            val layout = remember { InspectionLayout() }
            state.run?.takeIf { it.runId == id }?.let { run -> InspectorLists(run, state.busy, controller, wide, layout) }
        }
    }
}

private class InspectionLayout {
    val summary = LazyListState()
    val details = LazyListState()
    var expanded by mutableStateOf(setOf("Agent team", "Timeline"))
        private set

    fun toggle(title: String) {
        expanded = if (title in expanded) expanded - title else expanded + title
    }
}

@Composable
private fun InspectorLists(
    run: RunInspection,
    busy: Boolean,
    controller: RunInspectorController,
    wide: Boolean,
    layout: InspectionLayout,
) {
    val expanded = layout.expanded
    val toggle = layout::toggle
    val team = remember(run) { run.team?.let { TeamInspectionView(it, run) } }
    val details: LazyListScope.() -> Unit = {
        if (team != null) teamDetails(team, controller::show, expanded, toggle)
        inspectionDetails(run, controller, expanded, toggle)
    }
    val contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    if (wide) {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(0.38f).testTag("inspection-summary"), state = layout.summary, contentPadding = contentPadding) {
                item { Summary(run, busy, controller::rate) }
                usageAndContext(run, controller, busy, expanded, toggle)
            }
            VerticalDivider()
            LazyColumn(
                Modifier.weight(0.62f).testTag("inspection-details"),
                state = layout.details,
                contentPadding = contentPadding,
                content = details,
            )
        }
    } else {
        LazyColumn(Modifier.fillMaxSize().testTag("inspection-details"), state = layout.details, contentPadding = contentPadding) {
            item { Summary(run, busy, controller::rate) }
            details()
            usageAndContext(run, controller, busy, expanded, toggle)
        }
    }
}
