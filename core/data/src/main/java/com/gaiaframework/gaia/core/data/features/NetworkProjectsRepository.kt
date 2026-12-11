package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.MAX_PROJECT_DOCUMENT_BYTES
import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectChat
import com.gaiaframework.gaia.core.model.ProjectChoice
import com.gaiaframework.gaia.core.model.ProjectContextItem
import com.gaiaframework.gaia.core.model.ProjectDraft
import com.gaiaframework.gaia.core.network.ProjectDto
import com.gaiaframework.gaia.core.network.ProjectsApi
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

private fun ProjectDto.domain() = Project(id, name, instructions, memoryMode, pinned, revision, defaultAssistantId)

class NetworkProjectsRepository
    @Inject
    constructor(
        private val api: ProjectsApi,
    ) : ProjectsRepository {
        override suspend fun list() = api.list().map { it.domain() }

        override suspend fun save(
            original: Project?,
            draft: ProjectDraft,
        ): Project {
            val body =
                buildJsonObject {
                    put("name", draft.name.trim())
                    put("instructions", draft.instructions)
                    if (original == null) {
                        put("memoryMode", draft.memoryMode)
                        draft.assistantId?.let { put("defaultAssistantId", it) }
                    } else {
                        put("expectedRevision", original.revision)
                        if (draft.memoryMode == "project-only" && draft.memoryMode != original.memoryMode) {
                            put("memoryMode", draft.memoryMode)
                        }
                        put("defaultAssistantId", draft.assistantId?.let(::JsonPrimitive) ?: JsonNull)
                    }
                }
            return (if (original == null) api.create(body) else api.patch(original.id, body)).domain()
        }

        override suspend fun pin(project: Project) =
            api
                .patch(
                    project.id,
                    buildJsonObject {
                        put("pinned", !project.pinned)
                        put("expectedRevision", project.revision)
                    },
                ).domain()

        override suspend fun delete(id: String) = api.delete(id)

        override suspend fun chats() = api.chats().conversations.map { ProjectChat(it.id, it.title, it.projectId) }

        override suspend fun assistants() = api.assistants().assistants.map { ProjectChoice(it.id, it.name, it.model) }

        override suspend fun models() = api.models().models.map { ProjectChoice(it.id, it.displayName ?: it.name ?: it.id) }

        // Omission inherits the project Assistant. An empty UI choice explicitly opts out.
        override suspend fun createChat(
            project: String,
            model: String,
            assistant: String?,
        ) = api
            .chat(
                buildJsonObject {
                    put("projectId", project)
                    put("title", "New chat")
                    put("model", model)
                    if (assistant != null) {
                        put(
                            "assistantId",
                            if (assistant.isEmpty()) JsonNull else JsonPrimitive(assistant),
                        )
                    }
                },
            ).id

        override suspend fun move(
            chat: String,
            project: String?,
        ) = api.move(
            chat,
            buildJsonObject { put("projectId", project?.let(::JsonPrimitive) ?: JsonNull) },
        )

        override suspend fun memories(project: String): List<ProjectContextItem> =
            buildList {
                var cursor: String? = null
                do {
                    val page = api.memories(project, cursor)
                    addAll(page.memories.map { ProjectContextItem(it.id, it.content) })
                    cursor = page.nextCursor
                } while (cursor != null)
            }

        override suspend fun documents(project: String): List<ProjectContextItem> =
            buildList {
                do {
                    val page = api.documents(project, size)
                    addAll(
                        page.items.map {
                            ProjectContextItem(
                                it.id,
                                it.sourceName ?: "Reference",
                                it.status,
                                it.originalAvailable,
                            )
                        },
                    )
                } while (page.hasMore && page.items.isNotEmpty())
            }

        override suspend fun remember(
            project: String,
            content: String,
        ) = api.remember(
            buildJsonObject {
                put("projectId", project)
                put("memory", content)
            },
        )

        override suspend fun moveEntry(
            id: String,
            document: Boolean,
            destination: String?,
        ) {
            val body =
                buildJsonObject {
                    put("projectId", destination?.let(::JsonPrimitive) ?: JsonNull)
                }
            if (document) api.moveDocument(id, body) else api.moveMemory(id, body)
        }

        override suspend fun deleteEntry(
            id: String,
            document: Boolean,
        ) {
            if (document) api.deleteDocument(id) else api.deleteMemory(id)
        }

        override suspend fun original(id: String) =
            api.original(id).readBoundedBytes(MAX_PROJECT_DOCUMENT_BYTES, "The document exceeds the 20 MiB download limit.")

        override suspend fun retry(id: String) = api.retry(id)

        override suspend fun upload(
            project: String,
            name: String,
            bytes: ByteArray,
        ) {
            val type =
                when (name.substringAfterLast('.').lowercase()) {
                    "pdf" -> "application/pdf"
                    "md" -> "text/markdown"
                    "txt" -> "text/plain"
                    else -> error("Choose a PDF, Markdown or plain text file.")
                }
            api.upload(
                MultipartBody.Part.createFormData(
                    "file",
                    name,
                    bytes.toRequestBody(type.toMediaType()),
                ),
                project.toRequestBody(),
            )
        }
    }
