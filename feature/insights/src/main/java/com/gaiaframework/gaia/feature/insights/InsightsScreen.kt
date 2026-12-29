package com.gaiaframework.gaia.feature.insights

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.gaiaframework.gaia.core.domain.features.InsightDiscussion
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
fun InsightsScreen(
    model: InsightsViewModel,
    destination: InsightDestination,
    navigate: (String, String?) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val registration by model.pushState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, destination, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.resume(destination)
            launch {
                model.changes.collectLatest { accessChanged ->
                    if (!accessChanged) delay(350)
                    model.refreshVisible(accessChanged)
                }
            }
            while (true) {
                delay(60_000)
                model.refreshVisible()
            }
        }
    }
    InsightsContent(state.copy(pushStatus = registration.status), model::onAction, model.discussion, navigate)
}

@Composable
fun InsightsContent(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    discussion: InsightDiscussion,
    navigate: (String, String?) -> Unit,
) {
    BackHandler(enabled = state.hasBackAction) { dispatch(InsightsAction.Back) }
    val settingsList = rememberLazyListState()
    LaunchedEffect(state.settingsOpen) {
        if (!state.settingsOpen) settingsList.scrollToItem(0)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = state.maxContentWidth).fillMaxSize()) {
            InsightHeader(state, dispatch)
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                state.settingsOpen -> {
                    state.settings?.let { InsightSettingsPanel(it, state, settingsList, dispatch, navigate) }
                }
                state.reviewPage == InsightReviewPage.Quiet && state.settings != null -> {
                    QuietPage(state, state.settings.preferences, dispatch)
                }
                state.settings != null -> {
                    InsightBody(state, dispatch, discussion, navigate)
                }
            }
        }
    }
    InsightDialogs(state, dispatch, navigate)
    PlanningSheet(state, dispatch)
}

private val InsightsUiState.hasBackAction get() = settingsOpen || detail != null || receipt != null || reviewPage != null

private val InsightsUiState.maxContentWidth
    get() = if (!settingsOpen && (detail != null || reviewPage == InsightReviewPage.Quiet)) 1440.dp else 800.dp

@Composable
private fun InsightHeader(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.hasBackAction) {
                GaiaIconButton("Back to insights", Icons.AutoMirrored.Outlined.ArrowBack, { dispatch(InsightsAction.Back) })
            }
            Text(
                if (state.settingsOpen) "Insight settings" else state.reviewPage?.label ?: "Insights",
                Modifier.weight(1f).semantics { heading() },
                style = if (state.reviewPage == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            )
            GaiaIconButton("Refresh insights", Icons.Outlined.Refresh, { dispatch(InsightsAction.Reload) })
            if (!state.settingsOpen) GaiaIconButton("Insight settings", Icons.Outlined.Settings, { dispatch(InsightsAction.Settings) })
        }
        InsightNotice(state, dispatch)
    }
}

@Composable
private fun InsightNotice(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
) {
    (state.error ?: state.notice)?.let {
        Text(
            it,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (state.error != null && state.settings == null) {
        OutlinedButton({ dispatch(InsightsAction.Reload) }, enabled = !state.busy) { Text("Reload insights") }
    }
}

@Composable
private fun InsightBody(
    state: InsightsUiState,
    dispatch: (InsightsAction) -> Unit,
    discussion: InsightDiscussion,
    navigate: (String, String?) -> Unit,
) {
    val listState = rememberLazyListState()
    // Keep the selected section when a narrow screen replaces the list with a linked detail.
    var section by remember(state.scope, state.reviewPage) {
        mutableStateOf(if (state.reviewDelivery) GoalsSection.Learning else GoalsSection.Goals)
    }
    LaunchedEffect(state.scope, state.feed, state.reviewPage, section) { listState.scrollToItem(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 800.dp
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (split || state.detail == null) {
                Box(Modifier.weight(1f)) {
                    when (state.reviewPage) {
                        InsightReviewPage.Updates -> UpdatesList(state, listState, dispatch)
                        InsightReviewPage.Goals -> GoalsPage(state, listState, dispatch, section) { section = it }
                        else -> InsightList(state, listState, dispatch)
                    }
                }
            }
            state.detail?.let { item ->
                Box(Modifier.weight(1.2f)) { InsightDetail(item, state, dispatch, discussion, navigate) }
            }
        }
    }
}
