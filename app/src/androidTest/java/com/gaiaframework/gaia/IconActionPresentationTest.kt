package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaFilledIconButton
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IconActionPresentationTest {
    @get:Rule
    val compose = createComposeRule()

    private val icon = ImageVector.Builder("Test action", 24.dp, 24.dp, 24f, 24f).build()

    @Test
    fun viewerActionsHonorOppositeParentEdges() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    GaiaFilledIconButton("Fit image", icon, {}, Modifier.align(Alignment.TopStart))
                    GaiaFilledIconButton("Close image", icon, {}, Modifier.align(Alignment.TopEnd))
                }
            }
        }
        val fit = compose.onNodeWithContentDescription("Fit image").fetchSemanticsNode().boundsInRoot
        val close = compose.onNodeWithContentDescription("Close image").fetchSemanticsNode().boundsInRoot
        assertTrue("Viewer controls must not overlap", fit.right < close.left)
    }

    @Test
    fun lightThemePlaybackActionRetainsLabelAndFullTouchTarget() = playbackAction(darkTheme = false)

    @Test
    fun darkThemePlaybackActionRetainsLabelAndFullTouchTarget() = playbackAction(darkTheme = true)

    private fun playbackAction(darkTheme: Boolean) {
        var actions = 0
        compose.setContent {
            GaiaTheme(darkTheme = darkTheme, dynamicColor = false) {
                var playing by remember { mutableStateOf(false) }
                Row {
                    GaiaIconButton(if (playing) "Stop speech" else "Speak message", icon, {
                        actions++
                        playing = !playing
                    })
                    GaiaIconButton("Unavailable recording", icon, { actions++ }, enabled = false)
                }
            }
        }

        compose
            .onNodeWithContentDescription("Speak message")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithContentDescription("Stop speech").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Speak message").assertIsDisplayed()
        compose.onNodeWithContentDescription("Unavailable recording").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(2, actions) }
    }

    @Test
    fun longPressExplainsAnIconWithoutStartingPlayback() {
        var actions = 0
        compose.setContent {
            MaterialTheme {
                GaiaIconButton("Play original audio", icon, { actions++ })
            }
        }

        compose.onNodeWithContentDescription("Play original audio").performTouchInput { longClick() }
        compose.onNodeWithText("Play original audio").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, actions) }
    }
}
