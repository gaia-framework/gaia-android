package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.ChatDraft

interface ChatDraftStore {
    suspend fun read(): ChatDraft

    suspend fun write(draft: ChatDraft)

    suspend fun clear()

    suspend fun clearIfMatches(expected: ChatDraft)
}
