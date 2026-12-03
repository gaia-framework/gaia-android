package com.gaiaframework.gaia.core.model

data class IntegrationCalendar(
    val id: String,
    val name: String,
    val timeZone: String? = null,
    val primary: Boolean = false,
    val canWrite: Boolean = false,
) {
    val label: String get() {
        val access = if (canWrite) "Can edit" else "Read only"
        val main = if (primary) " - Primary" else ""
        return "$name - ${timeZone ?: "Time zone unavailable"} - $access$main"
    }
}
