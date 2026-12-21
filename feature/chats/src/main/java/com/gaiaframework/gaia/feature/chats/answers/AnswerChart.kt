package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.round

private val palette =
    listOf(0xff239f96, 0xff7275db, 0xffdca233, 0xff48a4dc, 0xffd46658, 0xffb373d4, 0xff84a54a, 0xffd36698)
        .map { Color(it) }

private data class Point(
    val item: AnswerItem,
    val amount: Double,
    val index: Int,
) {
    val color get() = palette[index % palette.size]
}

@Composable
internal fun Chart(
    node: Block,
    fixed: Boolean,
) {
    val points =
        node.items.mapIndexedNotNull { i, item ->
            item.value
                .toDoubleOrNull()
                ?.takeIf(Double::isFinite)
                ?.let { Point(item, it, i) }
        }
    Label(node.label)
    if (points.size != node.items.size || (node.kind == "pie" && points.any { it.amount < 0 })) {
        Hint("Chart unavailable for these values")
        node.items.forEach { Text(it.line()) }
        return
    }
    if (node.value.length > 16) Hint(node.value)
    Plot(node, points)
    if (fixed) Hint("Fixed chart · adjusting the controls leaves these values unchanged.")
}

@Composable
private fun Plot(
    node: Block,
    points: List<Point>,
) {
    var sorted by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(-1) }
    val magnitude = points.maxOf { abs(it.amount) }.takeIf { it > 0 } ?: 1.0
    val numbers = points.map { (it.amount / magnitude).toFloat() }
    val sum = numbers.sum()
    if (node.kind == "line") LinePlot(numbers, selected, node.label)
    if (node.kind == "pie" && sum > 0) Donut(numbers.map { it / sum }, selected, node.label)
    if (node.kind == "bars") FilterChip(sorted, { sorted = !sorted }, { Text("Highest first") })
    val entries = if (sorted) points.sortedByDescending { it.amount } else points
    entries.forEach { point ->
        val active = selected == point.index
        Legend(node, point, numbers, active) { selected = if (active) -1 else point.index }
    }
}

private fun amountLabel(
    amount: String,
    unit: String,
) = when (unit.trim().uppercase()) {
    "USD", "$" -> "$" + amount
    "EUR", "€" -> "€" + amount
    "GBP", "£" -> "£" + amount
    "%" -> "$amount%"
    else -> if (unit.length > 16 || unit.isBlank()) amount else "$amount $unit"
}

@Composable
private fun Legend(
    node: Block,
    point: Point,
    numbers: List<Float>,
    active: Boolean,
    select: () -> Unit,
) {
    val i = point.index
    val sum = numbers.sum()
    Surface(
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        shape = MaterialTheme.shapes.small,
        selected = active,
        onClick = select,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.size(10.dp)) { drawCircle(point.color) }
                Text(point.item.label, Modifier.weight(1f))
                Text(amountLabel(point.item.value, node.value), Modifier.weight(1f))
            }
            if (node.kind == "bars") Bar(numbers, i, point.color)
            if (node.kind == "pie" && sum > 0) Hint((round(numbers[i] / sum * 1000) / 10).toString() + "%")
            if (active || node.kind == "bars") Hint(point.item.detail)
        }
    }
}

@Composable
private fun Bar(
    numbers: List<Float>,
    index: Int,
    color: Color,
) {
    val min = minOf(0f, numbers.min())
    val span = (maxOf(0f, numbers.max()) - min).coerceAtLeast(0.00001f)
    val start = (minOf(0f, numbers[index]) - min) / span
    val fraction = abs(numbers[index]) / span
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        drawRect(track)
        drawRect(color, Offset(start * size.width, 0f), Size(fraction * size.width, size.height))
    }
}

@Composable
private fun LinePlot(
    numbers: List<Float>,
    selected: Int,
    label: String,
) {
    val primary = MaterialTheme.colorScheme.primary
    val min = numbers.min()
    val span = (numbers.max() - min).coerceAtLeast(0.00001f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(144.dp)
            .padding(12.dp)
            .semantics { contentDescription = label },
    ) {
        val points =
            numbers.mapIndexed { i, value ->
                val x = if (numbers.size > 1) i.toFloat() / numbers.lastIndex else 0.5f
                Offset(x * size.width, (1f - (value - min) / span) * size.height)
            }
        points.zipWithNext().forEach { (a, b) -> drawLine(primary, a, b, 2.dp.toPx()) }
        points.forEachIndexed { i, p -> drawCircle(palette[i % palette.size], if (i == selected) 8.dp.toPx() else 4.dp.toPx(), p) }
    }
}

@Composable
private fun Donut(
    shares: List<Float>,
    selected: Int,
    label: String,
) {
    Canvas(Modifier.fillMaxWidth().height(168.dp).semantics { contentDescription = label }) {
        val side = size.minDimension * 0.72f
        var start = -90f
        shares.forEachIndexed { i, fraction ->
            val arc = 360f * fraction
            val thickness = if (i == selected) 30.dp else 22.dp
            drawArc(
                palette[i % palette.size],
                start,
                arc,
                false,
                center - Offset(side / 2, side / 2),
                Size(side, side),
                style = Stroke(thickness.toPx()),
            )
            start += arc
        }
    }
}
