package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceEntryReplay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

data class VoiceEntryPlaybackState(
    val messageId: String? = null,
    val url: String? = null,
    val loading: Boolean = false,
    val revision: Long = 0,
    val notice: String? = null,
)

/** Original audio only; missing message clips never fall back to speech synthesis. */
class VoiceEntryPlayback(
    private val voices: VoiceRepository,
    private val media: MediaRepository,
    private val sessions: VoiceSessions,
) {
    private val mutable = MutableStateFlow(VoiceEntryPlaybackState())
    val state = mutable.asStateFlow()
    private var request = 0L
    private var pending: Job? = null

    fun bind(scope: CoroutineScope) =
        scope.launch {
            sessions.state.collect { if (it.connection !in ENDED) stop() }
        }

    fun stop() {
        request++
        pending?.cancel()
        pending = null
        mutable.value = VoiceEntryPlaybackState(revision = request)
    }

    fun ended(revision: Long) {
        if (revision == request) stop()
    }

    fun play(
        scope: CoroutineScope,
        message: ConversationMessage,
    ) {
        stop()
        val voice = message.voice ?: return

        if (sessions.state.value.connection !in ENDED) {
            mutable.value = VoiceEntryPlaybackState(notice = "End the active voice call before replaying saved audio.")
            return
        }

        val entry = voice.entryId

        if (voice.kind != "spoken" || entry.isNullOrBlank()) {
            mutable.value = VoiceEntryPlaybackState(notice = "No separate recording is available. Open call recordings.")
            return
        }

        val expected = request
        mutable.value = VoiceEntryPlaybackState(messageId = message.id, loading = true, revision = expected)
        pending =
            scope.launch {
                runCatching {
                    withTimeout(30_000) { prepare(message.id, voice.sessionId, entry, expected) }
                }.onFailure { error ->
                    if (error is CancellationException && error !is TimeoutCancellationException) throw error
                    if (expected == request) {
                        mutable.value =
                            VoiceEntryPlaybackState(
                                notice = "The original recording is unavailable. Refresh call recordings or try again.",
                            )
                    }
                }
            }
    }

    private suspend fun prepare(
        messageId: String,
        sessionId: String,
        entry: String,
        expected: Long,
    ) {
        val clip = waitForEntry(sessionId, entry)

        if (expected != request) return

        val mediaId = clip?.mediaId

        if (clip?.status !in PLAYABLE || mediaId == null) {
            mutable.value =
                VoiceEntryPlaybackState(
                    notice =
                        if (clip?.status == "disabled") {
                            "Message recording is disabled."
                        } else {
                            "This message recording is unavailable. Open call recordings."
                        },
                )
            return
        }

        val url = recordingUrl(mediaId)

        if (expected == request && sessions.state.value.connection in ENDED) {
            mutable.value =
                VoiceEntryPlaybackState(
                    messageId,
                    url,
                    false,
                    expected,
                    if (clip.status == "partial") "Original audio · Partial coverage" else "Original audio",
                )
        }
    }

    private suspend fun recordingUrl(mediaId: String): String {
        val saved = media.media(mediaId)

        check(saved.id == mediaId && saved.type == "audio") { "Unexpected recording media" }

        val url = saved.previewUrl ?: error("Recording access is unavailable")
        val uri = URI(url)
        val local = uri.host in setOf("localhost", "127.0.0.1", "::1", "[::1]", "10.0.2.2")

        check(uri.scheme == "https" || uri.scheme == "http" && local) { "Insecure recording URL" }
        check(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null)

        return url
    }

    private suspend fun waitForEntry(
        sessionId: String,
        entry: String,
    ): VoiceEntryReplay? {
        var latest = -1

        while (true) {
            val clip = voices.entryReplay(sessionId, entry)

            check(clip.sessionId == sessionId && clip.entryId == entry) { "Recording ownership changed" }

            if (clip.scope == "session") return null

            val revision = clip.revision

            check(clip.scope == "message" && revision != null && revision >= latest)
            latest = revision

            if (clip.status != "preparing") return clip
            withTimeoutOrNull(750) {
                sessions.clipUpdates.firstOrNull { it.sessionId == sessionId && it.entryId == entry } ?: awaitCancellation()
            }
        }
    }

    private companion object {
        val ENDED = setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
        val PLAYABLE = setOf("available", "partial")
    }
}
