package com.gaiaframework.gaia.feature.tasks

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class WorkflowLookup<T>(
    val value: T? = null,
    val failed: Boolean = false,
)

@Composable
internal fun <T> workflowLookup(
    vararg keys: Any?,
    read: suspend () -> T,
): WorkflowLookup<T> {
    var result by remember(*keys) { mutableStateOf(WorkflowLookup<T>()) }
    LaunchedEffect(*keys) {
        result =
            try {
                WorkflowLookup(read())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                WorkflowLookup(failed = true)
            }
    }
    return result
}

internal data class OptionPage<T>(
    val values: List<T>,
    val more: String?,
    val identity: (T) -> String,
) {
    fun merge(previous: List<T>) = (previous + values).distinctBy(identity)
}

@Composable
internal fun <T> PagedWorkflowOptions(
    query: String,
    scope: Any?,
    title: String,
    load: suspend (String?, String?) -> OptionPage<T>,
    show: @Composable (List<T>) -> Unit,
) {
    var cursor by remember(query, scope) { mutableStateOf<String?>(null) }
    var prior by remember(query, scope) { mutableStateOf(emptyList<T>()) }
    var retry by remember(query, scope, cursor) { mutableIntStateOf(0) }
    val result =
        workflowLookup(scope, query, cursor, retry) {
            if (query.isNotBlank() && cursor == null) delay(200)
            load(query.trim().ifEmpty { null }, cursor)
        }
    val page = result.value
    val choices = page?.merge(prior) ?: prior
    if (page == null) {
        if (result.failed) {
            TextButton(onClick = { retry++ }) { Text("Retry loading " + title) }
        } else {
            Text("Loading " + title + "…")
        }
    } else if (choices.isEmpty()) {
        Text("No matching " + title + ".")
    }
    show(choices)
    page?.more?.let { next ->
        TextButton(onClick = {
            prior = choices
            cursor = next
        }) { Text("More " + title) }
    }
}
