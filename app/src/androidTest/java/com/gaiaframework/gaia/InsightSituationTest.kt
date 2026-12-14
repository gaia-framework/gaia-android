package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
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

class InsightSituationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = InsightContinuityFixture()
    private val args = InstrumentationRegistry.getArguments()
    private lateinit var model: InsightsViewModel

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
        click(if (link.relationship == SituationRelationship.Available) "Link insight" else "Confirm link")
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

    private fun capture(name: String) {
        if (args.getString("gaiaInsightScreenshots") != "true") return
        compose.waitForIdle()
        File(compose.activity.cacheDir, "situations-$name.png").outputStream().use {
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
