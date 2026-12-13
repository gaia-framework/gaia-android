package com.gaiaframework.gaia.core.domain.companion

import com.gaiaframework.gaia.core.model.CompanionPreferences
import kotlinx.serialization.json.JsonObject

interface CompanionService {
    suspend fun load(): CompanionPreferences

    fun save(preferences: CompanionPreferences)

    suspend fun decide(
        voice: Boolean,
        id: String,
        request: JsonObject,
    ): JsonObject
}
