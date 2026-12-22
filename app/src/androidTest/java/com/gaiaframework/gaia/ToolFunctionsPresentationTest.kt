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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.feature.settings.NativeToolSettings
import com.gaiaframework.gaia.feature.settings.SettingsAction
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard as closePickerSoftKeyboard

class ToolFunctionsPresentationTest {
    val compose = createComposeRule()
    private var dialogWindowState = "not observed"

    @get:Rule val rules: RuleChain = RuleChain.outerRule(DockedKeyboardRule()).around(compose)

    @Test fun lightPickerGroupsSearchesAndKeepsDraftUntilHostSave() = selectionJourney(false, 1f)

    @Test fun darkLargeTextPickerKeepsControlsAndFunctionsReachable() = selectionJourney(true, 2f)

    @Test fun savingDisablesTheEntryAndBothAvailableAndUnavailableSelections() {
        var state by mutableStateOf(
            SettingsUiState(settings = AppSettings(selectedToolFunctions = listOf("retired")), imageCatalog = catalog()),
        )
        val actions = mutableListOf<SettingsAction>()
        compose.setContent { GaiaTheme { NativeToolSettings(state, actions::add) } }
        openPicker(1)
        scrollTo("tool-group-Calculator").performClick()
        compose.runOnIdle { state = state.copy(isSaving = true) }
        scrollTo("tool-function-calculate").assertIsNotEnabled()
        scrollTo("tool-function-retired").assertIsNotEnabled()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Choose functions (1 selected)").assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(actions.isEmpty())
            state = state.copy(isSaving = false)
        }
        compose.onNodeWithText("Choose functions (1 selected)").assertIsEnabled()
    }

    @Test fun searchKeepsFocusWhenTheSoftwareKeyboardResizesThePicker() {
        compose.setContent {
            GaiaTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    NativeToolSettings(SettingsUiState(imageCatalog = catalog()), {})
                }
            }
        }
        openPicker(0)
        closeSoftKeyboard()
        val picker = compose.onNodeWithTag("tool-function-picker")
        val fullHeight = picker.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        compose.onNodeWithTag("tool-function-search").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { picker.getUnclippedBoundsInRoot().let { it.bottom - it.top } < fullHeight }
        compose.onNodeWithTag("tool-function-search").assertIsFocused().performTextInput("retained")
        compose.onNodeWithTag("tool-function-search").assertTextContains("retained")
        closeSoftKeyboard()
        scrollTo("tool-function-workspace_execute").assertIsDisplayed()
    }

    @Test fun failedDiscoveryKeepsSavedFunctionsVisibleWithoutEditing() {
        val actions = mutableListOf<SettingsAction>()
        compose.setContent {
            GaiaTheme {
                NativeToolSettings(
                    SettingsUiState(
                        settings = AppSettings(selectedToolFunctions = listOf("unavailable_function")),
                        imageCatalog = ImageCatalog(discoveryFailed = true),
                    ),
                    actions::add,
                )
            }
        }
        openPicker(1)
        scrollTo("tool-function-unavailable_function").assertIsOn()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test fun restoredPickerKeepsSearchFilterAndGroupExpansion() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            GaiaTheme { NativeToolSettings(SettingsUiState(imageCatalog = catalog()), {}) }
        }
        openPicker(0)
        var fullHeight = 0.dp
        try {
            closePickerKeyboard()
            fullHeight = pickerHeight()
            scrollTo("tool-group-Workspace").performClick()
            showSearch()
            compose.onNodeWithTag("tool-function-search").performTextReplacement("retained")
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithTag("tool-function-search").assertIsDisplayed().assertTextContains("retained")
            scrollTo("tool-function-workspace_execute").assertIsDisplayed()
            showSearch()
            compose.onNodeWithContentDescription("Clear search").performClick()
            compose.onNodeWithTag("tool-function-search").assert(
                SemanticsMatcher("Empty restored search") {
                    it.config[SemanticsProperties.EditableText].text.isEmpty()
                },
            )
            // This case verifies saved query/group state; the separate resize case keeps the IME open.
            closePickerKeyboard()
            compose.waitUntil(5_000) { pickerHeight() >= fullHeight }
            scrollTo("tool-function-workspace_create").assertIsDisplayed()
            showSearch()
            selectFilter("Selected (0)")
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText("Selected (0)").assertIsSelected()
            compose.onNodeWithText("No matching functions are available.").assertIsDisplayed()
        } catch (error: Throwable) {
            val bounds =
                listOf("tool-function-picker", "tool-function-list", "tool-function-search", "tool-function-workspace_create")
                    .associateWith { tag -> runCatching { compose.onNodeWithTag(tag).getUnclippedBoundsInRoot() }.getOrNull() }
            error.addSuppressed(IllegalStateException("Picker expectedHeight=$fullHeight, bounds=$bounds; $dialogWindowState"))
            runCatching {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                val file = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "tool-picker-restoration-failure.png")
                file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                image.recycle()
            }
            throw error
        }
    }

    private fun pickerHeight() = compose.onNodeWithTag("tool-function-picker").getUnclippedBoundsInRoot().let { it.bottom - it.top }

    private fun closePickerKeyboard() {
        compose.waitForIdle()
        onView(isRoot()).inRoot(isDialog()).perform(closePickerSoftKeyboard())
        compose.waitUntil(5_000) {
            var ready = false
            onView(isRoot()).inRoot(isDialog()).check { view, error ->
                if (error != null) throw error
                val ime = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime())
                dialogWindowState = "dialogFocus=${view.hasWindowFocus()},laidOut=${view.isLaidOut}," +
                    "layoutRequested=${view.isLayoutRequested},ime=$ime"
                ready = view.isLaidOut && !view.isLayoutRequested && ime == false
            }
            ready
        }
        compose.waitForIdle()
    }

    private fun selectionJourney(
        dark: Boolean,
        fontScale: Float,
    ) {
        val original = AppSettings(model = "keep-model", selectedToolFunctions = listOf("calculate", "retired"))
        var settings by mutableStateOf(original)
        val actions = mutableListOf<SettingsAction>()
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.size(320.dp, 560.dp).verticalScroll(rememberScrollState())) {
                        NativeToolSettings(SettingsUiState(settings = settings, imageCatalog = catalog())) { action ->
                            actions += action
                            if (action is SettingsAction.Edit) settings = action.settings
                        }
                    }
                }
            }
        }
        openPicker(2, scrollToEntry = true)
        compose.onNodeWithTag("tool-function-calculate").assertDoesNotExist()
        scrollTo("tool-group-Calculator").performClick()
        scrollTo("tool-function-calculate").assertIsOn()
        compose.onNodeWithTag("tool-details-calculate").assertDoesNotExist()
        showSearch()
        compose.onNodeWithTag("tool-function-search").performTextReplacement("retained")
        closePickerKeyboard()
        scrollTo("tool-function-workspace_execute").assertIsOff().performClick()
        scrollTo("tool-details-workspace_execute").performClick()
        scrollTo("tool-details-workspace_execute").assertIsDisplayed()
        compose.onNodeWithText("Less").assertIsDisplayed()
        showSearch()
        compose.onNodeWithContentDescription("Clear search").performClick()
        selectFilter("Selected (3)")
        scrollTo("tool-function-workspace_execute").assertIsOn()
        compose.onNodeWithTag("tool-function-workspace_create").assertDoesNotExist()
        scrollTo("tool-function-retired").assertIsOn()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithTag("tool-function-picker").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(original.copy(selectedToolFunctions = listOf("calculate", "retired", "workspace_execute")), settings)
            assertTrue(actions.all { it is SettingsAction.Edit })
        }
        openPicker(3, scrollToEntry = true)
        selectFilter("Selected (3)")
        scrollTo("tool-function-workspace_execute").assertIsOn().performClick()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals(original, settings) }
    }

    private fun openPicker(
        count: Int,
        scrollToEntry: Boolean = false,
    ) {
        val entry = compose.onNodeWithText("Choose functions ($count selected)")
        if (scrollToEntry) entry.performScrollTo()
        entry.assertIsDisplayed().performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag("tool-function-picker")).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("tool-function-picker").assertIsDisplayed()
    }

    private fun selectFilter(label: String) {
        closeSoftKeyboard()
        compose.onNodeWithTag("tool-function-list").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).assertIsDisplayed().performClick()
        compose.onNodeWithText(label).assertIsSelected()
    }

    private fun showSearch() {
        if (!compose.onNodeWithTag("tool-function-search").isDisplayed()) scrollTo("tool-function-search")
    }

    private fun scrollTo(tag: String) =
        compose.onNodeWithTag("tool-function-list").performScrollToNode(hasTestTag(tag)).let { compose.onNodeWithTag(tag) }

    private fun catalog() =
        ImageCatalog(
            tools =
                listOf(
                    ToolFunction("calculate", "Multiply numbers", "Calculator"),
                    ToolFunction("workspace_create", "Create a workspace", "Workspace"),
                    ToolFunction(
                        "workspace_execute",
                        "Run a command in a retained workspace. The environment keeps files across messages. " +
                            "Use this function to continue work without starting another workspace. " +
                            "Choose the existing workspace identifier, supply the next command and inspect its result. " +
                            "A later message can read the same files, update the project and run another check. " +
                            "Closing this description does not delete the workspace or change its selected state.",
                        "Workspace",
                    ),
                ),
        )
}
