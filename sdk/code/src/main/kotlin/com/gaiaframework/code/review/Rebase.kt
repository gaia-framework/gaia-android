package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

fun CodeSession.canRebase(access: CodeCapabilities) =
    access.rebase &&
        accessMode != "read" &&
        managed(access) &&
        taskBranchMatches(access) &&
        !commitSha.isNullOrBlank() &&
        pushed == null &&
        pullRequest == null &&
        !commitRevision.isNullOrBlank() &&
        review?.revision == commitRevision &&
        queuedPrompt == null &&
        interruptedBase == null

private fun CodeSession.taskBranchMatches(access: CodeCapabilities): Boolean {
    val base = access.targets.singleOrNull { it.id == targetId }?.branch ?: return false
    return branch == "gaia/$id" || access.customBranches && validTaskBranch(branch, baseBranch ?: base)
}

@Serializable
data class RebaseConflict(
    val id: String,
    val kind: String,
    val paths: List<String>,
)

@Serializable
data class RebasePreview(
    val head: String,
    val base: String,
    val target: String,
    val commits: Int,
    val ready: Boolean,
    val conflicts: List<RebaseConflict> = emptyList(),
) {
    val upToDate get() = base == target

    internal fun checked(
        session: CodeSession,
        prior: RebasePlan? = null,
    ): RebasePreview {
        val old = prior?.preview
        if (head != session.commitSha ||
            base.isBlank() ||
            session.review?.base?.let { it != base } == true ||
            target.isBlank() ||
            commits < 0 ||
            upToDate &&
            !ready ||
            ready != conflicts.isEmpty() ||
            old != null &&
            (old.head != head || old.base != base || old.target != target || old.commits != commits) ||
            conflicts.any { it.id in prior?.choices.orEmpty() } ||
            conflicts.distinctBy { it.id }.size != conflicts.size ||
            conflicts.any {
                it.id.isBlank() ||
                    it.kind !in setOf("rename", "binary", "text") ||
                    it.paths.isEmpty() ||
                    it.paths.any(String::isBlank)
            }
        ) {
            throw CodeFailure(409)
        }
        return this
    }
}

enum class RebaseSide(
    val wire: String,
) {
    TASK("task"),
    TARGET("target"),
}

/** Each preview is bound to the original reviewed commit and the full set of previous conflict choices. */
class RebasePlan internal constructor(
    val task: CodeSession,
    val preview: RebasePreview,
    val choices: Map<String, RebaseSide> = emptyMap(),
) {
    val complete get() = preview.conflicts.all { it.id in choices }

    fun choose(
        id: String,
        side: RebaseSide,
    ): RebasePlan {
        require(!preview.ready && preview.conflicts.any { it.id == id })
        return RebasePlan(task, preview, choices + (id to side))
    }

    internal fun payload(apply: Boolean) =
        buildJsonObject {
            require(!preview.upToDate && preview.ready == apply && complete && (apply || preview.conflicts.isNotEmpty()))
            put("head", preview.head)
            put("base", preview.base)
            put("target", preview.target)
            put("version", task.version)
            put("revision", requireNotNull(task.review).revision)
            put("requestId", UUID.randomUUID().toString())
            put("apply", apply)
            put(
                "choices",
                buildJsonArray {
                    choices.forEach { (id, side) ->
                        add(
                            buildJsonObject {
                                put("id", id)
                                put("side", side.wire)
                            },
                        )
                    }
                },
            )
        }.toString()
}
