package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.feature.settings.SettingsAction
import com.gaiaframework.gaia.feature.settings.SettingsContent
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class SettingsNavigationHostTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var model: SettingsNavigationFixtureViewModel
    private lateinit var navigation: NavigationGuard
    private lateinit var stack: MutableList<NavKey>
    private var rootBacks = 0

    @Test fun rootBackDiscardDelegatesOnceWithoutReenteringTheGuard() {
        install()
        pressBack()
        compose.onNodeWithText("Save changes?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, rootBacks) }
        compose.onNodeWithText("Discard").performClick()
        compose.waitUntil(5_000) { rootBacks == 1 }
        compose.onNodeWithText("Save changes?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(GaiaRoute.Settings), stack) }
    }

    @Test fun rootBackSaveWaitsForPersistenceThenDelegatesOnce() {
        install()
        pressBack()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(0, rootBacks)
            model.completeSave()
        }
        compose.waitUntil(5_000) { rootBacks == 1 }
        compose.onNodeWithText("Save changes?").assertDoesNotExist()
    }

    @Test fun saveCompletedDuringRecreationAppliesDeepLinkToTheReplacementNavigator() {
        install()
        val destination = GaiaNavigationRequest.Destination(nativeDeepLinkRoute("chat/recreated", 42), replaceRoot = true)
        compose.runOnIdle { navigation.navigate(destination) }
        compose.onNodeWithText("Save").performClick()
        val originalModel = model
        val originalNavigator = navigation
        val originalStack = stack
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { originalModel.completeSave() }
        install()
        compose.waitUntil(5_000) { stack.lastOrNull() == destination.route }
        compose.runOnIdle {
            assertSame(originalModel, model)
            assertNotSame(originalNavigator, navigation)
            assertEquals(listOf(GaiaRoute.Settings), originalStack)
            assertEquals(listOf(destination.route), stack)
            assertNull(model.state.pendingNavigation)
        }
    }

    private fun pressBack() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun install() {
        compose.activityRule.scenario.onActivity { activity ->
            model = ViewModelProvider(activity)[SettingsNavigationFixtureViewModel::class.java]
            activity.onBackPressedDispatcher.addCallback(
                activity,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        rootBacks++
                    }
                },
            )
            activity.setContent {
                GaiaTheme {
                    val backStack = rememberNavBackStack(GaiaRoute.Settings)
                    GaiaNavigationHost(backStack, {}) { current ->
                        SideEffect {
                            navigation = current
                            stack = backStack
                        }
                        SettingsContent(model.state, model::onAction)
                    }
                }
            }
        }
        compose.waitForIdle()
    }
}

/** An in-memory form owner; real persistence and navigation state transitions are covered by SettingsViewModelTest. */
class SettingsNavigationFixtureViewModel : ViewModel() {
    var state by mutableStateOf(
        SettingsUiState(
            settings = AppSettings(instructions = "Retained draft"),
            savedSettings = AppSettings(),
            isLoading = false,
            modelCatalogLoading = false,
        ),
    )
        private set

    fun onAction(action: SettingsAction) {
        state = settingsFixtureAction(state, action)
    }

    fun completeSave() {
        state = state.copy(isSaving = false, savedSettings = state.settings, saveCompletion = state.saveCompletion + 1)
    }
}
