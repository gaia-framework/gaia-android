package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.insights.InsightReliability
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

class InsightReliabilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = InsightReliabilityFixture()
    private lateinit var model: InsightsViewModel

    @Test fun inboxShowsPriorityAndOpensEvidence() = reviewInbox(dark = false)

    @Test fun darkInboxShowsPriorityAndOpensEvidence() = reviewInbox(dark = true)

    private fun reviewInbox(dark: Boolean) =
        screen(InsightDestination(), dark) {
            val theme = if (dark) "dark" else "light"
            ready { it.items.size == 1 }
            capture("inbox-$theme")
            scroll("Urgent")
            compose.onNodeWithText("Urgent").performScrollTo().assertIsDisplayed()
            click("Review evidence")
            ready { it.detail?.id == "i1" }
            capture("evidence-$theme")
            click("Delivery history (2)")
            scroll("Sent to your inbox.")
            compose.onNodeWithText("Sent to your inbox.").performScrollTo().assertIsDisplayed()
        }

    @Test fun opensEachSettingsGroupFromTheJumpLinks() =
        screen {
            val groups =
                mapOf(
                    "Priorities" to "Priorities and protection",
                    "Delivery" to "Where updates appear",
                    "Sources" to "Sources and access",
                    "Schedule" to "Quiet hours and briefing",
                    "Topics" to "How often should GAIA speak up?",
                    "Permissions" to "Additional permissions",
                )
            groups.forEach { (link, heading) ->
                click(link)
                compose.waitForIdle()
                compose.onNodeWithText(heading).assertIsDisplayed()
                capture("section-" + link.lowercase())
            }
        }

    @Test fun validatesPrioritiesAndEditsPersonalRules() =
        screen {
            capture("settings")
            click("Priorities")
            capture("controls")
            click("Priorities and interests")
            compose.onNode(hasSetTextAction()).performTextReplacement("Builds\nbuilds")
            compose.onNodeWithText("Save changes").assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performTextReplacement("Release blockers\nDeadlines\nSupport tickets")
            capture("interests", dialog = true)
            save { it.priorities.last() == "Support tickets" }
            click("Important alerts")
            toggle("Commitment")
            toggle("Saved memory")
            toggle("Android release")
            save {
                it.criticalCategories == listOf("commitment") &&
                    it.criticalSources == listOf("memory") &&
                    it.alertProjects == listOf("p1")
            }
            click("Delivery and escalation")
            compose.onNode(hasSetTextAction()).performTextReplacement("4")
            compose.onNodeWithText("Save changes").assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performTextReplacement("2")
            toggle("Skip cooldown")
            toggle("Interrupt when busy")
            toggle("Override quiet hours")
            compose
                .onAllNodes(hasText("2"))
                .onLast()
                .performScrollTo()
                .performClick()
            capture("escalation", dialog = true)
            save { it.reserve == 2 && it.allowBusy && it.bypassCooldown && it.criticalQuiet && it.retryLimit == 2 && it.retryMinutes == 15 }
        }

    @Test fun reviewsStandingPermissionAndLearningBeforeSave() =
        screen(dark = true) {
            capture("settings-dark")
            click("Priorities")
            capture("controls-dark")
            click("Automatic reminders")
            toggle("Create scheduled reminders")
            capture("reminders", dialog = true)
            compose.onNodeWithText("Cancel").performClick()
            assertEquals(
                false,
                model.state.value.settings
                    ?.preferences
                    ?.reliability
                    ?.autoReminders,
            )
            click("Automatic reminders")
            toggle("Create scheduled reminders")
            save { it.autoReminders && it.leadMinutes == 15 }
            click("Planning and dependencies")
            toggle("Flag schedule conflicts")
            toggle("Discover dependencies")
            save { it.planning && it.discoverDependencies }
            click("Feedback and learning")
            toggle("Learn from outcomes")
            save { !it.learnOutcomes }
        }

    @Test fun localOwnerReviewsAndRevokesAdaptiveControls() {
        val endpoint = InstrumentationRegistry.getArguments().getString("gaiaInsightLearningApi").orEmpty()
        assumeTrue(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1/")))
        model = insightModel(endpoint, localInsightSession(endpoint, compose.activity.cacheDir))
        compose.setContent {
            GaiaTheme(dynamicColor = false, darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    InsightsScreen(model, InsightDestination(settings = true)) { _, _ -> error("Unexpected chat") }
                }
            }
        }
        ready { it.settings != null }
        val original = requireNotNull(model.state.value.settings).preferences
        require(original.personalize)
        val policy = requireNotNull(original.reliability)
        require(policy.learnBehavior == false && !policy.planning && policy.predictiveAlerts == false)
        click("Planning and dependencies")
        toggle("Flag schedule conflicts")
        toggle("Allow earlier deadline alerts")
        compose.mainClock.advanceTimeBy(600)
        capture("forecast-live", dialog = true)
        save { it.predictiveAlerts == true && it.planning }
        click("Feedback and learning")
        toggle("Learn from my activity")
        compose.mainClock.advanceTimeBy(600)
        capture("activity-live", dialog = true)
        save { it.predictiveAlerts == true && it.learnBehavior == true }
        click("Feedback and learning")
        toggle("Learn from my activity")
        save { it.learnBehavior == false }
        click("Planning and dependencies")
        toggle("Flag schedule conflicts")
        save { it == policy }
    }

    @Test fun earlierAlertsAndActivityRequireSeparateConsent() =
        screen(dark = true) {
            click("Planning and dependencies")
            compose.onNodeWithText("Allow earlier deadline alerts").assertIsNotEnabled()
            toggle("Flag schedule conflicts")
            toggle("Allow earlier deadline alerts")
            compose.mainClock.advanceTimeBy(600)
            capture("forecast", dialog = true)
            save { it.planning && it.predictiveAlerts == true && it.learnBehavior == false }
            click("Feedback and learning")
            toggle("Learn from my activity")
            compose.mainClock.advanceTimeBy(600)
            capture("activity", dialog = true)
            save { it.learnBehavior == true && it.predictiveAlerts == true }
            click("Planning and dependencies")
            toggle("Flag schedule conflicts")
            save { !it.planning && it.predictiveAlerts == false && it.learnBehavior == true }
        }

    @Test fun earlierServerOmitsUnavailableCapabilities() {
        fixture.activitySupported = false
        screen {
            click("Planning and dependencies")
            toggle("Flag schedule conflicts")
            compose.onNodeWithText("Allow earlier deadline alerts").assertDoesNotExist()
            save { it.planning && it.predictiveAlerts == null }
            click("Feedback and learning")
            compose.onNodeWithText("Learn from my activity").assertDoesNotExist()
        }
    }

    @Test fun disabledScheduledTasksPreventNewGrants() {
        fixture.scheduledTasks = false
        screen {
            click("Automatic reminders")
            compose.onNodeWithText("Create scheduled reminders").assertIsNotEnabled()
            compose.onNodeWithText("Automatic reminders are unavailable on this server.").assertExists()
        }
    }

    @Test fun missingPermissionsDisableDependentChoices() {
        fixture.allowed = false
        screen {
            click("Automatic reminders")
            compose.onNodeWithText("Create scheduled reminders").assertIsNotEnabled()
            compose.onNodeWithText("Cancel").performClick()
            click("Planning and dependencies")
            compose.onNodeWithText("Discover dependencies").assertIsNotEnabled()
            compose.onNodeWithText("Cancel").performClick()
            click("Feedback and learning")
            compose.onNodeWithText("Learn from my activity").assertIsNotEnabled()
        }
    }

    @Test fun protectsAcknowledgesAndCorrectsFeedbackOnReadCommitment() =
        screen(InsightDestination(id = "i1"), dark = true) {
            click("Always remind me")
            capture("protection", dialog = true)
            compose.onNodeWithText("Protect deadline").performClick()
            ready { it.detail?.delivery?.protected == true }
            scroll("Critical")
            val deliveryPane = hasScrollAction() and hasAnyDescendant(hasText("Delivery"))
            compose.onNode(hasText("Critical") and hasAnyAncestor(deliveryPane)).performScrollTo().assertIsDisplayed()
            click("Acknowledge")
            ready { it.detail?.delivery?.acknowledged == true }
            click("Give feedback")
            compose.onNodeWithText("Bad timing").performClick()
            ready { it.detail?.delivery?.outcome == "bad_timing" }
            click("Delivery history (2)")
            scroll("Sent to your inbox.")
            compose.onNodeWithText("Sent to your inbox.").performScrollTo().assertIsDisplayed()
            capture("history")
            click("Your feedback · Bad timing")
            compose.onNodeWithText("Clear feedback").performClick()
            ready { it.detail?.delivery?.outcome == null }
            click("Remove protection")
            ready { it.detail?.delivery?.protected == false }
            assertEquals(
                listOf("protect", "acknowledge", "bad_timing", "clear_outcome", "unprotect"),
                fixture.actions.map { it.getString("action") },
            )
        }

    @Test fun catchUpSupportsTimedRemindersAndRefreshesTheWholeBatchAfterFeedback() =
        screen(InsightDestination()) {
            click("Since my last visit")
            ready { it.updates?.checkpoint == "batch-3" }
            click("Review evidence")
            ready { it.detail?.id == "i1" }
            click("Choose reminder time")
            listOf("At the deadline", "15 minutes before", "1 hour before", "9:00 AM on the day", "In 1 hour", "Custom date and time")
                .forEach { compose.onNodeWithText(it).assertExists() }
            compose.onNodeWithText("15 minutes before").performScrollTo().performClick()
            capture("catch-up-reminder", dialog = true)
            checkReminderPreview()
            click("Give feedback")
            compose.onNodeWithText("Bad timing").performClick()
            ready { it.updates?.checkpoint == "batch-4" }
            val update = requireNotNull(model.state.value.updates).items.single()
            assertEquals("bad_timing", update.delivery?.outcome)
            assertEquals(listOf("bad_timing"), fixture.actions.map { it.getString("action") })
        }

    private fun checkReminderPreview() {
        compose.onNodeWithText("Preview reminder").performClick()
        ready { it.preview != null }
        compose.onNodeWithText("Since my last visit · Personal").assertExists()
        compose.onNodeWithText(fixture.approval).assertExists()
        compose.onNodeWithText("Confirming starts a new chat for reminder approval.").assertExists()
        compose.onNodeWithText(fixture.parameters).assertDoesNotExist()
        capture("catch-up-preview", dialog = true)
        compose.onNodeWithText("Exact parameters (JSON)").performScrollTo().performClick()
        compose.onNodeWithText(fixture.parameters).performScrollTo().assertIsDisplayed()
        capture("catch-up-parameters", dialog = true)
        compose.onNodeWithText("Cancel").performClick()
        ready { it.preview == null && it.receipt == null }
    }

    @Test fun opensConsentedProjectFromAlert() {
        fixture.projectAlert = true
        screen(InsightDestination(id = "i1")) {
            assertEquals("p1", model.state.value.scope.projectId)
            assertEquals(
                "p1",
                model.state.value.detail
                    ?.projectId,
            )
            capture("project")
        }
    }

    private fun save(check: (InsightReliability) -> Boolean) {
        compose.onNodeWithText("Save changes").performClick()
        ready {
            it.settings
                ?.preferences
                ?.reliability
                ?.let(check) == true
        }
    }

    private fun toggle(label: String) {
        compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
    }

    private fun click(label: String) {
        scroll(label)
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun scroll(label: String) {
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(label))
    }

    private fun ready(check: (InsightsUiState) -> Boolean) {
        compose.waitUntil(15_000) { model.state.value.let { !it.busy && check(it) } }
        compose.waitForIdle()
    }

    private fun screen(
        destination: InsightDestination = InsightDestination(settings = true),
        dark: Boolean = false,
        test: () -> Unit,
    ) {
        MockWebServer().use { server ->
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme(darkTheme = dark, dynamicColor = false) {
                    Surface(Modifier.fillMaxSize()) { InsightsScreen(model, destination) { _, _ -> error("Unexpected chat") } }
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
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val target = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        File(compose.activity.cacheDir, "priority-$name.png").outputStream().use {
            assertTrue(target.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
