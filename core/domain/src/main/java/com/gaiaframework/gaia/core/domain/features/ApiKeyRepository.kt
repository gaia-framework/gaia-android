package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey

interface ApiKeyRepository {
    suspend fun keys(): List<PersonalApiKey>

    suspend fun create(name: String): ApiKeySecret

    suspend fun revoke(id: String)
}

class ApiKeySignInRequired : Exception("Sign in again before creating an API key.")
