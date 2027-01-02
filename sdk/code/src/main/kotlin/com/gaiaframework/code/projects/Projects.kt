package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class CodeProjects(
    val version: Long,
    val projects: List<CodeProject>,
    val items: List<Membership>,
    val linkedChecks: List<LinkedCheck> = emptyList(),
    val checkBatch: List<LinkedCheck> = emptyList(),
) {
    private val bySession by lazy { items.associateBy { it.sessionId } }

    val validCheckBatch get() =
        checkBatch.size in 2..8 &&
            checkBatch.distinctBy { it.sessionId }.size == checkBatch.size &&
            checkBatch.distinctBy { it.requestId }.size == checkBatch.size &&
            checkBatch.all { it.sessionId.isNotBlank() && it.requestId.isNotBlank() && it.version > 0 && it.revision.isNotBlank() }

    fun item(id: String) = bySession[id]

    fun archived(session: CodeSession) = !session.active && item(session.id)?.archivedVersion == session.version
}

@Serializable
data class LinkedCheck(
    val sessionId: String,
    val version: Long,
    val revision: String,
    val requestId: String,
) {
    fun matches(session: CodeSession) =
        requestId.isNotBlank() && sessionId == session.id && version == session.version && revision == session.review?.revision
}

@Serializable
data class CodeProject(
    val id: String,
    val name: String,
    val pinned: Boolean,
)

@Serializable
data class Membership(
    val sessionId: String,
    val pinned: Boolean,
    val projectId: String? = null,
    val archivedVersion: Long? = null,
    val acknowledgedFailureId: String? = null,
)

sealed class ProjectChange {
    /** Send only the versions and revisions reviewed by the caller. Request IDs come from the server. */
    class SaveCheckBatch(
        sessions: List<CodeSession>,
    ) : ProjectChange() {
        internal val reviews =
            sessions.map { row ->
                val revision = row.review?.revision
                require(row.id.isNotBlank() && row.version > 0 && row.state == "review")
                require(!revision.isNullOrBlank() && row.queuedPrompt.isNullOrEmpty())
                buildJsonObject {
                    put("sessionId", row.id)
                    put("version", row.version)
                    put("revision", revision)
                }
            }

        init {
            require(sessions.size in 2..8 && sessions.distinctBy { it.id }.size == sessions.size)
        }
    }

    data object ForgetCheckBatch : ProjectChange()

    class LinkChecks(
        val first: String,
        val second: String,
    ) : ProjectChange() {
        init {
            require(first.isNotBlank() && second.isNotBlank() && first != second)
        }
    }

    data object UnlinkChecks : ProjectChange()

    class Create(
        val name: String,
    ) : ProjectChange()

    class Rename(
        val projectId: String,
        val name: String,
    ) : ProjectChange()

    class Remove(
        val projectId: String,
    ) : ProjectChange()

    class Assign(
        val sessionId: String,
        val projectId: String?,
    ) : ProjectChange()

    class Pin(
        val sessionId: String,
        val pinned: Boolean,
    ) : ProjectChange()

    class Archive(
        val session: CodeSession,
        val archived: Boolean,
    ) : ProjectChange() {
        init {
            require(!session.active && session.version > 0)
        }
    }

    class AcknowledgeFailure(
        val sessionId: String,
        val failureId: String,
        val acknowledged: Boolean,
    ) : ProjectChange() {
        init {
            require(sessionId.isNotBlank() && failureId.isNotBlank())
        }
    }

    class PinProject(
        val projectId: String,
        val pinned: Boolean,
    ) : ProjectChange()

    internal fun payload(version: Long) =
        buildJsonObject {
            put("version", version)
            when (val change = this@ProjectChange) {
                is SaveCheckBatch -> {
                    put("action", "saveCheckBatch")
                    put("reviews", buildJsonArray { change.reviews.forEach { add(it) } })
                }
                ForgetCheckBatch -> put("action", "forgetCheckBatch")
                is LinkChecks -> {
                    put("action", "linkChecks")
                    put(
                        "sessionIds",
                        buildJsonArray {
                            add(change.first)
                            add(change.second)
                        },
                    )
                }
                UnlinkChecks -> put("action", "unlinkChecks")
                is Create -> {
                    put("action", "create")
                    put("name", change.name.trim())
                }
                is Rename -> {
                    put("action", "rename")
                    put("projectId", change.projectId)
                    put("name", change.name.trim())
                }
                is Remove -> {
                    put("action", "remove")
                    put("projectId", change.projectId)
                }
                is Assign -> {
                    put("action", "assign")
                    put("sessionId", change.sessionId)
                    put("projectId", change.projectId)
                }
                is Pin -> {
                    put("action", "pin")
                    put("sessionId", change.sessionId)
                    put("pinned", change.pinned)
                }
                is Archive -> {
                    put("action", "archive")
                    put("sessionId", change.session.id)
                    put("sessionVersion", change.session.version)
                    put("archived", change.archived)
                }
                is AcknowledgeFailure -> {
                    put("action", "acknowledgeFailure")
                    put("sessionId", change.sessionId)
                    put("failureId", change.failureId)
                    put("acknowledged", change.acknowledged)
                }
                is PinProject -> {
                    put("action", "pinProject")
                    put("projectId", change.projectId)
                    put("pinned", change.pinned)
                }
            }
        }.toString()
}
