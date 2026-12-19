package com.gaiaframework.gaia

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkNotificationRepository
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.notifications.InsightPushDelivery
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetAddress

/** Inject a data-only FCM message locally. No registration, Google account or external push is needed. */
class InsightPushDeliveryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)!!
    private val marker = "pi-test-notice"
    private val owner = AuthSessionState.SignedIn(Long.MAX_VALUE, 1, "test-session")

    @Before fun verifyInitialPermission() {
        if (InstrumentationRegistry.getArguments().getString("expectNotificationsDisabled") == "true") {
            assertFalse("The delivery check requires a fresh install without notification permission", manager.areNotificationsEnabled())
        }
    }

    @Test fun projectNeedsConsentAndOnlyCurrentEpisodeRecordsReceipt() {
        MockWebServer().use { server ->
            val fixture = InsightReliabilityFixture()
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val delivery = createDelivery(server.port)
            val notice = message("/insights/i1")
            fixture.projectAlert = true
            manager.cancel(marker.hashCode())
            try {
                runBlocking {
                    fixture.allowed = false
                    delivery.deliver(context, notice, owner) { true }
                    fixture.allowed = true
                    fixture.episode = "another-episode"
                    delivery.deliver(context, notice, owner) { true }
                    assertTrue(fixture.actions.isEmpty())
                    fixture.episode = marker
                    repeat(2) { delivery.deliver(context, notice, owner) { true } }
                }
                if (manager.areNotificationsEnabled()) {
                    assertEquals("received", fixture.actions.single().getString("action"))
                    assertEquals(marker, fixture.actions.single().getString("notificationId"))
                    compose.waitUntil(5000) { posted().isNotEmpty() }
                    checkPrivateNotification(posted().single().notification)
                } else {
                    assertTrue(fixture.actions.isEmpty())
                }
            } finally {
                manager.cancel(marker.hashCode())
            }
        }
    }

    @Test fun checksPermissionSessionAndTargetBeforePrivateDisplay() {
        MockWebServer().use { server ->
            val fixture = InsightFixture(pushEnabled = true)
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val delivery = createDelivery(server.port)
            manager.cancel(marker.hashCode())
            try {
                runBlocking {
                    delivery.deliver(context, message("/insights/i1"), owner) { false }
                    delivery.deliver(context, message("https://other.test/insights/i1"), owner) { true }
                    delivery.deliver(context, message("/insights/wrong"), owner) { true }
                    fixture.deliveryPaused.set(true)
                    delivery.deliver(context, message("/insights/i1"), owner) { true }
                    assertTrue(posted().isEmpty())
                    fixture.deliveryPaused.set(false)
                    repeat(2) { delivery.deliver(context, message("/insights/i1"), owner) { true } }
                }
                if (manager.areNotificationsEnabled()) {
                    compose.waitUntil(5000) { posted().isNotEmpty() }
                    checkPrivateNotification(posted().single().notification)
                } else {
                    assertTrue(posted().isEmpty())
                    assertEquals(0, server.requestCount)
                }
            } finally {
                manager.cancel(marker.hashCode())
            }
        }
    }

    private fun posted() = manager.activeNotifications.filter { it.id == marker.hashCode() }

    private fun checkPrivateNotification(notification: Notification) {
        assertEquals("GAIA", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("A new insight is ready to review.", notification.extras.getString(Notification.EXTRA_TEXT))
        val tap = notification.contentIntent
        assertNotNull(tap)
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            tap.send()
            val launch = requireNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 8000))
            assertEquals(Intent.ACTION_VIEW, launch.intent.action)
            assertEquals("insights/i1", deepLinkRoute(requireNotNull(launch.intent.data)))
            instrumentation.runOnMainSync { launch.finish() }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun message(url: String) =
        RemoteMessage
            .Builder("local-only")
            .addData("schemaVersion", "1")
            .addData("notificationId", marker)
            .addData("type", "insight.available")
            .addData("title", "Private title")
            .addData("preview", "Private text")
            .addData("url", url)
            .build()

    private fun createDelivery(port: Int): InsightPushDelivery {
        val json = Json { ignoreUnknownKeys = true }
        val api =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:$port/api/v1/")
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        return InsightPushDelivery(
            NetworkNotificationRepository(api.create(NotificationApi::class.java)),
            { NetworkInsightRepository(api.create(InsightApi::class.java)) },
            AppConfigurationModule.environmentConfiguration(context).copy(
                confirmedIssuer = "https://fixture.invalid",
                serverGeneration = "test-server",
                apiBaseUrl = api.baseUrl().toString(),
            ),
            { NetworkActivityRepository(api.create(ActivityApi::class.java)) },
        )
    }
}
