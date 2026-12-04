package com.gaiaframework.gaia

import android.content.Context
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.chat.NetworkRunRepository
import com.gaiaframework.gaia.core.data.chat.NetworkSubagentRepository
import com.gaiaframework.gaia.core.data.features.NetworkAssistantRepository
import com.gaiaframework.gaia.core.data.features.NetworkImageCatalogRepository
import com.gaiaframework.gaia.core.data.features.NetworkImageMediaRepository
import com.gaiaframework.gaia.core.domain.chat.ChatDraftStore
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.SubagentApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import com.gaiaframework.gaia.core.notifications.ActiveConversationTracker
import com.gaiaframework.gaia.feature.chats.ChatDependencies
import com.gaiaframework.gaia.feature.chats.ChatRunStarter
import com.gaiaframework.gaia.feature.chats.ChatVoiceCoordinator
import com.gaiaframework.gaia.feature.chats.ChatsViewModel
import com.gaiaframework.gaia.feature.chats.ComputerPickerViewModel
import com.gaiaframework.gaia.feature.chats.SubagentsViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.OkHttpClient
import java.lang.reflect.Proxy

/** Uses production chat/Run/catalog/media implementations, with ONLY session/draft/preferences in memory. */
internal class NativeImageLiveFixture private constructor(
    val dependencies: ChatDependencies,
    val images: NetworkImageMediaRepository,
    private val catalogs: NetworkImageCatalogRepository,
    private val voice: VoiceSessions,
    private val coordinator: ChatVoiceCoordinator?,
    private val client: OkHttpClient,
    private val subagents: NetworkSubagentRepository,
) {
    fun subagentsViewModel(): SubagentsViewModel = SubagentsViewModel(subagents, dependencies.runs, dependencies.conversations)

    fun computerPickerViewModel(): ComputerPickerViewModel =
        ComputerPickerViewModel(stub<ComputerRepository> { name -> error("Unexpected Computer operation $name") })

    fun viewModel(): ChatsViewModel =
        ChatsViewModel(
            dependencies,
            ChatRunStarter(dependencies),
            ActiveConversationTracker(),
            stub<UserEventRepository> { name ->
                when (name) {
                    "getEvents" -> emptyFlow<UserEvent>()
                    "getConnected" -> MutableStateFlow(false)
                    else -> error("Unexpected user-event operation")
                }
            },
            coordinator ?: ChatVoiceCoordinator(voice),
            catalogs,
        )

    fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    companion object {
        suspend fun create(
            context: Context,
            bridge: String,
            model: String,
            selectedFunctions: List<String> = listOf("generate_image", "edit_image"),
            voiceCoordinator: ChatVoiceCoordinator? = null,
        ): NativeImageLiveFixture {
            val connection = NativeAcceptanceConnection.create(bridge)
            val configuration = connection.configuration
            val sessions = connection.sessions
            val client = connection.client
            // The debug manifest permits cleartext only on numeric loopback. Filesystem storage may sign
            // the equivalent localhost URL; change only that host on this explicitly reversed fixture port.
            val fixturePort = java.net.URI(configuration.apiBaseUrl).port
            val bare =
                connection.bare
                    .newBuilder()
                    .addInterceptor { chain ->
                        val original = chain.request()
                        val url = original.url
                        val request =
                            if (url.scheme == "http" && url.host == "localhost" && url.port == fixturePort) {
                                original.newBuilder().url(url.newBuilder().host("127.0.0.1").build()).build()
                            } else {
                                original
                            }
                        chain.proceed(request)
                    }.build()
            val json = connection.json
            val retrofit = connection.retrofit
            val api = retrofit.create(GaiaApi::class.java)
            val runs =
                NetworkRunRepository(
                    api,
                    RunEventStreamClient(client, configuration, json, sessions),
                    object : RunRecoveryStore {
                        private var id: String? = null

                        override suspend fun pendingRunId() = id

                        override suspend fun setPendingRunId(runId: String?) {
                            id = runId
                        }
                    },
                    object : RunRecoveryScheduler {
                        override suspend fun schedule() = Unit

                        override suspend fun cancel() = Unit
                    },
                )
            val settings = MutableStateFlow(AppSettings(model = model, selectedToolFunctions = selectedFunctions))
            val dependencies =
                ChatDependencies(
                    NetworkConversationRepository(api, retrofit.create(AssistantApi::class.java)),
                    runs,
                    object : ChatDraftStore {
                        private var draft = ChatDraft(null, "")

                        override suspend fun read() = draft

                        override suspend fun write(draft: ChatDraft) {
                            this.draft = draft
                        }

                        override suspend fun clear() {
                            draft = ChatDraft(null, "")
                        }

                        override suspend fun clearIfMatches(expected: ChatDraft) {
                            if (draft == expected) clear()
                        }
                    },
                    NetworkAssistantRepository(retrofit.create(AssistantApi::class.java)),
                    object : SettingsRepository {
                        override val settings = settings

                        override suspend fun update(settings: AppSettings) {
                            this.settings.value = settings
                        }
                    },
                    stub<SpeechRepository> { name ->

                        if (name == "getPlaybackActive") MutableStateFlow(false) else error("Audio is outside image acceptance")
                    },
                )
            return NativeImageLiveFixture(
                dependencies,
                NetworkImageMediaRepository(retrofit.create(MediaApi::class.java), bare, context, allowLoopbackHttp = true),
                NetworkImageCatalogRepository(retrofit.create(ImageCatalogApi::class.java)),
                stub<VoiceSessions> { name ->
                    if (name ==
                        "getState"
                    ) {
                        MutableStateFlow(VoiceSessionState())
                    } else {
                        error("Voice is outside image acceptance")
                    }
                },
                voiceCoordinator,
                client,
                NetworkSubagentRepository(
                    retrofit.create(SubagentApi::class.java),
                    com.gaiaframework.gaia.core.data.chat
                        .SubagentOperationStore(MutableStateFlow("fixture")),
                ),
            )
        }

        private inline fun <reified T> stub(crossinline answer: (String) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T
    }
}
