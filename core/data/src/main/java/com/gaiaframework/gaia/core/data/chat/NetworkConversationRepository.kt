package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.domain.chat.ConversationHistory
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.HistoryUnavailable
import com.gaiaframework.gaia.core.domain.chat.MessagePage
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.StalePage
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.dto.ConversationDto
import com.gaiaframework.gaia.core.network.dto.CreateConversationDto
import com.gaiaframework.gaia.core.network.dto.DelegationDto
import com.gaiaframework.gaia.core.network.dto.PinConversationDto
import com.gaiaframework.gaia.core.network.dto.ReadConversationDto
import com.gaiaframework.gaia.core.network.dto.RenameConversationDto
import com.gaiaframework.gaia.core.network.dto.UpdateDelegationDto
import com.gaiaframework.gaia.core.network.dto.UpdateInstructionsDto
import com.gaiaframework.gaia.core.network.dto.WorkUpdatesDto
import com.gaiaframework.gaia.core.network.dto.delegationDto
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import retrofit2.HttpException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkConversationRepository
    @Inject
    constructor(
        private val api: GaiaApi,
        private val assistants: AssistantApi,
    ) : ConversationRepository,
        ConversationHistory {
        override suspend fun conversations(): List<ConversationSummary> =
            api
                .conversations()
                .conversations
                .map { it.toModel() }
                .sortedByDescending { it.lastActivityAt ?: it.createdAt }

        override suspend fun conversation(id: String): ConversationSummary = api.conversation(id).toModel()

        override suspend fun effectiveDelegationEnabled(id: String): Boolean {
            val saved = api.conversation(id)
            check(saved.id == id) { "Conversation policy identity changed." }
            saved.delegation?.let { return it.enabled }
            val assistantId = saved.assistantId ?: return false
            val inherited = assistants.assistant(assistantId).assistant
            check(inherited.id == assistantId) { "Assistant policy identity changed." }
            return inherited.delegation?.enabled == true
        }

        override suspend fun messages(
            id: String,
            includeIntermediate: Boolean,
        ): List<ConversationMessage> = ConversationJsonMapper.messages(api.conversationMessages(id, includeIntermediate))

        override suspend fun pin(
            id: String,
            pinned: Boolean,
            revision: Long,
        ): ConversationSummary {
            val request = PinConversationDto(pinned, revision, UUID.randomUUID().toString())
            return api.pinConversation(id, request).toModel().also {
                check(it.id == id && it.pinRevision != null && (it.pinnedAt != null) == pinned)
            }
        }

        override suspend fun page(
            id: String,
            request: PageRequest,
        ): MessagePage {
            val page =
                try {
                    api.messagePage(id, request.parameters())
                } catch (failure: HttpException) {
                    return handlePageFailure(failure, id, request)
                }
            val rows = ConversationJsonMapper.messages(page.messages)
            check(rows.size == page.messages.size && rows.size <= request.limit)
            check(rows.all { it.conversationId == null || it.conversationId == id })
            return MessagePage(rows, page.olderCursor, page.newerCursor, page.latestMessageSequence, page.atLatest)
        }

        private suspend fun handlePageFailure(
            failure: HttpException,
            id: String,
            request: PageRequest,
        ): MessagePage {
            if (failure.code() == 409) throw StalePage()
            if (failure.code() in setOf(404, 405) && request.origin == null) {
                // Confirm access before distinguishing a missing anchor from a missing route.
                val summary = authorizedSummary(id)
                if (summary.messagePagingSupported != true) return MessagePage(messages(id))
                if (request.around != null && failure.code() == 404) return page(id, PageRequest())
            }
            throw if (failure.code() in setOf(401, 403, 404)) HistoryUnavailable() else failure
        }

        override suspend fun create(request: NewConversation): ConversationSummary =
            api
                .createConversation(
                    CreateConversationDto(
                        request.title,
                        request.model,
                        request.instructions,
                        request.assistantId?.let(::JsonPrimitive),
                        request.settings,
                        request.delegationEnabled?.let { delegationDto(it, request.agentTeam) },
                        fresh = request.fresh,
                        workUpdates = request.workUpdates?.wire,
                    ),
                ).toModel()

        override suspend fun markRead(
            id: String,
            throughSequence: Long?,
        ) {
            api.markConversationRead(id, ReadConversationDto(throughSequence))
        }

        override suspend fun updateInstructions(
            id: String,
            instructions: String,
        ) {
            api.updateConversationInstructions(id, UpdateInstructionsDto(instructions))
        }

        override suspend fun delete(id: String) = api.deleteConversation(id)

        override suspend fun updateFresh(
            id: String,
            fresh: Boolean,
        ) = api.updateFresh(
            id,
            com.gaiaframework.gaia.core.network.dto
                .FreshChatDto(fresh),
        )

        override suspend fun chatDefaults() = api.chatDefault().let { ChatDefaults(it.fresh, it.workUpdatesSupported == true) }

        override suspend fun updateWorkUpdates(
            id: String,
            value: WorkUpdates,
        ) = api.updateWorkUpdates(id, WorkUpdatesDto(value.wire))

        override suspend fun updateDelegation(
            id: String,
            enabled: Boolean,
        ) {
            api.updateConversationDelegation(id, UpdateDelegationDto(DelegationDto(enabled)))
        }

        override suspend fun updateTeam(
            id: String,
            choice: TeamChoice,
        ) {
            api.updateConversationDelegation(id, UpdateDelegationDto(delegationDto(true, choice)))
        }

        override suspend fun rename(
            id: String,
            title: String,
        ) = api.renameConversation(id, RenameConversationDto(title))
    }

private suspend fun ConversationRepository.authorizedSummary(id: String): ConversationSummary =
    try {
        conversation(id).also { check(it.id == id) }
    } catch (failure: HttpException) {
        throw if (failure.code() in setOf(401, 403, 404)) HistoryUnavailable() else failure
    }

private fun ConversationDto.toModel(): ConversationSummary =
    ConversationSummary(
        id = id,
        title = title,
        model = model,
        createdAt = createdAt,
        lastActivityAt = lastActivityAt,
        hasUnread = hasUnread == true,
        latestMessageSequence = (latestMessageSequence as? JsonPrimitive)?.longOrNull,
        lastReadMessageSequence = (lastReadMessageSequence as? JsonPrimitive)?.longOrNull,
        instructions = instructions,
        assistantId = assistantId,
        fresh = fresh,
        workUpdates = WorkUpdates.entries.firstOrNull { it.wire == workUpdates },
        projectId = projectId,
        delegationEnabled = delegation?.enabled == true,
        agentTeam = delegation?.teamChoice(),
        reasoningEffort = (settings?.get("reasoningEffort") as? JsonPrimitive)?.contentOrNull,
        llmSettings = settings,
        pinnedAt = pinnedAt.takeIf { pinRevision != null },
        pinRevision = pinRevision,
        messagePagingSupported = messagePagingSupported,
    )

private fun PageRequest.parameters(): Map<String, String> =
    buildMap {
        put("limit", limit.toString())
        put("includeIntermediate", "true")
        before?.let { put("before", it) }
        after?.let { put("after", it) }
        around?.let { put("aroundMessageId", it) }
        origin?.let { put("sourceConversationId", it) }
        answer?.let { put("answerMessageId", it) }
    }
