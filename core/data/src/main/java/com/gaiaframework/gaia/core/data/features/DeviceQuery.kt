package com.gaiaframework.gaia.core.data.features

internal fun deviceQuery(vararg values: Pair<String, Any?>): Map<String, String> =
    values.mapNotNull { (key, value) -> value?.let { key to it.toString() } }.toMap()
