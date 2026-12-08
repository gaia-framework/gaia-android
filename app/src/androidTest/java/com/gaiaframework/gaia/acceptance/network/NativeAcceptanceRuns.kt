package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.data.chat.NetworkRunRepository
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient

internal fun NativeAcceptanceConnection.runRepository() =
    NetworkRunRepository(
        retrofit.create(GaiaApi::class.java),
        RunEventStreamClient(client, configuration, json, sessions),
        object : RunRecoveryStore {
            private var id: String? = null

            override suspend fun pendingRunId() = id

            override suspend fun setPendingRunId(runId: String?) {
                id = runId
            }
        },
        object : RunRecoveryScheduler {
            override suspend fun schedule() = Unit

            override suspend fun cancel() = Unit
        },
    )
