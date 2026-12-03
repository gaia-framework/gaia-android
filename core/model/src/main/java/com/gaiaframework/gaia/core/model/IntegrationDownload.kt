package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class IntegrationDownload(
    val provider: String,
    val id: String,
) {
    init {
        require(provider in setOf("google", "microsoft") && ID.matches(id))
    }

    val path get() = "/integrations/$provider/downloads/$id"

    companion object {
        private val ID = Regex("[A-Za-z0-9_-]{32}")
        private val pathPattern = Regex("/integrations/(google|microsoft)/downloads/($ID)")

        fun parse(
            value: String?,
            endpoint: String,
        ): IntegrationDownload? {
            val path = value?.removePrefix(endpoint.trimEnd('/')) ?: return null
            val match = pathPattern.matchEntire(path) ?: return null
            return IntegrationDownload(match.groupValues[1], match.groupValues[2])
        }
    }
}

data class IntegrationFileAction(
    val file: IntegrationDownload,
    val name: String? = null,
)

private val markdownLink = Regex("""(?<!!)\[([^\]\r\n]{0,500})\]\(<?([^\s<>)]{1,2048})>?(?:\s+["'][^"'\r\n]{0,500}["'])?\)""")
private val whitespace = Regex("""\s+""")

fun integrationFileActions(
    content: List<RunContent>,
    endpoint: String,
): List<IntegrationFileAction> {
    val files = linkedMapOf<IntegrationDownload, IntegrationFileAction>()
    for (item in content) {
        if (item.type == "text") {
            addTextFiles(item.text.orEmpty(), endpoint, files)
        } else {
            val receipt = item.integrationReceipt(endpoint) ?: continue
            if (files[receipt.file]?.name == null) files[receipt.file] = receipt
        }
    }
    return files.values.toList()
}

private fun addTextFiles(
    text: String,
    endpoint: String,
    files: MutableMap<IntegrationDownload, IntegrationFileAction>,
) {
    for (match in markdownLink.findAll(text)) {
        val ref = IntegrationDownload.parse(match.groupValues[2], endpoint) ?: continue
        files[ref] = IntegrationFileAction(ref, match.groupValues[1].takeIf { it.isNotBlank() })
    }
    for (path in IntegrationDownloadLinks.paths(text)) {
        IntegrationDownload.parse(path, endpoint)?.let { files.putIfAbsent(it, IntegrationFileAction(it)) }
    }
    for (word in text.split(whitespace)) {
        IntegrationDownload.parse(word.withoutMatchingQuotes(), endpoint)?.let { files.putIfAbsent(it, IntegrationFileAction(it)) }
    }
}

private fun String.withoutMatchingQuotes(): String =
    if (length > 1 && first() == last() && first() in "\u0027\"\u0060") substring(1, lastIndex) else this

private fun RunContent.integrationReceipt(endpoint: String): IntegrationFileAction? {
    if (type != "tool_invocation" || status != "completed") return null
    val result = (displayResult as? JsonObject)?.get("value") as? JsonObject
    if (result?.stringValue("status") != "download_ready") return null
    val download = result["download"] as? JsonObject ?: return null
    return IntegrationDownload
        .parse(download.stringValue("url"), endpoint)
        ?.takeIf { it.id == download.stringValue("id") }
        ?.let { IntegrationFileAction(it, download.stringValue("name")?.take(200)) }
}

private fun JsonObject.stringValue(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
