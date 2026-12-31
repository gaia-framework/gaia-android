package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
internal class RoutineList(
    val routines: List<CodeRoutine>,
)

@Serializable
data class CodeRoutine(
    val id: String,
    val name: String,
    val targetId: String,
    val kind: String,
    val prompt: String,
    val revision: String,
    val model: String? = null,
    val schedule: CodeSchedule? = null,
    val recentRuns: List<RoutineRun> = emptyList(),
    val requiresPassing: String? = null,
    val prerequisiteMet: Boolean? = null,
) {
    val ready get() = requiresPassing == null || prerequisiteMet == true

    fun requirement(catalog: List<CodeRoutine>): String? =
        requiresPassing?.let { id ->
            val source = catalog.singleOrNull { it.id == id }?.name ?: id
            if (ready) "Passed · $source" else "Run $source and wait for passing checks before starting."
        }

    val history get() = recentRuns.filter { it.id.matches(SESSION_ID) }.distinctBy { it.id }.take(MAX_RUNS)

    val checksOnly get() = kind == "checks"

    fun target(access: CodeCapabilities?): CodeTarget? {
        if (access?.supported != true || !access.routines || revision.isBlank() || id.isBlank()) return null
        if (!checksOnly && (kind !in setOf("review", "maintenance") || model.isNullOrBlank() || prompt.isBlank())) return null
        return access.targets.singleOrNull { it.id == targetId }
    }

    // The backend binds the revision to its approved definition. Clients never send arbitrary prompts or target overrides.
    internal fun payload(
        requestId: String,
        extra: JsonObjectBuilder.() -> Unit = {},
    ) = buildJsonObject {
        put("id", id)
        put("revision", revision)
        put("requestId", requestId)
        extra()
    }.toString()
}

private const val MAX_RUNS = 5
private val SESSION_ID = Regex("[A-Za-z0-9_-]{1,128}")

@Serializable
data class RoutineRun(
    val id: String,
    val state: String,
    val updatedAt: String,
    val savedChecks: String = "unknown",
) {
    val checkLabel get() =
        when (savedChecks) {
            "passed" -> "Checks passed"
            "failed" -> "Checks failed"
            else -> "No check result"
        }
}

@Serializable
data class CodeSchedule(
    val id: String,
    val nextAt: String,
    val remaining: Int,
    val intervalMinutes: Int,
)

/** The Code-only app has no scheduling UI. The server also verifies Assistant's authenticated session. */
class ScheduleChange private constructor(
    val routine: CodeRoutine,
    private val interval: Int?,
    private val limit: Int?,
    private val cancelId: String?,
) {
    private val requestId = UUID.randomUUID().toString()

    internal fun payload() =
        routine.payload(requestId) {
            if (cancelId != null) {
                put("cancel", cancelId)
            } else {
                put("intervalMinutes", requireNotNull(interval))
                put("limit", requireNotNull(limit))
            }
        }

    companion object {
        val minutes = 60..10080
        val runs = 1..30

        fun create(
            routine: CodeRoutine,
            access: CodeCapabilities,
            intervalMinutes: Int,
            limit: Int,
        ): ScheduleChange {
            require(routine.target(access) != null && routine.schedule == null)
            require(intervalMinutes in minutes && limit in runs)
            return ScheduleChange(routine, intervalMinutes, limit, null)
        }

        fun cancel(
            routine: CodeRoutine,
            access: CodeCapabilities,
        ): ScheduleChange {
            require(routine.target(access) != null)
            val id = requireNotNull(routine.schedule).id
            require(id.isNotBlank())
            return ScheduleChange(routine, null, null, id)
        }
    }
}

fun CodeSession.canInspectCi(access: CodeCapabilities?) =
    access?.supported == true && access.canReview && access.ci && github && !pushed.isNullOrBlank()

@Serializable
data class HostedCi(
    val sha: String,
    val state: String,
    val checks: List<HostedCheck>,
    val truncated: Boolean = false,
)

@Serializable
data class HostedCheck(
    val name: String,
    val status: String,
)

fun ciLabel(value: String) =
    when (value) {
        "passed" -> "Passed"
        "pending" -> "Pending"
        "failed" -> "Failed"
        "skipped" -> "Skipped"
        else -> "Unknown"
    }
