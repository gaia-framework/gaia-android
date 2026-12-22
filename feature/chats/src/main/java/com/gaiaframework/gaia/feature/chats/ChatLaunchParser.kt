package com.gaiaframework.gaia.feature.chats

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal data class ChatLaunch(
    val newChat: Boolean = false,
    val conversationId: String? = null,
    val messageId: String? = null,
    val prompt: String = "",
    val regularDeskChat: Boolean = false,
    val assistantId: String? = null,
    val openCamera: Boolean = false,
    val runId: String? = null,
    val approvalRequestId: String? = null,
    val computerId: String? = null,
    val workspaceId: String? = null,
)

internal object ChatLaunchParser {
    fun parse(
        route: String?,
        deskPrompt: String? = null,
    ): ChatLaunch {
        if (route.isNullOrBlank() || !route.startsWith("chat")) return ChatLaunch()
        // Only the in-app Desk button discloses the memory choice. Links cannot opt a user in.
        if (route == "chat/new" && !deskPrompt.isNullOrBlank()) {
            return ChatLaunch(newChat = true, prompt = deskPrompt, regularDeskChat = true)
        }
        val path = route.substringBefore('?')
        val query = route.substringAfter('?', missingDelimiterValue = "")
        val values = query.split('&').mapNotNull(::queryPair).toMap()
        return when {
            path == "chat/new" ->
                ChatLaunch(
                    newChat = true,
                    prompt = values["prompt"].orEmpty(),
                    assistantId = values["assistantId"],
                    computerId = values["computerId"],
                )
            path == "chat/camera" -> ChatLaunch(newChat = true, openCamera = true)
            path.startsWith("chat/") ->
                ChatLaunch(
                    conversationId = path.substringAfter("chat/").takeIf(String::isNotBlank),
                    messageId = values["messageId"]?.takeIf(String::isNotBlank),
                    runId = values["runId"],
                    approvalRequestId = values["approvalRequestId"],
                    computerId = values["computerId"],
                    workspaceId = values["workspaceId"],
                )
            else -> ChatLaunch()
        }
    }

    private fun queryPair(value: String): Pair<String, String>? {
        val key = value.substringBefore('=').takeIf(String::isNotBlank) ?: return null
        val encoded = value.substringAfter('=', missingDelimiterValue = "")
        return decode(key) to decode(encoded)
    }

    private fun decode(value: String): String = URLDecoder.decode(value, StandardCharsets.UTF_8.name())
}
