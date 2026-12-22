package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.ui.DeskScheduleLookup
import com.gaiaframework.gaia.core.ui.LocalDeskScheduleLookup
import com.gaiaframework.gaia.feature.chats.RunApprovalCard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class ApprovalSafetyPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val valid =
        Json.parseToJsonElement(
            """{"toolName":"gmail_send","providerCallId":"mail-call","summary":"Send the fixture email","requestedPayloadPreview":{
        "providerAccountId":"account","senderAccount":{"providerAccountId":"account","email":"from@example.invalid"},
        "to":["to@example.invalid"],"cc":[],"bcc":[],"subject":"Fixture","body":"Fixture content",
        "attachments":[],"digest":"${"a".repeat(64)}"}}""",
        ) as JsonObject

    @Test fun completeSingleArrayAndEnvelopeCallsCanBeApproved() {
        val shown = mutableStateOf<JsonElement>(valid)
        var approvals = 0
        compose.setContent {
            GaiaTheme(darkTheme = false, dynamicColor = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RunApprovalCard(PendingRunApproval("request", "Review fixture", shown.value), false, { approvals++ }, {})
                }
            }
        }
        val array = JsonArray(listOf(valid))
        for (payload in listOf(valid, array, JsonObject(mapOf("gatedToolCalls" to array)))) {
            compose.runOnIdle { shown.value = payload }
            compose
                .onNodeWithText("Approve")
                .performScrollTo()
                .assertIsEnabled()
                .performClick()
        }
        compose.runOnIdle { assertEquals(3, approvals) }
    }

    @Test fun scheduleLookupFailureAndMissingScheduleKeepRejectAvailable() {
        val payload =
            Json.parseToJsonElement(
                """{"toolName":"cancel_mail_tracking","providerCallId":"stop","summary":"Stop follow-up",
                   "requestedPayloadPreview":{"type":"followUp","id":"3ebb960e-dde5-45a5-9882-0782d1f02b14"}}""",
            )
        var checks = 0
        var rejections = 0
        val lookup =
            DeskScheduleLookup {
                checks++
                if (checks == 1) throw IOException("Unavailable")
                null
            }
        compose.setContent {
            CompositionLocalProvider(LocalDeskScheduleLookup provides lookup) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RunApprovalCard(
                        PendingRunApproval("request", "Stop tracking", payload),
                        false,
                        { error("An unverified schedule cannot be approved") },
                        { rejections++ },
                    )
                }
            }
        }
        compose.onNodeWithText("Approve").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Reject").assertIsEnabled()
        compose.onNodeWithText("Check again").performScrollTo().performClick()
        compose.onNodeWithText("Approve").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Reject").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, checks)
            assertEquals(1, rejections)
        }
    }

    @Test fun invalidCallsDisableApproveAndKeepRejectAvailable() {
        val shown = mutableStateOf<JsonElement>(valid)
        var rejections = 0
        compose.setContent {
            GaiaTheme(darkTheme = true, dynamicColor = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RunApprovalCard(
                        PendingRunApproval("request", "Review fixture", shown.value),
                        false,
                        { error("Incomplete call must not be approved") },
                        { rejections++ },
                    )
                }
            }
        }
        val invalid =
            listOf(
                JsonObject(valid - "providerCallId"),
                JsonObject(valid + ("summary" to JsonPrimitive("  "))),
                JsonArray(listOf(valid, valid)),
                JsonObject(valid + ("displayArguments" to Json.parseToJsonElement("""{"redactions":["body"]}"""))),
                JsonObject(valid + ("gatedToolCalls" to JsonArray(listOf(valid)))),
            )
        for (payload in invalid) {
            compose.runOnIdle { shown.value = payload }
            compose.onNodeWithText("Approve").performScrollTo().assertIsNotEnabled()
            compose
                .onNodeWithText("Reject")
                .performScrollTo()
                .assertIsEnabled()
                .performClick()
        }
        compose.runOnIdle { assertEquals(invalid.size, rejections) }
    }
}
