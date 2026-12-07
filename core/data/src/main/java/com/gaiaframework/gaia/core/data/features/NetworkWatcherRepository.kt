package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.WatcherRepository
import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.model.WatcherCheck
import com.gaiaframework.gaia.core.network.WatcherApi
import com.gaiaframework.gaia.core.network.WatcherCheckDto
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import javax.inject.Inject

class NetworkWatcherRepository
    @Inject
    constructor(
        private val api: WatcherApi,
    ) : WatcherRepository {
        override suspend fun list() =
            api.list().watchers.map {
                Watcher(
                    it.id,
                    it.name,
                    it.instruction,
                    it.status,
                    it.observe,
                    it.schedule,
                    it.repeat,
                    it.lastError,
                    it.nextCheckAt,
                    it.matchBehavior,
                    it.firstCheck,
                    it.onMatch,
                    it.conversationId,
                    it.comparison,
                    it.cooldownSeconds,
                    it.lookupTools,
                    it.actionTools,
                    it.model,
                    (it.contextScope?.get("projectId") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
                    it.engine,
                )
            }

        override suspend fun history(id: String) = api.history(id).checks.map(WatcherCheckDto::toModel)

        override suspend fun check(
            id: String,
            checkId: String,
        ) = api.check(id, checkId).check.toModel()

        override suspend fun save(
            id: String?,
            body: JsonObject,
        ) {
            if (id == null) api.create(body) else api.update(id, body)
        }

        override suspend fun pause(id: String) = api.pause(id)

        override suspend fun resume(id: String) = api.resume(id)

        override suspend fun delete(id: String) = api.delete(id)
    }

private fun WatcherCheckDto.toModel() = WatcherCheck(id, scheduledAt, decision ?: status, summary, deliveryStatus, gapStartedAt, gapEndedAt)
