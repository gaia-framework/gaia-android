package com.gaiaframework.gaia.feature.chats.answers

import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.round

internal data class SliderSpec(
    val initial: Double,
    val min: Double,
    val max: Double,
    val step: Double,
) {
    fun fromFraction(fraction: Float): String {
        val ticks = round(fraction * (max - min) / step).coerceAtMost(kotlin.math.floor((max - min) / step + 1e-9))
        return BigDecimal
            .valueOf(min)
            .add(BigDecimal.valueOf(step).multiply(BigDecimal.valueOf(ticks)))
            .stripTrailingZeros()
            .toPlainString()
    }

    fun valid(value: String): Boolean {
        val number = value.toDoubleOrNull()?.takeIf { it in min..max } ?: return false
        val ticks = (number - min) / step
        return abs(ticks - round(ticks)) <= 1e-7 && BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() == value
    }
}

internal fun sliderSpec(value: String): SliderSpec {
    val fields = value.split('|')
    require(fields.size == 4)
    val numbers = fields.map { it.toDouble().also { n -> require(n.isFinite()) } }
    val (initial, min, max) = numbers
    val step = numbers.last()
    require(min < max && initial in min..max && step > 0)
    require((max - min) / step in (1.0 - 1e-7)..(1_000_000.0 + 1e-7))
    return SliderSpec(initial, min, max, step)
}

private fun Block.decode(value: String): String? =
    when (kind) {
        "checkbox" -> value.takeIf { it in setOf("true", "false") }
        "slider" -> value.takeIf { sliderSpec(this.value).valid(it) }
        "options", "select" -> value.toIntOrNull()?.takeIf { it.toString() == value }?.let { items.getOrNull(it)?.value }
        "checklist" -> value.takeIf { it.length == items.size && it.all { bit -> bit in "01" } }
        else -> null
    }

internal fun List<Block>.restore(values: Map<String, String>) =
    mapNotNull { node ->
        values[node.id]?.let { node.decode(it) }?.let { node.id to it }
    }.toMap()

internal fun List<Block>.encode(inputs: Map<String, String>) =
    mapNotNull { node ->
        val value = inputs[node.id] ?: return@mapNotNull null
        val saved =
            when (node.kind) {
                "select", "options" -> node.items.indexOfFirst { it.value == value }.toString()
                else -> value
            }
        if (node.decode(saved) == value) node.id to saved else null
    }.toMap()

private fun Block.uniqueIndex(label: String) = items.indices.singleOrNull { items[it].label == label }

private fun Block.compatibleSetting(previous: Block): Boolean {
    // The ID and kind already match. A reworded slider must keep its entire scale and default.
    if (kind == "slider" && value == previous.value) return true
    return label == previous.label && value.substringBefore('|') == previous.value.substringBefore('|')
}

private fun Block.carry(
    previous: Block,
    selected: String,
): String? =
    when (kind) {
        "checklist" ->
            items
                .joinToString("") {
                    val i = previous.uniqueIndex(it.label)
                    if (i != null && uniqueIndex(it.label) != null && selected.getOrNull(i) == '1') "1" else "0"
                }.takeIf { '1' in it }
        "select", "options" ->
            previous.items
                .singleOrNull { it.value == selected }
                ?.label
                ?.takeIf { previous.uniqueIndex(it) != null }
                ?.let(::uniqueIndex)
                ?.let { items[it].value }
        else -> decode(selected)?.takeIf { compatibleSetting(previous) }
    }

internal fun List<Block>.inherit(
    before: List<Block>,
    inputs: Map<String, String>,
) = mapNotNull { node ->
    val previous = before.singleOrNull { it.id == node.id && it.kind == node.kind } ?: return@mapNotNull null
    inputs[node.id]?.let { node.carry(previous, it) }?.let { node.id to it }
}.toMap()
