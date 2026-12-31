package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.net.URLEncoder

@Serializable
data class SpeechVoice(
    val id: String,
    val label: String,
)

@Serializable
data class SpeechModel(
    val provider: String,
    val model: String,
    val label: String,
    val voices: List<SpeechVoice> = emptyList(),
    val defaultVoice: String? = null,
) {
    fun select(id: String? = null): SpeechChoice {
        val voice = voices.find { it.id == id } ?: voices.find { it.id == defaultVoice } ?: voices.first()
        return SpeechChoice(provider, model, voice.id)
    }
}

@Serializable
data class SpeechChoice(
    val provider: String,
    val model: String,
    val voice: String,
) {
    fun matches(item: SpeechModel): Boolean = item.provider == provider && item.model == model
}

@Serializable
data class SpeechCatalog(
    val account: String? = null,
    val tts: List<SpeechModel> = emptyList(),
    val calls: List<SpeechModel> = emptyList(),
)

@Serializable
class SpeechClip(
    val audio: String,
    val mimeType: String,
    val parts: Int,
)

@Serializable
data class VoiceHistory(
    val messages: List<VoiceMessage>,
    val before: String? = null,
    val after: String? = null,
)

@Serializable
data class VoiceMessage(
    val id: String,
    val speaker: String,
    val text: String,
    val clip: Boolean = false,
    val at: String? = null,
    val callId: String? = null,
    val kind: String? = null,
)

@Serializable
class VoiceEvent(
    val type: String,
    val id: String? = null,
    val speaker: String? = null,
    val text: String? = null,
    val clip: Boolean = false,
    val pcm: String? = null,
    val message: String? = null,
    val at: String? = null,
    val callId: String? = null,
    val kind: String? = null,
) {
    fun transcript(): VoiceMessage? {
        if (type != "transcript" || id.isNullOrBlank() || text.isNullOrBlank()) return null
        if (speaker != "user" && speaker != "assistant") return null
        return VoiceMessage(id, speaker, text, clip, at, callId, kind)
    }
}

@Serializable
data class VoiceTask(
    val targetId: String,
    val model: String,
    val reasoningEffort: String? = null,
    val permissions: SessionPermissions? = null,
    val projectId: String? = null,
    val expectedBase: String? = null,
    val delegation: String? = null,
    val agentEdits: Boolean = false,
    val agentWorkspace: String? = null,
    val branchName: String? = null,
    val accessMode: String? = null,
    val baseBranch: String? = null,
    val additionalTargetIds: List<String>? = null,
)

@Serializable
data class VoiceCheckout(
    val base: String,
    val changed: Int,
    val check: Boolean,
)

@Serializable
class VoiceResponse(
    val ready: Boolean,
    val closed: Boolean,
    val events: List<VoiceEvent> = emptyList(),
    val sessionId: String? = null,
)

/** Uses the paired Code transport. Audio is sent in the request body only. */
class CodeSpeech(
    private val transport: CodeTransport,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun catalog(): SpeechCatalog {
        val result = request<SpeechCatalog>("speech")
        return result.copy(tts = result.tts.available(), calls = result.calls.available())
    }

    private fun List<SpeechModel>.available() =
        filter { it.provider.isNotBlank() && it.model.isNotBlank() }
            .map { model -> model.copy(voices = model.voices.filter { it.id.isNotBlank() }.distinctBy { it.id }) }
            .filter { it.voices.isNotEmpty() }
            .distinctBy { it.provider to it.model }

    suspend fun read(
        sessionId: String,
        turn: Int,
        choice: SpeechChoice,
        part: Int,
    ): SpeechClip {
        require(turn >= 0 && part >= 0)
        val body =
            buildJsonObject {
                select(sessionId, choice)
                put("turn", turn)
                put("part", part)
            }
        return request<SpeechClip>("speech/read", body).also { require(it.parts > part) }
    }

    suspend fun inspect(
        targetId: String,
        baseBranch: String? = null,
    ): VoiceCheckout {
        require(targetId.isNotBlank())
        require(baseBranch == null || baseBranch.isNotBlank() && baseBranch.none(Char::isISOControl))

        fun encoded(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val query = encoded(targetId) + baseBranch?.let { "&baseBranch=${encoded(it)}" }.orEmpty()
        val result = request<VoiceCheckout>("repositories/status?target=$query")
        require(result.base.matches(Regex("[0-9a-f]{40}([0-9a-f]{24})?")) && result.changed >= 0)
        return result
    }

    suspend fun start(
        sessionId: String?,
        choice: SpeechChoice,
        newTask: VoiceTask? = null,
    ): String {
        require((sessionId == null) != (newTask == null))
        val body =
            buildJsonObject {
                select(sessionId, choice)
                put("delegate", true)
                if (newTask != null) {
                    require(newTask.targetId.isNotBlank() && newTask.model.isNotBlank())
                    require(newTask.accessMode != "full")
                    requireWorkspace(newTask.targetId, newTask.accessMode, newTask.baseBranch, newTask.additionalTargetIds)
                    require(newTask.branchName == null || validTaskBranch(newTask.branchName, newTask.baseBranch))
                    requireDelegation(newTask.delegation, newTask.agentEdits, newTask.agentWorkspace)
                    put("newTask", json.encodeToJsonElement(newTask))
                }
            }
        return request<Started>("voice/start", body).id.also { require(it.isNotBlank()) }
    }

    private fun JsonObjectBuilder.select(
        sessionId: String?,
        choice: SpeechChoice,
    ) {
        require(choice.provider.isNotBlank() && choice.model.isNotBlank() && choice.voice.isNotBlank())
        if (sessionId != null) {
            require(sessionId.isNotBlank())
            put("sessionId", sessionId)
        }
        put("provider", choice.provider)
        put("model", choice.model)
        put("voice", choice.voice)
    }

    suspend fun exchange(
        id: String,
        sequence: Long,
        pcm: String? = null,
        text: String? = null,
    ): VoiceResponse {
        require(id.isNotBlank() && sequence >= 0 && (pcm == null || text == null))
        val body =
            buildJsonObject {
                put("id", id)
                put("sequence", sequence)
                if (pcm != null) put("pcm", pcm)
                if (text != null) put("text", text)
            }
        return request("voice/exchange", body)
    }

    suspend fun stop(id: String) {
        require(id.isNotBlank())
        check(request<Stopped>("voice/stop", buildJsonObject { put("id", id) }).closed)
    }

    suspend fun history(sessionId: String): List<VoiceMessage> {
        require(sessionId.isNotBlank())
        val query = URLEncoder.encode(sessionId, "UTF-8").replace("+", "%20")
        return request<VoiceHistory>("voice/history?sessionId=$query").visible().messages
    }

    suspend fun historyPage(
        sessionId: String,
        before: String? = null,
        after: String? = null,
    ): VoiceHistory {
        require(sessionId.isNotBlank() && (before == null || after == null))
        val query = URLEncoder.encode(sessionId, "UTF-8").replace("+", "%20")
        val key = if (before != null) "before" else "after"
        val cursor =
            (before ?: after)
                ?.let {
                    require(it.isNotBlank() && it.length <= 64)
                    "&$key=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20")
                }.orEmpty()
        val page = request<VoiceHistory>("voice/history?sessionId=$query&limit=80$cursor")
        for (next in listOfNotNull(page.before, page.after)) {
            require(next.isNotBlank() && next.length <= 64 && next != before && next != after)
        }
        return page.visible()
    }

    private fun VoiceHistory.visible() =
        copy(
            messages =
                messages
                    .filter { it.id.isNotBlank() && it.speaker in setOf("assistant", "user") }
                    .distinctBy { it.id },
        )

    suspend fun replay(
        sessionId: String,
        id: String,
    ): SpeechClip {
        require(sessionId.isNotBlank() && id.isNotBlank())
        val body =
            buildJsonObject {
                put("sessionId", sessionId)
                put("id", id)
            }
        return request<SpeechClip>("voice/replay", body).also { require(it.parts == 1) }
    }

    private suspend inline fun <reified T> request(
        route: String,
        body: JsonObject? = null,
    ): T {
        val response = transport.exchange("code/$route", body?.toString())
        if (response.status !in 200..299) throw CodeFailure(response.status)
        return json.decodeFromString<T>(response.json)
    }

    @Serializable private class Started(
        val id: String,
    )

    @Serializable private class Stopped(
        val closed: Boolean,
    )
}
