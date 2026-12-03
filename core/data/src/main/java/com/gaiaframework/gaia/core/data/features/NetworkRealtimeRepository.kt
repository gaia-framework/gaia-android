package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.model.RealtimeModel
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.network.RealtimeApi
import com.gaiaframework.gaia.core.network.dto.RealtimeProviderDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkRealtimeRepository @Inject constructor(private val api: RealtimeApi) : RealtimeRepository {
    override suspend fun providers(): List<RealtimeProvider> = api.realtimeProviders().providers.map(RealtimeProviderDto::toModel)
}

internal fun RealtimeProviderDto.toModel(): RealtimeProvider =
    RealtimeProvider(
        name = name,
        enabled = enabled,
        defaultModel = defaultModel,
        models = models.map { RealtimeModel(id = it.id, displayName = it.displayName) },
        defaultVoice = defaultVoice,
        voices =
            voices.map {
                RealtimeVoice(
                    id = it.id,
                    displayName = it.displayName,
                    type = it.type,
                    tone = it.tone,
                    description = it.description,
                )
            },
    )
