package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectChat
import com.gaiaframework.gaia.core.model.ProjectChoice
import com.gaiaframework.gaia.core.model.ProjectContextItem
import com.gaiaframework.gaia.core.model.ProjectDraft

interface ProjectsRepository {
    suspend fun list(): List<Project>

    suspend fun save(original: Project?, draft: ProjectDraft): Project

    suspend fun pin(project: Project): Project

    suspend fun delete(id: String)

    suspend fun chats(): List<ProjectChat>

    suspend fun assistants(): List<ProjectChoice>

    suspend fun models(): List<ProjectChoice>

    suspend fun createChat(project: String, model: String, assistant: String?): String

    suspend fun move(chat: String, project: String?)

    suspend fun memories(project: String): List<ProjectContextItem>

    suspend fun documents(project: String): List<ProjectContextItem>

    suspend fun moveEntry(id: String, document: Boolean, destination: String?)

    suspend fun deleteEntry(id: String, document: Boolean)

    suspend fun original(id: String): ByteArray

    suspend fun retry(id: String)

    suspend fun upload(project: String, name: String, bytes: ByteArray)

    suspend fun remember(project: String, content: String)
}
