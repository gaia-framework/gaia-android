package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ApiKeyRepository
import com.gaiaframework.gaia.core.domain.features.ApiKeySignInRequired
import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey
import com.gaiaframework.gaia.core.network.ApiKeysApi
import com.gaiaframework.gaia.core.network.CreateApiKeyDto
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkApiKeyRepository
    @Inject
    constructor(
        private val api: ApiKeysApi,
    ) : ApiKeyRepository {
        override suspend fun keys(): List<PersonalApiKey> =
            api.keys().filter { it.revokedAt == null }.map {
                PersonalApiKey(it.id, it.name, it.createdAt, it.lastUsedAt)
            }

        override suspend fun create(name: String): ApiKeySecret =
            try {
                ApiKeySecret(api.create(CreateApiKeyDto(name)).apiKey)
            } catch (error: HttpException) {
                if (error.code() == 403) throw ApiKeySignInRequired()
                throw error
            }

        override suspend fun revoke(id: String) = api.revoke(id)
    }
