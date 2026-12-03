package com.gaiaframework.gaia

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.closeSoftKeyboard
import com.gaiaframework.gaia.core.model.CameraCapabilities
import com.gaiaframework.gaia.core.model.CameraProfile
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.feature.devices.CameraAction
import com.gaiaframework.gaia.feature.devices.CameraAnalysisForm
import com.gaiaframework.gaia.feature.devices.CameraNavigation
import com.gaiaframework.gaia.feature.devices.CameraStartForm
import com.gaiaframework.gaia.feature.devices.CameraUiState
import com.gaiaframework.gaia.feature.devices.CameraViewerState
import com.gaiaframework.gaia.feature.devices.CamerasContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CameraPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val session =
        CameraSession(
            "session",
            "device",
            "camera",
            "720p",
            "live",
            2,
            "2026-10-17T12:01:00Z",
            "2026-10-17T12:05:00Z",
            "2026-10-17T12:00:00Z",
            "2026-10-17T12:00:00Z",
        )

    @Test fun lightCameraViewerClosesLocallyAndAnalysisUsesExpandedPrompt() = controls(false, 1f)

    @Test fun darkLargeCameraViewerClosesLocallyAndAnalysisUsesExpandedPrompt() = controls(true, 2f)

    @Test fun lightOfflineCameraCannotStart() = offline(false, 1f)

    @Test fun darkLargeOfflineCameraCannotStart() = offline(true, 2f)

    @Test fun historySelectionOpensOnlyTheChosenDeviceAndSource() {
        val history = listOf(session, session.copy(id = "rear", sourceId = "rear"), session.copy(id = "other", deviceId = "other"))
        var state by mutableStateOf(initial().copy(sessions = history))
        val handle: (CameraAction) -> Unit = { action ->
            when (action) {
                is CameraAction.Select -> state = state.copy(selectedId = action.id)
                CameraAction.Back -> state = state.copy(selectedId = null)
                else -> Unit
            }
        }
        compose.setContent {
            ParityTestSurface(
                false,
                1f,
            ) { CamerasContent(state, handle, CameraNavigation({}, {}, {}, { _, _ -> })) }
        }
        val list = compose.onNodeWithTag("camera-sessions")
        list.performScrollToNode(hasTestTag("choice-picker-History by device"))
        compose.onNodeWithTag("choice-picker-History by device").performClick()
        compose.onNodeWithTag("choice-device").performClick()
        list.performScrollToNode(hasTestTag("choice-picker-History by source"))
        compose.onNodeWithTag("choice-picker-History by source").performClick()
        compose.onNodeWithTag("choice-rear").performClick()
        list.performScrollToNode(hasText("Open stream"))
        compose.onNodeWithText("Open stream").performClick()
        compose.runOnIdle { assertEquals("rear", state.selectedId) }
        compose.onNodeWithContentDescription("Back").performClick()
        list.performScrollToNode(hasTestTag("choice-picker-History by device"))
        compose.onNode(hasTestTag("choice-picker-History by device") and hasText("Fixture camera")).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("choice-picker-History by source"))
        compose.onNode(hasTestTag("choice-picker-History by source") and hasText("rear")).assertIsDisplayed()
        list.performScrollToNode(hasText("Open stream"))
        compose.onNodeWithText("Open stream").performClick()
        compose.runOnIdle { assertEquals("rear", state.selectedId) }
    }

    private fun controls(
        dark: Boolean,
        scale: Float,
    ) {
        var state by mutableStateOf(initial().copy(selectedId = session.id))
        val actions = mutableListOf<CameraAction>()
        val navigation = CameraNavigation({}, {}, {}, { _, _ -> Text("Receive-only viewer fixture") })
        val handle: (CameraAction) -> Unit = { action ->
            actions += action
            state =
                when (action) {
                    CameraAction.Watch ->
                        state.copy(
                            viewer =
                                CameraViewerState(
                                    session.id,
                                    CameraViewerGrant("wss://media.example.test", "fixture", "2026-10-17T12:01:00Z"),
                                ),
                        )
                    CameraAction.CloseViewer -> state.copy(viewer = null)
                    CameraAction.OpenAnalysis -> state.copy(analysis = CameraAnalysisForm())
                    is CameraAction.EditAnalysis -> state.copy(analysis = action.form)
                    CameraAction.Analyze -> state.copy(busy = "analysis")
                    else -> state
                }
        }
        compose.setContent { ParityTestSurface(dark, scale) { CamerasContent(state, handle, navigation) } }
        compose.onNodeWithText("Watch live").performScrollTo().performClick()
        compose.onNodeWithText("Receive-only viewer fixture").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close viewer").performClick()
        compose.runOnIdle { assertFalse(CameraAction.ConfirmStop in actions) }
        compose.onNodeWithText("Analyze camera").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Expand What should GAIA look for?").performClick()
        compose.onNodeWithTag("expanded-text-input").performTextReplacement("Describe the scene.\nIdentify any motion.")
        closeSoftKeyboard()
        compose.onNodeWithText("Done").performClick()
        val analyze = compose.onNode(hasAnyAncestor(isDialog()) and hasText("Analyze camera") and hasClickAction())
        analyze.performClick().assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(state.analysis?.prompt?.contains("Identify any motion") == true)
            assertEquals(1, actions.count { it == CameraAction.Analyze })
        }
    }

    private fun offline(
        dark: Boolean,
        scale: Float,
    ) {
        val state = initial().copy(devices = initial().devices.map { it.copy(status = "offline") })
        compose.setContent {
            ParityTestSurface(dark, scale) {
                CamerasContent(state, {}, CameraNavigation({}, {}, {}, { _, _ -> }))
            }
        }
        compose.onNodeWithText("Start stream").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("camera-sessions").performScrollToNode(hasText("Recent streams"))
        compose.onNodeWithText("Recent streams").assertIsDisplayed()
    }

    private fun initial(): CameraUiState {
        val device =
            ConnectedDevice(
                "device",
                "Fixture camera",
                "online",
                null,
                emptyList(),
                null,
                realtimeMediaSources =
                    listOf(
                        CameraSource(
                            "camera",
                            "Camera",
                            listOf("video"),
                            listOf(CameraProfile("720p", "video", "h264", 1280, 720, 15)),
                            listOf("whip"),
                        ),
                    ),
            )
        return CameraUiState(
            devices = listOf(device),
            capabilities = CameraCapabilities(true, true, true),
            sessions = listOf(session),
            form = CameraStartForm(device.id, "camera", "720p"),
            loading = false,
        )
    }
}
