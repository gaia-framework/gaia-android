package com.gaiaframework.code

import kotlinx.serialization.Serializable

@Serializable
data class CodeFile(
    val path: String,
    val status: String,
    val previous: String? = null,
)

@Serializable
data class CodeComment(
    val body: String,
    val revision: String,
    val path: String? = null,
    val line: Int? = null,
)

/** Intentionally no generated toString, persistence or clipboard support. */
@Serializable
class CodePairing(
    val code: String,
    val expiresAt: String,
)

enum class CodeAction(
    val wireName: String,
) {
    RERUN("rerun"),
    COMMENT("comment"),
    COMMIT("commit"),
    PUSH("push"),
    DRAFT("draft"),
    READY("ready"),
    MERGE("merge"),
    ;

    fun available(
        session: CodeSession,
        capabilities: CodeCapabilities,
    ): Boolean {
        val review = session.review ?: return false
        if (!capabilities.supported || !capabilities.canReview || wireName !in capabilities.actions) return false
        if (this == RERUN && session.checkConfigured == false) return false
        if (session.state == "failed") return this == RERUN && session.recoverableCheck(capabilities)
        if (session.state != "review" || review.revision.isBlank()) return false
        if (this == RERUN && capabilities.failureRecovery && session.failure?.outcome in setOf("unconfigured", "unknown")) return false
        if (session.accessMode == "read" && this != COMMENT) return false
        if (this == RERUN || this == COMMENT) return true
        if (review.truncated || review.checks.isEmpty() || review.checks.any { it.status != "passed" }) return false
        if (session.mergedSha != null) return false
        if (this == COMMIT) return session.commitRevision != review.revision && review.diff.isNotBlank()
        return canPublish(session, capabilities, review.revision)
    }

    private fun canPublish(
        session: CodeSession,
        capabilities: CodeCapabilities,
        revision: String,
    ): Boolean {
        val sha = session.commitSha?.takeIf { it.isNotBlank() } ?: return false
        if (session.destination.isNullOrBlank()) return false
        if (session.commitRevision != null && session.commitRevision != revision) return false
        val target = capabilities.targets.singleOrNull { it.id == session.targetId }
        if (session.targetId != null && target == null) return false
        if (!session.github) return this == PUSH && target?.local != true && session.pushed != sha
        if (target == null || target.branch.isBlank() || session.commitRevision != revision) return false
        if (!permittedOnGitHub(session, target, capabilities)) return false
        if (this == PUSH) return session.pushed != sha
        if (session.pushed != sha) return false
        return when (this) {
            DRAFT -> session.pullRequest == null
            READY -> !session.pullRequest.isNullOrBlank() && !session.pullRequestReady
            MERGE -> !session.pullRequest.isNullOrBlank() && session.pullRequestReady
            else -> false
        }
    }

    private fun permittedOnGitHub(
        session: CodeSession,
        target: CodeTarget,
        capabilities: CodeCapabilities,
    ): Boolean {
        val actions = session.githubActions
        // Servers without per-session permissions only support hosted publication in Assistant.
        if (actions == null) return !capabilities.interactive && !target.local && (this == PUSH || this == DRAFT)
        return wireName in actions && validTaskBranch(session.branch, session.baseBranch ?: target.branch)
    }
}

/** The decision stays bound to the exact snapshot the user saw, including its destination. */
class CodeDecision(
    val session: CodeSession,
    val action: CodeAction,
    capabilities: CodeCapabilities,
    val body: String? = null,
    val path: String? = null,
    val line: Int? = null,
) {
    init {
        require(action.available(session, capabilities))
        when (action) {
            CodeAction.COMMENT -> {
                require(!body.isNullOrBlank())
                require(path == null || session.review?.files?.any { it.path == path } == true)
                require(line == null || path != null && line > 0)
            }
            CodeAction.COMMIT -> require(!body.isNullOrBlank() && path == null && line == null)
            CodeAction.DRAFT -> require(draftTitleValid(body) && path == null && line == null)
            CodeAction.MERGE -> require(body == session.branch && path == null && line == null)
            else -> require(body == null && path == null && line == null)
        }
    }

    companion object {
        fun draftTitleValid(body: String?): Boolean = !body.isNullOrBlank() && body.length <= 200 && body.none { it == '\n' || it == '\r' }
    }
}
