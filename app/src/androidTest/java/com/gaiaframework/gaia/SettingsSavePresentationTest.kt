package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationStatus
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.feature.settings.SettingsAction
import com.gaiaframework.gaia.feature.settings.SettingsContent
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsSavePresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightSettingsGuardDraftAndAwaitSuccessfulSave() = journey(false, 1f)

    @Test fun darkLargeTextSettingsKeepSaveReachable() = journey(true, 2f)

    @Test fun streamingPreferenceCanBeDiscardedOrSaved() {
        var state by mutableStateOf(SettingsUiState(isLoading = false, modelCatalogLoading = false))
        compose.setContent {
            GaiaTheme {
                SettingsContent(state, { action ->
                    state =
                        when (action) {
                            SettingsAction.Save -> state.copy(savedSettings = state.settings)
                            else -> settingsFixtureAction(state, action)
                        }
                })
            }
        }
        compose.onNodeWithContentDescription("Stream model responses").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(false, state.settings.providerStreamingEnabled)
            assertEquals(true, state.savedSettings.providerStreamingEnabled)
            state = settingsFixtureAction(state, SettingsAction.Discard)
        }
        compose.onNodeWithContentDescription("Stream model responses").performClick()
        compose.onNodeWithTag("settings-save").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(false, state.savedSettings.providerStreamingEnabled)
            assertEquals(false, state.hasUnsavedChanges)
        }
    }

    @Test fun unchangedSettingsOfferSaveWhenPushSynchronizationNeedsRetry() {
        val actions = mutableListOf<SettingsAction>()
        val state = SettingsUiState(isLoading = false, pushRegistration = PushRegistrationState(PushRegistrationStatus.ERROR))
        compose.setContent { GaiaTheme { SettingsContent(state, actions::add) } }
        compose.onNodeWithTag("settings-save").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(SettingsAction.Save), actions) }
    }

    private fun journey(
        dark: Boolean,
        fontScale: Float,
    ) {
        var state by mutableStateOf(SettingsUiState(isLoading = false, modelCatalogLoading = false))
        var navigations = 0
        val guard = NavigationGuard { navigations++ }
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalNavigationGuard provides guard,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
                    SettingsContent(state, { action ->
                        state = settingsFixtureAction(state, action)
                    })
                }
            }
        }
        compose.onNodeWithTag("settings-save").assertIsDisplayed().assertIsNotEnabled()
        edit()
        compose.onNodeWithTag("settings-save").assertIsDisplayed()
        compose.runOnIdle { guard.back() }
        compose.onNodeWithText("Save changes?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(0, navigations)
            assertTrue(state.hasUnsavedChanges)
            guard.back()
        }
        compose.onNodeWithText("Discard").performClick()
        compose.runOnIdle {
            assertEquals(1, navigations)
            assertEquals(state.savedSettings, state.settings)
        }
        edit()
        compose.runOnIdle { guard.back() }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(1, navigations)
            state = state.copy(isSaving = false, saveError = "Save failed", saveCompletion = state.saveCompletion + 1)
        }
        compose.onNode(hasText("Save failed") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            state =
                state.copy(
                    isSaving = false,
                    savedSettings = state.settings,
                    saveCompletion = state.saveCompletion + 1,
                )
        }
        compose.waitUntil(5_000) { navigations == 2 }
    }

    private fun edit() {
        compose.onNodeWithText("Default instructions").performScrollTo().performTextReplacement("Retained instructions")
    }
}

internal fun settingsFixtureAction(
    state: SettingsUiState,
    action: SettingsAction,
): SettingsUiState =
    when (action) {
        is SettingsAction.Edit -> state.copy(settings = action.settings)
        SettingsAction.Save -> state.copy(isSaving = true, saveError = null)
        SettingsAction.SaveAndLeave -> state.copy(isSaving = true, saveError = null, awaitingSaveCompletion = state.saveCompletion)
        SettingsAction.Discard -> state.copy(settings = state.savedSettings, pendingNavigation = null, awaitingSaveCompletion = null)
        is SettingsAction.LeaveRequested ->
            state.copy(
                pendingNavigation = action.request,
                awaitingSaveCompletion = if (state.isSaving) state.saveCompletion else null,
            )
        SettingsAction.CancelLeaving -> state.copy(pendingNavigation = null, awaitingSaveCompletion = null)
        else -> state
    }
