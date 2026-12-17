package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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

private val planningJson = Json { ignoreUnknownKeys = true }

class ActivityPlanningTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private val scope = InsightScope()

    private fun withPlanningFixture(
        routineVersion: Int = 0,
        advice: Boolean = false,
        savedPlan: Boolean = false,
        check: (PlanningFixture) -> Unit,
    ) {
        MockWebServer().use { server ->
            val fixture =
                PlanningFixture().also {
                    it.routineVersion = routineVersion
                    it.adviceEnabled = advice
                    it.otherPlan = savedPlan
                }
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val api =
                Retrofit
                    .Builder()
                    .baseUrl("http://127.0.0.1:${server.port}/api/v1/")
                    .addConverterFactory(planningJson.asConverterFactory("application/json".toMediaType()))
                    .build()
            render(api)
            check(fixture)
        }
    }

    @Test fun adviceOnlyEditsTheReviewedDraft() {
        withPlanningFixture(advice = true) { fixture ->
            click("Plan next steps")
            type("Objective", "Review my release")
            type("Steps", SYNC_STEP)
            assertEquals(null, fixture.adviceTarget)
            click("Check past outcomes")
            click("Review evidence")
            click("Prior release")
            scroll("Compatibility verified.")
            assertTrue(fixture.adviceTarget?.has("planId") == false)
            assertEquals(SYNC_STEP, fixture.adviceTarget?.getJSONArray("steps")?.getString(0))
            capture("advice")
            click("Add check to draft")
            scroll("$SYNC_STEP\n$BUILD_CHECK")
            assertEquals(0, fixture.writes)
        }
    }

    @Test fun hiddenExampleDoesNotLeakOrDiscardTheDraft() {
        withPlanningFixture(advice = true) { fixture ->
            click("Plan next steps")
            type("Objective", "Review my release")
            type("Steps", SYNC_STEP)
            click("Check past outcomes")
            fixture.otherScope = true
            click("Review evidence")
            click("Prior release")
            scroll("That example is no longer available.")
            compose.onNodeWithText("Compatibility verified.").assertDoesNotExist()
            scroll(SYNC_STEP)
            assertEquals(0, fixture.writes)
        }
    }

    @Test fun savedDraftIdentifiesTheReviewedPlan() {
        withPlanningFixture(advice = true, savedPlan = true) { fixture ->
            click("Review staged plan")
            scroll("Updated elsewhere")
            click("Check past outcomes")
            scroll("Check compatibility")
            assertEquals("other", fixture.adviceTarget?.getString("planId"))
            assertEquals("Check again", fixture.adviceTarget?.getJSONArray("steps")?.getString(0))
            compose.onNodeWithText("Add check to draft").assertDoesNotExist()
            assertEquals(0, fixture.writes)
        }
    }

    @Test fun routineAdviceCanBeDismissedWithoutSavingTheRoutine() {
        withPlanningFixture(routineVersion = 2, advice = true) { fixture ->
            click("Routines & learning")
            click("Edit routine")
            click("Check past outcomes")
            click("Dismiss")
            compose.waitUntil(10_000) { fixture.dismissed }
            assertEquals("r", fixture.adviceTarget?.getString("routineId"))
            assertEquals(1, fixture.writes)
        }
    }

    @Test
    fun planningLimitsAndOutcomesAreIndependentOfPermissions() {
        withPlanningFixture { fixture ->
            click("Planning preferences")
            scroll("Suggestions per issue · 1 of 2")
            click("More")
            scroll("Suggestions per issue · 2 of 2")
            capture("replan-limit")
            scroll("More")
            compose.onNodeWithText("More").assertIsNotEnabled()
            scroll("Reversed")
            capture("outcomes")
            scroll("Confirmed by you")
            scroll("Independently verified")
            back()
            tap("Discard edits")
            assertEquals(0, fixture.writes)
        }
    }

    @Test
    fun invalidPasteNeverStagesThePreviousRoutineTarget() {
        withPlanningFixture(routineVersion = 2) { fixture ->
            click("Routines & learning")
            click("Use routine")
            type("Repository", "example/" + "x".repeat(160))
            scroll("Use 160 characters or fewer.")
            scroll("Stage draft")
            compose.onNodeWithText("Stage draft").assertIsNotEnabled()
            type("Repository", "example/local")
            compose.onNodeWithText("Use 160 characters or fewer.").assertDoesNotExist()
            assertEquals(0, fixture.writes)
        }
    }

    @Test
    fun reviewsRoutineHistoryAndNeverAppliesStaleInputs() {
        withPlanningFixture(routineVersion = 2) { fixture ->
            click("Routines & learning")
            click("Version history")
            waitFor("Repository · example/previous")
            waitFor("Disabled")
            tap("Cancel")
            click("Use routine")
            type("Repository", "example/local")
            capture("routine-inputs")
            fixture.routineVersion++
            compose.onNodeWithContentDescription("Refresh activity").performClick()
            waitFor("The routine changed or was removed. Go back to review the latest version. Your edits haven’t been saved.")
            scroll("example/local")
            compose.onNodeWithText("Stage draft").assertDoesNotExist()
            back()
            tap("Discard edits")
            click("Routine details")
            scroll("Version 1 · Completed")
            capture("routine-history")
            click("Release checks")
            compose.waitUntil(10_000) { fixture.openedExecution }
            assertEquals(0, fixture.writes)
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
        if (before.planning != null) verifyPreferences(repository)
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

    @Test
    fun isolatedSharedAssignmentOpensWithoutMutation() {
        val id = args.getString("gaiaSharedAssignment")
        assumeTrue(id != null && id.matches(Regex("[a-f0-9-]{36}")))
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val before = runBlocking { repository.assignment(requireNotNull(id)) }
        val model = activityModel(repository, api)
        compose.setContent {
            GaiaTheme(
                darkTheme = args.getString("gaiaDark") == "true",
                dynamicColor = args.getString("gaiaActivityFixedColors") != "true",
            ) {
                Surface(Modifier.fillMaxSize()) { ActivityScreen(model, ActivityEntry(id), false, {}, {}) }
            }
        }
        scroll(before.item.title)
        scroll("Steps and evidence")
        val step = before.steps.first()
        val match = hasText(step.label, substring = true)
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(match)
        capture("shared-assignment")
        val after = runBlocking { repository.assignment(requireNotNull(id)) }
        assertEquals(before.item.revision, after.item.revision)
        assertEquals(before.item.status, after.item.status)
        assertEquals(before.steps, after.steps)
    }

    @Test
    fun isolatedRoutineHistoryOpensTheExactReviewedAssignment() {
        val id = args.getString("gaiaRoutineExecution")
        assumeTrue(id != null && id.matches(Regex("[a-f0-9-]{36}")))
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val before = runBlocking { repository.assignment(requireNotNull(id)) }
        val saved = runBlocking { repository.briefing(scope) }.routines.single()
        val run = saved.executions.single { it.assignmentId == id }
        assertEquals(before.item.status, run.status)
        assertEquals(before.item.title, run.title)
        render(api)
        click("Routines & learning")
        click("Routine details")
        scroll(run.title)
        capture("routine-execution")
        click(run.title)
        scroll(before.item.title)
        scroll("Steps and evidence")
        val after = runBlocking { repository.assignment(requireNotNull(id)) }
        assertEquals(before.item.revision, after.item.revision)
        assertEquals(before.steps, after.steps)
    }

    @Test
    fun isolatedObjectiveReferencesTheSelectedInsightsGoal() {
        assumeTrue(args.getString("gaiaLinkedGoalFixture") == "true")
        val api = localServer()
        val repository = NetworkActivityRepository(api.create(ActivityApi::class.java))
        val title = "Linked objective ${UUID.randomUUID().toString().take(8)}"
        val before = runBlocking { repository.briefing(scope) }
        val goal = before.linkableGoals.single()
        render(api)
        click("Objectives")
        click("New objective")
        type("Objective", title)
        type("Milestones", "Check the evidence")
        click("Link an Insights goal")
        tap(goal.title)
        scroll("Insights goal · ${goal.title}")
        capture("linked-objective")
        click("Add objective")
        waitFor("Objective added.")
        val after = runBlocking { repository.briefing(scope) }
        val created = after.goals.single { it.title == title }
        assertEquals(goal.id, created.insightGoalId)
        assertEquals(0, created.completed)
        assertEquals(before.linkableGoals, after.linkableGoals)
    }

    private fun verifyPreferences(repository: NetworkActivityRepository) {
        val before = requireNotNull(runBlocking { repository.briefing(scope) }.planning)
        click("Planning preferences")
        click("Suggest plans")
        capture("planning-options")
        back()
        waitFor("Discard unsaved edits?")
        tap("Cancel")
        click("Save preferences")
        waitFor("Changes saved.")
        val saved = runBlocking { repository.briefing(scope) }
        assertEquals(before.copy(suggestPlans = !before.suggestPlans), saved.planning)
        back()
    }

    private fun verifyVersions(
        repository: NetworkActivityRepository,
        title: String,
    ) {
        click("Routine details")
        scroll("Steps")
        capture("routine-details")
        click("Edit routine")
        type("Routine name", "Revised $title")
        compose.onNodeWithContentDescription("Refresh activity").performClick()
        waitFor("Revised $title")
        capture("routine-editor")
        click("Save new version")
        scroll("Revised $title")
        click("Version history")
        tap("Restore version 1")
        scroll(title)
        val latest = runBlocking { repository.briefing(scope) }.routines.single { it.title == title }
        assertEquals(3L, latest.version)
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
        if (current.routines.single { it.title == title }.version != null) verifyVersions(repository, title)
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
            GaiaTheme(
                darkTheme = args.getString("gaiaDark") == "true",
                dynamicColor = args.getString("gaiaActivityFixedColors") != "true",
            ) {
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
        // Wait for the keyboard to leave before scrolling to a newly laid out action.
        val window = compose.activity.window
        val keyboard = WindowInsetsCompat.Type.ime()
        compose.runOnIdle { WindowCompat.getInsetsController(window, window.decorView).hide(keyboard) }
        compose.waitUntil(5_000) { ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(keyboard) != true }
        compose.waitForIdle()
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
