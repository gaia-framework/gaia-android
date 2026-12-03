package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.FeatureAction
import com.gaiaframework.gaia.core.ui.FeatureListScreen
import com.gaiaframework.gaia.core.ui.GaiaCatalogGrid
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.feature.shell.AdaptiveShell
import com.gaiaframework.gaia.feature.shell.TopLevelDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptivePresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun returningFromCatalogDetailRestoresTheBrowsingPosition() {
        val detail = mutableStateOf(false)
        compose.setContent {
            Box(Modifier.width(360.dp).height(260.dp)) {
                val showingDetail = detail.value
                GaiaCatalogGrid(showingDetail = showingDetail) {
                    if (showingDetail) {
                        item { Text("Catalog detail") }
                    } else {
                        items(60, key = { "entry-$it" }) { index ->
                            TextButton({ detail.value = true }, modifier = Modifier.height(72.dp)) { Text("Entry $index") }
                        }
                    }
                }
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        compose.onNodeWithText("Entry 40").assertIsDisplayed().performClick()
        compose.onNodeWithText("Catalog detail").assertIsDisplayed()
        compose.runOnIdle { detail.value = false }
        compose.onNodeWithText("Entry 40").assertIsDisplayed()
    }

    @Test
    fun hubCardsShareARowOnTabletsAndStackOnPhones() {
        val width = mutableStateOf(900.dp)
        val actions =
            listOf(
                FeatureAction("First", "First destination", "first"),
                FeatureAction("Second", "Second destination", "second"),
            )
        compose.setContent {
            Box(Modifier.requiredWidth(width.value)) {
                FeatureListScreen("Create", actions, {})
            }
        }

        val first = compose.onNodeWithText("First")
        val second = compose.onNodeWithText("Second")
        val wideFirst = first.getUnclippedBoundsInRoot()
        val wideSecond = second.getUnclippedBoundsInRoot()
        assertEquals(wideFirst.top, wideSecond.top)
        assertTrue(wideSecond.left > wideFirst.left)

        compose.runOnIdle { width.value = 360.dp }
        val narrowFirst = first.getUnclippedBoundsInRoot()
        val narrowSecond = second.getUnclippedBoundsInRoot()
        assertEquals(narrowFirst.left, narrowSecond.left)
        assertTrue(narrowSecond.top > narrowFirst.top)
    }

    @Test
    fun largeTextKeepsLastNavigationActionReachableOnNarrowScreen() {
        var selected = ""
        val actions = (1..8).map { FeatureAction("Connection $it", "Manage this connection and its preferences", "route/$it") }
        compose.setContent {
            LargeTextTheme {
                Box(Modifier.width(320.dp)) {
                    FeatureListScreen("More", actions, { selected = it.route })
                }
            }
        }

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Connection 8"))
        compose.onNodeWithText("Connection 8").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("route/8", selected) }
    }

    @Test
    fun largeTextNavigationRetainsFullSelectedLabelAndEveryDestination() {
        var selected = TopLevelDestination.HOME
        compose.setContent {
            LargeTextTheme {
                var current by remember { mutableStateOf(TopLevelDestination.HOME) }
                AdaptiveShell(current = current, onDestination = {
                    current = it
                    selected = it
                }) { }
            }
        }

        val destinations =
            listOf(
                TopLevelDestination.CHATS,
                TopLevelDestination.VOICE,
                TopLevelDestination.CREATE,
                TopLevelDestination.MORE,
                TopLevelDestination.HOME,
            )
        destinations.forEach { destination ->
            val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(destination.labelResource)
            compose.onNodeWithText(label).assertIsDisplayed().performClick()
            compose.onNodeWithText(label).assertIsDisplayed()
            compose.runOnIdle { assertEquals(destination, selected) }
        }
    }

    @Test
    fun largeTextDialogAllowsEditingLastFieldAndKeepsConfirmationReachable() {
        var edited = ""
        var confirmed = false
        compose.setContent {
            LargeTextTheme {
                var value by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Connection preferences") },
                    text = {
                        GaiaDialogContent {
                            repeat(7) { Text("A longer description of this preference and how it affects your account.") }
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    edited = it
                                },
                                label = { Text("Last field") },
                            )
                        }
                    },
                    confirmButton = { TextButton(onClick = { confirmed = true }) { Text("Save") } },
                )
            }
        }

        compose
            .onNodeWithText("Last field")
            .performScrollTo()
            .assertIsDisplayed()
            .performTextInput("Updated")
        compose.onNodeWithText("Updated").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals("Updated", edited)
            assertTrue(confirmed)
        }
    }
}

@Composable
private fun LargeTextTheme(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
        GaiaTheme(dynamicColor = false, content = content)
    }
}
