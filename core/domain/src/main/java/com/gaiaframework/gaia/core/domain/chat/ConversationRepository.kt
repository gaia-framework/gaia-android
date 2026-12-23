package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.model.WorkUpdates

interface ConversationRepository {
    suspend fun chatDefaults(): ChatDefaults

    suspend fun conversations(): List<ConversationSummary>

    suspend fun conversation(id: String): ConversationSummary

    /** Canonical permission, including assistant inheritance; a read failure is not permission. */
    suspend fun effectiveDelegationEnabled(id: String): Boolean {
        val saved = conversation(id)
        check(saved.id == id) { "Conversation policy identity changed." }
        return saved.delegationEnabled
    }

    suspend fun messages(
        id: String,
        includeIntermediate: Boolean = true,
    ): List<ConversationMessage>

    suspend fun pin(
        id: String,
        pinned: Boolean,
        revision: Long,
    ): ConversationSummary = error("Pinning is unavailable")

    suspend fun create(request: NewConversation): ConversationSummary

    suspend fun markRead(
        id: String,
        throughSequence: Long? = null,
    )

    suspend fun updateInstructions(
        id: String,
        instructions: String,
    )

    suspend fun updateFresh(
        id: String,
        fresh: Boolean,
    )

    suspend fun updateWorkUpdates(
        id: String,
        value: WorkUpdates,
    )

    suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    )

    suspend fun updateTeam(
        id: String,
        choice: TeamChoice,
    ) {
        error("This server does not support Agent Teams.")
    }

    suspend fun delete(id: String)

    suspend fun rename(
        id: String,
        title: String,
    )
}
