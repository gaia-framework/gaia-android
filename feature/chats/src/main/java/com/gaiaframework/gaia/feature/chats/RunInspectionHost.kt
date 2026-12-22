package com.gaiaframework.gaia.feature.chats

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalInspector = staticCompositionLocalOf<RunInspectorController?> { null }
internal val LocalConversationInspector = staticCompositionLocalOf<RunInspectorController?> { null }
private val LocalExperience = staticCompositionLocalOf<ChatExperience?> { null }

// Saved assistant messages need not carry a run ID. Only use an exact result match from this conversation.
internal fun ChatsUiState.inspectionRunId(message: ConversationMessage): String? {
    if (message.role != "assistant") return null
    return subagentParent(message) ?: runs
        .firstOrNull {
            it.resultMessageId == message.id && it.conversationId == selectedConversationId
        }?.id
}

@Composable
internal fun RunInspectionHost(
    inspector: RunInspectorController?,
    conversation: String?,
    content: @Composable () -> Unit,
) {
    if (inspector == null) {
        content()
        return
    }
    val state by inspector.state.collectAsStateWithLifecycle()
    DisposableEffect(inspector, conversation) {
        onDispose { inspector.close() }
    }
    CompositionLocalProvider(
        LocalInspector provides inspector.takeIf { state.enabled },
        LocalConversationInspector provides inspector.takeIf { state.conversationEnabled },
        LocalExperience provides inspector.experience,
    ) {
        content()
    }
    val owner = state.owner ?: return
    if ((state.current != null || state.overview) && inspector.isCurrent(owner)) {
        InspectionSheet(state, inspector)
        if (state.current != null) ExportEvaluation(inspector, state, owner)
    }
}

@Composable
private fun ExportEvaluation(
    controller: RunInspectorController,
    state: InspectionState,
    owner: Long,
) {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val sample = controller.takeExport(owner)
            if (uri != null && sample != null) {
                scope.launch {
                    val result =
                        runCatching {
                            withContext(Dispatchers.IO) {
                                check(controller.isCurrent(owner))
                                checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(sample) }
                            }
                        }
                    if (controller.isCurrent(owner)) {
                        controller.notice(if (result.isSuccess) "Evaluation sample saved." else "Could not save the sample.")
                    }
                }
            }
        }
    LaunchedEffect(state.export) {
        if (state.export != null) {
            runCatching { picker.launch("gaia-evaluation-sample.json") }
                .onFailure {
                    controller.takeExport(owner)
                    controller.notice("Could not open the file picker.")
                }
        }
    }
}

@Composable
internal fun InspectAction(id: String?) {
    val inspector = LocalInspector.current ?: return
    if (!id.isNullOrBlank()) {
        GaiaIconButton("Inspect run", Icons.Outlined.Timeline, { inspector.show(id) })
    }
}

@Composable
internal fun InspectableRunStatus(
    run: Run,
    approval: Boolean,
    reconnecting: Boolean,
    hasReply: Boolean,
) {
    val inspector = LocalInspector.current
    val measured = key(run.id) { onVisibleDraw { it.displayed(run.id, "first_activity") } }
    if (inspector == null || hasReply) {
        RunStatusRow(run, modifier = measured, approval = approval, reconnecting = reconnecting)
    } else {
        Row(Modifier.fillMaxWidth().then(measured), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RunStatusRow(run, approval = approval, reconnecting = reconnecting) }
            InspectAction(run.id)
        }
    }
}

@Composable
internal fun messageTiming(
    message: ConversationMessage,
    settings: ChatsUiState,
): Modifier {
    if (LocalExperience.current == null) return Modifier
    val runId = settings.inspectionRunId(message) ?: return Modifier
    if (runId != settings.presentationRunId) return Modifier
    val hasText = message.content.any { it.type == "text" && !it.text.isNullOrBlank() }
    val completed = settings.runs.any { it.id == runId && it.status == RunStatus.COMPLETED }
    return key(runId, hasText, completed) {
        onVisibleDraw {
            it.displayed(runId, "first_activity")
            if (hasText) it.displayed(runId, "first_text")
            if (completed) it.displayed(runId, "final_render")
        }
    }
}

private class DrawState {
    var coordinates: LayoutCoordinates? = null
    var reported = false
}

/** Do not equate data received or offscreen lazy-list prefetch with a foreground draw. */
@Composable
internal fun onVisibleDraw(observe: (ChatExperience) -> Unit): Modifier {
    val experience = LocalExperience.current ?: return Modifier
    val owner = LocalLifecycleOwner.current
    val window = LocalWindowInfo.current
    val state = remember(experience, owner) { DrawState() }
    return Modifier.onGloballyPositioned { state.coordinates = it }.drawWithContent {
        drawContent()
        if (!state.reported && window.isWindowFocused && owner.lifecycle.currentState == Lifecycle.State.RESUMED) {
            val coordinates = state.coordinates
            if (coordinates != null && coordinates.isAttached && !coordinates.boundsInWindow().isEmpty) {
                state.reported = true
                observe(experience)
            }
        }
    }
}
