package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.feature.settings.ModelSettings
import com.gaiaframework.gaia.feature.settings.SettingsAction
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ModelSettingsPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightModelAndEffortChoicesRememberEachModel() = choices(false, 1f)

    @Test fun darkLargeTextChoicesRemainReachable() = choices(true, 2f)

    @Test fun failedDiscoveryKeepsSavedModelAndOffersRetry() {
        val actions = mutableListOf<SettingsAction>()
        compose.setContent {
            GaiaTheme {
                ModelSettings(SettingsUiState(settings = AppSettings(model = "saved-model"), modelCatalogLoading = false), actions::add)
            }
        }
        compose.onNodeWithText("saved-model").assertIsDisplayed()
        compose.onNodeWithTag("choice-picker-Default model").assertIsNotEnabled()
        compose.onNodeWithTag("choice-picker-Reasoning effort").assertDoesNotExist()
        compose.onNodeWithText("Retry models").performClick()
        compose.runOnIdle { assertEquals(listOf(SettingsAction.ReloadModelCatalog), actions) }
    }

    private fun choices(
        dark: Boolean,
        fontScale: Float,
    ) {
        var settings by mutableStateOf(AppSettings(model = "reasoner"))
        val catalog =
            ImageCatalog(
                chatModels =
                    listOf(
                        CatalogModel("reasoner", "Reasoner", "llm", supportedReasoningEfforts = listOf("low", "high")),
                        CatalogModel("other", "Other reasoner", "llm", supportedReasoningEfforts = listOf("minimal", "medium")),
                        CatalogModel("plain", "Plain chat", "llm"),
                    ),
            )
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.size(320.dp, 560.dp).verticalScroll(rememberScrollState())) {
                        ModelSettings(SettingsUiState(settings = settings, imageCatalog = catalog, modelCatalogLoading = false)) { action ->
                            if (action is SettingsAction.Edit) settings = action.settings
                        }
                    }
                }
            }
        }
        choose("Reasoning effort", "high")
        choose("Default model", "other")
        choose("Reasoning effort", "medium")
        choose("Default model", "plain")
        compose.onNodeWithTag("choice-picker-Reasoning effort").assertDoesNotExist()
        choose("Default model", "reasoner")
        compose.onNodeWithTag("choice-picker-Reasoning effort").performScrollTo()
        compose.onNodeWithText("High").assertIsDisplayed()
        choose("Reasoning effort", "")
        compose.runOnIdle {
            assertEquals(mapOf("other" to "medium"), settings.reasoningEffortsByModel)
            assertEquals("reasoner", settings.model)
        }
    }

    private fun choose(
        label: String,
        id: String,
    ) {
        compose
            .onNodeWithTag("choice-picker-$label")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("choice-dialog-$label")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("choice-list-$label").performScrollToNode(hasTestTag("choice-$id"))
        compose.onNodeWithTag("choice-$id").assertIsDisplayed().performClick()
    }
}
