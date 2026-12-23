package com.gaiaframework.gaia.core.data.features

import android.content.Context
import android.net.Uri
import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.model.RealtimeVoice
import com.gaiaframework.gaia.core.model.VoiceAppTransports
import com.gaiaframework.gaia.core.model.VoiceCallPage
import com.gaiaframework.gaia.core.model.VoiceCallSummary
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceClipCoverage
import com.gaiaframework.gaia.core.model.VoiceClipGap
import com.gaiaframework.gaia.core.model.VoiceEntryReplay
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.VoiceRecording
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.core.model.VoiceTaskAssociation
import com.gaiaframework.gaia.core.model.voiceModels
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.dto.VoiceCaptionDto
import com.gaiaframework.gaia.core.network.dto.VoiceImageUploadDto
import com.gaiaframework.gaia.core.network.dto.VoiceModelDto
import com.gaiaframework.gaia.core.network.dto.VoiceRecordingDto
import com.gaiaframework.gaia.core.network.dto.VoiceSessionDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkVoiceRepository
    @Inject
    constructor(
        private val api: VoiceApi,
        private val legacy: RealtimeRepository,
        @ApplicationContext private val context: Context,
    ) : VoiceRepository {
        override suspend fun sessions(
            conversationId: String,
            before: String?,
        ): VoiceCallPage =
            try {
                val page = api.sessions(conversationId, before)
                VoiceCallPage(
                    page.sessions.map { VoiceCallSummary(it.sessionId, it.conversationId, it.startedAt, it.status) },
                    page.nextCursor,
                )
            } catch (error: HttpException) {
                if (error.code() !in listOf(404, 405)) throw error
                VoiceCallPage()
            }

        override suspend fun entryReplay(
            sessionId: String,
            entryId: String,
        ): VoiceEntryReplay {
            val value = api.entryReplay(sessionId, entryId)

            return VoiceEntryReplay(
                value.sessionId,
                value.entryId,
                value.scope,
                value.revision,
                value.status,
                value.reason,
                value.mediaId,
                value.coverage?.let { coverage ->
                    VoiceClipCoverage(
                        coverage.startSample,
                        coverage.endSample,
                        coverage.sampleRate,
                        coverage.gaps.map {
                            VoiceClipGap(it.startSample, it.endSample)
                        },
                    )
                },
            )
        }

        override suspend fun models(): List<VoiceModel> =
            try {
                api
                    .models()
                    .models
                    .map(VoiceModelDto::toModel)
                    .filter(VoiceModel::compatible)
            } catch (error: HttpException) {
                if (error.code() !in listOf(404, 405)) throw error
                legacy.providers().flatMap { it.voiceModels() }
            }

        override suspend fun session(id: String): VoiceSessionSnapshot {
            val response = api.session(id)

            return VoiceSessionSnapshot(
                sessionId = response.session.sessionId,
                conversationId = response.session.conversationId,
                status = response.session.status,
                epoch = response.session.epoch,
                generation = response.session.generation,
                captions = response.entries.map(VoiceCaptionDto::toModel),
                tasks = response.tasks.map { VoiceTaskAssociation(it.taskId, it.runId, it.status) },
                durationSeconds = response.session.savedDurationSeconds(),
                recordingStatus = response.session.recordingStatus,
            )
        }

        override suspend fun recordings(sessionId: String): List<VoiceRecording> =
            api.recordings(sessionId).recordings.map(VoiceRecordingDto::toModel)

        override suspend fun exportRecordings(
            sessionId: String,
            kind: String,
            destination: String,
        ) {
            require(kind in setOf("assistant", "full_call"))

            val uri = Uri.parse(destination)

            require(uri.scheme == "content") { "Choose an export document." }
            api.exportRecordings(sessionId, kind).use { response ->
                withContext(Dispatchers.IO) {
                    var complete = false

                    try {
                        context.contentResolver.openOutputStream(uri, "wt").use { output ->
                            checkNotNull(output) { "The selected document is unavailable." }
                            response.byteStream().use { input ->
                                val buffer = ByteArray(65_536)

                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = runInterruptible { input.read(buffer) }

                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                        complete = true
                    } finally {
                        // Never leave an apparently complete partial ZIP in the chosen document.
                        if (!complete) runCatching { context.contentResolver.openOutputStream(uri, "wt")?.close() }
                    }
                }
            }
        }

        override suspend fun uploadImage(
            sessionId: String,
            dataUrl: String,
        ): String {
            require(dataUrl.length <= 11_184_900) { "Use images up to 8 MiB." }

            return api.uploadImage(sessionId, VoiceImageUploadDto(dataUrl)).mediaId
        }
    }

private fun VoiceModelDto.supportedDelegationModes(): List<String> {
    if (capabilities.delegatedWork == false) return emptyList()

    // Older Live catalogs advertise a default without an explicit list of supported modes.
    val modes = listOf("client", "responses")
    val advertised = capabilities.delegationModes ?: return if (defaultDelegationMode in modes) modes else emptyList()

    return modes.filter { it in advertised }
}

private fun VoiceModelDto.toModel() =
    VoiceModel(
        id = id,
        displayName = displayName,
        provider = provider,
        providerModel = providerModel,
        runtime = runtime,
        protocolVersion = protocolVersion,
        websocketRoute = websocketRoute,
        voices = voices.map { RealtimeVoice(it.id, it.displayName, it.type, it.tone, it.description) },
        defaultVoice = defaultVoice,
        configured = availability.configured,
        isDefault = isDefault,
        continuousAudio = capabilities.continuousAudio,
        continuousVideo = capabilities.continuousVideo && (id != "openai:gpt-live-1.2" || (capabilities.videoStreamFps ?: 0) > 0),
        videoStreamFps = capabilities.videoStreamFps?.takeIf { capabilities.continuousVideo && it > 0 }?.coerceAtMost(60),
        textContext = capabilities.textContext,
        delegationModes = supportedDelegationModes(),
        delegatedWork = capabilities.delegatedWork == true,
        fullCallRecording = capabilities.fullCallRecording,
        alignedAssistantRecording = capabilities.alignedAssistantRecording,
        appTransports = appTransports?.let { VoiceAppTransports(it.supported, it.preferred, it.websocketFallbackEnabled) },
    )

private fun VoiceCaptionDto.toModel() = VoiceCaption(id, messageId, speaker, text, revision, index, epoch, partial)

private fun VoiceRecordingDto.toModel() =
    VoiceRecording(id, sessionId, epoch, index, kind, status, startMs, endMs, mediaId, timing, outputProvenance)

private fun VoiceSessionDto.savedDurationSeconds(): Long {
    usageSeconds?.takeIf { it.isFinite() && it >= 0 }?.let { return it.toLong() }

    val start = startedAt ?: return 0
    val end = updatedAt ?: return 0

    return if (start >= 0 && end >= start) (end - start) / 1_000 else 0
}
