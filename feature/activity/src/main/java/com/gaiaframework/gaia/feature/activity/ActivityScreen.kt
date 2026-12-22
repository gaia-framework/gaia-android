package com.gaiaframework.gaia.feature.activity

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.domain.features.ActivityIssue
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.ui.DeskShortcut
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
fun ActivityScreen(
    model: ActivityViewModel,
    entry: ActivityEntry,
    pinned: Boolean,
    onPin: (Boolean) -> Unit,
    navigate: (String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Only restore opaque navigation. Rehydrate evidence, permissions and actions under the current session.
    var selected by rememberSaveable { mutableStateOf(entry.id) }
    var section by rememberSaveable { mutableStateOf(ActivitySection.Now) }
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.resume(selected, section, entry.input)
            try {
                model.updates.collectLatest {
                    delay(300)
                    model.refresh()
                }
            } finally {
                model.context.clear()
                model.appointments.dismiss()
            }
        }
    }
    LaunchedEffect(state.selected, state.section) {
        // Before RESUMED the placeholder view state must not erase a restored deep link.
        if (model.initialized) {
            selected = state.selected
            section = state.section
        }
    }
    val onBack = planningBackAction(state, model)
    BackHandler(state.canGoBack, onBack)
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Header(state, model, pinned, onPin, onBack)
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.issue?.let { Notice(it.explanation()) }
            state.notice?.let { Notice(it) }
            ActivityBody(state, model, navigate)
        }
    }
    ActivitySelectionDialog(model.context)
    state.handoff?.let { HandoffDialog(it, state, model) }
}

@Composable
private fun ActivityBody(
    state: ActivityState,
    model: ActivityViewModel,
    navigate: (String) -> Unit,
) {
    val feed = rememberLazyListState()
    val form = rememberLazyListState()
    LaunchedEffect(state.section, state.filter) { feed.scrollToItem(0) }
    when {
        state.panel != null -> PlanningScreen(state, model, navigate)
        state.review != null -> DecisionScreen(state, state.review, model)
        state.selected != null ->
            key(state.selected) {
                state.assignment?.let { AssignmentScreen(state, it, model, navigate) }
            }
        state.draft != null -> DraftScreen(state, state.draft, model, form)
        else -> ActivityFeed(state, model, feed, navigate)
    }
}

@Composable
private fun Header(
    state: ActivityState,
    model: ActivityViewModel,
    pinned: Boolean,
    onPin: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.canGoBack) {
            IconButton(onClick = onBack, enabled = !state.busy) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
            }
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(state.heading(), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (!state.canGoBack) Supporting("Work GAIA is doing for you.")
        }
        if (!state.canGoBack) {
            DeskShortcut(iconOnly = true)
            IconToggleButton(pinned, onPin) {
                Icon(Icons.Outlined.PushPin, if (pinned) "Unpin Activity from Home" else "Pin Activity to Home")
            }
        }
        if (state.canRefresh) {
            IconButton(onClick = { model.refresh() }, enabled = !state.busy) {
                Icon(Icons.Outlined.Refresh, "Refresh activity")
            }
        }
    }
}

private fun ActivityState.heading(): String =
    when {
        panel != null -> panel.heading
        review != null -> "Review decision"
        assignment?.item?.status == "proposed" -> "Review plan"
        selected != null -> "Assignment"
        draft != null -> "Delegate"
        else -> "Activity"
    }

@Composable
internal fun ActivityCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun SectionTitle(label: String) {
    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun Supporting(label: String) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Notice(label: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            label,
            Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal fun ActivityIssue.explanation(): String =
    when (this) {
        ActivityIssue.Unsupported -> "This server does not support this version of Activity."
        ActivityIssue.Conflict -> "This changed on another device. Refresh and review the latest version."
        ActivityIssue.Unavailable -> "Access expired or this item is no longer available."
        ActivityIssue.Offline -> "Offline. Information may be out of date. Reconnect and refresh."
        ActivityIssue.Rejected -> "Request declined. Check your destination, steps, permissions or code."
        ActivityIssue.Busy -> "The server is busy. Refresh in a moment to check the latest status."
    }
