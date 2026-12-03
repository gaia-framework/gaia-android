package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.AccountRemovalApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object AccountRemovalApiModule {
    @Provides
    fun accountRemovalApi(
        configuration: EnvironmentConfiguration,
        json: Json,
    ): AccountRemovalApi =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(
                OkHttpClient
                    .Builder()
                    .retryOnConnectionFailure(false)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build(),
            ).addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AccountRemovalApi::class.java)
}
