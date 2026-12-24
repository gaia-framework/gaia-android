package com.gaiaframework.gaia

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.notifications.CodePushDelivery
import com.google.firebase.messaging.RemoteMessage
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.atomic.AtomicInteger

internal class CodeNotificationFixture(
    private val notifications: NotificationRepository,
) {
    val marker = "code-test-notice"

    @Volatile var active = false

    @Volatile var state = "review"

    private val task get() =
        """{"id":"demo","title":"Test time zones","repository":"Calendar","branch":"develop","host":"Lab","model":"test",
        "state":"$state","message":"Confirmed on this checkout","version":1,"updatedAt":"2026-12-12T09:00:00Z"}"""

    val client =
        CodeClient { path, body ->
            check(body == null)
            when (path) {
                "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"canReview":true}""")
                "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                "code/sessions/demo" -> CodeReply(200, task)
                else -> error("Unexpected request")
            }
        }

    fun delivery(config: EnvironmentConfiguration) = CodePushDelivery(notifications, config) { client }

    fun message(): RemoteMessage =
        RemoteMessage
            .Builder("local-only")
            .addData("schemaVersion", "1")
            .addData("notificationId", marker)
            .addData("type", "code.review")
            .addData("title", "Private title")
            .addData("preview", "Private text")
            .addData("url", "/code?session=demo")
            .build()

    fun response(
        request: RecordedRequest,
        reads: AtomicInteger,
    ): MockResponse? {
        if (!active) return null
        return when (request.path?.substringBefore('?')) {
            "/api/v1/notifications" ->
                MockResponse().setBody(
                    """{"notifications":[{"id":"$marker","type":"code.review","title":"Private title","preview":"Private text",
                "read":false,"archived":false,"priority":"normal","createdAt":"2026-12-12T09:00:00Z",
                "action":{"type":"open_url","label":"Open Code","href":"/code?session=demo"}}]}""",
                )
            "/api/v1/notifications/$marker/read" -> {
                reads.incrementAndGet()
                MockResponse().setResponseCode(204)
            }
            else -> null
        }
    }
}
