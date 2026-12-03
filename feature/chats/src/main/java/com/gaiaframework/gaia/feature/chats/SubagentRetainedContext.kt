package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.normalizeSubagentName

/** Partial legacy responses must not erase immutable context already observed in this scope. */
internal fun Subagent.retainingKnownContext(prior: Subagent?): Subagent =
    if (prior?.id == id && prior.conversationId == conversationId) {
        copy(
            name =
                name?.let(::normalizeSubagentName)?.takeIf(String::isNotEmpty)
                    ?: prior.name?.let(::normalizeSubagentName)?.takeIf(String::isNotEmpty),
            assignment = assignment ?: prior.assignment,
        )
    } else {
        this
    }
