package com.gaiaframework.gaia.feature.chats

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ChatDefaults
import com.gaiaframework.gaia.core.model.ChatDraft
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

class ChatWorkUpdatesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun accountFreshTakesPrecedenceAndPreservesAQuietDraft() {
        val state = MutableStateFlow(ChatsUiState(chatDefaults = ChatDefaults(true, true)))
        compose.setContent {
            GaiaTheme {
                ChatConfigurationDialog(state.collectAsState().value, {}) {
                    state.value = ChatActionReducer.reduce(state.value, it, ChatDraft(null, "")).state
                }
            }
        }
        val quiet = compose.onNodeWithText("Only when I ask")
        quiet.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Your account defaults to Fresh.", substring = true).performScrollTo().assertExists()
        capture("fresh")
        compose.onNodeWithText("Use memory").performScrollTo().performClick()
        quiet
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("GAIA will wait for you to bring up your work.", substring = true).performScrollTo().assertExists()
        capture("quiet")
        compose.onNodeWithText("Fresh chat").performScrollTo().performClick()
        quiet.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Use memory").performScrollTo().performClick()
        quiet.performScrollTo().assertIsSelected()
        compose.runOnIdle { state.value = ChatsUiState(chatDefaults = ChatDefaults(false, false)) }
        quiet.assertDoesNotExist()
    }

    private fun capture(name: String) {
        if (Build.VERSION.SDK_INT < 28 || InstrumentationRegistry.getArguments().getString("gaiaChatScreenshots") != "true") return
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        cache.resolve("chat-$name.png").outputStream().use {
            check(
                compose
                    .onNode(isDialog())
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it),
            )
        }
    }
}
