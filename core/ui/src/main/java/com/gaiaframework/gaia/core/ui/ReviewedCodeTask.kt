package com.gaiaframework.gaia.core.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private val codeApprovals =
    mapOf(
        "start_code_task" to mapOf("targetId" to "Repository ID", "access" to "Access", "task" to "Task"),
        "continue_code_task" to mapOf("sessionId" to "Session ID", "version" to "Version", "task" to "Follow-up"),
        "stop_code_task" to mapOf("sessionId" to "Session ID", "attempt" to "Running attempt"),
    )

/** Code mutations require the entire exact preview, including the specific attempt or revision being changed. */
internal fun reviewedCodeTask(call: JsonObject): ReviewedCall? {
    val operation = call.text("toolName")?.removeSuffix("_automatic")
    val labels = codeApprovals[operation] ?: return null
    val preview = call.exactCodePreview()?.takeIf { it.keys == labels.keys } ?: return ReviewedCall(false)
    val fields =
        labels.map { (key, label) ->
            val value = preview[key] as? JsonPrimitive
            if (value == null || !value.validCodeField(key)) return ReviewedCall(false)
            label to value.content
        }
    return ReviewedCall(true, fields)
}

private fun JsonObject.exactCodePreview(): JsonObject? {
    val display = this["displayArguments"] as? JsonObject ?: return null
    val preview = this["requestedPayloadPreview"] as? JsonObject ?: return null
    val complete = listOf("redactions", "collapsed").all { display[it] == JsonArray(emptyList()) }
    return preview.takeIf { complete && display["value"] == preview && text("approvalCategory") == "GAIA Code" }
}

private fun JsonPrimitive.validCodeField(key: String): Boolean =
    when (key) {
        "version" -> !isString && longOrNull?.let { it in 1..9_007_199_254_740_991L } == true
        "access" -> isString && content in setOf("read", "workspace")
        else -> isString && content.isNotBlank()
    }
