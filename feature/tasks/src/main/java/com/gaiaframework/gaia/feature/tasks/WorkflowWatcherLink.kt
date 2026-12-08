package com.gaiaframework.gaia.feature.tasks

import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowBindingOrigin
import kotlinx.serialization.json.JsonPrimitive

internal data class WorkflowWatcherLink(
    val watcherId: String,
    val checkId: String?,
) {
    val route: String get() = checkId?.let { "watchers/$watcherId/checks/$it" } ?: "watchers?watcher=$watcherId"
}

private val safeIdentifier = Regex("[A-Za-z0-9_:-][A-Za-z0-9._:-]{0,159}")

internal fun WorkflowBindingOrigin.watcherLink(bindings: List<WorkflowBinding>): WorkflowWatcherLink? {
    if (!safeIdentifier.matches(sourceId)) return null
    watcherCheckId?.let { return it.exactLink(sourceId) }
    val source =
        bindings
            .find { row ->
                row.id == id && row.source["kind"] == JsonPrimitive("watcher") && row.source["id"] == JsonPrimitive(sourceId)
            }?.source ?: return null
    return when (source["mode"]) {
        null, JsonPrimitive("per-match") -> eventId.exactLink(sourceId)
        JsonPrimitive("per-item") -> WorkflowWatcherLink(sourceId, null)
        else -> null
    }
}

private fun String.exactLink(watcherId: String) = takeIf(safeIdentifier::matches)?.let { WorkflowWatcherLink(watcherId, it) }
