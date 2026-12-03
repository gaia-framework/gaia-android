package com.gaiaframework.gaia.feature.chats

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Keep every field and full string, including email bodies and attachment metadata, visible before approval. */
internal fun approvalPayloadText(value: JsonElement): String = approvalJson.encodeToString(JsonElement.serializer(), value)

private val approvalJson = Json { prettyPrint = true }
