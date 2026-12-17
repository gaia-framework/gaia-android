package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import com.gaiaframework.gaia.core.model.insights.WorkHours
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsUiState
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

class InsightSituationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = InsightContinuityFixture()
    private val args = InstrumentationRegistry.getArguments()
    private lateinit var model: InsightsViewModel

    @Test fun inspectForecastReviewFeedbackAndOptIntoBriefings() {
        fixture.horizon = true
        screen {
            click("Situations")
            scroll("Forecast · At risk")
            scroll("Estimated latest start · Dec 16, 12:00 PM UTC.")
            compose.onNodeWithText("Start by ", substring = true).assertDoesNotExist()
            capture("forecast")
            click("Evidence and risks")
            scroll("• Approval pending.")
            scroll("• Testing could run late.")
            click("Estimated schedule")
            scroll("Test app · 240 min")
            scroll("Plan evidence · Verified link")
            capture("evidence")
            click("Learning & feedback")
            scroll("4 of 6 ratings marked helpful")
            capture("evaluation")
            click("Spoken briefings")
            revision(3)
            click("Detailed")
            revision(4)
            capture("length")
            assertTrue(fixture.writes.first().getBoolean("spokenBriefings"))
            assertEquals("detailed", fixture.writes.last().getString("briefingLength"))
            click("Spoken briefings")
            revision(5)
            assertTrue(!fixture.writes.last().getBoolean("spokenBriefings"))
        }
    }

    @Test fun pausedVoiceDeploymentOverridesTheOwnersVoicePreference() {
        fixture.horizon = true
        fixture.voiceEnabled = false
        screen {
            click("Learning & feedback")
            scroll("Spoken briefings")
            compose.onNodeWithText("Spoken briefings").assertIsNotEnabled()
            scroll("This server has paused voice offers and spoken briefings.")
            assertTrue(fixture.writes.isEmpty())
        }
    }

    @Test fun editTimingAndPreserveItWhenMarkingDone() {
        fixture.horizon = true
        screen {
            click("Edit goal")
            val fields = editorList()
            fields.performScrollToNode(hasText("Set a target"))
            compose.onNodeWithText("Set a target").performScrollTo().performClick()
            fields.performScrollToNode(hasText("Milestone 1 · minutes"))
            compose.onNodeWithText("Milestone 1 · minutes").performScrollTo().performTextReplacement("120")
            compose.onNodeWithText("Save goal").performClick()
            revision(3)
            scroll("120 min")
            click("Check release notes")
            revision(4)
            val saved = fixture.writes.last()
            assertEquals(fixture.writes.first().getString("targetAt"), saved.getString("targetAt"))
            assertEquals(120, saved.getJSONArray("steps").getJSONObject(0).getInt("minutes"))
        }
    }

    @Test fun duplicateMilestonesKeepTheDraftOpenForCorrection() {
        fixture.horizon = true
        screen {
            click("Edit goal")
            dialogScroll("Milestone 2")
            compose.onNodeWithText("Milestone 2").performTextReplacement(" Check release notes ")
            compose.onNodeWithText("Save goal").assertIsNotEnabled()
            compose.onNodeWithText("Give each milestone a different name.").assertIsDisplayed()
            compose.onNodeWithText("Milestone 2").performTextReplacement("Publish release notes")
            compose.onNodeWithText("Save goal").performClick()
            revision(3)
            val steps = fixture.writes.single().getJSONArray("steps")
            assertEquals("Publish release notes", steps.getJSONObject(1).getString("label"))
        }
    }

    @Test fun editsWorkdaysAndSavesOnlyTheSchedule() {
        fixture.horizon = true
        screen {
            editHoursAndRestore()
            assertEquals(2, fixture.writes.size)
            val update = fixture.writes.first()
            assertEquals(2, update.getLong("revision"))
            assertEquals(3, update.length())
            val first = update.getJSONArray("workSchedule").getJSONObject(0)
            assertEquals(2, first.getInt("day"))
            assertEquals("10:00", first.getString("start"))
        }
    }

    @Test fun savesHoursAndZoneTogetherAndRefreshesAccountSettings() {
        fixture.horizon = true
        fixture.timeZone = "UTC"
        screen {
            editHoursAndRestore()
            assertEquals(2, fixture.writes.size)
            val command = fixture.writes.first()
            assertEquals(2, command.getLong("revision"))
            assertEquals("Asia/Tokyo", command.getString("timeZone"))
            assertEquals(4, command.getJSONArray("workSchedule").length())
            assertEquals("UTC", fixture.writes.last().getString("timeZone"))
        }
    }

    @Test fun unknownZoneShowsSavedNameAndSupportsZoneOnlyRepair() {
        fixture.horizon = true
        fixture.timeZone = "Unknown/Region"
        screen {
            scroll("Working hours · Unknown/Region")
            click("Situations")
            click("Estimated schedule")
            scroll("Milestones · UTC")
            click("Goals")
            click("Edit working hours")
            compose.onNodeWithText("Unsupported time zone. Choose a named zone or UTC.").assertIsDisplayed()
            compose.onNodeWithText("Save hours").assertIsNotEnabled()
            selectZone("UTC")
            compose.onNodeWithText("Save hours").performClick()
            ready { it.continuity?.timeZone == "UTC" && it.settings?.preferences?.timeZone == "UTC" }
            assertTrue(!fixture.writes.single().has("workSchedule"))
        }
    }

    @Test fun deviceZoneIsOnlyAChoiceUntilSaveAndTargetUsesInsightsZone() {
        val device = ZoneId.systemDefault().id
        val selected = if (device == "Asia/Tokyo") "UTC" else "Asia/Tokyo"
        fixture.horizon = true
        fixture.timeZone = selected
        screen {
            click("Edit working hours")
            compose.onNodeWithText("Use device time zone").performScrollTo().performClick()
            assertDraftValue(hasText(device))
            compose.onNodeWithText("Cancel").performClick()
            assertZone(selected)
            click("Edit goal")
            dialogScroll("Enter the target in $selected (Insights time zone).")
            compose.onNodeWithText("Set a target").performScrollTo().performClick()
            dialogScroll("Choose time")
            compose.onNodeWithText("On this device ·", substring = true).assertExists()
            capture("target-zone", dialog = true)
            compose.onNodeWithText("Cancel").performClick()
            assertTrue(fixture.writes.isEmpty())
        }
    }

    private fun selectZone(name: String) {
        dialogScroll("Time zone")
        compose.onNodeWithContentDescription("Choose time zone").performClick()
        val search = compose.onNodeWithText("Search time zones")
        search.performTextReplacement("+03:00")
        compose.onNodeWithText("No matching zone. Try a city or UTC.").assertIsDisplayed()
        search.performTextReplacement(name.substringAfter('/'))
        if (name != "UTC") capture("zone-search", dialog = true)
        chooseInPicker(hasText(name) and !hasSetTextAction())
        assertDraftValue(hasText(name))
    }

    private fun chooseInPicker(choice: SemanticsMatcher) {
        // Keep the keyboard from moving the touch target while the tap is in flight.
        closeSoftKeyboard()
        compose
            .onNode(choice and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
    }

    private fun assertDraftValue(value: SemanticsMatcher) {
        // The nested picker and IME can leave the parent list resized on API 26.
        // Verify the value in Working hours after that dialog regains its window.
        compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().size == 1 }
        val inEditor = hasAnyAncestor(isDialog())
        editorList().performScrollToNode(value)
        val field = compose.onNode(value and inEditor).performScrollTo()
        compose.waitUntil(5_000) { field.isDisplayed() }
        field.assertIsDisplayed()
    }

    // On narrow screens a long text field also exposes horizontal scrolling.
    private fun editorList() = compose.onNode(hasScrollAction() and !hasSetTextAction() and hasAnyAncestor(isDialog()))

    private fun dialogScroll(label: String) {
        editorList().performScrollToNode(hasText(label))
    }

    private fun setDraftHours() {
        val monday = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, Locale.getDefault())
        val tuesday = DayOfWeek.TUESDAY.getDisplayName(TextStyle.FULL, Locale.getDefault())
        dialogScroll(monday)
        compose.onNodeWithText(monday).performScrollTo().performClick()
        dialogScroll(tuesday)
        compose.onNodeWithContentDescription("$tuesday Start 09:00").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("10")
        chooseInPicker(hasText("Set time"))
        assertDraftValue(hasContentDescription("$tuesday Start 10:00"))
        dialogScroll("Copy $tuesday to selected days")
        capture("hours-copy", dialog = true)
        compose.onNodeWithText("Copy $tuesday to selected days").performScrollTo().performClick()
        compose.onNodeWithText("Copy $tuesday to selected days").assertIsNotEnabled()
    }

    private fun editHoursAndRestore() {
        val initial = requireNotNull(model.state.value.continuity)
        val original = requireNotNull(initial.workSchedule)
        assertEquals(WorkHours.weekdays, original)
        click("Edit working hours")
        compose.onNodeWithText("Save hours").assertIsNotEnabled()
        capture("hours", dialog = true)
        setDraftHours()
        if (initial.timeZone != null) {
            selectZone("Asia/Tokyo")
            capture("zone-draft", dialog = true)
        }
        val beforeSave = model.state.value.continuity
        assertEquals(original, beforeSave?.workSchedule)
        val changed = original.drop(1).map { it.copy(start = "10:00") }
        compose.onNodeWithText("Save hours").performClick()
        ready { it.continuity?.workSchedule == changed }
        if (initial.timeZone != null) assertZone("Asia/Tokyo")
        compose.onNodeWithContentDescription("Refresh insights").performClick()
        ready { it.continuity?.workSchedule == changed }
        capture("hours-saved")
        click("Edit working hours")
        initial.timeZone?.let { selectZone(it) }
        dialogScroll("Reset to weekdays, 09:00–17:00")
        compose.onNodeWithText("Reset to weekdays, 09:00–17:00").performScrollTo().performClick()
        compose.onNodeWithText("Save hours").performClick()
        ready { it.continuity?.workSchedule == original }
        initial.timeZone?.let { assertZone(it) }
    }

    private fun assertZone(zone: String) {
        ready { it.continuity?.timeZone == zone && it.settings?.preferences?.timeZone == zone }
    }

    @Test fun reviewChangedEvidenceBindsTheNewRevision() {
        fixture.changedEvidence = true
        screen {
            click("Situations")
            scroll("Previous relationship · Supports goal")
            click("Review changed link")
            compose.onNodeWithText("Blocks goal").performScrollTo().performClick()
            capture("relationship", dialog = true)
            compose.onNodeWithText("Confirm again").performClick()
            revision(3)
            scroll("Blocks goal")
            val command = fixture.writes.single()
            assertEquals("blocks", command.getString("relation"))
            assertEquals(7, command.getInt("itemRevision"))
            assertEquals("confirm", command.getString("decision"))
        }
    }

    @Test fun inspectConfirmExcludeAndRestoreLink() =
        screen {
            click("Situations")
            capture("summary")
            click("History")
            scroll("Release candidate prepared.")
            capture("history")
            click("Review insight")
            ready { it.detail?.id == "i1" }
            compose.onNodeWithContentDescription("Back to insights").performClick()
            ready { it.detail == null }
            assertTrue(fixture.writes.isEmpty())
            click("Confirm link")
            revision(3)
            scroll("Linked by you")
            click("Exclude")
            compose.onNodeWithText("Cancel").performClick()
            assertEquals(1, fixture.writes.size)
            exclude()
            revision(4)
            click("Manage links")
            scroll("Restore link")
            capture("manage")
            click("Restore link")
            revision(5)
            scroll("Possible link")
            assertEquals(listOf("confirm", "exclude", "restore"), fixture.writes.map { it.getString("decision") })
        }

    @Test fun changeBudgetAndAnswerQuestionSeparately() {
        fixture.question = true
        fixture.suggest = true
        screen {
            click("Learning & feedback")
            compose.onNodeWithText("You investigated three builds.").assertIsDisplayed()
            capture("question")
            click("Accept")
            revision(3)
            assertEquals("accept_suggestion", fixture.writes.single().getString("action"))
            click("Daily investigation limit · 4")
            compose.onNodeWithText("2 checks per day").performClick()
            revision(4)
            scroll("Daily investigation limit · 2")
            val patch = fixture.writes.last()
            assertEquals(2, patch.getInt("investigationLimit"))
            assertEquals(3, patch.length())
            capture("budget")
        }
    }

    @Test fun localOwnerLinksARealCommitment() {
        val endpoint = args.getString("gaiaInsightSituationApi").orEmpty()
        assumeTrue(endpoint.isNotEmpty())
        model = insightModel(endpoint, localInsightSession(endpoint, compose.activity.cacheDir))
        open()
        click("Situations")
        capture("live")
        val original = requireNotNull(model.state.value.continuity)
        val link = requireNotNull(original.situations).single().links.single()
        if (link.relationship == SituationRelationship.Available) click("Manage links")
        if (link.itemRevision != null) {
            click("Link to goal")
            compose.onNodeWithText("Supports goal").performScrollTo().performClick()
            compose.onNodeWithText("Save relationship").performClick()
        } else {
            click(if (link.relationship == SituationRelationship.Available) "Link insight" else "Confirm link")
        }
        relationship(SituationRelationship.Confirmed)
        click("Review insight")
        ready { it.detail?.id == link.itemId }
        capture("live-detail")
        compose.onNodeWithContentDescription("Back to insights").performClick()
        ready { it.detail == null }
        exclude()
        relationship(SituationRelationship.Excluded)
        compose.onNodeWithContentDescription("Refresh insights").performClick()
        relationship(SituationRelationship.Excluded)
        click("Manage links")
        click("Restore link")
        relationship(link.relationship)
        checkDailyLimit(requireNotNull(original.investigationLimit))
    }

    /** Disposable loopback account with one active goal, one linked commitment and outcome learning. */
    @Test fun localOwnerReplansAndReviewsFeedback() {
        val endpoint = args.getString("gaiaHorizonApi").orEmpty()
        assumeTrue(endpoint.isNotEmpty())
        model = insightModel(endpoint, localInsightSession(endpoint, compose.activity.cacheDir))
        open()
        val original = requireNotNull(model.state.value.continuity)
        val goal = original.goals.single()
        val situation = requireNotNull(original.situations).single()
        val start = requireNotNull(situation.outlook?.startBy)
        val first = goal.steps.first().label
        val evaluation = requireNotNull(original.evaluation)
        editHoursAndRestore()
        click(first)
        ready {
            it.continuity
                ?.goals
                ?.single()
                ?.steps
                ?.first()
                ?.done == true
        }
        val updated =
            requireNotNull(
                model.state.value.continuity
                    ?.situations
                    ?.single()
                    ?.outlook,
            )
        assertTrue(updated.milestones.size == goal.steps.size - 1 && updated.startBy != start)
        click(first)
        ready {
            it.continuity
                ?.situations
                ?.single()
                ?.outlook
                ?.startBy == start
        }
        click("Situations")
        click("Estimated schedule")
        scroll("$first · ${goal.steps.first().minutes} min")
        capture("live-schedule")
        reviewLinkedInsight(situation.links.single { it.itemId in requireNotNull(situation.outlook).evidenceIds }.title, evaluation.helpful)
        click("Learning & feedback")
        scroll("Last ${evaluation.days} days")
        capture("live-evaluation")
        val originalSetting = requireNotNull(original.spokenBriefings)
        click("Spoken briefings")
        ready { it.continuity?.spokenBriefings == !originalSetting }
        capture("live-voice")
        click("Spoken briefings")
        ready { it.continuity?.spokenBriefings == originalSetting }
    }

    private fun reviewLinkedInsight(
        title: String,
        helpful: Int,
    ) {
        compose.onNodeWithContentDescription("Review $title").performScrollTo().performClick()
        ready { it.detail != null }
        click("Give feedback")
        compose.onNodeWithText("This was helpful").performClick()
        ready { it.continuity?.evaluation?.helpful == helpful + 1 }
        click("Your feedback · This was helpful")
        compose.onNodeWithText("Clear feedback").performScrollTo().performClick()
        ready { it.continuity?.evaluation?.helpful == helpful }
        compose.onNodeWithContentDescription("Back to insights").performClick()
        ready { it.detail == null }
    }

    private fun checkDailyLimit(original: Int) {
        val next = if (original == 2) 3 else 2
        click("Learning & feedback")
        click("Daily investigation limit · $original")
        compose.onNodeWithText("$next checks per day").performScrollTo().performClick()
        ready { it.continuity?.investigationLimit == next }
        capture("live-budget")
        click("Daily investigation limit · $next")
        val choice = if (original == 1) "1 check per day" else "$original checks per day"
        compose.onNodeWithText(choice).performScrollTo().performClick()
        ready { it.continuity?.investigationLimit == original }
    }

    private fun exclude() {
        click("Exclude")
        compose.onNode(hasText("Exclude link") and hasAnyAncestor(isDialog())).performClick()
    }

    private fun relationship(value: SituationRelationship) =
        ready {
            val situation = it.continuity?.situations?.singleOrNull()
            situation?.links?.singleOrNull()?.relationship == value
        }

    private fun revision(value: Long) = ready { it.continuity?.revision == value }

    private fun ready(check: (InsightsUiState) -> Boolean) {
        compose.waitUntil(15_000) { model.state.value.let { !it.busy && check(it) } }
        compose.waitForIdle()
    }

    private fun scroll(label: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label))
    }

    private fun click(label: String) {
        scroll(label)
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun screen(test: () -> Unit) {
        fixture.includeSituation()
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            open()
            test()
        }
    }

    private fun open() {
        compose.setContent {
            GaiaTheme(dynamicColor = false, darkTheme = args.getString("gaiaInsightDark") == "true") {
                Surface(Modifier.fillMaxSize()) { InsightsScreen(model, InsightDestination()) { _, _ -> error("Unexpected chat") } }
            }
        }
        ready { it.settings != null }
        click("Goals & learning")
        ready { it.continuity != null }
    }

    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        if (args.getString("gaiaInsightScreenshots") != "true") return
        if (dialog && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        compose.waitForIdle()
        File(compose.activity.cacheDir, "situations-$name.png").outputStream().use {
            val root = if (dialog) compose.onAllNodes(isDialog()).onLast() else compose.onRoot()
            val bitmap = root.captureToImage().asAndroidBitmap()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
