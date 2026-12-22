package com.gaiaframework.gaia.feature.integrations.desk

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.ui.ApprovalPreview
import com.gaiaframework.gaia.core.ui.DeskReviews
import com.gaiaframework.gaia.core.ui.LocalDeskOpener
import com.gaiaframework.gaia.core.ui.canReviewSensitiveCalls
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeskVoiceShortcutTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun trackingReviewShowsTheExactMailAndTimeAndRejectsHiddenChanges() {
        val request =
            """{
                "provider":"microsoft","providerAccountId":"work","messageId":"ms-1","version":"v2",
                "expectedEmail":"sam@example.test","dueAt":"2030-04-12T12:00:00Z","timeZone":"Europe/London"
            }"""

        fun approval(redactions: String): PendingRunApproval {
            val payload =
                Json.parseToJsonElement(
                    """{
                        "toolName":"track_mail_reply","providerCallId":"track-1","summary":"Check for a reply",
                        "requestedPayloadPreview":$request,
                        "displayArguments":{"value":$request,"redactions":$redactions}
                    }""",
                )
            return PendingRunApproval("watch-1", "Desk", payload)
        }
        val value = mutableStateOf(approval("[]"))
        compose.setContent {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { ApprovalPreview(value.value) }
        }
        assertEquals(true, value.value.canReviewSensitiveCalls())
        for (line in listOf("Outlook · work", "sam@example.test", "2030-04-12T12:00:00Z", "Europe/London", "ms-1", "v2")) {
            compose.onNodeWithText(line, substring = true).performScrollTo().assertIsDisplayed()
        }
        compose.runOnIdle { value.value = approval("""["expectedEmail"]""") }
        compose.onNodeWithText("The action details are incomplete.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("sam@example.test").assertDoesNotExist()
        assertEquals(false, value.value.canReviewSensitiveCalls())
    }

    @Test
    fun onlyAPendingStructuredProposalTargetsASpecificReview() {
        val id = "f75f52cb-4c02-4840-ba16-0735776e4847"
        val valid =
            RunContent(
                "tool_invocation",
                functionName = "prepare_desk_item",
                status = "completed",
                displayResult = Json.parseToJsonElement("""{"value":{"status":"pending","reviewId":"$id"}}"""),
            )
        val content =
            mutableStateOf(
                listOf(
                    valid.copy(type = "text"),
                    valid.copy(status = "failed"),
                    valid.copy(functionName = "other"),
                    valid.copy(functionName = "prepare_desk_mail"),
                    valid.copy(
                        functionName = "prepare_desk_action",
                        displayResult = Json.parseToJsonElement("""{"value":{"status":"pending","deskReviewId":"$id","deskRevision":0}}"""),
                    ),
                    valid.copy(displayResult = Json.parseToJsonElement("""{"value":{"status":"pending","reviewId":"intent://send"}}""")),
                ),
            )
        val opened = mutableListOf<String?>()
        val open: (String?) -> Unit = { opened.add(it) }
        compose.setContent {
            CompositionLocalProvider(LocalDeskOpener provides open) {
                Column(Modifier.fillMaxSize()) { DeskReviews(content.value, voice = true) }
            }
        }
        val fallback = "Review drafts and files in Desk"
        val review = "Review in Desk"
        compose.onNodeWithText(review).assertDoesNotExist()
        compose.onNodeWithText(fallback).assertIsDisplayed().performClick()
        compose.runOnIdle { content.value = listOf(valid, valid) }
        compose.onNodeWithText(fallback).assertDoesNotExist()
        compose.onNodeWithText(review).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(null, id), opened) }
        val pending = Json.parseToJsonElement("""{"value":{"status":"pending","deskReviewId":"$id","deskRevision":2}}""")
        for (tool in listOf("prepare_desk_mail", "prepare_desk_action")) {
            compose.runOnIdle { content.value = listOf(valid.copy(functionName = tool, displayResult = pending)) }
            compose.onNodeWithText(review).assertIsDisplayed().performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf(null, id, id, id), opened)
            val complete = Json.parseToJsonElement("""{"value":{"status":"completed","deskReviewId":"$id","deskRevision":1}}""")
            content.value = listOf(valid.copy(functionName = "prepare_desk_action", displayResult = complete))
        }
        compose.onNodeWithText(review).assertDoesNotExist()
        compose.onNodeWithText("View result in Desk").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(null, id, id, id, id), opened) }
    }
}
