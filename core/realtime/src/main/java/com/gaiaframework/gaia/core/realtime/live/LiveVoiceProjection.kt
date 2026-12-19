package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.SavedVoiceCall
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceCaptionPreview
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceTypedInput
import com.gaiaframework.gaia.core.network.dto.VoiceCaptionDto
import com.gaiaframework.gaia.core.network.voice.LiveVoiceEvent
import com.gaiaframework.gaia.core.network.voice.allowsLiveVideo
import com.gaiaframework.gaia.core.network.voice.liveVideoStreamFps
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

internal class LiveVoiceProjection(
    private val json: Json,
) {
    fun apply(
        event: LiveVoiceEvent,
        state: VoiceSessionState,
    ): VoiceSessionState =
        when (event.type) {
            "conversation.entry.added", "conversation.entry.updated" -> caption(event.payload, state)
            "voice.caption.preview" -> preview(event, state)
            "message.persisted" -> typedInput(event.payload, state)
            "voice.recording.updated" -> recording(event.payload, state)
            "voice.task.event" -> task(event.payload, state)
            "voice.playback.clear" ->
                state.copy(
                    playbackInterruptions = state.playbackInterruptions + 1,
                    captionPreviews = state.captionPreviews.filterNot { it.speaker == "assistant" },
                    outputLevel = 0f,
                    interruptedCaptionId = state.captions.lastOrNull { it.speaker == "assistant" }?.id,
                )
            else -> state
        }

    fun ready(
        payload: JsonObject,
        state: VoiceSessionState,
    ): VoiceSessionState {
        val capabilities = (payload["model"] as? JsonObject)?.get("capabilities") as? JsonObject
        val textAllowed = (capabilities?.get("textContext") as? JsonPrimitive)?.booleanOrNull ?: true
        val recording = payload["recording"] as? JsonObject
        val active = recording?.boolean("fullCallActive") == true
        val streamRate = payload.liveVideoStreamFps()
        val compatibleVideo = (state.videoStreamFps == null) == (streamRate == null)

        return state.copy(
            captionPreviews = emptyList(),
            videoConnection = state.videoConnection.takeIf { compatibleVideo && payload.allowsLiveVideo() },
            videoStreamFps =
                state.videoStreamFps?.takeIf { state.videoConnection != null && it > 0 }?.let { selected ->
                    streamRate?.coerceAtMost(selected)
                },
            textContext = state.textContext && textAllowed,
            recordingAllowed = recording?.boolean("allowed") == true,
            recordingActive = active,
            recordingStatus = if (active && state.recordingStatus == "off") "active" else state.recordingStatus,
        )
    }

    fun restore(
        saved: SavedVoiceCall,
        state: VoiceSessionState,
    ): VoiceSessionState =
        state.copy(
            error = state.error.takeUnless { it == SAVED_VOICE_REFRESH_ERROR },
            recordings = saved.recordings,
            recordingStatus =
                if (state.connection == VoiceConnectionState.IDLE || state.connection == VoiceConnectionState.FAILED) {
                    saved.snapshot.recordingStatus ?: state.recordingStatus
                } else {
                    state.recordingStatus
                },
            captions = merge(state, saved.snapshot.captions),
            taskRunIds = (state.taskRunIds + saved.snapshot.tasks.mapNotNull { it.runId }).distinct(),
        )

    fun refreshFailed(state: VoiceSessionState): VoiceSessionState =
        if (state.error == null || state.error == SAVED_VOICE_REFRESH_ERROR) {
            state.copy(error = SAVED_VOICE_REFRESH_ERROR)
        } else {
            state
        }

    private fun recording(
        payload: JsonObject,
        state: VoiceSessionState,
    ): VoiceSessionState =
        state.copy(
            recordingActive = state.connection == VoiceConnectionState.ACTIVE && payload.boolean("fullCallActive"),
            recordingStatus = payload.string("status") ?: state.recordingStatus,
        )

    private fun task(
        payload: JsonObject,
        state: VoiceSessionState,
    ): VoiceSessionState = payload.string("runId")?.let { state.copy(taskRunIds = (state.taskRunIds + it).distinct()) } ?: state

    private fun preview(
        event: LiveVoiceEvent,
        state: VoiceSessionState,
    ): VoiceSessionState {
        if (!state.live || state.connection != VoiceConnectionState.ACTIVE) return state
        if (state.sessionId == null || event.sessionId != state.sessionId) return state

        val update = event.payload.previewCaption() ?: return state
        return state.copy(captionPreviews = update.applyTo(state.captionPreviews))
    }

    private fun VoiceCaptionPreview.applyTo(previous: List<VoiceCaptionPreview>): List<VoiceCaptionPreview> {
        val captions = previous.toMutableList()
        val index = captions.indexOfFirst { it.speaker == speaker }

        when {
            text.isBlank() -> captions.removeAll { it.speaker == speaker && it.id == id }
            index < 0 -> captions.add(this)
            else -> captions[index] = this
        }
        return captions
    }

    private fun JsonObject.previewCaption(): VoiceCaptionPreview? {
        fun field(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        val id = field("id")?.takeIf { it.isNotBlank() } ?: return null
        val speaker = field("speaker")?.takeIf { it == "user" || it == "assistant" } ?: return null
        val text = field("text") ?: return null

        return VoiceCaptionPreview(id, speaker, text)
    }

    private fun typedInput(
        payload: JsonObject,
        state: VoiceSessionState,
    ): VoiceSessionState {
        val input = savedTypedInput(payload, state.captions.lastOrNull()?.id) ?: return state
        // The saved identity is authoritative. Repeated delivery must not reorder or duplicate input.

        if (state.typedInputs.any { it.messageId == input.messageId }) return state
        return state.copy(typedInputs = state.typedInputs + input)
    }

    private fun savedTypedInput(
        payload: JsonObject,
        afterCaptionId: String?,
    ): VoiceTypedInput? {
        if (payload.string("provenance") != "typed" || payload.string("role") != "user") return null

        val messageId = payload.string("messageId")?.takeIf { it.isNotBlank() } ?: return null
        val content = payload["content"] as? JsonArray ?: return null
        val parts = content.filterIsInstance<JsonObject>()
        val text = parts.filter { it.string("type") == "text" }.mapNotNull { it.string("text") }.joinToString("")
        val images = parts.filter { it.string("type") == "image" }.mapNotNull { it.string("mediaId") }.distinct()

        return VoiceTypedInput(messageId, text, images, afterCaptionId).takeIf { text.isNotBlank() || images.isNotEmpty() }
    }

    private fun caption(
        payload: JsonObject,
        state: VoiceSessionState,
    ): VoiceSessionState {
        val entry = json.decodeFromJsonElement<VoiceCaptionDto>(payload.getValue("entry"))
        val value =
            VoiceCaption(entry.id, entry.messageId, entry.speaker, entry.text, entry.revision, entry.index, entry.epoch, entry.partial)

        val prior = state.captions.firstOrNull { it.id == value.id }
        if (prior != null && !value.canRevise(prior)) return state
        if (prior == null && value.epoch < (state.captions.lastOrNull()?.epoch ?: 0)) return state
        return state.copy(captions = merge(state, listOf(value)))
    }

    private fun VoiceCaption.canRevise(old: VoiceCaption): Boolean =
        id == old.id &&
            messageId == old.messageId &&
            speaker == old.speaker &&
            index == old.index &&
            epoch == old.epoch &&
            revision > old.revision &&
            (old.partial || !partial)

    private fun merge(
        state: VoiceSessionState,
        added: List<VoiceCaption>,
    ): List<VoiceCaption> =
        (state.captions + added.filterNot { it.partial && it.id == state.interruptedCaptionId })
            .groupBy { it.id }
            .values
            .map { entries -> entries.reduce { prior, next -> if (next.canRevise(prior)) next else prior } }
            .sortedBy { it.index }
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.boolean(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

internal const val SAVED_VOICE_REFRESH_ERROR = "Saved voice state could not be refreshed."
