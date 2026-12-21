package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class AnswerSelectionsDto(
    val revision: Long,
    val values: Map<String, String>,
)

@Serializable
data class ReviewPageDto(
    val items: List<ReviewItemDto>,
    val nextCursor: String? = null,
    val partial: List<String> = emptyList(),
)

@Serializable
data class ReviewItemDto(
    val source: String,
    val status: String,
    val conversationId: String? = null,
    val sourceId: String? = null,
    val title: String,
)
