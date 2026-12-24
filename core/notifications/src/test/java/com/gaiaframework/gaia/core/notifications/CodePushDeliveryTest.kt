package com.gaiaframework.gaia.core.notifications

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.notifications.CodeAlert
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodePushDeliveryTest {
    private val path = "/code?session=demo_1"
    private val server = EnvironmentConfiguration("test", "", "", "", "", "", "")
    private val notification = NotificationItem("row", "", "", null, false, false, "", null, path.drop(1))
    private val message = mapOf("type" to "code.review", "notificationId" to "row", "url" to path, "title" to "Private", "body" to "Secret")

    @Test
    fun onlyExactActionTargetsAndGenericText() {
        val received = requireNotNull(FcmPayloadParser.parse(message, null, null, null))
        assertEquals("GAIA", received.title)
        assertEquals("Open Code to review an update.", received.preview)
        assertEquals(path.drop(1), CodeAlert.action("open_url", path))
        assertNull(CodeAlert.action("open_conversation", path))
        for (bad in listOf("https://other$path", "/$path", "$path&action=commit", "$path#foo", "$path%2Ffoo")) {
            assertNull(CodeAlert.action("open_url", bad))
            assertNull(FcmPayloadParser.parse(message + ("url" to bad), null, null, null))
        }
    }

    @Test
    fun rechecksInboxAuthorizationAndCurrentStateWithoutSideEffects() =
        runBlocking {
            val repo = Inbox(notification)
            var state = "review"
            var enabled = true
            val requests = mutableListOf<String>()
            val api =
                CodeClient { endpoint, body ->
                    check(body == null)
                    requests.add(endpoint)
                    when (endpoint) {
                        "code/capabilities" -> CodeReply(200, """{"enabled":$enabled,"version":1}""")
                        "code/sessions/demo_1" ->
                            CodeReply(
                                200,
                                """{"id":"demo_1","title":"Check","repository":"Repo","branch":"develop",
                    "host":"Test","model":"test","state":"$state","version":1,"updatedAt":"now"}""",
                            )
                        else -> error(endpoint)
                    }
                }
            val push = CodePushDelivery(repo, server) { api }
            assertNull(push.authorized("foreign"))
            assertNull(push.authorized("row", "/code?session=other"))
            repo.item = notification.copy(read = true)
            assertNull(push.authorized("row"))
            repo.item = notification.copy(archived = true)
            assertNull(push.authorized("row"))
            assertEquals(emptyList<String>(), requests)
            repo.item = notification
            assertEquals(CodeTap("row", "demo_1"), push.authorized("row", path, "code.review"))
            state = "blocked"
            assertNull(push.authorized("row", path, "code.review"))
            assertEquals(CodeTap("row", "demo_1"), push.authorized("row", path, "code.attention"))
            state = "running"
            assertNull(push.authorized("row"))
            enabled = false
            requests.clear()
            assertNull(push.authorized("row"))
            assertEquals(listOf("code/capabilities"), requests)
        }

    private class Inbox(
        var item: NotificationItem,
    ) : NotificationRepository {
        override suspend fun notifications(archived: Boolean) = listOf(item)

        override suspend fun archive(id: String) = error("Unexpected write")

        override suspend fun delete(id: String) = error("Unexpected write")

        override suspend fun setRead(
            id: String,
            read: Boolean,
        ) = error("Unexpected write")

        override suspend fun markAllRead() = error("Unexpected write")

        override suspend fun preferences() = error("Unexpected read")

        override suspend fun updatePreferences(preferences: NotificationPreferences) = error("Unexpected write")
    }
}
