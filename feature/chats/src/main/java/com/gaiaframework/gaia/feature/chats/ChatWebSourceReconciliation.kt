package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.MessageWebSources
import kotlinx.serialization.json.JsonElement

/** Sparse updates preserve metadata only while the canonical answer keeps its identity. */
internal object ChatWebSourceReconciliation {
    fun complete(
        previous: MessageWebSources?,
        previousId: String?,
        incomingId: String?,
        incoming: JsonElement?,
    ): MessageWebSources? {
        val sources = MessageWebSources.fromJson(incoming)

        if (sources != null) return sources

        return previous.takeUnless { previousId != null && incomingId != null && incomingId != previousId }
    }
}
