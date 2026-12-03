package com.gaiaframework.gaia

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AccountIdentity
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.model.DuplicateAccountSummary
import com.gaiaframework.gaia.feature.account.AccountRemovalDialog
import com.gaiaframework.gaia.feature.account.AccountRemovalState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AccountRemovalPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightScheduledDeletionRequiresExactConfirmation() = journey(AccountRemovalMode.SCHEDULED, false, 1f)

    @Test fun darkLargeTextDuplicateExplainsPermanentDeletion() = journey(AccountRemovalMode.DUPLICATE, true, 2f)

    @Test fun ownerRestrictionShowsExplanationWithoutVerificationOrConfirmation() {
        val profile = AccountProfile("owner", "owner@example.invalid", null, emptyList(), role = "owner")
        val state =
            AccountRemovalState(
                mode = AccountRemovalMode.DUPLICATE,
                profile = profile,
                blockedReason = "Owner accounts cannot be deleted or removed as duplicates.",
            )
        compose.setContent {
            GaiaTheme {
                AccountRemovalDialog(
                    state,
                    onDismiss = {},
                    onSubmit = { _, _ -> error("Must not submit") },
                    onRetry = {},
                    onVerify = { _, _ -> error("Must not verify") },
                )
            }
        }
        compose.onNodeWithText(requireNotNull(state.blockedReason)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Confirmation").assertDoesNotExist()
        compose.onNodeWithText("Delete permanently").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsEnabled()
    }

    @Test fun passwordAccountShowsPasswordInsteadOfFederatedVerification() {
        val profile =
            AccountProfile(
                "fixture",
                "fixture@example.invalid",
                null,
                listOf(
                    AccountIdentity("email", "email", "fixture@example.invalid", null, true),
                    AccountIdentity("google", "google", null, null, true),
                    AccountIdentity("microsoft", "msentra", null, null, true),
                ),
            )
        compose.setContent {
            GaiaTheme {
                AccountRemovalDialog(
                    AccountRemovalState(mode = AccountRemovalMode.SCHEDULED, profile = profile),
                    onDismiss = {},
                    onSubmit = { _, _ -> },
                    onRetry = {},
                    onVerify = { _, _ -> error("Must not start federated verification") },
                )
            }
        }
        compose.onNodeWithText("Current GAIA password").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Verify with Google").assertDoesNotExist()
        compose.onNodeWithText("Verify with Microsoft").assertDoesNotExist()
    }

    private fun journey(
        mode: AccountRemovalMode,
        dark: Boolean,
        fontScale: Float,
    ) {
        var submissions = 0
        var cancellations = 0
        val profile =
            AccountProfile(
                "fixture",
                "fixture@example.invalid",
                null,
                listOf(AccountIdentity("email", "email", "fixture@example.invalid", null, true)),
            )
        val state = AccountRemovalState(mode = mode, profile = profile, summary = DuplicateAccountSummary(2, 1, 0, 0))
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    AccountRemovalDialog(
                        state,
                        onDismiss = { cancellations++ },
                        onRetry = {},
                        onVerify = { _, _ -> },
                        onSubmit = { confirmation, password ->
                            assertEquals(mode.confirmation, confirmation)
                            assertEquals("fixture password", password)
                            submissions++
                        },
                    )
                }
            }
        }
        val action = if (mode == AccountRemovalMode.SCHEDULED) "Schedule deletion" else "Delete permanently"
        compose.onNodeWithText(action).assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Current GAIA password").performScrollTo().performTextReplacement("fixture password")
        compose.onNodeWithText("Confirmation").performScrollTo().performTextReplacement("DELETE")
        compose.onNodeWithText(action).assertIsNotEnabled()
        compose.onNodeWithText("Confirmation").performTextReplacement(mode.confirmation)
        compose.onNodeWithText(action).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, submissions) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(1, cancellations) }
    }
}
