package com.gaiaframework.gaia

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey
import com.gaiaframework.gaia.feature.account.ApiKeysAction
import com.gaiaframework.gaia.feature.account.ApiKeysContent
import com.gaiaframework.gaia.feature.account.ApiKeysUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ApiKeysPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val key = PersonalApiKey("fixture", "Fixture key", "2026-10-17T12:00:00Z")

    @Test fun lightKeyCreationIsExplicitAndTheSecretIsDismissedOnce() = create(false, 1f)

    @Test fun darkLargeKeyCreationIsExplicitAndTheSecretIsDismissedOnce() = create(true, 2f)

    @Test fun lightRevocationRequiresConfirmationAndDisablesWhilePending() = revoke(false, 1f)

    @Test fun darkLargeRevocationRequiresConfirmationAndDisablesWhilePending() = revoke(true, 2f)

    private fun create(
        dark: Boolean,
        scale: Float,
    ) {
        var state by mutableStateOf(ApiKeysUiState(keys = listOf(key), loading = false))
        val actions = mutableListOf<ApiKeysAction>()
        val handle: (ApiKeysAction) -> Unit = { action ->
            actions += action
            state =
                when (action) {
                    ApiKeysAction.New -> state.copy(creating = true)
                    is ApiKeysAction.Name -> state.copy(name = action.value)
                    ApiKeysAction.Create -> state.copy(busy = true)
                    ApiKeysAction.HideSecret -> state.copy(secret = null)
                    else -> state
                }
        }
        compose.setContent { ParityTestSurface(dark, scale) { ApiKeysContent(state, handle) } }
        compose.onNodeWithText("Create key").performClick()
        compose.onNodeWithText("Name").performTextReplacement("Owned test key")
        closeSoftKeyboard()
        val create = compose.onNode(hasAnyAncestor(isDialog()) and hasText("Create key") and hasClickAction())
        create.performClick().assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(creating = false, busy = false, secret = ApiKeySecret("fixture-one-time-value")) }
        compose.onNodeWithText("fixture-one-time-value").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("fixture-one-time-value").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, actions.count { it == ApiKeysAction.Create })
            assertTrue(ApiKeysAction.HideSecret in actions)
        }
    }

    private fun revoke(
        dark: Boolean,
        scale: Float,
    ) {
        var state by mutableStateOf(ApiKeysUiState(keys = listOf(key), loading = false))
        var revocations = 0
        compose.setContent {
            ParityTestSurface(dark, scale) {
                ApiKeysContent(state) { action ->
                    when (action) {
                        is ApiKeysAction.RequestRevoke -> state = state.copy(revokeCandidate = action.key)
                        ApiKeysAction.Revoke -> {
                            revocations++
                            state = state.copy(busy = true)
                        }
                        else -> Unit
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Revoke key").performClick()
        compose.runOnIdle { assertEquals(0, revocations) }
        compose.onNode(hasAnyAncestor(isDialog()) and hasText("Revoke key") and hasClickAction()).performClick().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, revocations) }
    }
}
