package com.gaiaframework.code

import kotlinx.serialization.Serializable

/** Both fields must be explicit, including when revoking the last permission. */
@Serializable
data class SessionPermissions(
    val debug: Boolean,
    val autoApprove: Boolean,
) {
    val enabled get() = debug || autoApprove

    companion object {
        val Off = SessionPermissions(debug = false, autoApprove = false)
    }
}

/** Search the authorized catalog locally, retaining the wire ID and configured order. */
fun List<String>.matchingModels(query: String): List<String> {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
    return if (terms.isEmpty()) this else filter { model -> terms.all { model.contains(it, ignoreCase = true) } }
}
