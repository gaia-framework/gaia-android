package com.gaiaframework.gaia.core.data.features

import androidx.datastore.core.DataMigration
import com.gaiaframework.gaia.core.data.proto.GaiaState

/** Migrates the unreleased TTS field only in the speech-owned DataStore file. */
internal object SpeechModelPreferencesMigration : DataMigration<GaiaState> {
    override suspend fun shouldMigrate(currentData: GaiaState): Boolean = currentData.pendingVoiceApprovalDecisionsCount > 0

    override suspend fun migrate(currentData: GaiaState): GaiaState =
        currentData
            .toBuilder()
            .putAllTtsModelsByProvider(currentData.pendingVoiceApprovalDecisionsMap)
            .putAllTtsModelsByProvider(currentData.ttsModelsByProviderMap)
            .clearPendingVoiceApprovalDecisions()
            .build()

    override suspend fun cleanUp() = Unit
}
