package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AccountEmailChange
import com.gaiaframework.gaia.core.model.AccountIdentity
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AuthorizationSession
import com.gaiaframework.gaia.core.network.dto.AccountAuthenticatorDto
import com.gaiaframework.gaia.core.network.dto.AccountEmailChangeDto
import com.gaiaframework.gaia.core.network.dto.AccountIdentityDto
import com.gaiaframework.gaia.core.network.dto.AccountProfileDto
import com.gaiaframework.gaia.core.network.dto.AuthorizationSessionDto

internal object AccountJsonMapper {
    fun profile(value: AccountProfileDto): AccountProfile =
        AccountProfile(
            id = value.id,
            email = value.email.orEmpty(),
            displayName = value.name,
            identities = value.identities.map { identity(it, unlinkable = value.identities.size > 1) },
            authenticators = value.authenticators.map(::authenticator),
            role = value.role,
        )

    private fun identity(
        value: AccountIdentityDto,
        unlinkable: Boolean,
    ): AccountIdentity =
        AccountIdentity(
            id = value.id,
            provider = value.provider,
            email = value.email,
            displayName = value.providerDisplayName ?: value.providerUsername,
            unlinkable = unlinkable,
        )

    fun session(value: AuthorizationSessionDto): AuthorizationSession =
        AuthorizationSession(
            id = value.id,
            clientId = value.clientId,
            clientLabel = value.clientLabel,
            scopes = value.scopes,
            assuranceLevel = value.assuranceLevel,
            current = value.current,
            lastUsedAt = value.lastUsedAt,
            expiresAt = value.expiresAt,
            authenticationProvider = value.authenticationProvider,
            authenticationAccountType = value.authenticationAccountType,
            authenticationTenantId = value.authenticationTenantId,
            createdAt = value.createdAt,
        )

    fun authenticator(value: AccountAuthenticatorDto): AccountAuthenticator =
        AccountAuthenticator(
            id = value.id,
            type = value.type,
            provider = value.provider,
            nickname = value.nickname,
            authenticatorName = value.authenticatorName ?: value.vendorName,
            transports = value.transports,
            backedUp = value.backedUp,
            createdAt = value.createdAt,
            lastUsedAt = value.lastUsedAt,
        )

    fun emailChange(value: AccountEmailChangeDto): AccountEmailChange =
        AccountEmailChange(
            status = value.status,
            email = value.email,
            expiresAt = value.expiresAt,
            resendAvailableAt = value.resendAvailableAt,
        )
}
