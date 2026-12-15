package com.gaiaframework.gaia.core.model.insights

import java.time.ZoneId

/** Named zones supported by Android. A raw offset cannot describe seasonal changes. */
object InsightTimeZones {
    val names: Set<String> by lazy {
        ZoneId.getAvailableZoneIds().filterTo(sortedSetOf("UTC", "GMT")) { '/' in it }
    }

    fun resolve(name: String?): ZoneId? = name?.takeIf { it in names }?.let { ZoneId.of(it) }
}
