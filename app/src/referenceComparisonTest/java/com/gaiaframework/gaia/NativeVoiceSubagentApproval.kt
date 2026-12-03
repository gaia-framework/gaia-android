package com.gaiaframework.gaia

import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.Subagent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** Test-owned permission for the two harmless arithmetic actions requested by the synthetic input. */
internal object NativeVoiceSubagentApproval {
    fun requireActiveParent(
        parent: Run,
        conversation: String,
    ) {
        check(
            parent.conversationId == conversation &&
                parent.status in
                setOf(
                    RunStatus.QUEUED,
                    RunStatus.RUNNING,
                    RunStatus.WAITING_FOR_SUBAGENTS,
                    RunStatus.WAITING_FOR_APPROVAL,
                ),
        ) { "Accepted parent must still be active before End" }
    }

    fun pending(workers: List<Subagent>): Subagent? {
        check(workers.none { it.latestRunStatus in setOf("failed", "cancelled") }) { "A delegated arithmetic child failed" }
        return workers.firstOrNull { it.needsApprovalReview }
    }

    fun complete(workers: List<Subagent>): Boolean = workers.size >= 2 && workers.all { it.latestRunStatus == "completed" }

    fun validate(
        worker: Subagent,
        recovery: RunRecovery,
    ): String {
        check(
            worker.needsApprovalReview &&
                worker.currentRunId == recovery.run.id &&
                worker.conversationId == recovery.run.conversationId &&
                recovery.run.status in setOf(RunStatus.RUNNING, RunStatus.WAITING_FOR_APPROVAL),
        ) {
            "Arithmetic approval child ownership changed"
        }
        val approval = checkNotNull(recovery.pendingApproval) { "Arithmetic approval is no longer pending" }
        val calls = approval.payload as? JsonArray ?: error("Unexpected arithmetic approval payload")
        val call = calls.singleOrNull() as? JsonObject ?: error("Only one arithmetic tool may be approved")
        check(call["toolName"] == JsonPrimitive("approval_required_calculator")) { "Unexpected tool requires review" }
        check(call["approvalCategory"] == JsonPrimitive("approval_demo")) { "Unexpected arithmetic approval category" }
        val displayed = call["displayArguments"] as? JsonObject ?: error("Missing arithmetic arguments")
        for (field in listOf("redactions", "collapsed")) {
            check((displayed[field] as? JsonArray)?.isEmpty() == true) { "Hidden arithmetic arguments cannot be approved" }
        }
        val arguments = displayed["value"] as? JsonObject ?: error("Missing arithmetic argument values")
        check(arguments.keys == setOf("left", "right", "operation")) { "Unexpected arithmetic argument fields" }
        check(arguments["operation"] == JsonPrimitive("multiply")) { "Unexpected arithmetic operation" }
        val left = arguments["left"] as? JsonPrimitive
        val right = arguments["right"] as? JsonPrimitive
        check(left != null && right != null && !left.isString && !right.isString) { "Arithmetic operands must be numbers" }
        val pair = left.doubleOrNull to right.doubleOrNull
        check(pair in setOf(17.0 to 23.0, 19.0 to 7.0)) { "Unexpected arithmetic operands" }
        check(call["requestedPayloadPreview"] == arguments) { "Arithmetic approval preview differs from displayed arguments" }
        return approval.approvalRequestId
    }
}
