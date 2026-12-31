package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
internal class WorkflowView(
    val workflow: CodeWorkflow? = null,
)

@Serializable
data class WorkflowStep(
    val id: String,
    val revision: String,
    val after: List<String>,
    val state: String,
    val taskId: String? = null,
)

@Serializable
data class CodeWorkflow(
    val id: String,
    val state: String,
    val steps: List<WorkflowStep>,
) {
    init {
        require(id.isNotBlank() && state in setOf("running", "complete", "cancelled", "blocked"))
        require(steps.size in 2..8)
        val seen = mutableSetOf<String>()
        for (step in steps) {
            require(step.id.isNotBlank() && step.revision.isNotBlank())
            require(step.state in setOf("waiting", "running", "failed", "passed", "blocked"))
            require(step.after.all { it in seen } && step.after.distinct().size == step.after.size && seen.add(step.id))
            require(step.taskId == null || step.taskId.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        }
    }

    val running get() = state == "running"
}

data class RoutineStep(
    val routine: CodeRoutine,
    val after: Set<String> = emptySet(),
) {
    val dependencies get() = after + listOfNotNull(routine.requiresPassing)
}

/** Capture approved revisions and dependencies once. Retries use the same request ID and plan. */
sealed class WorkflowChange {
    internal abstract fun payload(): String

    internal abstract fun matches(result: CodeWorkflow): Boolean

    class Start(
        selection: List<RoutineStep>,
        access: CodeCapabilities,
    ) : WorkflowChange() {
        private val requestId = UUID.randomUUID().toString()
        private val steps = selection.map { it.copy(after = it.dependencies.toSet()) }

        init {
            require(access.workflows && selection.size in 2..8)
            val seen = mutableSetOf<String>()
            for (step in steps) {
                require(step.routine.target(access) != null)
                require(step.dependencies.all { it in seen } && seen.add(step.routine.id))
            }
        }

        override fun payload() =
            buildJsonObject {
                put("requestId", requestId)
                put(
                    "steps",
                    buildJsonArray {
                        steps.forEach { step ->
                            add(
                                buildJsonObject {
                                    put("id", step.routine.id)
                                    put("revision", step.routine.revision)
                                    put("after", buildJsonArray { step.dependencies.forEach { add(it) } })
                                },
                            )
                        }
                    },
                )
            }.toString()

        override fun matches(result: CodeWorkflow): Boolean =
            result.steps.size == steps.size &&
                result.steps.zip(steps).all { (saved, step) ->
                    saved.id == step.routine.id && saved.revision == step.routine.revision && saved.after.toSet() == step.dependencies
                }
    }

    class Cancel(
        workflow: CodeWorkflow,
    ) : WorkflowChange() {
        private val id = workflow.id

        init {
            require(workflow.running)
        }

        override fun matches(result: CodeWorkflow) = result.id == id && !result.running

        override fun payload() = buildJsonObject { put("cancel", id) }.toString()
    }
}
