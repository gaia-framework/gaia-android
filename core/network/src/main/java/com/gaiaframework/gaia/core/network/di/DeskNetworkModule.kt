package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.DeskApi
import com.gaiaframework.gaia.core.network.auth.RequestSession
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private class DeskWrite {
    val dispatched = AtomicBoolean()
}

@Module
@InstallIn(SingletonComponent::class)
object DeskNetworkModule {
    @Provides
    fun sessionDesk(
        configuration: EnvironmentConfiguration,
        @GoogleIntegrationHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): DeskApi {
        val origin = RequestSession((sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration)
        return create(configuration, client, origin)
    }

    // The isolated test bridge supplies its own authenticated client.
    fun desk(
        configuration: EnvironmentConfiguration,
        client: OkHttpClient,
    ): DeskApi = create(configuration, client, null)

    private fun create(
        configuration: EnvironmentConfiguration,
        client: OkHttpClient,
        origin: RequestSession?,
    ): DeskApi {
        // Unknown fields can change the meaning of a review. Fail closed instead of displaying an incomplete decision.
        val strict = Json { explicitNulls = false }
        val privateClient =
            client
                .newBuilder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .addNetworkInterceptor { chain ->
                    // OkHttp can follow a 503 with Retry-After 0 even with connection retries disabled.
                    val request = chain.request()
                    val write = request.tag(DeskWrite::class.java)
                    if (write?.dispatched?.getAndSet(true) == true) throw IOException("Desk write requires a new review.")
                    chain.proceed(request)
                }.build()
        return Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .callFactory { request ->
                val bound = request.newBuilder().tag(RequestSession::class.java, origin)
                if (request.method != "GET") bound.tag(DeskWrite::class.java, DeskWrite())
                privateClient.newCall(bound.build())
            }.addConverterFactory(strict.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(DeskApi::class.java)
    }
}
