package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.SavedStateHandle
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.NewRun
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.allowedChatTools
import com.gaiaframework.gaia.feature.chats.answers.AnswerAccount
import javax.inject.Inject

@Suppress("LongParameterList") // Keep the screen dependencies assembled by Hilt, including session-bound answer services.
class ChatDependencies
    @Inject
    constructor(
        val conversations: ConversationRepository,
        val runs: RunRepository,
        val drafts: ChatDraftStore,
        val assistants: AssistantRepository,
        val settings: SettingsRepository,
        val speech: SpeechRepository,
        val answers: AnswerAccount? = null,
        val inspection: RunInspectionRepository? = null,
        val teams: AgentTeamRepository? = null,
        val savedState: SavedStateHandle = SavedStateHandle(),
        val code: CodeSessions? = null,
    )

internal data class ChatRunStart(
    val conversation: ConversationSummary,
    val content: List<RunContent>,
    val runId: String,
    val triggerMessageId: String? = null,
    val run: Run? = null,
)

class ChatRunStarter
    @Inject
    constructor(
        private val dependencies: ChatDependencies,
    ) {
        internal suspend fun start(snapshot: ChatsUiState): ChatRunStart {
            val painted = snapshot.savedImages.firstOrNull()?.paintedDraft
            if (painted != null) {
                require(
                    snapshot.attachments.isEmpty() &&
                        painted.sourceMediaId == snapshot.savedImages.first().mediaId &&
                        snapshot.availablePaintEditors().any { it.id == painted.editor },
                ) {
                    "Choose a supported image editor and keep the painted image first, or clear the selection."
                }
            }
            if (snapshot.selectedConversationId == null) require(snapshot.mediaIssue == null) { snapshot.mediaIssue.orEmpty() }
            val conversation = snapshot.selectedConversationId?.let { existingConversation(snapshot, it) } ?: createConversation(snapshot)
            val configured = snapshot.withMissingConfiguration(conversation)
            require(configured.mediaIssue == null) { configured.mediaIssue.orEmpty() }
            check(configured.pendingUploadCount == 0) { "Finish uploading attachments before sending." }
            val content = runContent(configured)
            val run =
                dependencies.runs.create(
                    NewRun(
                        conversationId = conversation.id,
                        content = content,
                        model = configured.selectedModel,
                        paintedDraft = painted,
                        videoUnderstanding = configured.videoRequest(),
                        audioUnderstanding = configured.audioRequest(),
                        fastMode = true.takeIf { configured.fastModeEnabled },
                        computerId = snapshot.computerTarget?.takeIf { it.conversationId == snapshot.selectedConversationId }?.computerId,
                        workspaceIds =
                            snapshot.computerTarget
                                ?.takeIf { it.conversationId == conversation.id }
                                ?.workspaceId
                                ?.let(::listOf),
                        instructions = configured.instructions.takeIf(String::isNotBlank),
                        settings = configured.reasoningSettings(conversation),
                        providerStreamingEnabled = configured.composerDefaults.providerStreamingEnabled,
                        tools = configured.toolsFor(conversation),
                    ),
                )
            val display =
                content.map { item ->
                    if (painted != null &&
                        item.mediaId == painted.sourceMediaId
                    ) {
                        item.copy(editMaskMediaId = run.triggerEditMaskMediaId)
                    } else {
                        item
                    }
                }
            return ChatRunStart(conversation, display, run.id, run.triggerMessageId, run)
        }

        private fun ChatsUiState.toolsFor(conversation: ConversationSummary) =
            runTools(conversation.assistantId != null)
                .filterNot { conversation.projectId != null && it in codeTools }
                .takeIf { it.isNotEmpty() }
                ?.allowedChatTools(conversation.fresh)

        private suspend fun existingConversation(
            snapshot: ChatsUiState,
            id: String,
        ): ConversationSummary {
            val cached = snapshot.conversations.firstOrNull { it.id == id }
            return if (snapshot.reasoningEffortOverridden || cached == null) dependencies.conversations.conversation(id) else cached
        }

        private suspend fun createConversation(snapshot: ChatsUiState): ConversationSummary =
            dependencies.conversations.create(
                NewConversation(
                    title =
                        snapshot.draft
                            .trim()
                            .take(TITLE_LENGTH)
                            .ifBlank { snapshot.attachmentTitle() },
                    model = snapshot.selectedModel,
                    instructions = snapshot.instructions.takeIf(String::isNotBlank),
                    assistantId = snapshot.selectedAssistantId,
                    fresh = snapshot.fresh,
                    // A failed refresh must never silently drop a previously chosen quiet setting.
                    workUpdates = snapshot.workUpdates?.takeUnless { snapshot.fresh == true },
                    delegationEnabled = snapshot.delegationEnabled,
                    agentTeam = snapshot.agentTeam,
                    settings = snapshot.newConversationSettings(),
                ),
            )

        private fun ChatsUiState.attachmentTitle(): String {
            val kinds = attachments.mapTo(mutableSetOf()) { attachmentKind(it.mimeType) }
            if (savedImages.isNotEmpty()) kinds.add("image")
            return when (kinds.singleOrNull()) {
                "audio" -> "Audio conversation"
                "video" -> "Video conversation"
                "image" -> "Image conversation"
                else -> "Media conversation"
            }
        }

        private fun runContent(snapshot: ChatsUiState): List<RunContent> =
            buildList {
                if (snapshot.draft.isNotBlank()) add(RunContent(type = "text", text = snapshot.draft.trim()))
                snapshot.attachments.forEach { attachment ->
                    add(
                        RunContent(
                            type = attachmentKind(attachment.mimeType),
                            mediaId = attachment.mediaId,
                            url = if (attachment.mediaId == null) "data:${attachment.mimeType};base64,${attachment.base64}" else null,
                        ),
                    )
                }
                addAll(snapshot.savedImages.map { it.runContent() })
            }

        private companion object {
            const val TITLE_LENGTH = 60
        }
    }
