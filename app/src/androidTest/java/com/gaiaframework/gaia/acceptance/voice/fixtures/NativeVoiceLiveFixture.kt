package com.gaiaframework.gaia

import android.content.Context
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.chat.NetworkRunRepository
import com.gaiaframework.gaia.core.data.chat.NetworkSubagentRepository
import com.gaiaframework.gaia.core.data.features.NetworkMediaRepository
import com.gaiaframework.gaia.core.data.features.NetworkRealtimeRepository
import com.gaiaframework.gaia.core.data.features.NetworkVoiceRepository
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryScheduler
import com.gaiaframework.gaia.core.domain.chat.RunRecoveryStore
import com.gaiaframework.gaia.core.domain.features.SettingsRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceCallContext
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.RealtimeApi
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.stream.RunEventStreamClient
import com.gaiaframework.gaia.core.realtime.RealtimeVoiceEngine
import com.gaiaframework.gaia.core.realtime.TranslationAudioExporter
import com.gaiaframework.gaia.core.realtime.VoiceRuntime
import com.gaiaframework.gaia.core.realtime.live.AndroidLiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.GaiaLiveVoiceEngine
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceAudioFactory
import com.gaiaframework.gaia.core.realtime.live.LiveVoiceMediaFactory
import com.gaiaframework.gaia.feature.voice.VoiceViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Collections

/** Production repositories, catalog/runtime routing, ViewModel and native audio. Preferences/session stay in memory. */
internal class NativeVoiceLiveFixture private constructor(
    val connection: NativeAcceptanceConnection,
    val voices: NetworkVoiceRepository,
    val media: NetworkMediaRepository,
    val audio: NativeVoiceAcceptanceAudio,
    val spokenInterruption: NativeVoiceSpokenInterruption?,
    val settings: SettingsRepository,
    val runtime: VoiceRuntime,
    val viewModel: VoiceViewModel,
    val chatVoice: com.gaiaframework.gaia.feature.chats.ChatVoiceCoordinator,
    val subagents: NetworkSubagentRepository,
    val runs: NetworkRunRepository,
    val conversations: NetworkConversationRepository,
    private val socketProbe: NativeVoiceSocketProbe,
    val diagnostics: MutableList<String>,
    private val scope: CoroutineScope,
) {
    fun disconnectOwnedLiveSocket() = socketProbe.disconnectOwnedLiveSocket()

    fun observeSyntheticTurn(turn: NativeVoiceTurnDiagnostics?) {
        socketProbe.syntheticTurn = turn
    }

    val videoFramesSent get() = socketProbe.videoFramesSent.get()

    fun subagentsViewModel() =
        com.gaiaframework.gaia.feature.chats
            .SubagentsViewModel(subagents, runs, conversations)

    val pendingResultSpeechArchives = java.util.Collections.synchronizedList(mutableListOf<NativeVoiceResultArchiveExpectation>())
    val resultSpeechObservations = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    var presentedReview: StateFlow<VoiceReviewState> = viewModel.reviewState
    var reviewAction: (VoiceReviewAction) -> Unit = viewModel::onReviewAction

    suspend fun report(
        bridge: String,
        result: JSONObject,
    ) = withContext(Dispatchers.IO) {
        NativeVoiceResultArchiveVerifier.verify(this@NativeVoiceLiveFixture)
        result.put("resultSpeechObservations", org.json.JSONArray(resultSpeechObservations))
        result.put("playbackTiming", audio.playbackDiagnostic())
        connection.bare
            .newCall(
                Request
                    .Builder()
                    .url("$bridge/result")
                    .post(result.put("socketTiming", audio.socketTiming()).toString().toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute()
            .use {
                check(it.isSuccessful)
            }
    }

    suspend fun close() {
        runtime.stop()
        delay(4_000)
        scope.cancel()
        withContext(Dispatchers.IO) { NativeVoiceRtcAudioProbe.save() }
        connection.close()
    }

    companion object {
        suspend fun create(
            context: Context,
            bridge: String,
            selectedTools: List<String> = emptyList(),
            socketDevice: LiveVoiceAudioFactory? = null,
        ): NativeVoiceLiveFixture {
            val connection = NativeAcceptanceConnection.create(bridge)
            val pcm =
                withContext(Dispatchers.IO) {
                    connection.bare.newCall(Request.Builder().url("$bridge/pcm").build()).execute().use {
                        check(it.isSuccessful)
                        it.body.bytes().also { bytes -> require(bytes.size in 1..2_000_000 && bytes.size % 2 == 0) }
                    }
                }
            val retrofit = connection.retrofit
            val legacy = NetworkRealtimeRepository(retrofit.create(RealtimeApi::class.java))
            val diagnostics = Collections.synchronizedList(mutableListOf<String>())

            suspend fun <T> observeVoice(
                phase: String,
                read: suspend () -> T,
            ): T =
                try {
                    read()
                } catch (error: Exception) {
                    val status = (error as? retrofit2.HttpException)?.code()

                    if (diagnostics.size <
                        80
                    ) {
                        diagnostics.add(
                            "voice_${phase}_failed=${error.javaClass.simpleName}:cause=${error.cause?.javaClass?.simpleName}:http=$status",
                        )
                    }
                    throw error
                }
            val originalVoiceApi = retrofit.create(VoiceApi::class.java)
            val observedVoiceApi =
                object : VoiceApi by originalVoiceApi {
                    override suspend fun session(id: String): com.gaiaframework.gaia.core.network.dto.VoiceSessionSnapshotDto =
                        observeVoice("snapshot") { originalVoiceApi.session(id) }

                    override suspend fun recordings(id: String): com.gaiaframework.gaia.core.network.dto.VoiceRecordingsDto =
                        observeVoice("recordings") { originalVoiceApi.recordings(id) }

                    override suspend fun exportRecordings(
                        id: String,
                        kind: String,
                    ): okhttp3.ResponseBody = observeVoice("export") { originalVoiceApi.exportRecordings(id, kind) }
                }
            val voices = NetworkVoiceRepository(observedVoiceApi, legacy, context)
            val conversations =
                NetworkConversationRepository(retrofit.create(GaiaApi::class.java), retrofit.create(AssistantApi::class.java))
            val subagents =
                NetworkSubagentRepository(
                    retrofit.create(com.gaiaframework.gaia.core.network.SubagentApi::class.java),
                    com.gaiaframework.gaia.core.data.chat
                        .SubagentOperationStore(MutableStateFlow("fixture")),
                )
            val settings =
                object : SettingsRepository {
                    override val settings =
                        MutableStateFlow(AppSettings(model = "openai/gpt-6-astra", selectedToolFunctions = selectedTools))

                    override suspend fun update(settings: AppSettings) {
                        this.settings.value = settings
                    }
                }
            val originalMediaApi = retrofit.create(MediaApi::class.java)
            val observedMediaApi =
                object : MediaApi by originalMediaApi {
                    override suspend fun media(id: String): com.gaiaframework.gaia.core.network.dto.MediaDto =
                        try {
                            originalMediaApi.media(id)
                        } catch (error: Exception) {
                            val status = (error as? retrofit2.HttpException)?.code()

                            if (diagnostics.size <
                                80
                            ) {
                                diagnostics.add(
                                    "media_metadata_failed=${error.javaClass.simpleName}:" +
                                        "cause=${error.cause?.javaClass?.simpleName}:http=$status",
                                )
                            }
                            throw error
                        }
                }
            val media = NetworkMediaRepository(observedMediaApi, connection.bare, context, allowLoopbackHttp = true)
            val runs =
                NetworkRunRepository(
                    retrofit.create(GaiaApi::class.java),
                    RunEventStreamClient(connection.client, connection.configuration, connection.json, connection.sessions),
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
            val authorizationFactory =
                com.gaiaframework.gaia.core.realtime.SocketAuthorizationFactory(
                    connection.sessions,
                    retrofit.create(com.gaiaframework.gaia.core.network.auth.WebSocketRenewalApi::class.java),
                    connection.json,
                )
            val socketProbe = NativeVoiceSocketProbe()
            val spokenInterruption =
                if (androidx.test.platform.app.InstrumentationRegistry
                        .getArguments()
                        .getString("nativeVoiceInterruption") == "true"
                ) {
                    NativeVoiceSpokenInterruption(
                        pcm,
                        captureSyntheticRtc =
                            androidx.test.platform.app.InstrumentationRegistry
                                .getArguments()
                                .getString("nativeVoiceSyntheticCapture") == "true",
                        syntheticDspBypass =
                            androidx.test.platform.app.InstrumentationRegistry
                                .getArguments()
                                .getString("nativeVoiceSyntheticDspBypass") == "true",
                    )
                } else {
                    null
                }
            val audio =
                NativeVoiceAcceptanceAudio(
                    context,
                    pcm,
                    socketProbe::summary,
                    spokenInterruption,
                    socketDevice ?: AndroidLiveVoiceAudioFactory(context),
                    reportFailureToTest = socketDevice != null,
                )
            // A supplied test device must never fall through to the system microphone.
            val rooms = if (socketDevice == null) NativeVoiceRtcAudioProbe.factory(context, spokenInterruption) else null
            val live =
                GaiaLiveVoiceEngine(
                    LiveVoiceMediaFactory(audio, rooms),
                    socketProbe.client(connection.client),
                    connection.configuration,
                    connection.json,
                    VoiceCallContext(voices, conversations, settings),
                    authorizationFactory,
                )
            val runtime =
                VoiceRuntime(
                    RealtimeVoiceEngine(
                        context,
                        connection.client,
                        connection.configuration,
                        connection.json,
                        TranslationAudioExporter(context),
                        authorizationFactory,
                    ),
                    live,
                )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope.launch {
                runtime.state
                    .map {
                        "${it.connection}:record=${it.recordingActive}/${it.recordingStatus}:" +
                            "error=${it.error}:recovery=${it.recoveryDiagnostic}"
                    }.distinctUntilChanged()
                    .collect { if (diagnostics.size < 80) diagnostics.add(it) }
            }

            val sessions =
                object : VoiceSessions {
                    override val state = runtime.state
                    override val clipUpdates = runtime.clipUpdates

                    override fun start(configuration: VoiceSessionConfiguration) {
                        scope.launch { runtime.start(configuration) }
                    }

                    override fun setMuted(muted: Boolean) {
                        runtime.muted = muted
                    }

                    override fun setOutputMuted(muted: Boolean) = runtime.setOutputMuted(muted)

                    override fun offerVideo(frame: VoiceControlAction.VideoFrame) = runtime.offerVideo(frame)

                    override fun setRecording(enabled: Boolean) {
                        diagnostics.add("recording_command=$enabled")
                        runtime.setRecording(enabled)
                    }

                    override suspend fun sendText(text: String) = runtime.sendText(text)

                    override suspend fun sendInput(
                        text: String,
                        images: List<VoiceInputImage>,
                        mediaIds: List<String>,
                    ) = runtime.sendText(text, images, mediaIds)

                    override fun stop() = runtime.stop()

                    override suspend fun exportTranslationAudio() = runtime.exportTranslationAudio()
                }
            val model =
                withContext(
                    Dispatchers.Main,
                ) {
                    VoiceViewModel(
                        legacy,
                        settings,
                        sessions,
                        voices,
                        VoiceCallReview(runs, media, conversations, NativeVoiceApprovalDecisions(), voices, subagents),
                        conversations,
                    )
                }
            val chatVoice =
                com.gaiaframework.gaia.feature.chats.ChatVoiceCoordinator(
                    sessions,
                    voices,
                    VoiceCallReview(runs, media, conversations, NativeVoiceApprovalDecisions(), voices, subagents),
                )
            return NativeVoiceLiveFixture(
                connection,
                voices,
                media,
                audio,
                spokenInterruption,
                settings,
                runtime,
                model,
                chatVoice,
                subagents,
                runs,
                conversations,
                socketProbe,
                diagnostics,
                scope,
            )
        }
    }
}
