package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.MemoryEntry
import com.gaiaframework.gaia.core.model.MemoryPage
import com.gaiaframework.gaia.core.network.MemoryApi
import com.gaiaframework.gaia.core.network.dto.MemoryDto
import com.gaiaframework.gaia.core.network.dto.UpdateMemoryDto
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkMemoryRepository @Inject constructor(private val api: MemoryApi) : MemoryRepository {
    override suspend fun memories(query: String?, cursor: String?): MemoryPage {
        val response = api.memories(query, cursor = cursor)
        return MemoryPage(
            items = response.memories.map(::mapMemory),
            total = response.total,
            nextCursor = response.nextCursor,
        )
    }

    override suspend fun update(id: String, content: String): MemoryEntry =
        mapMemory(api.updateMemory(id, UpdateMemoryDto(content)).memory)

    override suspend fun delete(id: String) = api.deleteMemory(id)

    override suspend fun clear() {
        api.clearMemories()
    }

    private fun mapMemory(value: MemoryDto): MemoryEntry =
        MemoryEntry(
            id = value.id,
            content = value.content,
            summary = null,
            updatedAt = value.updatedAt ?: value.createdAt,
        )
}
