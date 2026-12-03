package com.gaiaframework.gaia.core.realtime.live

/** Unsupported or missing properties retain the SDK's platform defaults. */
internal fun nativeVoiceDeviceRate(advertised: String?): Int? =
    advertised?.toIntOrNull()?.takeIf { it in setOf(16_000, 24_000, 32_000, 44_100, 48_000) }
