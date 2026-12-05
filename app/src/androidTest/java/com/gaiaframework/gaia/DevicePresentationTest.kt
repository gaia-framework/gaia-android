package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.CameraProfile
import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceActionDescriptor
import com.gaiaframework.gaia.core.model.DeviceActionParameter
import com.gaiaframework.gaia.core.model.DeviceAuditEntry
import com.gaiaframework.gaia.core.model.DeviceConnection
import com.gaiaframework.gaia.core.model.DeviceEnrollment
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.feature.devices.DeviceFilters
import com.gaiaframework.gaia.feature.devices.DeviceFleetTab
import com.gaiaframework.gaia.feature.devices.DeviceRuleEditor
import com.gaiaframework.gaia.feature.devices.DeviceRuleEffectEditor
import com.gaiaframework.gaia.feature.devices.DevicesAction
import com.gaiaframework.gaia.feature.devices.DevicesContent
import com.gaiaframework.gaia.feature.devices.DevicesUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DevicePresentationTest {
    @get:Rule val compose = createComposeRule()
    private val state = mutableStateOf(DevicesUiState(loading = false))
    private val actions = mutableListOf<DevicesAction>()
    private val device =
        ConnectedDevice(
            id = "device",
            name = "Test device",
            status = "online",
            health = "healthy",
            capabilities = listOf("camera.capture"),
            lastSeenAt = "2026-10-16T10:00:00Z",
            supportedEvents = List(80) { "device.event.$it" },
        )

    @Test
    fun enrollmentsKeepRevocationBehindExpandedDetailsAndConfirmation() {
        state.value =
            DevicesUiState(
                loading = false,
                tab = DeviceFleetTab.Enrollments,
                enrollments =
                    listOf(
                        DeviceEnrollment(
                            "enrollment",
                            "Test enrollment",
                            "pending",
                            "local_agent",
                            "2026-10-16T23:00:00Z",
                            null,
                        ),
                    ),
            )
        compose.setContent { GaiaTheme { DevicesContent(state.value, onAction = actions::add) } }
        compose.onNodeWithText("Revoke enrollment").assertDoesNotExist()
        compose.onNodeWithText("Test enrollment").performClick()
        compose.onNodeWithText("Expires").assertIsDisplayed()
        compose.onNodeWithText("Revoke enrollment").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(actions.isEmpty())
        compose.onNodeWithText("Revoke enrollment").performClick()
        compose.onNodeWithText("Confirm").performClick()
        assertEquals(listOf(DevicesAction.RevokeEnrollment("enrollment")), actions)
    }

    @Test
    fun clearFiltersAppliesAnEmptyQuery() {
        state.value =
            DevicesUiState(
                loading = false,
                tab = DeviceFleetTab.Commands,
                filters =
                    DeviceFilters(deviceId = "device", commandStatus = "failed"),
            )
        compose.setContent {
            GaiaTheme {
                DevicesContent(state.value) { action ->
                    actions.add(action)
                    if (action is DevicesAction.UpdateFilters) state.value = state.value.copy(filters = action.filters)
                }
            }
        }
        compose.onNodeWithText("Clear filters").performClick()
        assertEquals("", state.value.filters.deviceId)
        assertEquals("", state.value.filters.commandStatus)
        assertEquals(DevicesAction.SelectTab(DeviceFleetTab.Commands), actions.last())
    }

    @Test
    fun lightDetailsSeparateLongCapabilitiesFromControls() = details(dark = false, scale = 1f)

    @Test
    fun darkLargeTextDetailsKeepHistoryAndConfirmationReachable() = details(dark = true, scale = 2f)

    private fun details(
        dark: Boolean,
        scale: Float,
    ) {
        state.value =
            state.value.copy(
                selectedDevice = device,
                connections =
                    listOf(
                        DeviceConnection(
                            "connection",
                            "device",
                            "online",
                            "agent",
                            "Primary connection",
                            null,
                            null,
                            null,
                            listOf("/safe/root"),
                        ),
                    ),
                audit = listOf(DeviceAuditEntry("audit", "camera.capture", "completed", "camera", "test target", null, null, null)),
            )
        render(dark, scale)
        compose.onNodeWithText("device.event.0").assertDoesNotExist()
        tab("Capabilities")
        compose.onNodeWithText("device.event.0").assertIsDisplayed()
        tab("Connections")
        scrollTo("/safe/root")
        compose.onNodeWithText("/safe/root").assertIsDisplayed()
        tab("Activity")
        compose.onNodeWithText("test target").assertDoesNotExist()
        compose.onNodeWithText("camera.capture").performClick()
        scrollTo("test target")
        compose.onNodeWithText("test target").assertIsDisplayed()
        tab("Overview")
        scrollTo("Delete device")
        compose.onNodeWithText("Delete device").performClick()
        compose.onNodeWithText("Delete device?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        scrollTo("Disconnect")
        compose.onNodeWithText("Disconnect").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle { assertEquals(listOf(DevicesAction.Disconnect("device")), actions) }
        compose.onNodeWithContentDescription("Back to devices").performClick()
        compose.runOnIdle { assertEquals(DevicesAction.CloseDevice, actions.last()) }
    }

    @Test
    fun eventsExpandWithoutTruncatingDetailsAndFiltersStillApply() {
        val body = "A long event payload. ".repeat(40)
        state.value =
            state.value.copy(
                tab = DeviceFleetTab.Events,
                events = listOf(DeviceEvent("event", "device", "motion", "info", body, null, null)),
            )
        render(dark = false)
        compose.onNodeWithText(body).assertDoesNotExist()
        compose.onNodeWithText("motion").performClick()
        scrollTo(body)
        compose.onNodeWithText(body).assertIsDisplayed()
        scrollTo("Filters")
        compose.onNodeWithText("Filters").performClick()
        scrollTo("Device ID")
        compose.onNodeWithText("Device ID").performTextReplacement("device")
        closeSoftKeyboard()
        scrollTo("Apply filters")
        compose.onNodeWithText("Apply filters").performClick()
        compose.runOnIdle {
            assertEquals("device", state.value.filters.deviceId)
            assertEquals(DevicesAction.SelectTab(DeviceFleetTab.Events), actions.last())
        }
    }

    @Test
    fun ruleChoicesEditDraftAndClosingRequiresDiscardConfirmation() {
        state.value = state.value.copy(devices = listOf(device), ruleEditor = DeviceRuleEditor())
        render(dark = true)
        compose.onNodeWithText("Rule name").performTextReplacement("New rule")
        compose.onNodeWithText("All devices").performClick()
        compose.onNodeWithText("Test device").performClick()
        scrollTo("Event type")
        compose.onNodeWithText("Event type").performTextReplacement("device.event.0")

        closeSoftKeyboard()
        compose.onNodeWithTag("choice-picker-Condition").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("choice-list-Condition").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("choice-list-Condition").performScrollToNode(hasText("Value equals"))
        compose.onNodeWithText("Value equals").performClick()

        scrollTo("Payload path")
        compose.onNodeWithText("Payload path").performTextReplacement("status")
        scrollTo("Value")
        compose.onNodeWithText("Value").performTextReplacement("ready")
        closeSoftKeyboard()
        compose.onNodeWithTag("choice-picker-Action").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("choice-list-Action").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("choice-list-Action").performScrollToNode(hasText("Ask GAIA"))
        compose.onNodeWithText("Ask GAIA").performClick()
        scrollTo("GAIA instructions")
        compose
            .onNodeWithContentDescription("Expand GAIA instructions")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("expanded-text-input").performTextReplacement("Summarize the event")
        closeSoftKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals("device", state.value.ruleEditor?.deviceId)
            assertEquals("device.event.0", state.value.ruleEditor?.eventType)
            assertEquals("payload_equals", state.value.ruleEditor?.conditionOperator)
            assertEquals("run_ai", state.value.ruleEditor?.actionType)
            assertEquals("Summarize the event", state.value.ruleEditor?.instructions)
            assertEquals(DevicesAction.SaveRule, actions.last())
        }
        compose.onNodeWithContentDescription("Close rule editor").performClick()
        compose.onNodeWithText("Discard changes?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Close rule editor").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle { assertEquals(DevicesAction.CloseRule, actions.last()) }
    }

    @Test
    fun futureEffectsRemainReadOnlyWhileTheRuleCanBeEditedWithoutFlattening() {
        val unknown = DeviceRuleEffect(type = "future_action", id = "future")
        state.value =
            state.value.copy(
                ruleEditor =
                    DeviceRuleEditor(
                        eventType = "camera.motion",
                        effects =
                            listOf(
                                DeviceRuleEffectEditor(key = "future", type = "future_action", original = unknown),
                                DeviceRuleEffectEditor(key = "known", type = "notify"),
                            ),
                    ),
            )
        render(dark = false, scale = 2f)
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Rule name").assertIsEnabled().performTextReplacement("Preserve future action")
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(
                2,
                state.value.ruleEditor
                    ?.effects
                    ?.size,
            )
            assertEquals(
                unknown,
                state.value.ruleEditor
                    ?.effects
                    ?.first()
                    ?.original,
            )
            assertEquals(DevicesAction.SaveRule, actions.last())
        }
    }

    private fun render(
        dark: Boolean,
        scale: Float = 1f,
    ) {
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Box(Modifier.width(360.dp)) {
                        DevicesContent(state.value) { action ->
                            actions += action
                            when (action) {
                                is DevicesAction.UpdateRule -> state.value = state.value.copy(ruleEditor = action.editor)
                                is DevicesAction.UpdateFilters -> state.value = state.value.copy(filters = action.filters)
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun orderedActionsKeepTypedParametersAndExpandedCameraInstructionsAtLargeText() {
        val capable =
            device.copy(
                supportedActions = listOf("set_threshold"),
                actionDescriptors =
                    listOf(
                        DeviceActionDescriptor(
                            "set_threshold",
                            "Set threshold",
                            "command",
                            listOf(DeviceActionParameter("threshold", "Threshold", "integer", required = true, min = 1.0, max = 100.0)),
                        ),
                    ),
                realtimeMediaSources =
                    listOf(
                        CameraSource(
                            "camera",
                            "Test camera",
                            listOf("video"),
                            listOf(CameraProfile("720p", "video", "h264")),
                            listOf("whip"),
                        ),
                    ),
            )
        state.value =
            state.value.copy(
                devices = listOf(capable),
                ruleEditor =
                    DeviceRuleEditor(
                        deviceId = capable.id,
                        eventType = "device.event.0",
                        effects =
                            listOf(
                                DeviceRuleEffectEditor(
                                    key = "action",
                                    type = "invoke_device_action",
                                    action = "set_threshold",
                                    payload = "{\"retained\":true}",
                                ),
                                DeviceRuleEffectEditor(
                                    key = "camera",
                                    type = "realtime_media",
                                    operation = "analyze_stream",
                                    sourceId = "camera",
                                    profileId = "720p",
                                ),
                            ),
                    ),
            )
        render(dark = true, scale = 2f)
        scrollTo("Threshold *")
        compose.onNodeWithText("Threshold *").performTextReplacement("12")
        closeSoftKeyboard()
        compose.onAllNodesWithContentDescription("Move action down")[0].performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("camera", "action"),
                state.value.ruleEditor
                    ?.effects
                    ?.map { it.key },
            )
            assertEquals(
                "12",
                state.value.ruleEditor
                    ?.effects
                    ?.last()
                    ?.parameterEdits
                    ?.get("threshold"),
            )
            assertEquals(
                "{\"retained\":true}",
                state.value.ruleEditor
                    ?.effects
                    ?.last()
                    ?.payload,
            )
        }
        compose.onAllNodesWithContentDescription("Expand action")[0].performScrollTo().performClick()
        scrollTo("What should GAIA look for?")
        compose
            .onNodeWithContentDescription("Expand What should GAIA look for?")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithTag("expanded-text-input").performTextReplacement("Describe the room without identifying people.")
        closeSoftKeyboard()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle {
            assertEquals(
                "Describe the room without identifying people.",
                state.value.ruleEditor
                    ?.effects
                    ?.first()
                    ?.prompt,
            )
            assertEquals(DevicesAction.SaveRule, actions.last())
        }
    }

    private fun scrollTo(text: String) {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText(text))
    }

    private fun tab(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }
}
