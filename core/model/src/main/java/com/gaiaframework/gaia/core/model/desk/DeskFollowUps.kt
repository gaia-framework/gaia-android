package com.gaiaframework.gaia.core.model.desk

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class DeskFollowUp(
    val id: String,
    val provider: String,
    val providerAccountId: String,
    val messageId: String,
    val expectedEmail: String,
    val dueAt: String,
    val timeZone: String,
    val status: String,
    val checkedAt: String? = null,
)

data class NewDeskFollowUp(
    val provider: String,
    val providerAccountId: String,
    val messageId: String,
    val version: String,
    val expectedEmail: String,
    val dueAt: String,
    val timeZone: String,
)

fun followUpDueAt(
    time: LocalDateTime,
    zone: ZoneId,
    now: Instant,
): Instant? {
    // A missing or repeated wall time requires a new explicit choice.
    val offset = zone.rules.getValidOffsets(time).singleOrNull() ?: return null
    val due = time.toInstant(offset)
    return due.takeIf { it > now && it <= now.plus(90, ChronoUnit.DAYS) }
}
