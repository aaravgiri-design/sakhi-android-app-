package com.sakhi.app.location

import com.sakhi.app.util.TimeFormat
import java.time.ZoneId
import java.util.Locale

/** One location fix used for an SOS message. */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timeMillis: Long,
    /** False when the 15 s fresh-fix window expired and this is a last known fix. */
    val isFresh: Boolean,
    val provider: String?,
)

/**
 * Builds exactly the message defined in the V1 spec, with the bracketed parts
 * replaced. Nothing here sends anything.
 *
 * "SAKHI safety alert from [user name, if set]. Possible emergency at [date and time].
 *  My location: https://maps.google.com/?q=[lat],[lng] (accuracy about [m] m).
 *  This is an automated message from a safety device and may not have been delivered.
 *  Please check on me."
 */
object SosMessageBuilder {

    fun build(
        userName: String?,
        eventTimeMillis: Long,
        fix: LocationFix?,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.US,
    ): String {
        val sb = StringBuilder()
        sb.append("SAKHI safety alert")
        val name = userName?.trim()
        if (!name.isNullOrEmpty()) {
            sb.append(" from ").append(name)
        }
        sb.append(". Possible emergency at ")
        sb.append(TimeFormat.dateTimeWithZone(eventTimeMillis, zone, locale))
        sb.append(". ")

        if (fix != null) {
            sb.append("My location: ")
            sb.append(mapsLink(fix.latitude, fix.longitude))
            sb.append(" (accuracy about ").append(accuracyLabel(fix.accuracyMeters)).append(" m)")
            if (!fix.isFresh) {
                sb.append(" (last known location, recorded ")
                sb.append(TimeFormat.dateTime(fix.timeMillis, zone, locale))
                sb.append(")")
            }
            sb.append(". ")
        } else {
            sb.append("My location is unavailable (no GPS fix yet). ")
        }

        sb.append("This is an automated message from a safety device and may not have been delivered. ")
        sb.append("Please check on me.")
        return sb.toString()
    }

    fun mapsLink(latitude: Double, longitude: Double): String =
        "https://maps.google.com/?q=" +
            String.format(Locale.US, "%.6f", latitude) + "," +
            String.format(Locale.US, "%.6f", longitude)

    private fun accuracyLabel(accuracyMeters: Float): String {
        if (accuracyMeters.isNaN() || accuracyMeters <= 0f) return "unknown"
        return accuracyMeters.toInt().coerceAtLeast(1).toString()
    }
}
