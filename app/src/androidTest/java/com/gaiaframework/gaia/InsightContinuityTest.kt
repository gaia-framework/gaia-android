package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsUiState
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetAddress

class InsightContinuityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = InsightContinuityFixture()
    private lateinit var model: InsightsViewModel

    @Test fun compareWithoutSavingAndRequestOneTimeWindow() {
        fixture.horizon = true
        fixture.planning = true
        fixture.manualGoalsOnly = true
        fixture.timeZone = "UTC"
        fixture.includeSituation()
        screen {
            open()
            click("What can I get done?")
            compose.onNodeWithText("Custom").performScrollTo().performClick()
            compose.onNodeWithText("Custom minutes").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Use my schedule").performScrollTo().performClick()
            compose.onNodeWithText("Custom minutes").assertDoesNotExist()
            compose.onNodeWithText("15 min").performScrollTo().performClick()
            capture("time-window", dialog = true)
            compose.onNodeWithText("Find a next step").performScrollTo().performClick()
            ready { it.planningReview != null }
            compose.onNodeWithText("Review Android notes").performScrollTo().assertIsDisplayed()
            compose.onNode(hasText("As of ", substring = true) and hasText("(UTC)", substring = true)).assertExists()
            capture("next", dialog = true)
            assertEquals(15, fixture.planningRequests.single().getInt("availableMinutes"))
            compose.onNodeWithText("Close").performScrollTo().performClick()
            click("Explore a change")
            capture("scenario", dialog = true)
            compose.onNodeWithText("Compare forecasts").performScrollTo().performClick()
            ready { it.planningReview != null }
            compose.onNodeWithText("Current · At risk\nWith this change · Behind").performScrollTo().assertIsDisplayed()
            compose.onNode(hasText("As of ", substring = true) and hasText("(UTC)", substring = true)).assertExists()
            capture("comparison", dialog = true)
            compose.onNodeWithText("Forecast · At risk").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Forecast · Behind").performScrollTo().assertIsDisplayed()
            val comparison = fixture.planningRequests.last()
            assertEquals("delay_start", comparison.getJSONObject("scenario").getString("type"))
            assertEquals("g1", comparison.getString("goalId"))
            assertEquals(2, comparison.getInt("revision"))
            compose.onNodeWithText("Try another change").performScrollTo().performClick()
            ready { it.planningReview == null && it.planningForm != null }
            compose.onNodeWithText("Close").performScrollTo().performClick()
            ready { it.planningForm == null }
            assertEquals(2, fixture.planningRequests.size)
            assertTrue(fixture.writes.isEmpty())
        }
    }

    @Test fun groupsAndVerifiedStepsOpenTheOriginalWithoutMarkingRead() =
        screen {
            open()
            capture("goals")
            scroll("pr river/app#42")
            compose.onNodeWithText("pr river/app#42").assertIsNotEnabled()
            compose.onNodeWithText("choose Dependency under Topics", substring = true).assertExists()
            capture("tracking")
            scroll("Release ready for review")
            compose.onNodeWithContentDescription("Review insight for Release ready for review").performScrollTo().performClick()
            ready { it.detail?.investigation == "The final check passed." }
            compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("Background investigation"))
            compose.onNodeWithText("The final check passed.").assertExists()
            capture("investigation")
            back()
            ready { it.detail == null && it.continuity != null }
            back()
            ready { it.reviewPage == null }
            click("Briefing")
            ready { it.briefingGroups.isNotEmpty() }
            scroll("Catch up at a glance")
            assertTrue(fixture.writes.isEmpty())
        }

    @Test fun editMilestonesPauseResumeCompleteAndDelete() =
        screen {
            open()
            click("Check release notes")
            revision(3)
            val steps = fixture.writes.last().getJSONArray("steps")
            assertTrue(steps.getJSONObject(0).getBoolean("done"))
            assertFalse(steps.getJSONObject(1).getBoolean("done"))
            click("Pause")
            revision(4)
            assertEquals("paused", fixture.writes.last().getString("state"))
            assertChecksStopped("Paused")
            click("Resume")
            revision(5)
            scroll("Active · 1 of 2 milestones done")
            click("Edit goal")
            compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Ready for review")
            compose.onNodeWithText("Save goal").performClick()
            revision(6)
            assertEquals("g1", fixture.writes.last().getString("id"))
            click("Complete")
            revision(7)
            assertChecksStopped("Completed")
            click("Delete")
            compose.onNodeWithText("Cancel").performClick()
            assertEquals(5, fixture.writes.size)
            click("Delete")
            compose.onNodeWithText("Delete goal").performClick()
            revision(8)
            assertTrue(requireNotNull(model.state.value.continuity).goals.isEmpty())
        }

    @Test fun createsOnlyAfterReviewAndShowsPublicRegistryDisclosure() =
        screen {
            open()
            click("Add goal")
            compose.onNodeWithText("Save goal").assertIsNotEnabled()
            compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Ship version two")
            compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("npm @scope/pkg@2.0.0")
            compose.onNodeWithText("This sends the package", substring = true).performScrollTo().assertExists()
            capture("new-goal", dialog = true)
            compose.onNodeWithText("Save goal").assertIsEnabled().performClick()
            revision(3)
            assertFalse(fixture.writes.single().has("id"))
            assertFalse(fixture.writes.single().has("projectId"))
            assertFalse(fixture.writes.single().has("assistantId"))
        }

    @Test fun accountSwitchesSaveIndependentlyAndResetsAreConfirmed() =
        screen {
            open()
            click("Learning & feedback")
            capture("learning")
            listOf("Remember feedback", "Background investigations", "Review behavior", "Smart catch-up").forEachIndexed { i, name ->
                click(name)
                revision(3L + i)
                assertEquals(3, fixture.writes.last().length())
            }
            scroll("Reset this feedback")
            compose
                .onAllNodesWithText("Reset this feedback")
                .onFirst()
                .performScrollTo()
                .performClick()
            confirm("Reset this feedback")
            revision(7)
            assertEquals("s1", fixture.writes.last().getString("id"))
            scroll("Recent reflections")
            capture("reflections")
            click("Reset all feedback")
            confirm("Reset all feedback")
            revision(8)
            assertFalse(fixture.writes.last().has("id"))
            assertTrue(requireNotNull(model.state.value.continuity).signals.isEmpty())
        }

    @Test fun missingPrerequisitesNeverEnableAdditionalGrants() {
        fixture.allowed = false
        screen {
            open()
            click("Learning & feedback")
            listOf("Remember feedback", "Background investigations", "Review behavior").forEach { label ->
                scroll(label)
                compose.onNodeWithText(label).assertIsNotEnabled()
            }
            assertTrue(fixture.writes.isEmpty())
        }
    }

    @Test fun reviewsProposedChangeWithoutGrantingNewPermissions() {
        fixture.suggest = true
        screen {
            open()
            click("Learning & feedback")
            click("Apply suggestion")
            revision(3)
            assertEquals("accept_suggestion", fixture.writes.single().getString("action"))
            assertEquals("s-1", fixture.writes.single().getString("id"))
            assertEquals(3, fixture.writes.single().length())
            assertTrue(requireNotNull(model.state.value.continuity).suggestions.isEmpty())
        }
    }

    @Test fun undoRuleOffersOnlyRestoreAndSendsOriginalId() {
        fixture.suggest = true
        fixture.restore = true
        screen {
            open()
            click("Learning & feedback")
            scroll("Restore ranking")
            compose.onNodeWithText("Dismiss").assertDoesNotExist()
            click("Restore ranking")
            revision(3)
            assertEquals("accept_suggestion", fixture.writes.single().getString("action"))
            assertEquals("s-1", fixture.writes.single().getString("id"))
            assertEquals("Ranking restored.", model.state.value.notice)
        }
    }

    @Test fun channelsOnlyOpenDeliveryAndNeverWritePermissions() {
        fixture.suggest = true
        fixture.effect = "channels"
        screen {
            open()
            click("Learning & feedback")
            scroll("Review delivery settings")
            compose.onNodeWithText("Apply suggestion").assertDoesNotExist()
            capture("delivery-advice")
            click("Review delivery settings")
            ready { it.settingsOpen }
            compose.onNodeWithText("Where updates appear").assertIsDisplayed()
            back()
            ready { !it.settingsOpen }
            assertTrue(fixture.writes.isEmpty())
            click("Dismiss")
            revision(3)
            assertEquals("dismiss_suggestion", fixture.writes.single().getString("action"))
        }
    }

    @Test fun learnsFromSnoozesAndOffersScopedBriefing() {
        fixture.suggest = true
        fixture.effect = "briefing"
        screen {
            open()
            click("Learning & feedback")
            scroll("You snoozed this insight.")
            scroll("Use daily briefing")
            capture("briefing-advice")
            click("Use daily briefing")
            revision(3)
            assertEquals("accept_suggestion", fixture.writes.single().getString("action"))
            assertEquals("Routine updates will wait for your briefing.", model.state.value.notice)
        }
    }

    @Test fun undoBriefingDoesNotOfferDismiss() {
        fixture.suggest = true
        fixture.effect = "briefing"
        fixture.restore = true
        screen {
            open()
            click("Learning & feedback")
            scroll("Restore normal timing")
            compose.onNodeWithText("Dismiss").assertDoesNotExist()
            capture("briefing-undo")
            click("Restore normal timing")
            revision(3)
            assertEquals("accept_suggestion", fixture.writes.single().getString("action"))
            assertEquals("Normal timing restored.", model.state.value.notice)
        }
    }

    @Test fun olderServerHasNoShortcut() {
        fixture.legacy = true
        screen {
            compose.onNodeWithText("Goals & learning").assertDoesNotExist()
            assertTrue(fixture.writes.isEmpty())
        }
    }

    private fun open() {
        click("Goals & learning")
        revision(2)
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back to insights").performClick()
    }

    private fun confirm(label: String) {
        compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).performClick()
    }

    private fun assertChecksStopped(status: String) {
        scroll("$status · Automatic checks stopped")
        compose.onNodeWithText("milestones done", substring = true).assertDoesNotExist()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
        compose.mainClock.advanceTimeBy(500L)
        capture(status.lowercase())
    }

    private fun click(label: String) {
        scroll(label)
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun scroll(label: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label))
    }

    private fun revision(value: Long) = ready { it.continuity?.revision == value }

    private fun ready(check: (InsightsUiState) -> Boolean) {
        compose.waitUntil(15_000) { model.state.value.let { !it.busy && check(it) } }
        compose.waitForIdle()
    }

    private fun screen(test: () -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) { InsightsScreen(model, InsightDestination()) { _, _ -> error("Unexpected chat") } }
                }
            }
            ready { it.settings != null }
            test()
        }
    }

    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("gaiaInsightScreenshots") != "true") return
        if (dialog && android.os.Build.VERSION.SDK_INT < 28) return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        File(compose.activity.cacheDir, "insights-$name.png").outputStream().use {
            assertTrue(node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
