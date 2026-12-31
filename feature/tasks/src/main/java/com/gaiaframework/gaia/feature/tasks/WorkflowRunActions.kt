package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

fun WorkflowsViewModel.inspect(id: String) = action { inspectRun(id) }

internal suspend fun WorkflowsViewModel.refreshActivity() {
    val id = current.selected?.id ?: return
    val run = current.run
    val generation = actionGeneration

    fun stillCurrent() = generation == actionGeneration && current.canRefreshActivity(id, run)

    activityRefreshLock.withLock {
        if (!stillCurrent()) return
        runCatching {
            val bindings = repository.bindings(id)
            val executions = repository.executions(id)
            if (!stillCurrent()) return
            update { state ->
                state.copy(
                    bindings = bindings,
                    executions = executions,
                    retryReads = false,
                    message = state.message.takeUnless { state.retryReads }.orEmpty(),
                )
            }
            if (run != null) {
                val latest = repository.execution(run.id)
                if (stillCurrent()) inspectRun(latest, appendEvents = true, stillCurrent = ::stillCurrent)
            }
        }.onFailure { reportPollFailure(it, ::stillCurrent) }
    }
}

private fun WorkflowsState.canRefreshActivity(
    id: String,
    inspected: WorkflowExecution?,
) = selected?.id == id && run === inspected && !busy && !libraryVisible && approval == null

suspend fun WorkflowsViewModel.poll() {
    val run = current.run ?: return
    if (run.status in setOf("completed", "failed", "cancelled")) return
    val generation = actionGeneration

    fun stillCurrent() = actionGeneration == generation && current.canPoll(run)
    if (!stillCurrent()) return
    runCatching {
        val latest = repository.execution(run.id)
        if (latest.changedSince(run) && stillCurrent()) inspectRun(latest, appendEvents = true, stillCurrent = ::stillCurrent)
    }.onFailure { reportPollFailure(it, ::stillCurrent) }
}

private fun WorkflowExecution.changedSince(previous: WorkflowExecution) = sequence != previous.sequence || status != previous.status

private fun WorkflowsViewModel.reportPollFailure(
    error: Throwable,
    stillCurrent: () -> Boolean,
) {
    if (error is CancellationException || error is Error) throw error
    if (stillCurrent()) update { it.copy(message = error.localizedMessage ?: "Could not refresh execution.", retryReads = true) }
}

private fun WorkflowsState.canPoll(execution: WorkflowExecution): Boolean =
    !busy && approval == null && !libraryVisible && selected?.id == execution.workflowId && run === execution

fun WorkflowsViewModel.openChild(
    step: WorkflowStep,
    navigate: (String) -> Unit,
) = action {
    val id = step.reference ?: (step.output as? JsonObject)?.get("runId")?.jsonPrimitive?.content
    val child = runs.run(requireNotNull(id) { "Agent run unavailable." })
    navigate("chat/" + child.conversationId + "?runId=" + child.id)
}

fun WorkflowsViewModel.start() =
    launchExecution {
        val record = requireNotNull(current.selected) { "Save and publish a workflow first." }
        val version = requireNotNull(current.chosenVersion) { "Publish a version first." }
        check(current.canUseVersion) { "This version needs a newer server or app to run." }
        val profile = current.profile
        val input = Json.parseToJsonElement(current.input)
        command("start:" + listOf(record.id, version, profile, input)) { repository.start(record.id, version, input, profile, it) }
    }

fun WorkflowsViewModel.rerun() =
    launchExecution {
        val run = requireNotNull(current.run)
        val definition =
            current.versions.firstOrNull { it.version == run.version }?.definition
                ?: repository.version(run.workflowId, run.version)
        check(current.capabilities?.recognizes(definition) == true) { "This version needs a newer server or app to run." }
        command("rerun:" + run.id) { repository.rerun(run.id, it) }
    }

private fun WorkflowsViewModel.launchExecution(send: suspend () -> WorkflowExecution) {
    current.requestedExecution?.let { return load(it) }
    editableAction {
        val received = send()
        update {
            it.copy(
                requestedExecution = received.id,
                run = received,
                executions = listOf(received) + it.executions.filterNot { row -> row.id == received.id },
                steps = emptyList(),
                events = emptyList(),
                approval = null,
                prompts = emptyMap(),
            )
        }
        inspectRun(received)
        update { it.copy(requestedExecution = null) }
    }
}

fun WorkflowsViewModel.cancel() =
    action {
        val run = requireNotNull(current.run)
        command("cancel:" + run.id) { repository.cancel(run.id, it) }
        inspectRun(run.id)
    }

fun WorkflowsViewModel.review(step: WorkflowStep) =
    action {
        val preview = repository.approval(step.operationId)
        update { it.copy(approval = preview) }
    }

fun WorkflowsViewModel.closePreview() = update { it.copy(approval = null) }

fun WorkflowsViewModel.decide(
    step: WorkflowStep,
    choice: String,
) = action {
    val run = requireNotNull(current.run)
    val preview = current.approval
    if (step.kind == "decision") {
        command("decision:" + listOf(step.id, choice)) { repository.decide(run.id, step.id, choice, it) }
    } else {
        require(preview != null && preview.id == step.operationId) { "Review the exact action first." }
        command("tool:" + listOf(step.operationId, choice, preview.requestHash)) {
            repository.decideTool(step.operationId, choice, preview.requestHash, it)
        }
    }
    inspectRun(run.id)
}

fun WorkflowsViewModel.resolve(
    step: WorkflowStep,
    outcome: String,
    evidence: String,
) = action {
    require(evidence.isNotBlank()) { "Enter the evidence used to verify the outcome." }
    val id = requireNotNull(current.run).id
    val body =
        buildJsonObject {
            put("stepId", step.id)
            put("outcome", outcome)
            put("evidence", evidence)
            if (outcome == "repeat") put("acknowledgeDuplicateRisk", true)
        }
    command("resolve:" + listOf(id, body)) { repository.resolve(id, body, it) }
    inspectRun(id)
}
