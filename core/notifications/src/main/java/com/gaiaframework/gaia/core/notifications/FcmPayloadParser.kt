package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.gaia.core.common.MarkdownPreview
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert

internal data class FcmNotificationPayload(
    val id: String,
    val type: String?,
    val title: String,
    val preview: String,
    val url: String?,
    val conversationId: String?,
)

internal const val ACTIVITY_UPDATE = "activity.updated"

internal object FcmPayloadParser {
    fun parse(
        data: Map<String, String>,
        fallbackMessageId: String?,
        fallbackTitle: String?,
        fallbackBody: String?,
    ): FcmNotificationPayload? {
        if (!data.hasSupportedSchema()) return null
        if (CodeAlert.accepts(data["type"])) return code(data)
        if (data["type"] == ACTIVITY_UPDATE) return activity(data)
        return standard(data, fallbackMessageId, fallbackTitle, fallbackBody)
    }

    private fun standard(
        data: Map<String, String>,
        fallbackMessageId: String?,
        fallbackTitle: String?,
        fallbackBody: String?,
    ): FcmNotificationPayload? {
        val id = notificationId(data, fallbackMessageId) ?: return null
        return if (data.isInsight()) {
            FcmNotificationPayload(
                id = id,
                type = "insight.available",
                title = "GAIA",
                preview = "A new insight is ready to review.",
                url = data.insightUrl(),
                conversationId = null,
            )
        } else {
            genericPayload(data, id, fallbackTitle, fallbackBody)
        }
    }

    private fun genericPayload(
        data: Map<String, String>,
        id: String,
        fallbackTitle: String?,
        fallbackBody: String?,
    ): FcmNotificationPayload =
        FcmNotificationPayload(
            id = id,
            type = data["type"]?.safeIdentifier(),
            title = (data["title"] ?: fallbackTitle ?: "GAIA").safeText(MAX_TITLE),
            preview = (data["preview"] ?: data["body"] ?: fallbackBody ?: "You have a new update.").safeText(MAX_BODY, multiline = true),
            url = data["url"]?.takeIf { it.length <= MAX_URL_LENGTH },
            conversationId = data["conversationId"]?.safeIdentifier(),
        )

    private fun code(data: Map<String, String>): FcmNotificationPayload? {
        val id = data["notificationId"]?.safeIdentifier() ?: return null
        val url = data["url"]?.takeIf { it.isNotBlank() }
        if (url != null && CodeAlert.action("open_url", url) == null) return null
        return FcmNotificationPayload(id, data["type"], "GAIA", "Open Code to review an update.", url, null)
    }

    private fun activity(data: Map<String, String>): FcmNotificationPayload? {
        val id = data["notificationId"]?.safeIdentifier() ?: return null
        val path = data["url"]?.takeIf { it.matches(ACTIVITY_PATH) } ?: return null
        return FcmNotificationPayload(id, ACTIVITY_UPDATE, "GAIA", "Review your activity", path, null)
    }

    private val ACTIVITY_PATH = Regex("/activity/[A-Za-z0-9_-]{1,160}")

    private fun Map<String, String>.isInsight() = get("type") == "insight.available" || get("category") == "insights"

    private fun Map<String, String>.insightUrl() = get("url")?.takeIf { it.length <= MAX_URL_LENGTH && it.contains("/insights") }

    private fun Map<String, String>.hasSupportedSchema(): Boolean = get("schemaVersion")?.let(CURRENT_SCHEMA_VERSION::equals) != false

    private fun notificationId(
        data: Map<String, String>,
        fallbackMessageId: String?,
    ): String? = data["notificationId"]?.safeIdentifier() ?: fallbackMessageId?.safeIdentifier()

    private fun String.safeText(
        maximumLength: Int,
        multiline: Boolean = false,
    ): String {
        val source = filterNot { it.isISOControl() && it !in setOf('\n', '\r', '\t') }
        val text = MarkdownPreview.text(source)
        val normalized =
            if (multiline) {
                text.lines().joinToString("\n") { it.replace(Regex("\\s+"), " ").trim() }
            } else {
                text.replace(Regex("\\s+"), " ")
            }
        return normalized.trim().take(maximumLength)
    }

    private fun String.safeIdentifier(): String? = takeIf { it.matches(IDENTIFIER) }

    private val IDENTIFIER = Regex("[A-Za-z0-9._:-]{1,160}")
    private const val CURRENT_SCHEMA_VERSION = "1"
    private const val MAX_TITLE = 128
    private const val MAX_BODY = 512
    private const val MAX_URL_LENGTH = 2_048
}
