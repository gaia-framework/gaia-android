package com.gaiaframework.gaia.feature.integrations

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class McpRotationTest {
    @get:Rule
    val compose = createAndroidComposeRule<McpRotationTestActivity>()

    @Test
    fun rotateNewDraftAndSaveUsingRetainedToken() {
        verifyRotation(edit = false)
    }

    @Test
    fun rotateEditedDraftAndSaveUsingRetainedToken() {
        verifyRotation(edit = true)
    }

    private fun verifyRotation(edit: Boolean) {
        val original = compose.activity
        val model = original.model
        val token = UUID.randomUUID().toString()
        click(if (edit) "Edit" else "Add remote server")
        if (!edit) {
            click("https://example.org")
            click("https://learn.microsoft.com")
            fill("Endpoint path", "/api/rotation")
        }
        fill("Connection name", "Rotation draft")
        fill("Tool names, separated by commas", "find, read")
        fill("Bearer token (optional)", token)

        val landscape = original.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation =
                if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val expected = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.waitUntil(15_000) {
            original.isDestroyed && compose.activity !== original && compose.activity.resources.configuration.orientation == expected
        }
        assertSame(model, compose.activity.model)
        val snapshot = checkNotNull(original.savedBytes)
        assertTrue(snapshot.containsText("rotation-state-control", Charsets.UTF_16LE))
        assertFalse(snapshot.containsText(token, Charsets.UTF_16LE))
        assertFalse(snapshot.containsText(token, Charsets.UTF_8))

        if (edit) compose.onNodeWithText("Edit remote server").assertExists()
        compose.onNodeWithText("Rotation draft").assertExists()
        compose.onNodeWithText("find, read").assertExists()
        if (!edit) {
            compose.onNodeWithText("/api/rotation").assertExists()
            compose.onNodeWithText("https://learn.microsoft.com").assertExists()
        }
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitForIdle()
        val submitted = checkNotNull(original.repository.saved)
        assertEquals("Rotation draft", submitted.label)
        assertEquals(if (edit) "https://learn.microsoft.com/api/mcp" else "https://learn.microsoft.com/api/rotation", submitted.url)
        assertEquals(listOf("find", "read"), submitted.tools)
        assertTrue("The submitted credential must match the in-memory draft", token == submitted.token)
        assertNull(compose.activity.model.state.value.draft)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Add remote server"))
        click("Add remote server")
        assertTrue(
            compose.activity.model.state.value.draft
                ?.token
                .isNullOrEmpty(),
        )
        click("Cancel")
        assertNull(compose.activity.model.state.value.draft)
    }

    private fun fill(
        label: String,
        value: String,
    ) {
        compose.onNodeWithText(label).performScrollTo().performTextReplacement(value)
    }

    private fun click(label: String) {
        compose.onNodeWithText(label).performClick()
    }

    private fun ByteArray.containsText(
        text: String,
        charset: java.nio.charset.Charset,
    ): Boolean = toString(Charsets.ISO_8859_1).contains(text.toByteArray(charset).toString(Charsets.ISO_8859_1))
}
