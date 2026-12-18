package com.gaiaframework.gaia.core.realtime.live

import com.gaiaframework.gaia.core.domain.voice.SavedVoiceCall
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionSnapshot
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.network.voice.LiveVoiceEvent
import com.gaiaframework.gaia.core.network.voice.LiveVoiceProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVoiceProjectionTest {
    @Test
    fun previewsStaySeparateAndClearOnlyTheMatchingTurn() {
        val projection = LiveVoiceProjection(Json)
        var state = VoiceSessionState(sessionId = "s", live = true, connection = VoiceConnectionState.ACTIVE)

        fun send(
            id: String,
            speaker: String,
            text: String,
            session: String = "s",
        ) {
            val payload =
                buildJsonObject {
                    put("id", id)
                    put("speaker", speaker)
                    put("text", text)
                }
            state = projection.apply(LiveVoiceEvent("voice.caption.preview", session, payload), state)
        }

        send("1", "user", "go")
        send("2", "assistant", "I")
        send("1", "user", "go on")
        send("3", "assistant", "I hear you")
        send("2", "assistant", "")
        send("3", "assistant", "", session = "other")
        send("4", "system", "invalid")
        assertEquals(listOf("go on", "I hear you"), state.captionPreviews.map { it.text })
        assertTrue(state.captions.isEmpty())
        assertTrue(state.typedInputs.isEmpty())

        state = projection.apply(LiveVoiceEvent("voice.playback.clear", "s", buildJsonObject {}), state)
        assertEquals(listOf("go on"), state.captionPreviews.map { it.text })
        send("1", "user", "")
        assertTrue(state.captionPreviews.isEmpty())
        send("5", "user", "switch")
        state = projection.ready(buildJsonObject {}, state)
        assertTrue(state.captionPreviews.isEmpty())

        state = state.copy(connection = VoiceConnectionState.INTERRUPTED)
        send("6", "user", "late")
        assertTrue(state.captionPreviews.isEmpty())
    }

    @Test
    fun interruptedCaptionAllowsOnlyFinalCorrectionsFromTheSameTurn() {
        val projection = LiveVoiceProjection(Json)
        val old = VoiceCaption("turn", "message", "assistant", "partial", 1, 0, 2, true)
        val state = VoiceSessionState(captions = listOf(old))
        val stopped = projection.apply(LiveVoiceEvent("voice.playback.clear", "session", buildJsonObject {}), state)
        assertEquals(old.id, stopped.interruptedCaptionId)

        fun revise(
            caption: VoiceCaption,
            current: VoiceSessionState = stopped,
        ): VoiceSessionState {
            val entry =
                buildJsonObject {
                    put("id", caption.id)
                    put("messageId", caption.messageId)
                    put("speaker", caption.speaker)
                    put("text", caption.text)
                    put("revision", caption.revision)
                    put("index", caption.index)
                    put("epoch", caption.epoch)
                    put("partial", caption.partial)
                }
            val change = LiveVoiceEvent("conversation.entry.updated", "session", buildJsonObject { put("entry", entry) })
            return projection.apply(change, current)
        }
        val complete = old.copy(partial = false, text = "Final correction", revision = 2)
        assertEquals(stopped, revise(complete.copy(partial = true)))
        assertEquals(stopped, revise(complete.copy(messageId = "unrelated")))
        assertEquals(stopped, revise(complete.copy(speaker = "user")))
        assertEquals(stopped, revise(complete.copy(id = "late", epoch = 1)))
        assertEquals(listOf(complete), revise(complete).captions)
    }

    @Test
    fun savedRefreshIgnoresInterruptedPartialsButRetainsFinalCorrectionsAndOtherTurns() {
        val projection = LiveVoiceProjection(Json)
        val first = VoiceCaption("turn", "message", "assistant", "Initial", 1, 0, 1, true)
        val speaking = VoiceSessionState(captions = listOf(first), connection = VoiceConnectionState.ACTIVE)
        val stopped = projection.apply(LiveVoiceEvent("voice.playback.clear", "session", buildJsonObject {}), speaking)
        val delayed = first.copy(text = "Late partial", revision = 2)
        val next = VoiceCaption("next", "question", "user", "Why?", 1, 1, 1, true)
        val refreshed = projection.restore(saved(listOf(delayed, next)), stopped)
        assertEquals(listOf(first, next), refreshed.captions)
        val final = first.copy(text = "Correction", revision = 2, partial = false)
        val corrected = projection.restore(saved(listOf(final)), refreshed)
        assertEquals(listOf(final, next), corrected.captions)
        assertEquals(corrected, projection.restore(saved(listOf(delayed.copy(revision = 3))), corrected))
    }

    @Test
    fun videoRequiresTheCatalogAndEffectiveReadyCapabilities() {
        val projection = LiveVoiceProjection(Json)
        val effective =
            Json.parseToJsonElement("""{"model":{"capabilities":{"continuousVideo":true,"textContext":false}}}""") as JsonObject
        val selected = VoiceSessionState(videoConnection = 9)
        val next = projection.ready(effective, selected)
        assertEquals(9L, next.videoConnection)
        val stream =
            Json.parseToJsonElement(
                """{"model":{"capabilities":{"continuousVideo":true,"videoStreamFps":60}}}""",
            ) as JsonObject
        val request = selected.copy(videoStreamFps = 30)
        assertEquals(30, projection.ready(stream, request).videoStreamFps)
        assertEquals(9L, projection.ready(stream, request).videoConnection)
        assertEquals(null, projection.ready(stream, selected).videoConnection)
        assertEquals(null, projection.ready(effective, request).videoConnection)
        assertEquals(null, projection.ready(stream, selected).videoStreamFps)
        assertEquals(null, projection.ready(effective, request).videoStreamFps)
        assertEquals(null, projection.ready(stream, request.copy(videoConnection = null)).videoStreamFps)
        assertFalse(next.textContext)
        assertEquals(null, projection.ready(effective, VoiceSessionState()).videoConnection)
        val older = projection.ready(JsonObject(emptyMap()), selected)
        assertEquals(null, older.videoConnection)
        assertTrue(older.textContext)
    }

    @Test
    fun partialFlagSurvivesProjectionUntilFinalRevision() {
        val projection = LiveVoiceProjection(Json)
        val entry =
            buildJsonObject {
                put("id", "turn")
                put("messageId", "message")
                put("speaker", "user")
                put("text", "draft")
                put("index", 0)
                put("epoch", 1)
                put("revision", 1)
                put("partial", true)
            }
        val added = LiveVoiceEvent("conversation.entry.added", "session", buildJsonObject { put("entry", entry) })
        val draft = projection.apply(added, VoiceSessionState())
        assertTrue(draft.captions.single().partial)
        val final = JsonObject(entry - "partial" + ("revision" to JsonPrimitive(2)))
        val updated = LiveVoiceEvent("conversation.entry.updated", "session", buildJsonObject { put("entry", final) })
        val corrected = projection.apply(updated, draft)
        assertFalse(corrected.captions.single().partial)
    }

    @Test
    fun inlineDateQuestionAndReplyRemainInTheSameCallAcrossCaptionUpdates() {
        val projection = LiveVoiceProjection(Json)
        val state = VoiceSessionState(live = true, conversationId = "original", sessionId = "call")

        fun caption(
            index: Int,
            speaker: String,
            text: String,
            revision: Int = 1,
        ): LiveVoiceEvent {
            val entry =
                buildJsonObject {
                    put("id", "entry-$index")
                    put("messageId", "message-$index")
                    put("speaker", speaker)
                    put("text", text)
                    put("revision", revision)
                    put("index", index)
                    put("epoch", 1)
                }
            val type = if (revision > 1) "conversation.entry.updated" else "conversation.entry.added"
            return LiveVoiceEvent(type, "call", buildJsonObject { put("entry", entry) })
        }

        val question = caption(1, "assistant", "Which day?", 2)
        val events =
            listOf(
                caption(0, "user", "I will call at 4 pm."),
                caption(1, "assistant", "Which"),
                question,
                caption(2, "user", "Thursday."),
                question,
            )
        val result = events.fold(state) { current, event -> projection.apply(event, current) }
        assertEquals(listOf("I will call at 4 pm.", "Which day?", "Thursday."), result.captions.map { it.text })
        assertEquals(state.copy(captions = result.captions), result)
    }

    @Test
    fun playbackClearSignalsEachInterruptionEvenBeforeTheNextCaption() {
        val projection = LiveVoiceProjection(Json)
        val clear = LiveVoiceEvent("voice.playback.clear", "session", buildJsonObject {})
        val speaking = VoiceSessionState(outputLevel = 0.75f, inputLevel = 0.2f, connection = VoiceConnectionState.ACTIVE)
        val listening = projection.apply(clear, speaking)
        assertEquals(speaking.copy(outputLevel = 0f, playbackInterruptions = 1), listening)
        assertEquals(listening.copy(playbackInterruptions = 2), projection.apply(clear, listening))
    }

    @Test
    fun replacedConnectionCannotPublishAnOldReadFailure() {
        val old = LiveVoiceProtocol(Json)
        val replacement = LiveVoiceProtocol(Json)

        assertTrue(matchesReadModelSource(1, 1, old, old))
        assertFalse(matchesReadModelSource(1, 1, replacement, old))
        assertFalse(matchesReadModelSource(2, 1, old, old))
    }

    @Test
    fun successfulSavedRefreshClearsItsOwnTransientWarning() {
        val projection = LiveVoiceProjection(Json)
        val failed = projection.refreshFailed(VoiceSessionState())

        assertEquals(SAVED_VOICE_REFRESH_ERROR, failed.error)
        assertEquals(null, projection.restore(saved(), failed).error)
    }

    @Test
    fun savedRefreshDoesNotReplaceOrClearOtherCallErrors() {
        val projection = LiveVoiceProjection(Json)

        for (error in listOf("Voice playback failed.", "Restoring voice from GAIA context�")) {
            val state = VoiceSessionState(error = error)

            assertEquals(error, projection.refreshFailed(state).error)
            assertEquals(error, projection.restore(saved(), state).error)
        }
    }

    @Test
    fun readyRestoresTheServersExistingRecordingOptIn() {
        val projection = LiveVoiceProjection(Json)
        val payload =
            Json.parseToJsonElement(
                """{"recording":{"allowed":true,"fullCallActive":true}}""",
            ) as JsonObject
        val restored = projection.ready(payload, VoiceSessionState(connection = VoiceConnectionState.ACTIVE))

        assertTrue(restored.recordingAllowed)
        assertTrue(restored.recordingActive)
        assertEquals("active", restored.recordingStatus)
    }

    @Test
    fun freshReadyDoesNotInventRecordingConsent() {
        val projection = LiveVoiceProjection(Json)
        val payload =
            Json.parseToJsonElement(
                """{"recording":{"allowed":true,"fullCallActive":false}}""",
            ) as JsonObject
        val fresh = projection.ready(payload, VoiceSessionState(connection = VoiceConnectionState.ACTIVE))

        assertTrue(fresh.recordingAllowed)
        assertFalse(fresh.recordingActive)
        assertEquals("off", fresh.recordingStatus)
    }

    @Test
    fun acknowledgedTypedMessagesAreShownOnceWithoutTranscriptIdentity() {
        val projection = LiveVoiceProjection(Json)
        val event = typedMessage("message", "Get the weather", "image-a", "image-b")
        val first = projection.apply(event, VoiceSessionState())

        assertEquals("Get the weather", first.typedInputs.single().text)
        assertEquals(listOf("image-a", "image-b"), first.typedInputs.single().imageMediaIds)
        assertTrue(first.captions.isEmpty())

        val caption = VoiceCaption("answer", "answer-message", "assistant", "Working on it", 1, 0, 1)
        val later = first.copy(captions = listOf(caption))

        assertEquals(later, projection.apply(event, later))
        assertEquals(later.typedInputs, projection.restore(saved(), later).typedInputs)
    }

    @Test
    fun persistedInputUsesTheSavedTextAndPreservesItsPositionAndImages() {
        val projection = LiveVoiceProjection(Json)
        val spoken = VoiceCaption("spoken", "spoken-message", "user", "Earlier speech", 1, 0, 1)
        val state = VoiceSessionState(captions = listOf(spoken), pendingText = true)
        val next = projection.apply(typedMessage("message", "", "image-a", "image-b"), state)
        val input = next.typedInputs.single()

        assertEquals("spoken", input.afterCaptionId)
        assertEquals("", input.text)
        assertEquals(2, input.imageMediaIds.size)
        assertTrue(next.pendingText)
        assertEquals(null, next.acceptedText)
    }

    @Test
    fun nonTypedAndUnconfirmedInputNeverInventsUserCaptions() {
        val projection = LiveVoiceProjection(Json)
        val state = VoiceSessionState()
        val accepted = typedMessage("message", "Saved text")

        for (payload in listOf(
            JsonObject(accepted.payload + ("provenance" to JsonPrimitive("provider"))),
            JsonObject(accepted.payload + ("role" to JsonPrimitive("assistant"))),
            JsonObject(accepted.payload - "messageId"),
            JsonObject(accepted.payload + ("content" to buildJsonArray {})),
        )) {
            assertEquals(state, projection.apply(accepted.copy(payload = payload), state))
        }

        val ack = LiveVoiceEvent("voice.command.accepted", "session", buildJsonObject {})

        assertEquals(state, projection.apply(ack, state))
    }

    private fun typedMessage(
        id: String,
        text: String,
        vararg images: String,
    ): LiveVoiceEvent =
        LiveVoiceEvent(
            "message.persisted",
            "session",
            buildJsonObject {
                put("provenance", "typed")
                put("role", "user")
                put("messageId", id)
                putJsonArray("content") {
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", text)
                        },
                    )
                    images.forEach { image ->
                        add(
                            buildJsonObject {
                                put("type", "image")
                                put("mediaId", image)
                            },
                        )
                    }
                }
            },
        )

    private fun saved(captions: List<VoiceCaption> = emptyList()) =
        SavedVoiceCall(
            VoiceSessionSnapshot("session", "conversation", "active", 1, 1, captions, emptyList()),
            emptyList(),
        )

    @Test
    fun lateRecordingUpdatesKeepFinalizationStatusWithoutReactivatingEndedCapture() {
        val projection = LiveVoiceProjection(Json)
        val event =
            LiveVoiceEvent(
                "voice.recording.updated",
                "session",
                buildJsonObject {
                    put("fullCallActive", true)
                    put("status", "finalizing")
                },
            )
        for (connection in VoiceConnectionState.entries) {
            val next = projection.apply(event, VoiceSessionState(connection = connection))

            assertEquals(connection == VoiceConnectionState.ACTIVE, next.recordingActive)
            assertEquals("finalizing", next.recordingStatus)
        }
    }
}
