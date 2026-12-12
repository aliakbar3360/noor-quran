package com.noor.quran

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.*

data class PrayerMoment(val name: String, val dateTime: ZonedDateTime)
data class PrayerDay(val latitude: Double, val longitude: Double, val cityLabel: String, val moments: List<PrayerMoment>)

object PrayerCalculator {
    // Jafari/Ithna Ashari angles: Fajr 16°, Maghrib 4°, Isha 14°.
    // Asr uses the standard (Shafi'i) shadow factor.
    fun calculate(latitude: Double, longitude: Double, date: LocalDate, zone: ZoneId, label: String): PrayerDay {
        val jd = julianDay(date)
        val d = jd - 2451545.0
        val g = Math.toRadians((357.529 + 0.98560028 * d).mod(360.0))
        val q = Math.toRadians((280.459 + 0.98564736 * d).mod(360.0))
        val l = Math.toRadians((Math.toDegrees(q) + 1.915 * sin(g) + 0.020 * sin(2 * g)).mod(360.0))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val decl = asin(sin(e) * sin(l))
        val rightAscension = atan2(cos(e) * sin(l), cos(l))
        val qDegrees = Math.toDegrees(q)
        val raDegrees = (Math.toDegrees(rightAscension) + 360.0).mod(360.0)
        val eqTime = ((qDegrees - raDegrees + 540.0).mod(360.0) - 180.0) / 15.0
        val lat = Math.toRadians(latitude)
        val dec = decl
        val offset = ZonedDateTime.of(date.atStartOfDay(), zone).offset.totalSeconds / 3600.0
        val solarNoon = 12.0 + offset - longitude / 15.0 - eqTime

        fun hourAngle(altitudeDegrees: Double): Double {
            val alt = Math.toRadians(altitudeDegrees)
            val cosH = (sin(alt) - sin(lat) * sin(dec)) / (cos(lat) * cos(dec))
            if (cosH !in -1.0..1.0) return Double.NaN
            return Math.toDegrees(acos(cosH)) / 15.0
        }
        fun timeAt(hours: Double): ZonedDateTime {
            val seconds = (hours * 3600.0).roundToLong()
            return date.atStartOfDay(zone).plusSeconds(seconds)
        }
        val sunrise = solarNoon - hourAngle(-0.833)
        val sunset = solarNoon + hourAngle(-0.833)
        val nightLength = if (sunrise.isFinite() && sunset.isFinite())
            (24.0 - sunset + sunrise).mod(24.0) else Double.NaN
        val fajrRaw = solarNoon - hourAngle(-16.0)
        val ishaRaw = solarNoon + hourAngle(-14.0)
        // Middle-of-the-night fallback for high-latitude summer days when twilight angles do not occur.
        val fajr = if (fajrRaw.isFinite()) fajrRaw else sunrise - nightLength * (16.0 / 60.0)
        val dhuhr = solarNoon + 1.0 / 60.0
        val asrAltitude = Math.toDegrees(atan(1.0 / (1.0 + tan(abs(lat - dec)))))
        val asr = solarNoon + hourAngle(asrAltitude)
        val maghribRaw = solarNoon + hourAngle(-4.0)
        val maghrib = if (maghribRaw.isFinite()) maghribRaw else sunset + 4.0 / 60.0
        val isha = if (ishaRaw.isFinite()) ishaRaw else sunset + nightLength * (14.0 / 60.0)
        val values = listOf(
            "اذان صبح" to fajr, "طلوع آفتاب" to sunrise, "اذان ظهر" to dhuhr,
            "عصر" to asr, "غروب آفتاب" to sunset, "اذان مغرب" to maghrib, "عشاء" to isha
        )
        val valid = values.mapNotNull { (name, hour) ->
            if (hour.isFinite() && hour in 0.0..30.0) PrayerMoment(name, timeAt(hour)) else null
        }
        return PrayerDay(latitude, longitude, label, valid)
    }

    private fun julianDay(date: LocalDate): Double {
        var y = date.year
        var m = date.monthValue
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + date.dayOfMonth + b - 1524.5
    }
}
