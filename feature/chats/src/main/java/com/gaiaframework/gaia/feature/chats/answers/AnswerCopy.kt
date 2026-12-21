package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Suppress("CyclomaticComplexMethod") // Only locally packaged icons are available.
private fun glyph(name: String) =
    with(Icons.Outlined) {
        when (name.lowercase()) {
            "activity", "trend" -> Icons.AutoMirrored.Outlined.ShowChart
            "calendar" -> CalendarMonth
            "check" -> Check
            "clock" -> Schedule
            "compass" -> Explore
            "heart" -> FavoriteBorder
            "location" -> LocationOn
            "music" -> MusicNote
            "star" -> Star
            "sun" -> WbSunny
            "zap" -> Bolt
            else -> Info
        }
    }

// Limited local formatting. URLs, images and HTML remain inert text.
private val emphasis = Regex("""\*\*([^*\n]+)\*\*|\*([^*\n]+)\*|\x60([^\x60\n]+)\x60""")

private fun markdown(source: String) =
    buildAnnotatedString {
        val text = source.replace("\\n", "\n").replace(Regex("(?m)^[-*] "), "• ")
        var start = 0
        emphasis.findAll(text).forEach { match ->
            append(text.substring(start, match.range.first))
            val style =
                when {
                    match.groups[1] != null -> SpanStyle(fontWeight = FontWeight.Bold)
                    match.groups[2] != null -> SpanStyle(fontStyle = FontStyle.Italic)
                    else -> SpanStyle(fontFamily = FontFamily.Monospace)
                }
            withStyle(style) { append(match.groupValues.drop(1).first(String::isNotEmpty)) }
            start = match.range.last + 1
        }
        append(text.substring(start))
    }

@Composable
internal fun CopyBlock(node: Block) {
    val label = node.label
    val value = node.value
    when (node.kind) {
        "divider" -> HorizontalDivider()
        "icon" ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(glyph(value), if (label.isBlank()) value else null, tint = MaterialTheme.colorScheme.primary)
                Label(label)
            }
        "badge" ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    listOf(label, value).filter(String::isNotBlank).joinToString(" · "),
                    Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        "metric", "progress" -> Figure(node)
        else -> Paragraph(node)
    }
}

@Composable
private fun Paragraph(node: Block) {
    val value = node.value
    if (node.kind == "heading") {
        Text(node.label.ifBlank { value }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (node.label.isNotBlank() && value != node.label) Hint(value)
    } else {
        Label(node.label)
        if (node.kind == "markdown") {
            Text(markdown(value))
        } else if (value.isNotBlank()) {
            Text(value)
        }
        node.items.forEach { Text(it.line()) }
    }
}

@Composable
private fun Figure(node: Block) {
    Label(node.label)
    val amount = node.value.toDoubleOrNull()?.takeIf { it.isFinite() && node.kind == "progress" }
    Text(if (amount != null) node.value + "%" else node.value, style = MaterialTheme.typography.headlineSmall)
    if (amount != null) LinearProgressIndicator({ (amount / 100).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
}

@Composable
internal fun Comparison(node: Block) {
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    Label(node.label)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        node.items.forEachIndexed { index, item ->
            val active = index in chosen
            FilterChip(active, { chosen = if (active) chosen - index else chosen + index }, { Text(item.label) })
        }
    }
    if (chosen.isNotEmpty()) TextButton({ chosen = emptySet() }) { Text("Show all") }
    node.items.forEachIndexed { i, item ->
        if (chosen.isEmpty() || i in chosen) {
            Column {
                Label(item.label)
                Text(item.value, color = MaterialTheme.colorScheme.primary)
                Hint(item.detail)
            }
        }
    }
}

@Composable
internal fun Quiz(node: Block) {
    var position by remember { mutableStateOf(0) }
    var reveal by remember(position) { mutableStateOf(false) }
    val item = node.items[position]
    Label(node.label)
    Hint("Card " + (position + 1) + " of " + node.items.size)
    Text(item.label, style = MaterialTheme.typography.titleMedium)
    if (reveal) Text(listOf(item.value, item.detail).distinct().filter(String::isNotBlank).joinToString(" · "))
    TextButton({ reveal = !reveal }) { Text(if (reveal) "Hide answer" else "Reveal answer") }
    FlowRow {
        TextButton({ position-- }, enabled = position > 0) { Text("Previous card") }
        TextButton({ position++ }, enabled = position < node.items.lastIndex) { Text("Next card") }
    }
}
