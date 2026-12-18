package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.activity.NetworkActivityRepository
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.model.activity.AdviceSource
import com.gaiaframework.gaia.core.model.insights.Assumption
import com.gaiaframework.gaia.core.model.insights.FitStatus
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** Disposable loopback owner. The Android test never receives a server credential. */
class ContextualPlanningAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private val personal = InsightScope()

    @Test fun chatPolicyIsIndependentAndFreshWins() =
        runBlocking {
            assumeTrue(args.getString("gaiaContextFixture") == "true")
            val api = localServer()
            val chats = NetworkConversationRepository(api.create(GaiaApi::class.java), api.create(AssistantApi::class.java))
            assertTrue(chats.chatDefaults().workUpdatesSupported)
            val request = NewConversation("Android quiet check", "openai/gpt-5.4-mini", fresh = false, workUpdates = WorkUpdates.OnRequest)
            val chat = chats.create(request)
            try {
                assertEquals(WorkUpdates.OnRequest, chat.workUpdates)
                assertEquals(false, chat.fresh)
                chats.updateFresh(chat.id, true)
                assertEquals(true, chats.conversation(chat.id).fresh)
                chats.updateFresh(chat.id, false)
                chats.updateWorkUpdates(chat.id, WorkUpdates.Inherit)
                assertEquals(WorkUpdates.Inherit, chats.conversation(chat.id).workUpdates)
            } finally {
                chats.delete(chat.id)
            }
        }

    @Test fun seededPlanningUsesOneSnapshotAndLeavesTheDraftAlone() =
        runBlocking {
            assumeTrue(args.getString("gaiaContextFixture") == "true")
            val api = localServer()
            val insights = NetworkInsightRepository(api.create(InsightApi::class.java))
            val activity = NetworkActivityRepository(api.create(ActivityApi::class.java))
            val before = insights.continuity(personal)
            assertTrue(before.contextualPlanning)
            val first = before.goals.single { it.title == "Android release" }
            val other = before.goals.first { it.id != first.id }
            val start = Instant.now().plusSeconds(3600)
            val next = insights.evaluate(personal, before.revision, PlanningQuery.Available(20)) as PlanningReview.Next
            assertEquals(FitStatus.Recommended, next.status)
            assertEquals(12, next.recommendation?.estimatedMinutes)
            val changes =
                listOf(
                    Assumption.Target(start),
                    Assumption.Delay(start),
                    Assumption.Busy(start, start.plusSeconds(3600)),
                    Assumption.Effort(1, 42),
                    Assumption.Prioritize(other.id),
                )
            for (change in changes) {
                val query = PlanningQuery.Compare(first.id, change)
                val result = insights.evaluate(personal, before.revision, query) as PlanningReview.Comparison
                assertTrue(result.assumption.isNotBlank())
            }
            // This fixture has two independent goals. Never assume an untracked dependency exists.
            val untracked = PlanningQuery.Compare(first.id, Assumption.Dependency(start))
            val failure = runCatching { insights.evaluate(personal, before.revision, untracked) }.exceptionOrNull()
            assertEquals(InsightIssue.Rejected, (failure as? InsightFailure)?.issue)

            val after = insights.continuity(personal)
            assertEquals(before.goals, after.goals)
            assertEquals(before.revision, after.revision)
            val snapshot = activity.briefing(personal)
            assertTrue(snapshot.contextualAdvice)
            activity.advice(snapshot, AdviceSource.Draft(listOf("pr example/mobile#42")))
            val unchanged = activity.briefing(personal)
            assertEquals(snapshot.plan, unchanged.plan)
            assertEquals(snapshot.revision, unchanged.revision)
        }

    @Test fun liveTimeWindowIsShownWithReasonAndEstimate() {
        assumeTrue(args.getString("gaiaContextFixture") == "true")
        val api = localServer()
        val model = insightModel(api.baseUrl().toString())
        compose.setContent {
            GaiaTheme {
                Surface(
                    Modifier.fillMaxSize(),
                ) { InsightsScreen(model, InsightDestination()) { _, _ -> error("Unexpected chat") } }
            }
        }
        compose.waitUntil(20_000) { model.state.value.settings != null && !model.state.value.busy }
        click("Goals & learning")
        compose.waitUntil(20_000) {
            model.state.value.continuity
                ?.contextualPlanning == true &&
                !model.state.value.busy
        }
        click("What can I get done?")
        compose.onNodeWithText("15 min").performClick()
        compose.onNodeWithText("Find a next step").performScrollTo().performClick()
        compose.waitUntil(20_000) { model.state.value.planningReview != null }
        compose.onNodeWithText("Recommended next step").assertExists()
        val result = model.state.value.planningReview as PlanningReview.Next
        assertEquals(12, result.recommendation?.estimatedMinutes)
        compose.onNodeWithText(requireNotNull(result.recommendation).reason).assertExists()
        if (args.getString("gaiaInsightScreenshots") == "true" && android.os.Build.VERSION.SDK_INT >= 28) {
            compose.activity.cacheDir.resolve("context-next.png").outputStream().use {
                assertTrue(
                    compose
                        .onNode(isDialog())
                        .captureToImage()
                        .asAndroidBitmap()
                        .compress(Bitmap.CompressFormat.PNG, 100, it),
                )
            }
        }
    }

    private fun click(label: String) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performScrollTo().performClick()
    }
}
