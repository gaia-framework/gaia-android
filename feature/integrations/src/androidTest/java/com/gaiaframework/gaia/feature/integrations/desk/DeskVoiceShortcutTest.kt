package com.gaiaframework.gaia.feature.integrations.desk

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.ui.DeskReviews
import com.gaiaframework.gaia.core.ui.LocalDeskOpener
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeskVoiceShortcutTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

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
    }
}
