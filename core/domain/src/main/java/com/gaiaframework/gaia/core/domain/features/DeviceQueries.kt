package com.gaiaframework.gaia.core.domain.features

data class DeviceEventQuery(
    val deviceId: String? = null,
    val eventType: String? = null,
    val severity: String? = null,
    val hasMedia: Boolean? = null,
    val limit: Int = 50,
    val offset: Int = 0,
)

data class DeviceCommandQuery(
    val deviceId: String? = null,
    val status: String? = null,
    val action: String? = null,
    val runtimeKind: String? = null,
    val limit: Int = 50,
    val offset: Int = 0,
)
