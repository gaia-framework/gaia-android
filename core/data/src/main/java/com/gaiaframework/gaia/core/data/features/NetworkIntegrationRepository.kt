package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.IntegrationRepository
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.GithubInstallation
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.IntegrationCapability
import com.gaiaframework.gaia.core.network.IntegrationApi
import com.gaiaframework.gaia.core.network.dto.AvailableIntegrationDto
import com.gaiaframework.gaia.core.network.dto.GithubInstallationDto
import com.gaiaframework.gaia.core.network.dto.IntegrationAccountDto
import com.gaiaframework.gaia.core.network.dto.LinkGithubInstallationDto
import com.gaiaframework.gaia.core.network.dto.NativeIntegrationFlowDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkIntegrationRepository
    @Inject
    constructor(
        private val api: IntegrationApi,
    ) : IntegrationRepository {
        override suspend fun available(): List<AvailableIntegration> =
            api.availableIntegrations().integrations.map(AvailableIntegrationDto::toModel)

        override suspend fun accounts(): List<IntegrationAccount> = api.integrations().integrations.map(IntegrationAccountDto::toModel)

        override suspend fun beginOAuth(
            provider: String,
            redirectUri: String,
            challenge: String,
        ): String {
            val transaction = api.startIntegrationOAuth(flowBody(redirectUri, challenge)).txnId
            return api.integrationOAuthUrl(provider, transaction).oauthUrl ?: error("Missing provider authorization URL.")
        }

        override suspend fun beginGithubInstall(
            redirectUri: String,
            challenge: String,
        ): String {
            val transaction = api.startGithubAppInstall(flowBody(redirectUri, challenge)).txnId
            return api.githubAppInstallUrl(transaction).installUrl ?: error("Missing GitHub install URL.")
        }

        override suspend fun beginGithubDiscovery(
            redirectUri: String,
            challenge: String,
        ): String {
            val transaction = api.startGithubAppDiscovery(flowBody(redirectUri, challenge)).txnId
            return api.githubAppDiscoveryUrl(transaction).oauthUrl ?: error("Missing GitHub discovery URL.")
        }

        override suspend fun githubInstallations(linkedOnly: Boolean): List<GithubInstallation> =
            api.githubAppInstallations(if (linkedOnly) "linked" else null).installations.map(GithubInstallationDto::toModel)

        override suspend fun githubRepositories(installationId: String) =
            api
                .githubAppRepositories(
                    installationId,
                ).repositories
                .map {
                    com.gaiaframework.gaia.core.model
                        .GithubRepository(it.id, it.fullName)
                }

        override suspend fun linkGithubInstallation(installation: GithubInstallation) {
            api.linkGithubAppInstallation(
                LinkGithubInstallationDto(
                    installationId = installation.id,
                    accountLogin = installation.accountLogin ?: installation.id,
                    accountType = installation.accountType,
                ),
            )
        }

        override suspend fun disconnect(
            provider: String,
            username: String?,
            authType: String?,
        ) = api.disconnectIntegration(provider, username, authType)

        override suspend fun setPrimary(
            provider: String,
            accountId: String,
        ) = api.setPrimaryIntegration(provider, accountId)

        private fun flowBody(
            redirectUri: String,
            challenge: String,
        ) = NativeIntegrationFlowDto(challenge, redirectUri)
    }

private fun AvailableIntegrationDto.toModel() =
    AvailableIntegration(
        provider,
        name,
        description,
        enabled,
        supportsAppInstallFlow,
        capabilities.map {
            IntegrationCapability(it.id, it.name, it.description)
        },
    )

private fun IntegrationAccountDto.toModel(): IntegrationAccount {
    val display = providerAccountUsername ?: providerAccountId ?: provider.replaceFirstChar(Char::uppercase)
    return IntegrationAccount(
        id = listOf(provider, providerAccountId ?: providerAccountUsername ?: "unknown", authType ?: "oauth").joinToString(":"),
        provider = provider,
        displayName = display,
        connected = true,
        primary = isPrimary,
        scopes = scopes,
        username = providerAccountUsername,
        authType = authType,
        reconnectRequired = metadata?.reconnectRequired == true,
        accountType = metadata?.accountType,
        providerAccountId = providerAccountId,
    )
}

private fun GithubInstallationDto.toModel() = GithubInstallation(id, accountLogin, accountType, permissions.keys.sorted())
