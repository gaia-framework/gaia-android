package com.gaiaframework.gaia.core.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProtoRunRecoveryStore @Inject constructor(
    @ApplicationContext context: Context,
) : RunRecoveryStore {
    private val dataStore: DataStore<GaiaState> =
        DataStoreFactory.create(serializer = GaiaStateSerializer, produceFile = { context.dataStoreFile("gaia_runtime_state.pb") })

    override suspend fun pendingRunId(): String? = dataStore.data.first().pendingRunId.takeIf(String::isNotBlank)

    override suspend fun setPendingRunId(runId: String?) {
        dataStore.updateData { state -> state.toBuilder().setPendingRunId(runId.orEmpty()).setSchemaVersion(1).build() }
    }
}

