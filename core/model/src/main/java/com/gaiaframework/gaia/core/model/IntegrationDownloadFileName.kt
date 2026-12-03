package com.gaiaframework.gaia.core.model

private val unsafeIntegrationFileName = Regex("[^A-Za-z0-9._-]")
private val integrationFileExtension = Regex("\\.[A-Za-z0-9]{1,11}$")
private const val MAX_FILE_NAME_LENGTH = 120

internal fun integrationDownloadFileName(
    value: String?,
    fallback: String,
): String {
    val name = unsafeIntegrationFileName.replace(value.orEmpty(), "_").trim('.', '_', '-')
    if (name.isBlank()) return fallback
    if (name.length <= MAX_FILE_NAME_LENGTH) return name

    val extension = integrationFileExtension.find(name)?.value.orEmpty()
    return name.take(MAX_FILE_NAME_LENGTH - extension.length) + extension
}
