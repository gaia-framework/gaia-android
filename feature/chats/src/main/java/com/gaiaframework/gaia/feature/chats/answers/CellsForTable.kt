package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

internal class CellsForTable(
    node: Block,
) {
    private val inline = node.value.isBlank() && '|' in node.label
    val title = if (inline) "" else node.label
    private val custom = (if (inline) node.label else node.value).split('|').map(String::trim)
    private val extended = custom.size in 4..8 && node.items.all { it.detail.split('|').size == custom.size - 2 }
    private val size =
        when {
            extended -> custom.size
            custom.size > 2 || node.items.any { it.detail.isNotBlank() } -> 3
            else -> 2
        }
    val headings =
        if (extended) {
            custom
        } else {
            listOf("Item", "Value", "Details").take(size).mapIndexed { i, label ->
                val header = if (i == 2) custom.drop(2).joinToString(" · ") else custom.getOrNull(i).orEmpty()
                header.ifBlank { label }
            }
        }
    val rows =
        node.items.map {
            (listOf(it.label, it.value) + if (extended) it.detail.split('|').map(String::trim) else listOf(it.detail)).take(size)
        }
}

private fun compare(
    a: String,
    b: String,
): Int {
    val x = a.toDoubleOrNull()
    val y = b.toDoubleOrNull()
    return if (x != null && y != null) x.compareTo(y) else a.compareTo(b, ignoreCase = true)
}

private fun Block.isFilterFor(node: Block) = kind == "input" && parent == node.parent && id.matches(Regex("(?i)(.*_)?filter"))

@Composable
internal fun AnswerTable(
    node: Block,
    previous: Block?,
) {
    val source = previous?.takeIf { it.isFilterFor(node) }
    val table = CellsForTable(node)
    var filter by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(-1) }
    var descending by remember { mutableStateOf(false) }
    val search = (source?.value ?: filter).trim()
    var page by remember(search, sort, descending) { mutableStateOf(0) }
    val rows = table.rows.filter { row -> row.any { it.contains(search, ignoreCase = true) } }.toMutableList()
    if (sort in table.headings.indices) rows.sortWith { a, b -> compare(a[sort], b[sort]) * (if (descending) -1 else 1) }
    Label(table.title)
    if (source == null && node.items.size >= 4) {
        OutlinedTextField(filter, { filter = it.take(180) }, label = { Text("Filter rows") })
    }
    val offset = page.coerceAtMost((rows.size - 1) / 6) * 6
    TablePage(table, rows.drop(offset).take(6), sort, descending) { i ->
        descending = sort == i && !descending
        sort = i
    }
    if (rows.isEmpty()) Hint("No matching rows")
    if (rows.size > 6) {
        Hint((offset + 1).toString() + "–" + minOf(rows.size, offset + 6) + " of " + rows.size)
        FlowRow {
            TextButton({ page-- }, enabled = offset > 0) { Text("Previous page") }
            TextButton({ page++ }, enabled = offset + 6 < rows.size) { Text("Next page") }
        }
    }
}

@Composable
private fun TablePage(
    table: CellsForTable,
    rows: List<List<String>>,
    sort: Int,
    descending: Boolean,
    onSort: (Int) -> Unit,
) {
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row {
            table.headings.forEachIndexed { i, heading ->
                val sortState =
                    when {
                        sort != i -> "Unsorted"
                        descending -> "Descending"
                        else -> "Ascending"
                    }
                TextButton({ onSort(i) }, Modifier.width(124.dp).semantics { stateDescription = sortState }) {
                    Text(
                        heading +
                            if (sort != i) {
                                " ↕"
                            } else if (descending) {
                                " ↓"
                            } else {
                                " ↑"
                            },
                    )
                }
            }
        }
        rows.forEach { row ->
            Row { row.forEach { Text(it, Modifier.width(124.dp).padding(6.dp), style = MaterialTheme.typography.bodyMedium) } }
            HorizontalDivider(Modifier.width((124 * row.size).dp))
        }
    }
}

@Composable
internal fun Steps(node: Block) {
    var open by remember { mutableStateOf(0) }
    val diagram = node.kind == "diagram"
    Label(node.label)
    node.items.forEachIndexed { index, item ->
        if (!diagram) Hint(item.value)
        OutlinedButton(
            { open = if (open == index) -1 else index },
            Modifier.semantics { stateDescription = if (open == index) "Expanded" else "Collapsed" },
        ) {
            Text((index + 1).toString() + " · " + item.label)
        }
        if (open == index) {
            Hint(item.detail)
            if (diagram) {
                val next = if (item.value.isBlank()) index + 1 else node.items.indexOfFirst { it.label == item.value }
                if (next in node.items.indices) {
                    TextButton({ open = next }) { Text("→ " + node.items[next].label) }
                } else {
                    Hint(item.value)
                }
            }
        }
    }
}
