package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

fun CodeSession.managed(access: CodeCapabilities): Boolean {
    val target = access.targets.singleOrNull { it.id == targetId } ?: return false
    return access.supported &&
        accessMode != "read" &&
        access.canReview &&
        access.interactive &&
        target.interactive &&
        !target.local &&
        state == "review" &&
        review != null
}

fun CodeSession.revisions() =
    (listOfNotNull(review?.base) + checkpoints + listOfNotNull(commitSha, review?.revision))
        .filter { it.isNotBlank() && it.length <= 64 }
        .distinct()

data class RevisionRange(
    val from: String,
    val to: String,
) {
    fun available(
        task: CodeSession,
        access: CodeCapabilities,
    ) = access.ranges && task.managed(access) && from != to && task.revisions().containsAll(listOf(from, to))
}

@Serializable
data class CodeExtension(
    val id: String,
    val targetId: String,
    val name: String,
    val revision: String,
    val image: String,
    val command: String,
)

fun CodeSession.extensions(access: CodeCapabilities) =
    if (managed(access)) {
        access.extensions.filter { it.targetId == targetId && it.revision.isNotBlank() && it.command.isNotBlank() }
    } else {
        emptyList()
    }

@Serializable
class GuestResult(
    val session: CodeSession,
    val output: String,
    val exitCode: Int,
) {
    val evidence by lazy { BrowserEvidence.read(output) }
}

@Serializable
class BrowserEvidence(
    val title: String,
    val url: String,
    val viewport: String,
    val width: Int,
    val content: Int,
    val missingAlt: Int,
    val jpeg: String? = null,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        internal fun read(value: String): BrowserEvidence? {
            if (value.length > 3000000 || !value.trimStart().startsWith("{")) return null
            return runCatching { json.decodeFromString<BrowserEvidence>(value) }.getOrNull()?.takeIf {
                it.url.startsWith("file:///work/") &&
                    it.viewport in setOf("phone", "tablet", "desktop") &&
                    it.width > 0 &&
                    it.content >= 0 &&
                    it.missingAlt >= 0
            }
        }
    }
}

@Serializable
class MergePreview(
    val path: String,
    val revision: String,
    val mergeRevision: String,
    val base: String,
    val ours: String,
    val theirs: String,
    val merged: String,
    val conflicts: Int,
) {
    fun validFor(requested: String) =
        requested == path && path.isNotBlank() && revision.isNotBlank() && mergeRevision.isNotBlank() && conflicts >= 0

    fun resolved(text: String) = !markers.containsMatchIn(text)

    companion object {
        private val markers = Regex("(?m)^(?:<{7} Current|[|]{7} Base|>{7} Incoming)\\r?$")
    }
}
