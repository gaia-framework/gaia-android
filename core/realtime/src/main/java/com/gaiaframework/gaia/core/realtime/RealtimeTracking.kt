package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.model.TrackingReview
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val TRACKING = "control_tracking"
private const val UPDATED = "conversation.entry.content_item.updated"
private const val ACCEPTED = "realtime.tool_approval_decision.accepted"
private val uuid = Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
private val fields = setOf("command", "id", "revision")
private val commands = setOf("start", "pause", "resume", "stop")

/** In-memory only. Each instance is bound to one socket and one conversation. */
class RealtimeTracking(
    private val conversationId: String,
    private val send: (String) -> Boolean,
    private val show: (TrackingReview?) -> Unit,
) {
    private val requests = linkedMapOf<String, TrackingReview>()
    private val seen = mutableSetOf<String>()

    @Synchronized
    fun receive(envelope: JsonObject) {
        if (envelope.containsKey("conversationId") && envelope.text("conversationId") != conversationId) return
        val data = envelope["data"] as? JsonObject
        val frame = data?.takeIf { it.text("type") == UPDATED } ?: envelope
        when (frame.text("type")) {
            UPDATED -> update(frame)
            ACCEPTED -> accepted(data ?: frame)
        }
    }

    private fun update(frame: JsonObject) {
        if (frame.containsKey("conversationId") && frame.text("conversationId") != conversationId) return
        val item = frame["contentItem"] as? JsonObject ?: return
        if (item.text("type") != "tool_invocation") return
        val key = item.text("toolInvocationId")?.takeIf(String::isNotBlank) ?: return
        reconcile(key, item.trackingReview())
    }

    private fun reconcile(
        key: String,
        candidate: TrackingReview?,
    ) {
        val prior = requests[key]
        if (prior == null && candidate != null && seen.add(candidate.requestId)) {
            requests[key] = candidate
        } else if (prior != null && prior.copy(submitting = false) != candidate) {
            requests.remove(key)
        }
        show(requests.values.firstOrNull())
    }

    private fun accepted(data: JsonObject) {
        val id = data.text("approvalRequestId") ?: return
        requests.entries.removeAll { it.value.requestId == id && it.value.submitting }
        show(requests.values.firstOrNull())
    }

    @Synchronized
    fun decide(
        requestId: String,
        approve: Boolean,
    ) {
        val first = requests.entries.firstOrNull() ?: return
        if (first.value.requestId != requestId || first.value.submitting) return
        first.setValue(first.value.copy(submitting = true))
        show(first.value)
        val message =
            buildJsonObject {
                put("type", "realtime.tool_approval_decision")
                put("approvalRequestId", requestId)
                put("decision", if (approve) "approve" else "reject")
            }
        if (!send(message.toString())) {
            requests.remove(first.key)
            show(requests.values.firstOrNull())
        }
    }
}

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.visibleValue(): JsonObject? {
    for (key in listOf("redactions", "collapsed")) {
        if (containsKey(key) && (get(key) as? JsonArray)?.isEmpty() != true) return null
    }
    return get("value") as? JsonObject
}

private fun JsonObject.trackingReview(): TrackingReview? {
    if (text("functionName") != TRACKING || text("status") != "requires_approval") return null
    val pending = get("pendingApproval") as? JsonObject ?: return null
    return pending.pendingReview(get("displayArguments"))
}

private fun JsonObject.pendingReview(display: kotlinx.serialization.json.JsonElement?): TrackingReview? {
    if (text("status") != "pending") return null
    val id = text("approvalRequestId")?.takeIf(uuid::matches) ?: return null
    val call = (get("gatedToolCalls") as? JsonArray)?.singleOrNull() as? JsonObject
    val exact = call?.trackingValue()
    if (display != null && (display as? JsonObject)?.visibleValue() != exact) return null
    return exact?.review(id)
}

private fun JsonObject.trackingValue(): JsonObject? {
    if (text("toolName") != TRACKING || text("providerCallId").isNullOrBlank()) return null
    val exact = (get("displayArguments") as? JsonObject)?.visibleValue() ?: return null
    return exact.takeIf { !containsKey("requestedPayloadPreview") || get("requestedPayloadPreview") == it }
}

private fun JsonObject.review(id: String): TrackingReview? {
    if (keys != fields) return null
    val assignment = text("id")?.takeIf(uuid::matches) ?: return null
    val command = text("command")?.takeIf(commands::contains) ?: return null
    val revision = (get("revision") as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
    return revision?.takeIf { it > 0 }?.let { TrackingReview(id, assignment, it, command) }
}
