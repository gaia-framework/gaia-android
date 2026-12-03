package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.VoiceSessionState

internal data class ChatVoicePanelBinding(
    val session: VoiceSessionState,
    val review: VoiceReviewState,
    val onControl: (VoiceControlAction) -> Unit,
    val onReview: (VoiceReviewAction) -> Unit,
    val onOpenHistory: (() -> Unit)? = null,
)
