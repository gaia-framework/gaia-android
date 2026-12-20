package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.DeskApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DeskNetworkModule {
    @Provides
    @Singleton
    fun desk(
        configuration: EnvironmentConfiguration,
        @GoogleIntegrationHttpClient client: OkHttpClient,
    ): DeskApi {
        // Unknown fields can change the meaning of a review. Fail closed instead of displaying an incomplete decision.
        val strict = Json { explicitNulls = false }
        val privateClient =
            client
                .newBuilder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        return Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(privateClient)
            .addConverterFactory(strict.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(DeskApi::class.java)
    }
}
