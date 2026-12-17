package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.core.model.allowedChatTools
import kotlinx.coroutines.flow.first

data class PreparedVoiceCall(
    val model: VoiceModel,
    val conversationId: String,
    val toolNames: List<String>? = null,
)

data class SavedVoiceCall(
    val snapshot: VoiceSessionSnapshot,
    val recordings: List<VoiceRecording>,
)

/** Resolves authorized GAIA context; the selected voice never replaces the reasoning model. */
class VoiceCallContext(
    private val voices: VoiceRepository,
    private val conversations: ConversationRepository,
    private val settings: SettingsRepository,
) {
    suspend fun prepare(configuration: VoiceSessionConfiguration): PreparedVoiceCall {
        val model =
            voices.models().singleOrNull { it.id == configuration.catalogModelId && it.isLive && it.configured }
                ?: error("The selected Live model is unavailable or incompatible.")
        require(configuration.provider == model.provider)

        val voice = configuration.voice ?: model.defaultVoice

        require(model.voices.any { it.id == voice }) { "The selected voice is unavailable for this model." }

        val conversation = configuration.conversationId?.let { conversations.conversation(it) } ?: createConversation(configuration)

        require(configuration.conversationId == null || conversation.id == configuration.conversationId)
        return PreparedVoiceCall(model, conversation.id, configuration.toolNames?.allowedChatTools(conversation.fresh))
    }

    private suspend fun createConversation(configuration: VoiceSessionConfiguration) =
        settings.settings.first().let { saved ->
            conversations.create(NewConversation("Voice conversation", saved.model, configuration.instructions ?: saved.instructions))
        }

    suspend fun saved(sessionId: String): SavedVoiceCall {
        val snapshot = voices.session(sessionId)

        require(snapshot.sessionId == sessionId)

        val recordings = voices.recordings(sessionId)

        require(recordings.all { it.sessionId == sessionId })

        return SavedVoiceCall(snapshot, recordings)
    }

    suspend fun uploadImages(
        sessionId: String,
        images: List<VoiceInputImage>,
        validateCurrent: () -> Unit = {},
    ): List<String> {
        require(images.size <= 4) { "Attach up to four images." }

        return images.map {
            validateCurrent()
            voices.uploadImage(sessionId, it.dataUrl).also { validateCurrent() }
        }
    }
}
