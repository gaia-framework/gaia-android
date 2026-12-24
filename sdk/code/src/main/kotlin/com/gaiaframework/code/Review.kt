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
    ;

    fun available(
        session: CodeSession,
        capabilities: CodeCapabilities,
    ): Boolean {
        val review = session.review ?: return false
        if (!capabilities.supported || !capabilities.canReview || wireName !in capabilities.actions) return false
        if (session.state != "review" || review.revision.isBlank()) return false
        if ((this == COMMIT || this == PUSH) && (review.checks.isEmpty() || review.checks.any { it.status != "passed" })) {
            return false
        }
        return when (this) {
            COMMIT -> !review.truncated && review.diff.isNotBlank()
            PUSH ->
                !review.truncated &&
                    !session.destination.isNullOrBlank() &&
                    !session.commitSha.isNullOrBlank() &&
                    capabilities.targets.none { it.id == session.targetId && it.local }
            else -> true
        }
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
            else -> require(body == null && path == null && line == null)
        }
    }
}
