package com.gaiaframework.gaia.insights

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal suspend fun withLocalSpeech(
    context: Context,
    run: suspend (suspend (String) -> Boolean) -> Unit,
) {
    val ready = CompletableDeferred<Int>()
    val voice = TextToSpeech(context) { ready.complete(it) }
    try {
        if (withTimeoutOrNull(3_000) { ready.await() } != TextToSpeech.SUCCESS) return
        val callAudio =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        if (voice.setAudioAttributes(callAudio) != TextToSpeech.SUCCESS) return
        if (voice.voice?.isNetworkConnectionRequired == false) run { voice.play(it) }
    } finally {
        voice.stop()
        voice.shutdown()
    }
}

private suspend fun TextToSpeech.play(text: String): Boolean {
    if (voice?.isNetworkConnectionRequired != false) return false
    val id = UUID.randomUUID().toString()
    val listener = Playback(id)
    if (setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS) return false
    if (speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) return false
    return withTimeoutOrNull(120_000) { listener.result.await() } == true
}

private class Playback(
    private val expected: String,
) : UtteranceProgressListener() {
    val result = CompletableDeferred<Boolean>()

    override fun onStart(utteranceId: String?) = Unit

    override fun onDone(utteranceId: String?) {
        if (utteranceId == expected) result.complete(true)
    }

    @Deprecated("Required for compatibility with older synthesis engines")
    override fun onError(utteranceId: String?) {
        if (utteranceId == expected) result.complete(false)
    }

    override fun onStop(
        utteranceId: String?,
        interrupted: Boolean,
    ) {
        if (utteranceId == expected) result.complete(false)
    }
}
