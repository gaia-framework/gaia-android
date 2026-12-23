package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.core.model.allowedChatTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

data class PreparedVoiceCall(
    val model: VoiceModel,
    val conversationId: String,
    val toolNames: List<String>? = null,
    val agentTeams: Boolean = false,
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
    private val teams: AgentTeamRepository? = null,
) {
    suspend fun prepare(configuration: VoiceSessionConfiguration): PreparedVoiceCall {
        val model =
            voices.models().singleOrNull { it.id == configuration.catalogModelId && it.isLive && it.configured }
                ?: error("The selected Live model is unavailable or incompatible.")
        require(configuration.provider == model.provider)

        val voice = configuration.voice ?: model.defaultVoice

        require(model.voices.any { it.id == voice }) { "The selected voice is unavailable for this model." }

        // The server resolves opt-in, including an inherited assistant. A capability only
        // describes whether this client can inspect delegated work on this deployment.
        return coroutineScope {
            val existing = configuration.conversationId?.let { async { conversations.conversation(it) } }
            val catalog = teamCatalog(configuration, model.delegatedWork)
            val conversation = existing?.await() ?: createConversation(configuration, catalog)
            require(configuration.conversationId == null || conversation.id == configuration.conversationId)
            PreparedVoiceCall(
                model,
                conversation.id,
                configuration.toolNames?.allowedChatTools(conversation.fresh),
                catalog != null,
            )
        }
    }

    private suspend fun teamCatalog(
        configuration: VoiceSessionConfiguration,
        delegatedWork: Boolean,
    ): AgentTeamCatalog? {
        if (!configuration.supportsSubagents || !delegatedWork) return null
        if (configuration.conversationId == null && !configuration.supportsAgentTeams) return null
        return withTimeoutOrNull(2_000L) {
            runCatching { teams?.catalog()?.takeIf { it.enabled } }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }
    }

    private suspend fun createConversation(
        configuration: VoiceSessionConfiguration,
        catalog: AgentTeamCatalog?,
    ) = settings.settings.first().let { saved ->
        val selected = configuration.supportsAgentTeams
        val preset = configuration.teamPresetId
        require(!selected || (catalog != null && (preset == null || catalog.presets.any { it.id == preset }))) {
            "The selected team is no longer available for this call."
        }
        conversations.create(
            NewConversation(
                "Voice conversation",
                saved.model,
                configuration.instructions ?: saved.instructions,
                delegationEnabled = true.takeIf { selected },
                agentTeam = TeamChoice(configuration.teamPresetId).takeIf { selected },
            ),
        )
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
