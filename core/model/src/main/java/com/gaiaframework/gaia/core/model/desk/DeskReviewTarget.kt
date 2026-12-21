package com.gaiaframework.gaia.core.model.desk

import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal val deskPreparationTools = setOf("prepare_desk_item", "prepare_desk_mail", "prepare_desk_action")

data class DeskReviewTarget(
    val id: String,
    val awaitingReview: Boolean,
)

/** A tool result only links to the record. Desk fetches the current revision before displaying any decision. */
fun RunContent.deskReviewTarget(): DeskReviewTarget? {
    if (type != "tool_invocation" || status != "completed" || functionName !in deskPreparationTools) return null
    val value = (displayResult as? JsonObject)?.get("value") as? JsonObject ?: return null
    val pending = value["status"] == JsonPrimitive("pending")
    val result = functionName == "prepare_desk_action" && value["status"] == JsonPrimitive("completed")
    if (!pending && !result) return null
    return value.targetId(functionName == "prepare_desk_item")?.let { DeskReviewTarget(it, pending) }
}

private fun JsonObject.targetId(legacy: Boolean): String? {
    if (!legacy) {
        val revision = get("deskRevision") as? JsonPrimitive ?: return null
        if (revision.isString || (revision.intOrNull ?: 0) <= 0) return null
    }
    val field = if (legacy) "reviewId" else "deskReviewId"
    return (get(field) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::isDeskId)
}
