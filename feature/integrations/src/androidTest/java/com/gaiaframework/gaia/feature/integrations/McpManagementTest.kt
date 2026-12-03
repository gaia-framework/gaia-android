package com.gaiaframework.gaia.feature.integrations

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalComposeUiApi::class)
class McpManagementTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val repository = McpFixtureRepository()

    private fun open() {
        val model = McpViewModel(repository)
        compose.setContent { McpScreen(onBack = {}, viewModel = model) }
        compose.onNodeWithText("Connect account").assertIsDisplayed()
    }

    @Test
    fun failedReloadAfterDeletionRequiresRefresh() {
        open()
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.onNodeWithText("Couldn’t update MCP connections.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Refresh").performClick()
        compose.onNodeWithText("No remote servers connected.").assertExists()
    }

    @Test
    fun unavailableBrowserExplainsHowToRetry() {
        open()
        compose.onNodeWithText("Connect account").performClick()
        compose.onNodeWithText("Couldn’t open provider consent.", substring = true).assertExists()
        compose.onNodeWithText("Connect account").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(2, repository.launches)
    }

    @Test
    fun tokenFieldRequestsPasswordKeyboard() {
        val inputType = AtomicInteger()
        val model = McpViewModel(repository)
        compose.setContent {
            InterceptPlatformTextInput(interceptor = { request, next ->
                next.startInputMethod(
                    PlatformTextInputMethodRequest { info: EditorInfo ->
                        request.createInputConnection(info).also { inputType.set(info.inputType) }
                    },
                )
            }) { McpScreen(onBack = {}, viewModel = model) }
        }
        compose.onNodeWithText("Add remote server").performScrollTo().performClick()
        compose.onNodeWithText("Bearer token (optional)").performScrollTo().performClick()
        compose.waitUntil { inputType.get() and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_PASSWORD }
        assertEquals(0, inputType.get() and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
    }
}
