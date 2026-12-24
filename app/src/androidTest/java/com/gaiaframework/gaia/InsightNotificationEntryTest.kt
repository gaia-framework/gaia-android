package com.gaiaframework.gaia

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.gaiaframework.gaia.core.model.AuthSessionState
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

class InsightNotificationEntryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val device = UiDevice.getInstance(instrumentation)
    private val manager = app.getSystemService(NotificationManager::class.java)!!
    private val server = MockWebServer()
    private lateinit var fixture: InsightNotificationFixture

    @Before fun connect() {
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        fixture = InsightNotificationFixture(app, server)
        app.registerActivityLifecycleCallbacks(fixture)
        if (InstrumentationRegistry.getArguments().getString("gaiaNotificationFixture") == "true") {
            check(Build.HARDWARE.startsWith("ranchu")) { "The notification fixture requires a disposable Android emulator." }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !manager.areNotificationsEnabled()) {
                instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
            await("notification permission") { manager.areNotificationsEnabled() }
        } else {
            assumeTrue(manager.areNotificationsEnabled())
        }
    }

    @After fun close() {
        app.unregisterActivityLifecycleCallbacks(fixture)
        instrumentation.runOnMainSync { fixture.main?.finish() }
        manager.cancel(ID.hashCode())
        assignmentPosts().forEach { manager.cancel(it.tag, it.id) }
        codePosts().forEach { manager.cancel(it.tag, it.id) }
        server.close()
    }

    private fun codePosts() = manager.activeNotifications.filter { it.id == fixture.code.marker.hashCode() && it.tag != null }

    private fun postCodeAlert(): PendingIntent {
        fixture.code.active = true
        val delivery = fixture.code.delivery(fixture.configuration)
        val sender = AuthSessionState.SignedIn(Long.MAX_VALUE, 1, "original-session")
        runBlocking {
            repeat(2) { delivery.deliver(app, fixture.code.message(), sender) { true } }
        }
        await("single Code alert") { codePosts().size == 1 }
        val notification = codePosts().single().notification
        assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
        assertEquals("Open Code to review an update.", notification.extras.getString(Notification.EXTRA_BIG_TEXT))
        return requireNotNull(notification.contentIntent)
    }

    @Test fun codeReviewOpensOnceAndSurvivesRecreation() {
        val pending = postCodeAlert()
        assertTrue(device.openNotification())
        val item = requireNotNull(device.wait(Until.findObject(By.text("Open Code to review an update.")), 10_000))
        assertFalse(device.hasObject(By.textContains("Private text")))
        item.click()
        await("Code notification tap") { fixture.routes.get() == 1 && fixture.reads.get() == 1 }
        val detail = By.text("Confirmed on this checkout")
        assertTrue("open review", device.wait(Until.hasObject(detail), 12000))
        val initial = requireNotNull(fixture.main)
        instrumentation.runOnMainSync { initial.recreate() }
        await("recreate") { fixture.main != initial && fixture.resumed.get() >= 2 }
        assertTrue("keep review", device.wait(Until.hasObject(detail), 12000))
        assertTrue(runCatching { pending.send() }.exceptionOrNull() is PendingIntent.CanceledException)
        assertEquals(1, fixture.reads.get())
        assertEquals(1, fixture.routes.get())
    }

    @Test fun codeReviewRechecksTheAccountAndTaskBeforeOpening() {
        val pending = postCodeAlert()
        fixture.session = "someone-else"
        pending.send()
        expectNoRoute("Fixture home")
        assertFalse(device.hasObject(By.text("Confirmed on this checkout")))
    }

    @Test fun codeReviewCannotReopenAResolvedAlert() {
        val pending = postCodeAlert()
        fixture.code.state = "running"
        pending.send()
        expectNoRoute("Fixture home")
        assertFalse(device.hasObject(By.text("Confirmed on this checkout")))
    }

    @Test fun coldRestorationBackgroundAndRunningTapsOpenExactlyOnce() {
        val cold = post()
        tapShade()
        expectDetail(1)
        assertTrue(runCatching { cold.send() }.exceptionOrNull() is PendingIntent.CanceledException)
        val initial = requireNotNull(fixture.main)
        instrumentation.runOnMainSync { initial.recreate() }
        await("recreation") { fixture.main != initial && fixture.resumed.get() >= 2 }
        expectDetail(1)

        val activity = requireNotNull(fixture.main)
        device.pressHome()
        post()
        tapShade()
        expectDetail(2)
        assertSame(activity, fixture.main)
        post().send()
        expectDetail(3)
        assertSame(activity, fixture.main)
    }

    private fun assignmentPosts() = manager.activeNotifications.filter { it.id == fixture.assignments.first.hashCode() && it.tag != null }

    @Test fun assignmentsArePrivateIndependentAndBoundToTheRestoredSession() {
        val assignments = fixture.assignments
        assignments.active = true
        val delivery = fixture.delivery()
        val owner = AuthSessionState.SignedIn(Long.MAX_VALUE, 99, "original-session")
        val first = assignments.message(assignments.first)
        assertEquals(assignments.first.hashCode(), assignments.second.hashCode())
        runBlocking {
            delivery.deliver(app, first, owner) { true }
            assignments.alerts = "important"
            delivery.deliver(app, first, owner) { true }
            assignments.alerts = "all"
            delivery.deliver(app, assignments.message(assignments.first, "other"), owner) { true }
            delivery.deliver(app, first, owner) { false }
            assertTrue(assignmentPosts().isEmpty())
            delivery.deliver(app, first, owner) { true }
        }
        await("first assignment") { assignmentPosts().size == 1 }
        val post = assignmentPosts().single()
        val notification = post.notification
        assertEquals("GAIA", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Review your activity", notification.extras.getString(Notification.EXTRA_BIG_TEXT))
        runBlocking {
            delivery.deliver(app, first, owner) { true }
            delivery.deliver(app, assignments.message(assignments.second), owner) { true }
        }
        await("two independent assignments") { assignmentPosts().size == 2 }
        assertEquals(post.postTime, assignmentPosts().single { it.tag == post.tag }.postTime)
        val pending = requireNotNull(notification.contentIntent)
        pending.send()
        await("assignment route") { fixture.routes.get() == 1 && fixture.reads.get() == 1 }
        assertTrue(device.wait(Until.hasObject(By.text("Assignment ${assignments.targetId}")), 12_000))
        assertTrue(runCatching { pending.send() }.exceptionOrNull() is PendingIntent.CanceledException)
        assignments.alerts = "inbox"
        assignmentPosts()
            .single { it.tag != post.tag }
            .notification.contentIntent
            .send()
        device.waitForIdle()
        assertEquals(1, fixture.reads.get())
        assertEquals(1, fixture.routes.get())
    }

    @Test fun differentServerCannotReuseTheSameIds() {
        val pending = post()
        fixture.profile = fixture.configuration.copy(confirmedIssuer = "https://other.invalid", serverGeneration = "other-profile")
        expectRejected(pending)
    }

    @Test fun otherAccountCannotReuseTheSameIds() {
        val pending = post()
        fixture.session = "new-session"
        expectRejected(pending)
    }

    @Test fun signedOutCannotOpenOrMarkRead() {
        val pending = post()
        fixture.session = null
        expectRejected(pending, "Sign in to GAIA")
        val activity = requireNotNull(fixture.main)
        assertEquals(AuthSessionState.SignedOut, activity.sessions.state.value)
        assertEquals(null, activity.incomingLinks.value)
    }

    @Test fun accessWithdrawnAfterPostingBlocksTap() {
        val pending = post()
        fixture.fixture.deliveryPaused.set(true)
        expectRejected(pending)
    }

    @Test fun externalIntentCannotImpersonateAPrivateTap() {
        val target = Uri.parse("gaia://insights/i1?notificationId=$ID")
        app.startActivity(Intent(Intent.ACTION_VIEW, target, app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        expectNoRoute("Fixture home")
    }

    private fun expectRejected(
        pending: PendingIntent,
        screen: String = "Fixture home",
    ) {
        tapShade()
        expectNoRoute(screen)
        assertTrue(runCatching { pending.send() }.exceptionOrNull() is PendingIntent.CanceledException)
    }

    private fun expectNoRoute(screen: String) {
        assertTrue(screen, device.wait(Until.hasObject(By.text(screen)), 12_000))
        device.waitForIdle()
        assertEquals(0, fixture.reads.get())
        assertEquals(0, fixture.routes.get())
        assertFalse(device.hasObject(By.text("Review the Android release")))
    }

    private fun expectDetail(count: Int) {
        await("routes and reads for tap $count") { fixture.routes.get() >= count && fixture.reads.get() >= count }
        assertTrue("detail", device.wait(Until.hasObject(By.text("Review the Android release")), 12_000))
        device.waitForIdle()
        assertEquals(count, fixture.reads.get())
        assertEquals(count, fixture.routes.get())
    }

    private fun tapShade() {
        assertTrue(device.openNotification())
        val entry = requireNotNull(device.wait(Until.findObject(By.text(BODY)), 10_000)) { "Notification missing from shade" }
        assertFalse(device.hasObject(By.textContains("Private title")))
        assertFalse(device.hasObject(By.textContains("Private text")))
        entry.click()
    }

    private fun post(): PendingIntent {
        manager.cancel(ID.hashCode())
        val data =
            RemoteMessage
                .Builder("local-only")
                .addData("schemaVersion", "1")
                .addData("notificationId", ID)
                .addData("type", "insight.available")
                .addData("title", "Private title")
                .addData("preview", "Private text")
                .addData("url", "/insights/i1")
                .build()
        runBlocking {
            fixture.delivery().deliver(app, data, AuthSessionState.SignedIn(Long.MAX_VALUE, 99, "original-session")) { true }
        }
        await("notification posted") { manager.activeNotifications.any { it.id == ID.hashCode() } }
        val notification = manager.activeNotifications.single { it.id == ID.hashCode() }.notification
        assertEquals("GAIA", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(BODY, notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(BODY, notification.extras.getString(Notification.EXTRA_BIG_TEXT))
        return requireNotNull(notification.contentIntent)
    }

    private fun await(
        label: String,
        condition: () -> Boolean,
    ) {
        val until = SystemClock.elapsedRealtime() + 12_000
        while (!condition() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(40)
        assertTrue("$label, routes=${fixture.routes}, reads=${fixture.reads}, resumes=${fixture.resumed}", condition())
    }

    private companion object {
        const val ID = "pi-test-notice"
        const val BODY = "A new insight is ready to review."
    }
}
