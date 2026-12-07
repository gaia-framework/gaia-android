package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.model.WatcherCheck
import kotlinx.serialization.json.JsonObject

interface WatcherRepository {
    suspend fun list(): List<Watcher>

    suspend fun history(id: String): List<WatcherCheck>

    suspend fun check(
        id: String,
        checkId: String,
    ): WatcherCheck

    suspend fun save(
        id: String?,
        body: JsonObject,
    )

    suspend fun pause(id: String)

    suspend fun resume(id: String)

    suspend fun delete(id: String)
}
