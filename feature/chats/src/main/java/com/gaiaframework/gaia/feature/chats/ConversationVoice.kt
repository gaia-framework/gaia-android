package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.companion.VoiceCompanion
import com.gaiaframework.gaia.core.ui.companion.companionCallIsElsewhere
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel

@Composable
internal fun ConversationVoice(
    voice: ChatVoicePanelBinding,
    state: ChatsUiState,
) {
    val voiceSession = voice.session
    if (companionCallIsElsewhere(voiceSession, state.selectedConversationId)) return
    if (voiceSession.conversationId != null && voiceSession.conversationId != state.selectedConversationId) return
    if (voiceSession.live && voiceSession.conversationId == state.selectedConversationId) {
        LiveVoicePanel(
            voiceSession,
            voice.review,
            voice.onControl,
            voice.onReview,
            Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(10.dp),
            scrollContent = true,
        )
    } else if (voiceSession.connection != VoiceConnectionState.IDLE) {
        InlineVoicePanel(voiceSession)
    }
}

@Composable
private fun InlineVoicePanel(session: VoiceSessionState) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(R.string.gaia_chats_inline_voice_value, session.connection.name.lowercase()),
                style = MaterialTheme.typography.labelLarge,
            )
            VoiceCompanion(session, compact = true)
            if (session.transcript.isNotBlank()) Text(session.transcript, style = MaterialTheme.typography.bodySmall, maxLines = 3)
        }
    }
}
