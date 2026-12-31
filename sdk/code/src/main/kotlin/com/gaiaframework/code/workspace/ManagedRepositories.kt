package com.gaiaframework.code

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

const val REPOSITORY_QUERY_LIMIT = 100

@Serializable
data class GitHubRepository(
    val repository: String,
    val repositoryId: String,
    val branch: String,
    @SerialName("private") val isPrivate: Boolean,
    val targetId: String? = null,
    val revision: String? = null,
    val updatedAt: String? = null,
) {
    init {
        require(repository.split('/').let { it.size == 2 && it.all(String::isNotBlank) } && repository.none(Char::isISOControl))
        require(repositoryId.isNotBlank() && repositoryId.all { it in '0'..'9' })
        require(branch.isNotBlank() && branch.none(Char::isISOControl))
        if (targetId != null) {
            require(targetId.isNotBlank() && targetId != CHAT_TARGET && targetId.none(Char::isISOControl))
            require(!updatedAt.isNullOrBlank() && revision?.matches(sha) == true)
        }
    }

    private companion object {
        val sha = Regex("[0-9a-fA-F]{40}")
    }
}

@Serializable
data class ManagedRepositories(
    val connected: Boolean,
    val imported: List<GitHubRepository>,
    val available: List<GitHubRepository>,
    val page: Int,
    val hasMore: Boolean,
    val limit: Int,
) {
    init {
        require(page > 0 && limit >= 0)
        require(imported.all { it.targetId != null } && imported.distinctBy { it.targetId }.size == imported.size)
        require(available.distinctBy { it.repositoryId }.size == available.size)
    }

    fun isImported(item: GitHubRepository): Boolean = imported.any { it.repositoryId == item.repositoryId }

    fun permits(change: RepositoryChange): Boolean =
        when (change.operation) {
            RepositoryOperation.IMPORT ->
                connected && imported.size < limit && change.item in available && !isImported(change.item)
            RepositoryOperation.REFRESH -> connected && change.item in imported
            RepositoryOperation.REMOVE -> change.item in imported
        }
}

enum class RepositoryOperation {
    IMPORT,
    REFRESH,
    REMOVE,
}

/** Pin the reviewed GitHub identity for imports and the exact workspace revision for other changes. */
data class RepositoryChange(
    val operation: RepositoryOperation,
    val item: GitHubRepository,
) {
    internal fun payload() =
        buildJsonObject {
            put("action", operation.name.lowercase())
            if (operation == RepositoryOperation.IMPORT) {
                require(item.targetId == null)
                put("repository", item.repository)
                put("repositoryId", item.repositoryId)
            } else {
                put("targetId", requireNotNull(item.targetId))
                put("revision", requireNotNull(item.revision))
            }
        }.toString()
}
