package com.gaiaframework.gaia.core.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.model.ChatDraft
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoChatDraftStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : ChatDraftStore {
        private val dataStore: DataStore<GaiaState> =
            DataStoreFactory.create(
                serializer = GaiaStateSerializer,
                produceFile = { context.dataStoreFile("gaia_chat_draft.pb") },
            )

        override suspend fun read(): ChatDraft {
            val state = dataStore.data.first()
            return ChatDraft(state.draftConversationId.takeIf(String::isNotBlank), state.draftText)
        }

        override suspend fun write(draft: ChatDraft) {
            dataStore.updateData { state ->
                state
                    .toBuilder()
                    .setDraftConversationId(draft.conversationId.orEmpty())
                    .setDraftText(draft.text)
                    .setSchemaVersion(SCHEMA_VERSION)
                    .build()
            }
        }

        override suspend fun clear() {
            dataStore.updateData { state ->
                state
                    .toBuilder()
                    .clearDraftConversationId()
                    .clearDraftText()
                    .build()
            }
        }

        override suspend fun clearIfMatches(expected: ChatDraft) {
            dataStore.updateData { state -> state.clearingDraftIfMatches(expected) }
        }

        private companion object {
            const val SCHEMA_VERSION = 3
        }
    }

internal fun GaiaState.clearingDraftIfMatches(expected: ChatDraft): GaiaState =
    if (draftConversationId == expected.conversationId.orEmpty() && draftText == expected.text) {
        toBuilder().clearDraftConversationId().clearDraftText().build()
    } else {
        this
    }
