package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.AuthorizationSessionRepository
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.dto.EmptyBodyDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkAuthorizationSessionRepository @Inject constructor(
    private val api: AccountApi,
) : AuthorizationSessionRepository {
    override suspend fun sessions(): List<AuthorizationSession> =
        api.sessions().sessions.map(AccountJsonMapper::session)

    override suspend fun revokeSession(id: String) = api.revokeSession(id)

    override suspend fun revokeOthers(): Int = api.revokeOtherSessions(EmptyBodyDto()).revoked
}
