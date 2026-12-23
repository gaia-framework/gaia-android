package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Only reviewed, content-free fields may be written to a shared file. */
@Serializable
data class RunEvaluationSampleDto(
    val version: Int,
    val status: String,
    val partial: Boolean,
    val tools: List<Tool>,
    val approvals: List<String>,
    val children: List<String>,
    val durationMs: Long? = null,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val reportedCostMicroUnits: Long? = null,
    val compactions: Int? = null,
    val team: Team? = null,
) {
    fun export(): String = Json.encodeToString(serializer(), this)

    @Serializable
    data class Tool(
        val tool: String,
        val status: String,
    )

    @Serializable
    data class Team(
        val status: String,
        val tasks: Int,
        val accepted: Int,
        val abandoned: Int,
        val attempts: Int,
        val retries: Int,
        val dependencies: Int,
        val messages: Int,
        val delivered: Int,
        val tree: Tree,
    )

    @Serializable
    data class Tree(
        val partial: Boolean,
        val inputTokens: Long? = null,
        val outputTokens: Long? = null,
        val reportedCostMicroUnits: Long? = null,
    )
}
