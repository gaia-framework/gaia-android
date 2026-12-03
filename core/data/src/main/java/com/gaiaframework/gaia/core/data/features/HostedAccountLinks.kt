package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.auth.HostedAccountReturn
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.HostedPasskeyAction
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.dto.HostedPasskeyStartDto
import java.net.URI
import javax.inject.Inject
import okhttp3.HttpUrl.Companion.toHttpUrl

class HostedAccountLinks @Inject constructor(
    private val configuration: EnvironmentConfiguration,
    private val returns: HostedAccountReturn,
    private val accessApi: AccountAccessApi,
) {
    fun begin(provider: String, callback: String): String =
        if (configuration.confirmedIssuer == null) callback else returns.begin(provider, callback).redirectUrl

    fun validateIdentityLink(flow: String, authorizationUrl: String?) {
        if (configuration.confirmedIssuer != null) {
            require(flow == "hosted_provider" || flow == "provider_redirect")
            val url = URI(requireNotNull(authorizationUrl))
            require(url.scheme == "https" && url.host != null && url.rawUserInfo == null)
            if (flow == "hosted_provider") {
                require(url.rawAuthority == URI(configuration.webBaseUrl).rawAuthority)
            }
        }
    }

    fun browserUrl(provider: String, url: String): String =
        if (provider == "msentra" && configuration.confirmedIssuer != null) {
            url.toHttpUrl().newBuilder().setQueryParameter("link_result", "v1").build().toString()
        } else {
            url
        }

    suspend fun startPasskey(action: String, nickname: String?): HostedPasskeyAction {
        checkNotNull(configuration.confirmedIssuer)
        val operation = "passkey_$action"
        val attempt = returns.begin(operation, configuration.accountAccessCallbackUrl)
        val response = accessApi.startHostedPasskey(HostedPasskeyStartDto(action, attempt.redirectUrl, nickname))
        val page = URI(response.authorizationUrl)
        require(response.action == action && response.actionToken.isNotBlank())
        require(page.scheme == "https" && page.rawUserInfo == null && page.rawAuthority == URI(configuration.webBaseUrl).rawAuthority)
        return HostedPasskeyAction(
            response.actionToken,
            attemptId = attempt.id,
            browser = IdentityLinkResult.HostedProvider(operation, response.authorizationUrl, response.expiresAt),
        )
    }
}
