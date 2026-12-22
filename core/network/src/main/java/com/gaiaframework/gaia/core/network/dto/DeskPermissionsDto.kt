package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

/** Additional account scopes are separate on the wire for older clients with closed enums. */
@Serializable
data class DeskPermissionsDto(
    val granted: List<String> = emptyList(),
    val enabled: List<String> = emptyList(),
    val missing: List<String> = emptyList(),
    val isDefaultFor: List<String> = emptyList(),
)

internal fun DeskPermissionsDto?.mergeAccount(
    granted: List<String>,
    enabled: List<String>,
    missing: List<String>,
    defaults: List<String>,
): DeskPermissionsDto {
    val unavailable = missing.union(this?.missing.orEmpty())
    return DeskPermissionsDto(
        granted = (granted.union(this?.granted.orEmpty()) - unavailable).toList(),
        enabled = enabled.union(this?.enabled.orEmpty()).toList(),
        missing = unavailable.toList(),
        isDefaultFor = defaults.union(this?.isDefaultFor.orEmpty()).toList(),
    )
}
