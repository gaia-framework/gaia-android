package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.ui.LocalChatContentInteraction

@Composable
internal fun Hint(value: String) {
    if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Label(value: String) {
    if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun AnswerCard(
    row: String,
    surface: Surface,
    newer: String?,
) {
    val first = surface.parts.first()
    val session = LocalAnswers.current
    val scope = rememberCoroutineScope()
    val actions = LocalAnswerActions.current
    val pauseFollowing = LocalChatContentInteraction.current
    var plain by remember(row, first.invocation) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    surface.title,
                    Modifier.padding(end = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton({
                    pauseFollowing()
                    plain = !plain
                }) { Text(if (plain) "Interactive view" else "Text view") }
                surface.previous.firstOrNull()?.key?.messageId?.let { id ->
                    TextButton({ actions.jump(id) }) { Text("Previous version") }
                }
                newer?.let { id -> TextButton({ actions.jump(id) }) { Text("Newer version") } }
            }
            surface.parts.forEach { part ->
                key(row, part.invocation) {
                    val store = remember(session) { session?.store(row, part) ?: AnswerStore(scope, null) }
                    LaunchedEffect(store, part) { store.connect(part, surface.previous) }
                    val state by store.state.collectAsStateWithLifecycle()
                    val document = part.document
                    val resolved = remember(document, state.inputs) { document.resolve(state.inputs) }
                    if (plain) {
                        AnswerText(resolved)
                    } else {
                        val tree = Tree(resolved, document.nodes, store::change)
                        tree.children[""].orEmpty().forEach { AnswerBlock(it, tree) }
                    }
                    if (document.nodes.any(Block::persists)) SaveNotice(state, store)
                }
            }
        }
    }
}

@Composable
private fun AnswerText(resolved: List<Block>) {
    for (node in resolved) {
        Label(node.label)
        when (node.kind) {
            "checklist" ->
                node.items.forEachIndexed { i, item ->
                    Text((if (node.value.getOrNull(i) == '1') "Done · " else "To do · ") + item.line())
                }
            "checkbox" -> Text(if (node.value == "true") "Checked" else "Unchecked")
            "options", "select" -> {
                val selected = node.items.indexOfFirst { it.value == node.value }
                node.items.forEachIndexed { index, item ->
                    Text((if (index == selected) "Selected · " else "") + item.line())
                }
            }
            else -> PlainValues(node)
        }
    }
}

@Composable
private fun PlainValues(node: Block) {
    val layoutSize = node.kind in layouts && node.value.toIntOrNull() != null
    val reminderAction = node.kind == "button" && node.value == "create_tasks"
    if (node.value.isNotBlank() && !layoutSize && !reminderAction) Text(node.value)
    node.items.forEach { Text(it.line()) }
}

private fun SaveStatus.notice(): String =
    when (this) {
        SaveStatus.Local -> "Choices stay in this view until the reply is saved."
        SaveStatus.Loading -> "Loading choices…"
        SaveStatus.Ready -> "Selections save privately. Text and dates stay in this view."
        SaveStatus.Saving -> "Saving choices…"
        SaveStatus.Saved -> "Choices saved privately"
        SaveStatus.Conflict -> "Choices changed on another device. Load the latest to replace your local selections."
        SaveStatus.Error -> "Couldn’t sync your choices."
    }

@Composable
private fun SaveNotice(
    state: ChoiceState,
    store: AnswerStore,
) {
    val status = state.status
    if (status == SaveStatus.Conflict || status == SaveStatus.Error) {
        Text(
            status.notice(),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        Hint(status.notice())
    }
    when (status) {
        SaveStatus.Conflict -> TextButton(store::retry) { Text("Load latest") }
        SaveStatus.Error -> TextButton(store::retry) { Text("Retry") }
        SaveStatus.Saved, SaveStatus.Ready -> TextButton(store::reset) { Text("Reset choices") }
        else -> Unit
    }
}

internal class Tree(
    val nodes: List<Block>,
    val originals: List<Block>,
    val change: (String, String) -> Unit,
) {
    val children = nodes.groupBy(Block::parent)
    val hasControls = originals.any { it.kind in controls }
}

@Composable
@Suppress("CyclomaticComplexMethod") // Keep the fixed catalog dispatch explicit and exhaustive.
private fun AnswerBlock(
    node: Block,
    tree: Tree,
    titled: Boolean = false,
) {
    key(node.id) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val original = tree.originals.first { it.id == node.id }
            val displayed = if (titled && (node.kind in layouts || node.kind in setOf("text", "markdown"))) node.copy(label = "") else node
            when (node.kind) {
                in layouts -> Layout(displayed, tree)
                in controls, "checklist" -> InputBlock(node, original) { tree.change(node.id, it) }
                in charts -> Chart(node, tree.hasControls && original.items.none { '{' in it.value })
                "table" -> AnswerTable(node, tree.nodes.getOrNull(tree.nodes.indexOf(node) - 1))
                "timeline", "diagram" -> Steps(node)
                "quiz" -> Quiz(node)
                "comparison" -> Comparison(node)
                in connected -> Connected(node, original)
                else -> CopyBlock(displayed)
            }
        }
    }
}

@Composable
private fun InlineItem(
    item: AnswerItem,
    titled: Boolean,
) {
    Column {
        if (!titled) Label(item.label)
        if (item.value.isNotBlank()) Text(item.value)
        Hint(item.detail)
    }
}

@Composable
private fun Layout(
    node: Block,
    tree: Tree,
) {
    val children = tree.children[node.id].orEmpty()
    val names = children.map { it.label }.ifEmpty { node.items.map { it.label } }
    val cell: @Composable (Int) -> Unit = { index ->
        val titled = node.kind in setOf("tabs", "accordion")
        val child = children.getOrNull(index)
        if (child != null) AnswerBlock(child, tree, titled) else InlineItem(node.items[index], titled)
    }
    val body: @Composable () -> Unit = {
        Label(node.label)
        if (node.kind == "card" || node.value.toIntOrNull() == null) Hint(node.value)
        when (node.kind) {
            "tabs", "accordion" -> Panels(names, node.kind == "tabs", cell)
            "row", "grid" -> Cells(names.size, node.value.toIntOrNull(), cell)
            else -> names.indices.forEach { cell(it) }
        }
    }
    if (node.kind == "card") {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { body() }
        }
    } else {
        body()
    }
}

@Composable
private fun Cells(
    size: Int,
    requested: Int?,
    cell: @Composable (Int) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minCell = 148f * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val available = ((maxWidth.value + 12f) / (minCell + 12f)).toInt().coerceIn(1, 3)
        val width = (requested ?: size).coerceIn(1, available)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (chunk in (0 until size).chunked(width)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    chunk.forEach { Box(Modifier.weight(1f)) { cell(it) } }
                }
            }
        }
    }
}

@Composable
private fun Panels(
    names: List<String>,
    tabs: Boolean,
    cell: @Composable (Int) -> Unit,
) {
    var selected by remember { mutableStateOf(0) }
    val pauseFollowing = LocalChatContentInteraction.current

    fun name(index: Int) = names[index].ifBlank { "Section " + (index + 1) }
    if (tabs) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            names.indices.forEach { index ->
                FilterChip(selected == index, {
                    pauseFollowing()
                    selected = index
                }, { Text(name(index)) })
            }
        }
        if (selected in names.indices) key(selected) { cell(selected) }
    } else {
        names.indices.forEach { index -> Disclosure(name(index)) { cell(index) } }
    }
}

@Composable
private fun Disclosure(
    name: String,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val pauseFollowing = LocalChatContentInteraction.current
    TextButton(
        {
            pauseFollowing()
            expanded = !expanded
        },
        Modifier.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
    ) {
        Text((if (expanded) "− " else "+ ") + name)
    }
    if (expanded) content()
}
