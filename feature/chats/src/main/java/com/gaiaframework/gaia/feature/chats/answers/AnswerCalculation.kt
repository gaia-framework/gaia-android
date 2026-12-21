package com.gaiaframework.gaia.feature.chats.answers

import java.math.BigDecimal
import java.math.MathContext

private val decimal = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
private val signed = Regex("[+-]?" + decimal.pattern)
private const val MISSING = "—"

internal fun Double.display(): String =
    if (isFinite()) {
        BigDecimal
            .valueOf(this)
            .round(MathContext(12))
            .stripTrailingZeros()
            .toPlainString()
    } else {
        MISSING
    }

private fun String.number(): Double =
    when (trim()) {
        "true" -> 1.0
        "false" -> 0.0
        else -> trim().also { require(it.matches(signed)) }.toDouble().also { require(it.isFinite()) }
    }

// The only tokens are decimal literals, references, signs and arithmetic. References are data, never parsed as source.
private class Formula(
    private val source: String,
    private val read: (String) -> String,
) {
    private var offset = 0
    private var operands = 0

    private fun peek(): Char? {
        while (source.getOrNull(offset)?.isWhitespace() == true) offset++
        return source.getOrNull(offset)
    }

    private fun operand(): Double {
        require(++operands <= 128)
        return when (val next = peek()) {
            '+', '-' -> {
                offset++
                operand() * if (next == '-') -1 else 1
            }
            '(' -> {
                offset++
                sum().also {
                    require(peek() == ')')
                    offset++
                }
            }
            else -> {
                val pattern = if (next == '{') reference else decimal
                val token = requireNotNull(pattern.matchAt(source, offset))
                offset += token.value.length
                if (next == '{') read(token.groupValues[1]).number() else token.value.toDouble()
            }
        }
    }

    private fun product(): Double {
        var result = operand()
        while (true) {
            val op = peek()
            if (op != '*' && op != '/') return result
            offset++
            val next = operand()
            result = if (op == '*') result * next else result / next
        }
    }

    private fun sum(): Double {
        var result = product()
        while (true) {
            val op = peek()
            if (op != '+' && op != '-') return result
            offset++
            val next = product()
            result = if (op == '+') result + next else result - next
        }
    }

    fun result(): String =
        try {
            sum().also { require(peek() == null) }.display()
        } catch (_: IllegalArgumentException) {
            MISSING
        }
}

private fun Block.initial() =
    when (kind) {
        "slider" -> sliderSpec(value).initial.display()
        "options", "select" -> items.firstOrNull { it.value == value }?.value ?: items.first().value
        else -> value
    }

private class Bindings(
    nodes: List<Block>,
    private val inputs: Map<String, String>,
) {
    private val byId = nodes.associateBy(Block::id)
    private val cached = mutableMapOf<String, String>()

    private fun read(id: String): String {
        cached[id]?.let { return it }
        val node = byId[id] ?: return MISSING
        return when (node.kind) {
            in controls -> inputs[id]?.take(180) ?: node.initial()
            "metric" -> {
                cached[id] = MISSING
                evaluate(node.value).also { cached[id] = it }
            }
            else -> MISSING
        }
    }

    private fun evaluate(source: String): String {
        if (source.startsWith('=')) {
            // Resolve the graph before entering the expression parser, so nested formulas don't multiply stack depth.
            reference.findAll(source).forEach { read(it.groupValues[1]) }
            return Formula(source.drop(1), ::read).result()
        }
        val result = StringBuilder()
        var start = 0
        for (match in reference.findAll(source)) {
            result.append(source, start, match.range.first).append(read(match.groupValues[1]))
            if (result.length >= 1200) return result.substring(0, 1200)
            start = match.range.last + 1
        }
        return result.append(source.substring(start)).toString().take(1200)
    }

    private fun String.numeric(convert: Boolean) =
        when {
            convert && this == "false" -> "0"
            convert && this == "true" -> "1"
            else -> this
        }

    fun resolve(node: Block): Block =
        node.copy(
            label = evaluate(node.label),
            value =
                when (node.kind) {
                    in controls, "metric" -> read(node.id)
                    "checklist" -> inputs[node.id].orEmpty()
                    else -> evaluate(node.value).numeric(node.kind == "progress")
                },
            items =
                node.items.map {
                    AnswerItem(
                        evaluate(it.label),
                        if (node.kind in setOf("options", "select")) it.value else evaluate(it.value).numeric(node.kind in charts),
                        evaluate(it.detail),
                    )
                },
        )
}

internal fun Document.resolve(inputs: Map<String, String>): List<Block> {
    if (legacy) return nodes.map { if (it.kind == "checklist") it.copy(value = inputs[it.id].orEmpty()) else it }
    return nodes.map(Bindings(nodes, inputs)::resolve)
}
