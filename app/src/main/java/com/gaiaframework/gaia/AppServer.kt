package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import java.net.URI

internal class AppServer(
    configuration: EnvironmentConfiguration,
    val parseAccountReturn: (String) -> NativeExternalReturn?,
    val changeServer: () -> Unit,
) {
    val signInCallback = configuration.oauthCallbackUrl
    val accountCallback = configuration.accountAccessCallbackUrl
    private val webBaseUrl = configuration.webBaseUrl
    val label = configuration.confirmedIssuer?.let { URI(webBaseUrl).authority }

    fun chatRoute(value: String): GaiaRoute? = trustedGaiaWebRoute(value, webBaseUrl)
}
