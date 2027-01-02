package com.gaiaframework.gaia.feature.code

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecoveryUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val writes = mutableListOf<JSONObject>()
    private val permissions = """{"version":1,"enabled":true,"canReview":true,"projects":true,"archive":true,
        "failureRecovery":true,"actions":["rerun"],"targets":[{"id":"pc","name":"Calendar","host":"Lab","branch":"main"}]}"""
    private val task = """{"id":"demo","title":"Check defaults","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
        "state":"failed","version":4,"updatedAt":"now","targetId":"pc","attentionReason":"failure",
        "failure":{"id":"one","phase":"verification","outcome":"incomplete","retryCheck":true,"revision":"r"},
        "review":{"revision":"r","diff":"+Monday"}}"""
    private val projects = """{"version":7,"projects":[],"items":[]}"""

    private fun client() =
        CodeClient { path, body ->
            if (body != null) writes += JSONObject(body)
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions)
                "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                "code/sessions/demo" -> CodeReply(200, task)
                "code/projects" -> {
                    val acknowledgment = """{"sessionId":"demo","pinned":false,"acknowledgedFailureId":"one"}"""
                    val items = if (body != null && JSONObject(body).getBoolean("acknowledged")) acknowledgment else ""
                    CodeReply(200, projects.replace("[]}", "[$items]}"))
                }
                else -> error(path)
            }
        }

    private fun tap(text: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        compose
            .onNodeWithText(text)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
    }

    @Test
    fun continueOnlyFocusesAndAcknowledgmentOnlyClearsOneAlert() {
        val model = CodeViewModel(client())
        compose.setContent { GaiaTheme(darkTheme = false) { GaiaPageTheme { CodeScreen(model) } } }
        tap("Needs attention · 1")
        tap("Check defaults")
        tap("View changes")
        compose.onNodeWithText("Changes").assertIsDisplayed()
        tap("Continue")
        compose.onNode(hasSetTextAction()).assertIsFocused()
        assertTrue(
            model.state.value.draft
                .isEmpty(),
        )
        assertTrue(writes.isEmpty())
        tap("Acknowledge failure")
        compose.waitForIdle()
        val overview = TaskOverview(model.state.value)
        assertEquals(0, overview.count(TaskStatus.ATTENTION))
        assertEquals(1, overview.count(TaskStatus.ALL))
        assertEquals(
            "failed",
            model.state.value.detail
                ?.state,
        )
        tap("Undo acknowledgment")
        compose.waitForIdle()
        assertEquals(1, TaskOverview(model.state.value).count(TaskStatus.ATTENTION))
        assertEquals(listOf(true, false), writes.map { it.getBoolean("acknowledged") })
        assertTrue(writes.all { it.getString("failureId") == "one" && it.getString("action") == "acknowledgeFailure" })
    }
}
