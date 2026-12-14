package com.sakhi.app.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Device-local formatting. No network, no timezone guessing. */
object TimeFormat {

    private fun formatter(pattern: String, zone: ZoneId, locale: Locale): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern, locale).withZone(zone)

    fun dateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        formatter("d MMM yyyy, HH:mm", zone, locale).format(Instant.ofEpochMilli(millis))

    fun clock(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        formatter("HH:mm", zone, locale).format(Instant.ofEpochMilli(millis))

    fun dateTimeWithZone(
        millis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String = formatter("d MMM yyyy, HH:mm z", zone, locale).format(Instant.ofEpochMilli(millis))

    /** Short "how long ago" label for banners. */
    fun ago(millis: Long, now: Long = System.currentTimeMillis()): String {
        val diff = (now - millis).coerceAtLeast(0L) / 1000
        return when {
            diff < 45 -> "just now"
            diff < 3600 -> "${diff / 60} min ago"
            diff < 86_400 -> "${diff / 3600} h ago"
            else -> "${diff / 86_400} d ago"
        }
    }

    /** Age of a location fix, used when the app had to fall back to a last known fix. */
    fun fixAge(millis: Long, now: Long = System.currentTimeMillis()): String {
        val diff = (now - millis).coerceAtLeast(0L) / 1000
        return when {
            diff < 60 -> "$diff s old"
            diff < 3600 -> "${diff / 60} min old"
            diff < 86_400 -> "${diff / 3600} h old"
            else -> "${diff / 86_400} d old"
        }
    }
}
