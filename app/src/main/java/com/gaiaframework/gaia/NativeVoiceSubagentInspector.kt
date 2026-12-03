package com.gaiaframework.gaia

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.ui.voice.VoiceSubagentInspection
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.SubagentsDialog
import com.gaiaframework.gaia.feature.chats.SubagentsViewModel

internal val LocalNativeSubagentLink = staticCompositionLocalOf<(String) -> Unit> { {} }

/** App composition joins shared Live presentation to the independent chat inspector feature. */
@Composable
internal fun NativeVoiceSubagentInspector(
    request: VoiceSubagentInspection,
    onDismiss: () -> Unit,
    settings: AppSettings = AppSettings(),
    viewModel: SubagentsViewModel =
        hiltViewModel(
            key = "voice-subagents:${LocalPrivateFeatureScope.current}:${request.sessionId}:${request.parentRunId}",
        ),
) {
    SubagentsDialog(
        request.conversationId,
        request.parentRunId,
        LocalNativeSubagentLink.current,
        onDismiss,
        viewModel,
        ChatsUiState(
            showReasoning = settings.showReasoning,
            showIntermediateMessages = settings.showIntermediateMessages,
            showToolInvocations = settings.showToolInvocations,
        ),
    )
}
