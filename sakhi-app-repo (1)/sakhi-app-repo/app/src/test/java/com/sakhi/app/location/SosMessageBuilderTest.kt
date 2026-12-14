package com.sakhi.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class SosMessageBuilderTest {

    private val utc = ZoneId.of("UTC")
    private val eventTime = ZonedDateTime.of(2026, 11, 5, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
    private val fixOlderTime = ZonedDateTime.of(2026, 11, 5, 11, 40, 0, 0, utc).toInstant().toEpochMilli()

    private val freshFix = LocationFix(
        latitude = 52.3676,
        longitude = 4.9041,
        accuracyMeters = 12.4f,
        timeMillis = eventTime,
        isFresh = true,
        provider = "gps",
    )

    @Test
    fun `builds the exact message with a name and a fresh fix`() {
        val message = SosMessageBuilder.build("Ada", eventTime, freshFix, utc, Locale.US)

        assertEquals(
            "SAKHI safety alert from Ada. Possible emergency at 5 Nov 2026, 12:00 UTC. " +
                "My location: https://maps.google.com/?q=52.367600,4.904100 (accuracy about 12 m). " +
                "This is an automated message from a safety device and may not have been delivered. " +
                "Please check on me.",
            message,
        )
    }

    @Test
    fun `omits the name clause when no name is set`() {
        val message = SosMessageBuilder.build(null, eventTime, freshFix, utc, Locale.US)
        assertTrue(message.startsWith("SAKHI safety alert. Possible emergency at 5 Nov 2026, 12:00 UTC."))
    }

    @Test
    fun `marks a last known fix as older with its timestamp`() {
        val olderFix = freshFix.copy(timeMillis = fixOlderTime, isFresh = false)
        val message = SosMessageBuilder.build("Ada", eventTime, olderFix, utc, Locale.US)

        assertTrue(
            message.contains(
                "(accuracy about 12 m) (last known location, recorded 5 Nov 2026, 11:40)",
            ),
        )
    }

    @Test
    fun `states that location is unavailable instead of inventing one`() {
        val message = SosMessageBuilder.build("Ada", eventTime, null, utc, Locale.US)
        assertTrue(message.contains("My location is unavailable (no GPS fix yet)."))
        assertTrue(!message.contains("maps.google.com"))
    }

    @Test
    fun `maps link uses dot decimals regardless of locale`() {
        val link = SosMessageBuilder.mapsLink(52.3676, 4.9041)
        assertEquals("https://maps.google.com/?q=52.367600,4.904100", link)
    }
}
