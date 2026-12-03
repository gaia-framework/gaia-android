package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.gaia.core.network.CameraApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object CameraNetworkModule {
    @Provides fun cameraApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): CameraApi =
        retrofit
            .newBuilder()
            .client(client.newBuilder().retryOnConnectionFailure(false).build())
            .build()
            .create(CameraApi::class.java)
}
