package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.PendingRunApproval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewedCodeTaskTest {
    private val start = """{"targetId":"kiosk","access":"workspace","task":"Run the tests"}"""
    private val followUp = """{"sessionId":"demo","version":4,"task":"Check again"}"""
    private val stop = """{"sessionId":"demo","attempt":"run-1"}"""

    private fun call(
        name: String,
        args: String,
    ) = Json
        .parseToJsonElement(
            """{"toolName":"$name","providerCallId":"one","summary":"Review","approvalCategory":"GAIA Code",
            "requestedPayloadPreview":$args,"displayArguments":{"value":$args,"redactions":[],"collapsed":[]}}""",
        ).jsonObject

    private fun allowed(call: JsonObject) = PendingRunApproval("r", "Review", JsonArray(listOf(call))).canReviewSensitiveCalls()

    @Test
    fun completeApprovalShowsAllFieldsAndRefusesMismatchedOrHiddenArguments() {
        val operations = mapOf("start_code_task" to start, "continue_code_task" to followUp, "stop_code_task" to stop)
        for ((name, args) in operations) {
            val request = call(name, args)
            assertTrue(allowed(request))
            val display = request.getValue("displayArguments").jsonObject
            val shown = requireNotNull(reviewedCall(request)).fields.map { it.second }
            assertEquals(
                Json
                    .parseToJsonElement(args)
                    .jsonObject.values
                    .map { (it as JsonPrimitive).content },
                shown,
            )
            assertFalse(allowed(JsonObject(request - "displayArguments")))
            assertFalse(allowed(JsonObject(request + ("requestedPayloadPreview" to JsonObject(emptyMap())))))
            for (field in listOf("redactions", "collapsed")) {
                val hidden = JsonObject(display + (field to JsonArray(listOf(JsonPrimitive("task")))))
                assertFalse(allowed(JsonObject(request + ("displayArguments" to hidden))))
            }
        }
    }

    @Test
    fun mutationMustIdentifyItsExactScopeAndResultsRemainReadOnly() {
        assertFalse(allowed(call("start_code_task", start.replace("workspace", "full"))))
        assertFalse(allowed(call("continue_code_task", followUp.replace("4", "0"))))
        assertFalse(allowed(call("stop_code_task", stop.replace("run-1", ""))))
        assertFalse(allowed(call("stop_code_task", """{"sessionId":"demo"}""")))
        assertNull(reviewedCall(call("get_code_task_results", """{"sessionId":"demo"}""")))
    }
}
