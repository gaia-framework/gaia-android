package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppConfigurationModule {
    @Provides
    @Singleton
    fun environmentConfiguration(@ApplicationContext context: Context): EnvironmentConfiguration {
        val profile = SelectedServer.read(context)
        return EnvironmentConfiguration(
            name = BuildConfig.ENVIRONMENT,
            apiBaseUrl = profile?.let { it.api + "/" } ?: "https://unconfigured.invalid/",
            webBaseUrl = profile?.let { it.website + "/" } ?: "https://unconfigured.invalid/",
            confirmedIssuer = profile?.issuer,
            serverGeneration = profile?.generation,
            oauthClientId = BuildConfig.OAUTH_CLIENT_ID,
            oauthCallbackUrl = BuildConfig.OAUTH_CALLBACK_URL,
            accountAccessCallbackUrl = BuildConfig.ACCOUNT_ACCESS_CALLBACK_URL,
            integrationCallbackUrl = BuildConfig.INTEGRATION_CALLBACK_URL,
        )
    }
}
