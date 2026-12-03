package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.TranscriptionOptions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

fun TranscriptionOptions.wireConfiguration(): JsonObject =
    buildJsonObject {
        put("model", model)
        prompt?.let { put("prompt", it) }
        keywords?.let { put("keywords", JsonArray(it.map(::JsonPrimitive))) }
        languages?.let { put("languages", JsonArray(it.map(::JsonPrimitive))) }
        mode?.let { put("mode", it) }
        diarization?.let { put("diarization", it) }
        timestamps?.let { put("timestamps", it) }
        delay?.let { put("delay", it) }
        turnDetection?.let { put("turnDetection", it) }
    }
