package com.gaiaframework.gaia

import com.google.firebase.messaging.RemoteMessage
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.atomic.AtomicInteger

internal class AssignmentNotificationFixture {
    private val controls = ActivityControlsFixture()
    val targetId = "726271bd-161f-4024-b65c-4b08ae800000"
    val first = "activity-Aa"
    val second = "activity-BB"

    @Volatile var active = false

    @Volatile var alerts = "inbox"

    fun message(
        id: String,
        target: String = targetId,
    ): RemoteMessage =
        RemoteMessage
            .Builder("local-only")
            .addData("schemaVersion", "1")
            .addData("notificationId", id)
            .addData("type", "activity.updated")
            .addData("title", "Private title")
            .addData("preview", "Private text")
            .addData("conversationId", "active-chat")
            .addData("url", "/activity/$target")
            .build()

    fun response(
        request: RecordedRequest,
        reads: AtomicInteger,
    ): MockResponse? {
        if (!active) return null
        return when (request.path?.substringBefore('?')) {
            "/api/v1/notifications" ->
                MockResponse().setBody(
                    """{"notifications":[${row(first)},${row(second)}]}""",
                )
            "/api/v1/notifications/$first/read" -> {
                reads.incrementAndGet()
                MockResponse().setResponseCode(204)
            }
            "/api/v1/me/delegations/$targetId" -> controls.dispatch(request)
            "/api/v1/me/activity/continuity" ->
                MockResponse().setBody(
                    """{"asOf":"2027-01-01T00:00:00Z","revision":3,"learning":false,"alerts":"$alerts",
                "goals":[],"items":[],"routines":[],"lessons":[],"suggestions":[],"total":0,"partial":[]}""",
                )
            else -> null
        }
    }

    private fun row(id: String) =
        """{"id":"$id","type":"activity.updated","title":"Private title","preview":"Private text",
        "read":false,"archived":false,"priority":"normal","createdAt":"2026-12-12T09:00:00Z",
        "action":{"type":"open_activity","targetId":"$targetId","href":"/activity/$targetId"}}"""
}
