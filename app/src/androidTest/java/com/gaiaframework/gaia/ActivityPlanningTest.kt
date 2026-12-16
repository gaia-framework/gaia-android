package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.activity.ActivitySection
import com.gaiaframework.gaia.core.model.activity.AssignmentAlerts
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.feature.activity.ActivityEntry
import com.gaiaframework.gaia.feature.activity.ActivityScreen
import com.gaiaframework.gaia.feature.activity.AssignmentDelivery
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetAddress
import java.util.UUID

class ActivityPlanningTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private val scope = InsightScope()

    private fun withPlanningFixture(check: (PlanningFixture) -> Unit) {
        MockWebServer().use { server ->
            val fixture = PlanningFixture()
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("http://127.0.0.1:${server.port}/api/v1/")
                    .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                    .build()
            render(api)
            check(fixture)
        }
    }

    @Test
    fun failedRefreshPreservesEditsAndRetriesOnlyTheRead() {
        withPlanningFixture { fixture ->
            click("Plan next steps")
            type("Objective", "Review my release")
            fixture.offline = true
            compose.onNodeWithContentDescription("Refresh activity").performClick()
            waitFor("Reload briefing")
            fixture.offline = false
            tap("Reload briefing")
            scroll("Review my release")
            assertEquals(0, fixture.writes)
        }
    }

    @Test
    fun changingDraftOnAnotherDeviceNeverRebasesUnsavedTextOrStartsWork() {
        withPlanningFixture { fixture ->
            click("Plan next steps")
            type("Objective", "My local edits")
            back()
            tap("Cancel")
            fixture.otherPlan = true
            compose.onNodeWithContentDescription("Refresh activity").performClick()
            scroll("Unsaved edits")
            scroll("Review latest draft")
            compose.onNodeWithText("Create proposal for review").assertDoesNotExist()
            capture("changed-plan")
            click("Review latest draft")
            tap("Discard edits")
            scroll("Updated elsewhere")
            type("Plan title", "My revised title")
            scroll("My revised title")
            click("Discard draft")
            tap("Cancel")
            fixture.otherPlan = false
            compose.onNodeWithContentDescription("Refresh activity").performClick()
            click("Continue as a new draft")
            scroll("My revised title")
            back()
            tap("Discard edits")
            scroll("Since last check")
            assertEquals(0, fixture.writes)
        }
    }

    @Test
    fun incompleteAndConcurrentBriefingsCannotAdvanceTheCheckpoint() {
        withPlanningFixture { fixture ->
            scroll("Top 3 of 6 updates")
            scroll("Unavailable sources · Insight. Refresh to review the complete briefing.")
            scroll("No other work to show")
            compose.onNodeWithText("Nothing needs you right now").assertDoesNotExist()
            scroll("Top 3 of 6 updates")
            compose.onNodeWithText("Mark reviewed").assertDoesNotExist()
            assertEquals(0, fixture.writes)
            capture("partial")
            fixture.advance()
            compose.onNodeWithContentDescription("Refresh activity").performClick()
            click("Mark reviewed")
            scroll("A newer decision")
            assertEquals(1, fixture.writes)
            assertTrue(fixture.correctCheckpoint)
            capture("conflict")
        }
    }

    @Test
    fun isolatedInsightsDeliveryUsesTheSameOwnerPreferences() {
        assumeTrue(args.getString("gaiaPlanningFixture") == "true")
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme {
                androidx.compose.foundation.layout
                    .Column { AssignmentDelivery(model, scope) }
            }
        }
        val before = runBlocking { repository.briefing(scope) }
        val target = if (before.alerts == AssignmentAlerts.All) AssignmentAlerts.Important else AssignmentAlerts.All
        tap(target.name)
        waitFor("Preferences updated.")
        val after = runBlocking { repository.briefing(scope) }
        assertEquals(target, after.alerts)
        assertEquals(before.learning, after.learning)
    }

    @Test
    fun isolatedOwnerPlansAndReviewsThenReusesAnOutcome() {
        assumeTrue(args.getString("gaiaPlanningFixture") == "true")
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val title = "Android check ${UUID.randomUUID().toString().take(8)}"
        render(api)
        val before = runBlocking { repository.briefing(scope) }
        if (!before.learning) {
            click("Routines & learning")
            click("Learn from assignment outcomes")
            waitFor("Preferences updated.")
            back()
        }
        click("Plan next steps")
        type("Objective", title)
        type("Steps", "Review the checklist\npr example/project#42")
        click("Generate draft")
        click("Edit dependencies")
        click("After 1")
        scroll("Create proposal for review")
        capture("dependencies")
        // Keep live checks offline and require manual confirmation of the edited steps.
        type("Steps", "Review the checklist\nConfirm the result")
        click("Create proposal for review")
        scroll("Review and start")
        capture("proposal")
        val staged = runBlocking { repository.list(ActivitySection.Now).items.single { it.title == title } }
        assertEquals("proposed", staged.status)
        click("Review and start")
        click("Start assignment")
        repeat(2) {
            click("Confirm step")
            click("I completed this step")
        }
        scroll("Completed")
        click("Save as routine")
        tap("Save routine")
        waitFor("Routine saved. Each use needs a new review.")
        click("Replan")
        scroll("Evidence kept")
        capture("replan")
        click("Discard draft")
        tap("Discard")
        waitFor("Draft discarded.")
        back()
        back()
        checkContinuity(repository, staged.sourceId, title)
    }

    private fun checkContinuity(
        repository: NetworkActivityRepository,
        assignmentId: String,
        title: String,
    ) {
        scroll("Since last check")
        capture("briefing")
        click("Mark reviewed")
        waitFor("Briefing reviewed. Unresolved decisions will stay visible.")
        click("Routines & learning")
        scroll("Saved routines")
        capture("routine")
        val current = runBlocking { repository.briefing(scope) }
        assertNotNull(current.since)
        assertTrue(current.lessons.any { it.assignmentId == assignmentId })
        assertTrue(current.routines.any { it.title == title })
        click("Use routine")
        scroll("Create proposal for review")
        click("Discard draft")
        tap("Discard")
        waitFor("Draft discarded.")
        back()
        click("Objectives")
        click("New objective")
        type("Objective", title)
        type("Milestones", "Check progress\nPlan the next review")
        click("Add objective")
        waitFor("Objective added.")
        capture("objective")
        click("Confirm milestone")
        tap("Mark milestone done")
        scroll("Next · Plan the next review")
        val after = runBlocking { repository.briefing(scope) }
        assertEquals(1, after.goals.single { it.title == title }.completed)
        assertFalse(after.goals.single { it.title == title }.status == "completed")
    }

    private fun render(api: Retrofit) {
        val model = activityModel(NetworkActivityRepository(api.create(ActivityApi::class.java)), api)
        compose.setContent {
            GaiaTheme(darkTheme = args.getString("gaiaDark") == "true") {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(), false, {}, {}) }
            }
        }
    }

    private fun waitFor(label: String) {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun type(
        label: String,
        text: String,
    ) {
        scroll(label)
        compose.onNodeWithText(label).performTextReplacement(text)
    }

    private fun back() = compose.onNodeWithContentDescription("Back").performClick()

    private fun click(label: String) {
        scroll(label)
        tap(label)
    }

    private fun tap(label: String) {
        val match = hasText(label) and hasClickAction() and isEnabled()
        compose.waitUntil(20_000) { compose.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(match).onFirst().performClick()
    }

    private fun scroll(label: String) {
        compose.waitUntil(20_000) {
            runCatching { compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label)) }.isSuccess
        }
    }

    private fun capture(label: String) {
        if (args.getString("gaiaActivityScreenshots") != "true") return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.activity.cacheDir.resolve("android-planning-$label.png").outputStream().use {
            assertTrue(
                compose
                    .onRoot()
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it),
            )
        }
    }
}
