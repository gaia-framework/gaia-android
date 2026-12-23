package com.gaiaframework.gaia.core.ui.voice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.window.core.layout.WindowSizeClass
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.domain.voice.VoiceSubagentActivity
import com.gaiaframework.gaia.core.domain.voice.needsVoiceClarification
import com.gaiaframework.gaia.core.model.RunExecutionPause
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.R
import com.gaiaframework.gaia.core.ui.SourcePreviewSheet
import com.gaiaframework.gaia.core.ui.rememberDeskScheduleReview

/** Presentation only. The call owner keeps observations and uncertain decisions alive. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceActivity(
    sessionId: String?,
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
    cameraDialog: @Composable ((() -> Unit)?) -> Unit,
) {
    var open by rememberSaveable(sessionId) { mutableStateOf(false) }
    var selected by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var openedBefore by remember { mutableStateOf(false) }
    var childParent by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    val childInspector = LocalVoiceSubagentInspector.current
    val focus = remember { FocusRequester() }
    val active = review.tasks.filterNot { it.isFinished() }
    val attention = review.needsAttention()
    val showActivity = {
        selected = initialSelection(active, review.tasks, selected)
        openedBefore = true
        open = true
    }
    cameraDialog(showActivity.takeIf { attention })
    if (review.tasks.isEmpty()) return

    LaunchedEffect(open) { if (!open && openedBefore) focus.requestFocus() }
    TextButton(
        modifier = Modifier.focusRequester(focus).semantics { contentDescription = "Call activity" },
        onClick = showActivity,
    ) {
        Text(activityLabel(active.size, attention))
    }

    val inspected = review.tasks.firstOrNull { it.run.id == childParent }
    if (inspected != null && childInspector != null && sessionId != null) {
        childInspector(VoiceSubagentInspection(sessionId, inspected.run.conversationId, inspected.run.id)) {
            childParent = null
            open = true
        }
        return
    }
    if (!open) return

    val close = { open = false }
    val content: @Composable () -> Unit = {
        VoiceActivityContent(
            review,
            selected,
            { selected = it },
            close,
            onReview,
            if (childInspector == null) {
                null
            } else {
                { task ->
                    childParent = task.run.id
                    open = false
                }
            },
        )
    }

    VoiceActivityWindow(close, content)
}

private fun initialSelection(
    active: List<RunRecovery>,
    tasks: List<RunRecovery>,
    selected: String?,
) = active.singleOrNull()?.run?.id ?: selected ?: tasks.singleOrNull()?.run?.id

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceActivityWindow(
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    val wide = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    if (wide) {
        Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier =
                    Modifier
                        .padding(24.dp)
                        .widthIn(max = 960.dp)
                        .fillMaxWidth()
                        .fillMaxHeight(0.88f)
                        .imePadding(),
                shape = MaterialTheme.shapes.extraLarge,
            ) { content() }
        }
    } else {
        ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxHeight(0.9f).imePadding()) { content() }
        }
    }
}

private fun VoiceReviewState.needsAttention(): Boolean {
    if (tasks.isEmpty()) return false
    return subagents.values.any { it.needsAttention } ||
        tasks.any {
            !it.isFinished() &&
                (it.pendingApproval != null || it.needsVoiceClarification() || it.run.id in unconfirmedDecisions || it.hasExecutionPause())
        }
}

private fun RunRecovery.hasExecutionPause(): Boolean = RunExecutionPause.from(run.status, statusDetail ?: run.statusDetail) != null

@Composable
@Suppress("LongParameterList") // Presentation callbacks keep call review and child inspection ownership explicit.
private fun VoiceActivityContent(
    review: VoiceReviewState,
    selected: String?,
    select: (String?) -> Unit,
    close: () -> Unit,
    onReview: (VoiceReviewAction) -> Unit,
    onInspect: ((RunRecovery) -> Unit)?,
) {
    val wide =
        currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) &&
            LocalDensity.current.fontScale < 1.5f
    val task = review.tasks.find { it.run.id == selected }
    VoiceSourcePreview(review, onReview)
    val back = !wide && review.tasks.size > 1
    val showList = task == null || wide && review.tasks.size > 1
    BackHandler(enabled = back && task != null) { select(null) }
    Column(Modifier.fillMaxSize().testTag("voice.activity.sheet").semantics { paneTitle = "Activity" }) {
        ActivityHeader(back && task != null, { select(null) }, close)
        HorizontalDivider()
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (showList) {
                VoiceActivityList(
                    review.tasks,
                    select,
                    selected,
                    Modifier.weight(0.65f),
                )
            }

            if (task != null) {
                // Changing requests must cancel a press already in progress and start at the new preview.
                key(task.run.id, task.pendingApproval) {
                    VoiceActivityTask(task, review, onReview, Modifier.weight(1f), onInspect)
                }
            }
        }
    }
}

@Composable
private fun ActivityHeader(
    showBack: Boolean,
    onBack: () -> Unit,
    close: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showBack) {
            GaiaIconButton(stringResource(R.string.gaia_ui_back_to_tasks), Icons.AutoMirrored.Outlined.ArrowBack, onBack)
        }
        Text(
            stringResource(R.string.gaia_ui_activity),
            modifier = Modifier.weight(1f).padding(vertical = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        GaiaIconButton(stringResource(R.string.gaia_ui_close_activity), Icons.Outlined.Close, close)
    }
}

@Composable
private fun VoiceActivityList(
    tasks: List<RunRecovery>,
    select: (String) -> Unit,
    selectedId: String?,
    modifier: Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tasks.forEach { item ->
            val selected = item.run.id == selectedId
            GaiaCard(
                onClick = { select(item.run.id) },
                modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
                colors =
                    CardDefaults.cardColors(
                        containerColor =
                            if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            item.activityTitle(),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            item.activityStatus(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun VoiceActivityTask(
    task: RunRecovery,
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
    modifier: Modifier,
    onInspect: ((RunRecovery) -> Unit)?,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(task.activityTitle(), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Text(task.activityStatus(), Modifier.testTag("voice.activity.status"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val schedules = rememberDeskScheduleReview(task.pendingApproval)
        VoiceActivityDetails(task, onReview, schedules)
        task.run.errorMessage
            ?.takeUnless { task.hasExecutionPause() }
            ?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val children = review.subagents[task.run.id]
        if (children != null && onInspect != null && children.hasInspectableActivity()) {
            TextButton(onClick = { onInspect(task) }, modifier = Modifier.testTag("voice.subagents:${task.run.id}")) {
                Text("Subagents (${children.workers.size})${if (children.needsAttention) " · Needs attention" else ""}")
            }
            children.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        VoiceActivityActions(task, review, onReview, schedules)
    }
}

private fun VoiceSubagentActivity.hasInspectableActivity() = workers.isNotEmpty() || error != null

internal fun RunRecovery.isFinished() = run.status in setOf(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.CANCELLED)

internal fun RunRecovery.activityTitle() =
    pendingApproval?.summary
        ?: partialContent.firstOrNull { it.type == "tool_invocation" }?.let { it.functionName ?: it.toolId }
        ?: "Task"

internal fun RunRecovery.activityStatus() =
    when {
        run.status == RunStatus.COMPLETED -> "Completed"
        run.status == RunStatus.CANCELLED -> "Cancelled"
        run.status == RunStatus.FAILED -> "Failed"
        needsVoiceClarification() -> "Needs clarification"
        pendingApproval != null -> "Needs approval"
        run.status == RunStatus.QUEUED -> "Queued"
        run.status == RunStatus.UNKNOWN -> "Checking status"
        else -> pausedOrWorkingLabel()
    }

private fun RunRecovery.pausedOrWorkingLabel(): String =
    RunExecutionPause.from(run.status, statusDetail ?: run.statusDetail)?.label ?: "Working"

private fun activityLabel(
    count: Int,
    attention: Boolean,
) = "Activity${if (count == 0) "" else " ($count)"}${if (attention) " · Needs attention" else ""}"

@Composable
private fun VoiceSourcePreview(
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
) {
    review.preview?.let { preview ->
        SourcePreviewSheet(preview, { onReview(VoiceReviewAction.Preview()) })
    }
}
