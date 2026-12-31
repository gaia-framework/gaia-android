package com.gaiaframework.gaia.core.network.di

import com.gaiaframework.code.CodeSessions
import com.gaiaframework.gaia.core.auth.SessionManager
import com.gaiaframework.gaia.core.domain.auth.OAuthGateway
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.LayerDocumentRequest
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.AgentTeamsClient
import com.gaiaframework.gaia.core.network.AnswerApi
import com.gaiaframework.gaia.core.network.ApiKeysApi
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.GoogleIdentityApi
import com.gaiaframework.gaia.core.network.GoogleIntegrationApi
import com.gaiaframework.gaia.core.network.IdentityApi
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.IntegrationApi
import com.gaiaframework.gaia.core.network.McpApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.MediaCreationApi
import com.gaiaframework.gaia.core.network.MemoryApi
import com.gaiaframework.gaia.core.network.MicrosoftIntegrationApi
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.PersonalVoiceApi
import com.gaiaframework.gaia.core.network.ProjectsApi
import com.gaiaframework.gaia.core.network.PromptApi
import com.gaiaframework.gaia.core.network.RealtimeApi
import com.gaiaframework.gaia.core.network.ScheduledTaskApi
import com.gaiaframework.gaia.core.network.SpeechApi
import com.gaiaframework.gaia.core.network.SubagentApi
import com.gaiaframework.gaia.core.network.TranscriptionApi
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.WatcherApi
import com.gaiaframework.gaia.core.network.WorkflowApi
import com.gaiaframework.gaia.core.network.auth.AccessTokenInterceptor
import com.gaiaframework.gaia.core.network.auth.NetworkOAuthGateway
import com.gaiaframework.gaia.core.network.auth.OAuthApi
import com.gaiaframework.gaia.core.network.auth.RequestSession
import com.gaiaframework.gaia.core.network.auth.SessionAuthenticator
import com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi
import com.gaiaframework.gaia.core.network.code.codeRetryPolicy
import com.gaiaframework.gaia.core.network.code.codeSessions
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Invocation
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

private const val JSON_MIME = "application/json"

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class OAuthHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AuthenticatedHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SessionChatApi

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class RunEventHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IntegrationDownloadHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class GoogleIntegrationHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ExternalMediaHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkProviders {
    @Provides
    @Singleton
    fun json(): Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = false
        }

    @Provides
    @Singleton
    fun safeLogging(): HttpLoggingInterceptor = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }

    @Provides
    @Singleton
    @OAuthHttpClient
    fun oauthHttpClient(configuration: EnvironmentConfiguration): OkHttpClient = configuredClient(configuration, allowHealth = true).build()

    @Provides
    @Singleton
    @AuthenticatedHttpClient
    fun authenticatedHttpClient(
        accessTokenInterceptor: AccessTokenInterceptor,
        configuration: EnvironmentConfiguration,
        authenticator: SessionAuthenticator,
    ): OkHttpClient =
        configuredClient(configuration)
            .addInterceptor(accessTokenInterceptor)
            .authenticator(authenticator)
            .build()

    internal fun allowsSelfHostedRequest(
        base: okhttp3.HttpUrl,
        request: okhttp3.Request,
        allowHealth: Boolean = false,
    ): Boolean {
        val target = request.url
        if (!target.isHttps || target.host != base.host || target.port != base.port) return false
        if (target.encodedPath in setOf("/health", "/health/ready")) {
            return allowHealth && request.method == "GET" && target.query == null
        }
        if (target.encodedPath in setOf("/session", "/live", "/realtime", "/realtime/translations")) {
            return !allowHealth && request.header("Upgrade").equals("websocket", ignoreCase = true)
        }

        return target.encodedPath.startsWith(base.encodedPath.trimEnd('/') + "/")
    }

    private fun configuredClient(
        configuration: EnvironmentConfiguration,
        allowHealth: Boolean = false,
    ): OkHttpClient.Builder {
        val builder = OkHttpClient.Builder()

        val base = configuration.apiBaseUrl.toHttpUrl()
        return builder.followRedirects(false).followSslRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            if (configuration.confirmedIssuer == null || !allowsSelfHostedRequest(base, request, allowHealth)) {
                throw IOException("The request is outside the connected GAIA API.")
            }
            chain.proceed(chain.request())
        }
    }

    @Provides
    @Singleton
    @RunEventHttpClient
    fun runEventHttpClient(
        @AuthenticatedHttpClient client: OkHttpClient,
    ): OkHttpClient =
        client
            .newBuilder()
            // Runs send idle heartbeats every 15 seconds; tolerate two missed heartbeats.
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()

    @Provides
    @Singleton
    @IntegrationDownloadHttpClient
    fun integrationDownloadHttpClient(
        accessTokenInterceptor: AccessTokenInterceptor,
        authenticator: SessionAuthenticator,
    ): OkHttpClient =
        OkHttpClient
            .Builder()
            .addInterceptor(accessTokenInterceptor)
            .authenticator(authenticator)
            .build()

    @Provides
    @Singleton
    @ExternalMediaHttpClient
    fun externalMediaHttpClient(): OkHttpClient = OkHttpClient.Builder().build()

    @Provides
    @Singleton
    @GoogleIntegrationHttpClient
    fun googleIntegrationHttpClient(
        @AuthenticatedHttpClient client: OkHttpClient,
    ): OkHttpClient =
        client
            .newBuilder()
            .apply {
                interceptors().removeAll { it is HttpLoggingInterceptor }
                networkInterceptors().removeAll { it is HttpLoggingInterceptor }
            }.build()

    @Provides
    @Singleton
    fun oauthApi(
        configuration: EnvironmentConfiguration,
        json: Json,
        @OAuthHttpClient client: OkHttpClient,
    ): OAuthApi =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MIME.toMediaType()))
            .build()
            .create(OAuthApi::class.java)

    @Provides
    @Singleton
    fun gaiaApi(
        configuration: EnvironmentConfiguration,
        json: Json,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): GaiaApi =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MIME.toMediaType()))
            .build()
            .create(GaiaApi::class.java)

    @Provides
    @Singleton
    fun authenticatedRetrofit(
        configuration: EnvironmentConfiguration,
        json: Json,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): Retrofit =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MIME.toMediaType()))
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
object ScheduledTaskApiProvider {
    @Provides
    fun answerApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): AnswerApi = sessionRetrofit(retrofit, client, sessions).create(AnswerApi::class.java)

    @Provides
    fun workflowApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): WorkflowApi = sessionRetrofit(retrofit, client, sessions).create(WorkflowApi::class.java)

    @Provides
    fun watcherApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): WatcherApi = sessionRetrofit(retrofit, client, sessions).create(WatcherApi::class.java)

    @Provides
    fun scheduledTaskApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): ScheduledTaskApi = sessionRetrofit(retrofit, client, sessions).create(ScheduledTaskApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object ProjectsApiProviders {
    @Provides
    fun projectsApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): ProjectsApi = sessionRetrofit(retrofit, client, sessions).create(ProjectsApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object InsightApiProvider {
    @Provides
    fun activityApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): ActivityApi = sessionRetrofit(retrofit, client, sessions).create(ActivityApi::class.java)

    @Provides
    @SessionChatApi
    fun sessionChatApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): GaiaApi = sessionRetrofit(retrofit, client, sessions).create(GaiaApi::class.java)

    @Provides
    fun insightApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): InsightApi = sessionRetrofit(retrofit, client, sessions).create(InsightApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object IdentityApiProvider {
    @Provides
    fun identityApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): IdentityApi = sessionRetrofit(retrofit, client, sessions).create(IdentityApi::class.java)
}

private fun sessionRetrofit(
    retrofit: Retrofit,
    client: OkHttpClient,
    sessions: SessionManager,
): Retrofit {
    val origin = RequestSession((sessions.state.value as? AuthSessionState.SignedIn)?.sessionGeneration)
    val transport = client.newBuilder().retryOnConnectionFailure(false).build()
    return retrofit
        .newBuilder()
        .callFactory { request -> transport.newCall(request.newBuilder().tag(RequestSession::class.java, origin).build()) }
        .build()
}

@Module
@InstallIn(SingletonComponent::class)
object AssistantCodeApiProvider {
    @Provides
    fun assistantCode(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): CodeSessions {
        val transport = client.newBuilder().addNetworkInterceptor(codeRetryPolicy).build()
        return codeSessions(sessionRetrofit(retrofit, transport, sessions))
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AuthenticatedApiProviders {
    @Provides fun mcpApi(retrofit: Retrofit): McpApi = retrofit.create(McpApi::class.java)

    @Provides
    fun apiKeysApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): ApiKeysApi =
        retrofit
            .newBuilder()
            .client(client.newBuilder().retryOnConnectionFailure(false).build())
            .build()
            .create(ApiKeysApi::class.java)

    @Provides fun transcriptionApi(retrofit: Retrofit): TranscriptionApi = retrofit.create(TranscriptionApi::class.java)

    @Provides fun webSocketRenewalApi(retrofit: Retrofit): WebSocketRenewalApi = retrofit.create(WebSocketRenewalApi::class.java)

    @Provides fun imageCatalogApi(retrofit: Retrofit): ImageCatalogApi = retrofit.create(ImageCatalogApi::class.java)

    @Provides fun assistantApi(retrofit: Retrofit): AssistantApi = retrofit.create(AssistantApi::class.java)

    @Provides fun promptApi(retrofit: Retrofit): PromptApi = retrofit.create(PromptApi::class.java)

    @Provides fun mediaApi(retrofit: Retrofit): MediaApi = retrofit.create(MediaApi::class.java)

    @Provides fun notificationApi(retrofit: Retrofit): NotificationApi = retrofit.create(NotificationApi::class.java)

    @Provides fun integrationApi(retrofit: Retrofit): IntegrationApi = retrofit.create(IntegrationApi::class.java)

    @Provides
    fun connectedDeviceApi(
        retrofit: Retrofit,
        json: Json,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): ConnectedDeviceApi =
        retrofit
            .newBuilder()
            .apply {
                converterFactories().clear()
                addConverterFactory(Json(json) { explicitNulls = true }.asConverterFactory(JSON_MIME.toMediaType()))
                client(client.newBuilder().retryOnConnectionFailure(false).build())
            }.build()
            .create(ConnectedDeviceApi::class.java)

    @Provides fun memoryApi(retrofit: Retrofit): MemoryApi = retrofit.create(MemoryApi::class.java)

    @Provides fun accountApi(retrofit: Retrofit): AccountApi = retrofit.create(AccountApi::class.java)

    @Provides fun accountAccessApi(retrofit: Retrofit): AccountAccessApi = retrofit.create(AccountAccessApi::class.java)

    @Provides fun googleIdentityApi(retrofit: Retrofit): GoogleIdentityApi = retrofit.create(GoogleIdentityApi::class.java)

    @Provides fun realtimeApi(retrofit: Retrofit): RealtimeApi = retrofit.create(RealtimeApi::class.java)

    @Provides fun voiceApi(retrofit: Retrofit): VoiceApi = retrofit.create(VoiceApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object WorkspaceIntegrationApiProviders {
    @Provides
    fun googleIntegrationApi(
        configuration: EnvironmentConfiguration,
        json: Json,
        @GoogleIntegrationHttpClient client: OkHttpClient,
    ): GoogleIntegrationApi =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MIME.toMediaType()))
            .build()
            .create(GoogleIntegrationApi::class.java)

    @Provides
    fun microsoftIntegrationApi(
        configuration: EnvironmentConfiguration,
        json: Json,
        @GoogleIntegrationHttpClient client: OkHttpClient,
    ): MicrosoftIntegrationApi =
        Retrofit
            .Builder()
            .baseUrl(configuration.apiBaseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(JSON_MIME.toMediaType()))
            .build()
            .create(MicrosoftIntegrationApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object SpeechApiProviders {
    @Provides fun speechApi(retrofit: Retrofit): SpeechApi = retrofit.create(SpeechApi::class.java)

    @Provides
    fun personalVoiceApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
    ): PersonalVoiceApi =
        retrofit
            .newBuilder()
            .client(client.newBuilder().retryOnConnectionFailure(false).build())
            .build()
            .create(PersonalVoiceApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object SubagentApiProviders {
    @Provides fun agentTeamsClient(retrofit: Retrofit): AgentTeamsClient = retrofit.create(AgentTeamsClient::class.java)

    @Provides fun subagentApi(retrofit: Retrofit): SubagentApi = retrofit.create(SubagentApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
fun interface NetworkBindings {
    @Binds
    @Singleton
    fun oauthGateway(implementation: NetworkOAuthGateway): OAuthGateway
}

@Module
@InstallIn(SingletonComponent::class)
object MediaCreationApiProvider {
    @Provides
    fun mediaCreationApi(
        retrofit: Retrofit,
        @AuthenticatedHttpClient client: OkHttpClient,
        sessions: SessionManager,
    ): MediaCreationApi {
        val transport =
            client
                .newBuilder()
                .readTimeout(30, TimeUnit.MINUTES)
                .addNetworkInterceptor { chain ->
                    val request = chain.request()
                    val response = chain.proceed(request)
                    // OkHttp follows a 503 with Retry-After 0 even when connection retries are disabled.
                    // A provider may already have charged for extraction. A saved document is just a read.
                    if (response.code == 503 && response.header("Retry-After")?.toIntOrNull() == 0 && isLayerExtraction(request)) {
                        response.newBuilder().removeHeader("Retry-After").build()
                    } else {
                        response
                    }
                }.build()
        return sessionRetrofit(retrofit, transport, sessions).create(MediaCreationApi::class.java)
    }

    private fun isLayerExtraction(request: Request): Boolean {
        val call = request.tag(Invocation::class.java) ?: return false
        val input = call.arguments().firstOrNull() as? LayerDocumentRequest ?: return false
        return input.layerDocumentId == null
    }
}
