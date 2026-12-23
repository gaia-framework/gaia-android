package com.gaiaframework.gaia.feature.chats

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.ui.voice.LocalSubagentAuthorizationScope

val LocalConversationSubagents = staticCompositionLocalOf<SubagentsViewModel?> { null }

@Composable
internal fun ConversationSubagentsOption(onDismiss: () -> Unit) {
    val model = LocalConversationSubagents.current ?: return
    val state by model.state.collectAsStateWithLifecycle()
    val active = state.taskGroups.firstOrNull { it.teamMode && it.parent.id == state.activeParent?.id }
    TextButton(onClick = {
        onDismiss()
        model.setInspectorOpen(true, conversationOverview = true, focusedParentRunId = active?.parent?.id)
    }, modifier = Modifier.testTag("ConversationSubagents")) {
        Text(if (active != null) "Agent Team" else state.inspectorTitle)
    }
}

@Composable
internal fun ConversationSubagents(
    displayState: ChatsUiState,
    onOpenLink: (String) -> Unit,
    viewModel: SubagentsViewModel? = null,
    content: @Composable () -> Unit,
) {
    val conversation = displayState.selectedConversationId
    if (conversation == null) {
        content()
        return
    }
    val model =
        viewModel
            ?: LocalConversationSubagents.current
            ?: hiltViewModel<SubagentsViewModel>(key = "conversation-subagents:${LocalSubagentAuthorizationScope.current}:$conversation")
    val state by model.state.collectAsStateWithLifecycle()
    val open by model.inspectorOpen.collectAsStateWithLifecycle()
    val teamRun = displayState.activeRunId.takeIf { displayState.effectiveTeam != null }
    LifecycleStartEffect(conversation, teamRun) {
        model.observe(conversation, teamRun.takeUnless { open }, inspect = open)
        onStopOrDispose { model.stopObserving() }
    }
    CompositionLocalProvider(LocalConversationSubagents provides model) { content() }
    if (open) SubagentsContent(state, onOpenLink, { model.setInspectorOpen(false) }, model, displayState)
}

@Composable
internal fun ConversationRunSubagents(
    model: SubagentsViewModel,
    parentRunId: String?,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val group = state.taskGroups.firstOrNull { it.parent.id == parentRunId }
    val children =
        if (state.parentRunId ==
            parentRunId
        ) {
            state.workers
        } else {
            state.taskGroups
                .firstOrNull { it.parent.id == parentRunId }
                ?.workers
                .orEmpty()
        }
    TextButton(onClick = {
        model.setInspectorOpen(true, conversationOverview = true, focusedParentRunId = parentRunId)
    }, modifier = Modifier.testTag("RunSubagents:$parentRunId")) {
        Text(
            group?.team?.let {
                val status = if (children.any { child -> child.needsApprovalReview }) "Needs approval" else it.status.label()
                "Agent Team · $status"
            } ?: if (group?.teamMode == true) "Agent Team" else subagentRunLabel(children),
        )
    }
}

internal fun subagentRunLabel(workers: List<Subagent>): String {
    val active = workers.count { workerStatus(it) in ACTIVE_SUBAGENT_LABELS }
    return when {
        workers.any { it.needsApprovalReview } -> "Subagents · Needs approval"
        active > 0 -> "Subagents - $active active"
        else -> "Subagents"
    }
}

private val ACTIVE_SUBAGENT_LABELS = setOf("Working", "Queued", "Waiting", "Needs approval", "Closing")
