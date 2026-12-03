package com.gaiaframework.gaia.core.model

data class PromptTemplateReference(
    val name: String,
    val range: IntRange,
)

object PromptTemplateSyntax {
    private val referencePattern = Regex("\\{\\{([^{}]*)\\}\\}")
    private val variableNamePattern = Regex("[a-z0-9_]+")

    fun references(template: String): List<PromptTemplateReference> =
        referencePattern.findAll(template).map { match ->
            PromptTemplateReference(
                name = match.groupValues[1].trim(),
                range = match.range,
            )
        }.toList()

    fun validReferences(template: String): List<PromptTemplateReference> =
        references(template).filter { isValidVariableName(it.name) }

    fun variables(template: String): List<String> =
        validReferences(template).map(PromptTemplateReference::name).distinct()

    fun firstInvalidVariableName(template: String): String? =
        references(template).firstOrNull { !isValidVariableName(it.name) }?.name

    fun render(
        template: String,
        values: Map<String, String>,
    ): String {
        var result = template
        references(template).asReversed().forEach { reference ->
            values[reference.name]?.let { value -> result = result.replaceRange(reference.range, value) }
        }
        return result
    }

    private fun isValidVariableName(name: String): Boolean = name.matches(variableNamePattern)
}
