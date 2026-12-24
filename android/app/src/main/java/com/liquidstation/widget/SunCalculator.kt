package com.liquidstation.widget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.math.*

internal object SunCalculator {
    // Match the device calendar day even when the chosen city lies across the date line.
    fun localEvent(date: LocalDate, zone: ZoneId, lat: Double, lon: Double, rise: Boolean): Instant? =
        sequenceOf(0L, -1L, 1L).mapNotNull { event(date.plusDays(it), lat, lon, rise) }
            .firstOrNull { it.atZone(zone).toLocalDate() == date }

    // Smart rollover: always return the next upcoming Sunrise/Sunset after `now`.
    fun nextLocalEvent(now: ZonedDateTime, lat: Double, lon: Double, rise: Boolean): Instant? {
        val instant = now.toInstant()
        val baseDate = now.toLocalDate()
        return sequenceOf(0L, 1L, 2L)
            .mapNotNull { localEvent(baseDate.plusDays(it), now.zone, lat, lon, rise) }
            .firstOrNull { it.isAfter(instant) }
    }

    // NOAA fractional-year approximation. East longitudes positive, standard 90.833° zenith.
    fun event(date: LocalDate, lat: Double, lon: Double, rise: Boolean): Instant? {
        val g = 2 * PI * (date.dayOfYear - 1) / date.lengthOfYear()
        val equation = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g)
            - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val dec = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
            0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val phi = Math.toRadians(lat)
        val cosine = (cos(Math.toRadians(90.833)) - sin(phi) * sin(dec)) / (cos(phi) * cos(dec))
        if (cosine !in -1.0..1.0) return null
        val angle = Math.toDegrees(acos(cosine))
        val utc = 720 - 4 * lon - equation + (if (rise) -4 else 4) * angle
        return date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(utc.roundToLong() * 60)
    }
}
