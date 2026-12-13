package com.gaiaframework.gaia.core.ui.companion

import com.gaiaframework.gaia.core.model.CompanionPreferences
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class Performance(
    val phase: String = "idle",
    val level: Float = 0f,
    val completed: Boolean = false,
    val interrupt: Int = 0,
    val direction: JsonObject? = null,
    val cueId: Int = 0,
    val preview: Boolean = false,
) {
    fun snapshot(preferences: CompanionPreferences): String =
        buildJsonObject {
            put("phase", phase)
            put("level", level.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f)
            put("style", preferences.style.name.lowercase())
            put("completed", completed)
            put("interrupt", interrupt)
            put("preview", preview)
            direction?.let {
                put("direction", it)
                put("cueId", cueId)
            }
        }.toString()
}
