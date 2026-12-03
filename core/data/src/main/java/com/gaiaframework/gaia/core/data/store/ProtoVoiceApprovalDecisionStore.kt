package com.gaiaframework.gaia.core.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.domain.voice.VoiceApprovalDecisionStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoVoiceApprovalDecisionStore internal constructor(
    private val dataStore: DataStore<GaiaState>,
) : VoiceApprovalDecisionStore {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        DataStoreFactory.create(
            serializer = GaiaStateSerializer,
            produceFile = { context.dataStoreFile("gaia_voice_decisions.pb") },
        ),
    )

    override suspend fun pending(runId: String): String? = dataStore.data.first().pendingVoiceApprovalDecisionsMap[runId]

    override suspend fun claim(
        runId: String,
        approvalId: String,
    ): Boolean {
        require(runId.isNotBlank() && approvalId.isNotBlank())

        var claimed = false
        dataStore.updateData { state ->
            if (state.containsPendingVoiceApprovalDecisions(runId)) {
                state
            } else {
                // Fail closed at the bound. Never evict an unresolved decision to permit another submission.
                check(state.pendingVoiceApprovalDecisionsCount < MAX_PENDING)
                claimed = true
                state.toBuilder().putPendingVoiceApprovalDecisions(runId, approvalId).build()
            }
        }

        return claimed
    }

    override suspend fun clear(
        runId: String,
        approvalId: String,
    ) {
        dataStore.updateData { state ->
            if (state.pendingVoiceApprovalDecisionsMap[runId] == approvalId) {
                state.toBuilder().removePendingVoiceApprovalDecisions(runId).build()
            } else {
                state
            }
        }
    }

    private companion object {
        const val MAX_PENDING = 512
    }
}
