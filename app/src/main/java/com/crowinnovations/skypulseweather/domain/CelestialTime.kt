package com.crowinnovations.skypulseweather.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

enum class SolarPhase {
    NIGHT,
    SUNRISE,
    DAY,
    SUNSET
}

data class DailySunTimes(
    val sunrise: ZonedDateTime?,
    val sunset: ZonedDateTime?,
    val isPolarDay: Boolean = false
)

data class LiveCelestialState(
    val isDay: Boolean,
    val solarPhase: SolarPhase,
    val twilightIntensity: Float,
    val horizonVisibility: Float = 0f,  // 1.0 during Sunrise/Sunset horizon windows, smoothly 0.0 at midday/night
    val dayProgress: Float = 0.5f,      // 0.0 = Sunrise, 0.5 = Solar Noon, 1.0 = Sunset
    val solarElevation: Float = 1.0f,   // 0.0 = Horizon (rising/setting), 1.0 = Midday zenith
    val nextSolarEventLabel: String,
    val nextTransitionEpochMillis: Long,
    val moonPhase: MoonPhaseInfo,
    val zoneId: ZoneId
)

/**
 * Timezone-accurate solar & lunar resolver for all global locations.
 * Combines Open-Meteo localized `daily.sunrise` / `daily.sunset` timestamps with NOAA's
 * astronomical solar ephemeris (`zenith = 90.833°` official sunrise/sunset with refraction)
 * so Sun vs Moon, Sunrise/Sunset graphics, and next `Sunrise: <time>` / `Sunset: <time>`
 * labels are always exact in each city's own timezone—even between background syncs or offline.
 */
object CelestialTimeResolver {

    private const val GOLDEN_WINDOW_MINUTES = 45L
    private val TIME_12H_FORMATTER = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val TIME_24H_FORMATTER = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private fun norm360(deg: Double): Double {
        val r = deg % 360.0
        return if (r < 0.0) r + 360.0 else r
    }

    private fun degToRad(deg: Double): Double = deg * PI / 180.0
    private fun radToDeg(rad: Double): Double = rad * 180.0 / PI

    fun resolveZoneId(timezoneId: String?, longitude: Double? = null): ZoneId {
        if (!timezoneId.isNullOrBlank() && !timezoneId.equals("auto", ignoreCase = true)) {
            runCatching { return ZoneId.of(timezoneId.trim()) }
        }
        if (longitude != null && longitude.isFinite()) {
            val offsetHours = (longitude / 15.0).roundToInt().safeClamp(-12, 14)
            runCatching { return ZoneOffset.ofHours(offsetHours) }
        }
        return ZoneId.systemDefault()
    }

    fun parseCoordinatesFromCellKey(cacheCellKey: String): Pair<Double, Double>? {
        val parts = cacheCellKey.split(",")
        if (parts.size != 2) return null
        val lat = parts[0].trim().toDoubleOrNull() ?: return null
        val lon = parts[1].trim().toDoubleOrNull() ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        return lat.safeClamp(-90.0, 90.0) to lon.safeClamp(-180.0, 180.0)
    }

    /**
     * Computes official astronomical sunrise & sunset (`90.833°` solar zenith) for any
     * `(latitude, longitude, date, zoneId)` using NOAA Solar Position equations.
     */
    fun calculateAstronomicalSunTimes(
        latitude: Double,
        longitude: Double,
        date: LocalDate,
        zoneId: ZoneId
    ): DailySunTimes {
        val safeLat = latitude.safeClamp(-89.8, 89.8)
        val safeLon = longitude.safeClamp(-180.0, 180.0)

        val localNoonInstant = date.atTime(12, 0).atZone(zoneId).toInstant()
        val jd = (localNoonInstant.toEpochMilli().toDouble() / 86_400_000.0) + 2440587.5
        val t = (jd - 2451545.0) / 36525.0

        val l0 = norm360(280.46646 + t * (36000.76983 + 0.0003032 * t))
        val m = norm360(357.52911 + t * (35999.05029 - 0.0001537 * t))
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)

        val mRad = degToRad(m)
        val sunEqOfCenter = sin(mRad) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2.0 * mRad) * (0.019993 - 0.000101 * t) +
            sin(3.0 * mRad) * 0.000289

        val sunTrueLong = l0 + sunEqOfCenter
        val omega = 125.04 - 1934.136 * t
        val sunAppLong = sunTrueLong - 0.00569 - 0.00478 * sin(degToRad(omega))

        val meanObliq = 23.0 + (26.0 + ((21.448 - t * (46.8150 + t * (0.00059 - t * 0.001813))) / 60.0)) / 60.0
        val obliqCorr = meanObliq + 0.00256 * cos(degToRad(omega))

        val obliqRad = degToRad(obliqCorr)
        val declRad = asin((sin(obliqRad) * sin(degToRad(sunAppLong))).safeClamp(-1.0, 1.0))

        val y = tan(obliqRad / 2.0).pow(2)
        val l0Rad = degToRad(l0)
        val eqTimeMinutes = 4.0 * radToDeg(
            y * sin(2.0 * l0Rad) -
                2.0 * e * sin(mRad) +
                4.0 * e * y * sin(mRad) * cos(2.0 * l0Rad) -
                0.5 * y * y * sin(4.0 * l0Rad) -
                1.25 * e * e * sin(2.0 * mRad)
        )

        val latRad = degToRad(safeLat)
        val denom = (cos(latRad) * cos(declRad)).let { if (kotlin.math.abs(it) < 1e-6) 1e-6 else it }
        val cosHa = (cos(degToRad(90.833)) / denom) - tan(latRad) * tan(declRad)

        if (cosHa > 1.0) {
            return DailySunTimes(sunrise = null, sunset = null, isPolarDay = false)
        }
        if (cosHa < -1.0) {
            return DailySunTimes(sunrise = null, sunset = null, isPolarDay = true)
        }

        val haDeg = radToDeg(acos(cosHa.safeClamp(-1.0, 1.0)))
        val solarNoonUtcMinutes = 720.0 - (4.0 * safeLon) - eqTimeMinutes
        val sunriseUtcSeconds = ((solarNoonUtcMinutes - haDeg * 4.0) * 60.0).roundToLong()
        val sunsetUtcSeconds = ((solarNoonUtcMinutes + haDeg * 4.0) * 60.0).roundToLong()

        val utcStartEpochSec = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        val sunriseZoned = Instant.ofEpochSecond(utcStartEpochSec + sunriseUtcSeconds).atZone(zoneId)
        val sunsetZoned = Instant.ofEpochSecond(utcStartEpochSec + sunsetUtcSeconds).atZone(zoneId)

        return DailySunTimes(
            sunrise = sunriseZoned,
            sunset = sunsetZoned,
            isPolarDay = false
        )
    }

    private fun parseLocalIsoInZone(rawIso: String, zoneId: ZoneId): ZonedDateTime? {
        if (rawIso.isBlank()) return null
        return runCatching {
            LocalDateTime.parse(rawIso.trim()).atZone(zoneId)
        }.getOrNull()
    }

    fun resolveDailySunTimes(
        date: LocalDate,
        zoneId: ZoneId,
        dailyItems: List<DailyForecastItem>,
        latitude: Double?,
        longitude: Double?
    ): DailySunTimes {
        val dateIso = date.toString()
        val match = dailyItems.firstOrNull { it.isoDate == dateIso }
        val apiSunrise = match?.let { parseLocalIsoInZone(it.sunriseIso, zoneId) }
        val apiSunset = match?.let { parseLocalIsoInZone(it.sunsetIso, zoneId) }
        if (apiSunrise != null && apiSunset != null && apiSunset.isAfter(apiSunrise)) {
            return DailySunTimes(sunrise = apiSunrise, sunset = apiSunset, isPolarDay = false)
        }
        if (latitude != null && longitude != null && latitude.isFinite() && longitude.isFinite()) {
            return calculateAstronomicalSunTimes(latitude, longitude, date, zoneId)
        }
        // Fallback if neither API times nor coordinates exist
        return DailySunTimes(
            sunrise = date.atTime(6, 30).atZone(zoneId),
            sunset = date.atTime(18, 30).atZone(zoneId),
            isPolarDay = false
        )
    }

    fun formatLocalEventTime(zdt: ZonedDateTime, is24Hour: Boolean): String {
        val fmt = if (is24Hour) TIME_24H_FORMATTER else TIME_12H_FORMATTER
        return zdt.format(fmt)
    }

    /**
     * Smoothly activates Sunrise & Sunset Horizon Scenes (`1.0f`) when the sun is near the
     * dawn/dusk horizon (`solarElevation <= 0.38f`, ~first/last 50 mins of daylight) and fades
     * smoothly (`1.0f -> 0.0f`) across `0.38f .. 0.54f` (~50–83 mins) into open midday sky.
     */
    fun computeSunriseSunsetHorizonVisibility(solarElevation: Float, isDay: Boolean = true): Float {
        if (!isDay) return 0f
        val elev = solarElevation.safeClamp(0f, 1f)
        return when {
            elev <= 0.38f -> 1f
            elev >= 0.54f -> 0f
            else -> {
                val t = ((elev - 0.38f) / (0.54f - 0.38f)).safeClamp(0f, 1f)
                (1f - t * t * (3f - 2f * t)).safeClamp(0f, 1f)
            }
        }
    }

    /**
     * Resolves live Sun/Moon state, Sunrise/Sunset golden-hour phase, and the next upcoming
     * `Sunrise: <time>` or `Sunset: <time>` display string for `snapshot` at `nowMillis`.
     *
     * Rules:
     * - Before today's actual sunrise (`now < todaySunrise`): Night (`isDay = false`, Moon shown),
     *   displays `"Sunrise: <todaySunrise>"`.
     * - From actual sunrise until sunset (`todaySunrise <= now < todaySunset`): Day (`isDay = true`, Sun shown),
     *   displays `"Sunset: <todaySunset>"`.
     * - At or after actual sunset (`now >= todaySunset`): Night (`isDay = false`, Moon shown),
     *   displays `"Sunrise: <tomorrowSunrise>"` (never displays a past sunset time!).
     */
    fun resolveForSnapshot(
        snapshot: WeatherSnapshot,
        location: SavedLocation? = null,
        nowMillis: Long = System.currentTimeMillis(),
        is24Hour: Boolean = false
    ): LiveCelestialState {
        val cellCoords = parseCoordinatesFromCellKey(snapshot.cacheCellKey)
        val lat = location?.latitude ?: cellCoords?.first
        val lon = location?.longitude ?: cellCoords?.second
        val zoneId = resolveZoneId(snapshot.timezoneId, lon)

        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val todayDate = nowZoned.toLocalDate()
        val tomorrowDate = todayDate.plusDays(1)

        val todaySun = resolveDailySunTimes(todayDate, zoneId, snapshot.daily, lat, lon)
        val tomorrowSun = resolveDailySunTimes(tomorrowDate, zoneId, snapshot.daily, lat, lon)
        val moonPhase = LunarPhaseCalculator.calculate(nowMillis)

        val todaySunrise = todaySun.sunrise
        val todaySunset = todaySun.sunset

        if (todaySunrise == null || todaySunset == null) {
            val isDay = todaySun.isPolarDay
            return LiveCelestialState(
                isDay = isDay,
                solarPhase = if (isDay) SolarPhase.DAY else SolarPhase.NIGHT,
                twilightIntensity = 0f,
                dayProgress = if (isDay) 0.5f else 0f,
                solarElevation = if (isDay) 0.65f else 0f,
                nextSolarEventLabel = "",
                nextTransitionEpochMillis = nowMillis + 6L * 3_600_000L,
                moonPhase = moonPhase,
                zoneId = zoneId
            )
        }

        return when {
            nowZoned.isBefore(todaySunrise) -> {
                // Early morning before actual sunrise -> Night + Moon + Today's Sunrise
                LiveCelestialState(
                    isDay = false,
                    solarPhase = SolarPhase.NIGHT,
                    twilightIntensity = 0f,
                    dayProgress = 0f,
                    solarElevation = 0f,
                    nextSolarEventLabel = "Sunrise: ${formatLocalEventTime(todaySunrise, is24Hour)}",
                    nextTransitionEpochMillis = todaySunrise.toInstant().toEpochMilli(),
                    moonPhase = moonPhase,
                    zoneId = zoneId
                )
            }

            nowZoned.isBefore(todaySunset) -> {
                // After actual sunrise and before actual sunset -> Day + Sun + Today's Sunset
                val sunriseMillis = todaySunrise.toInstant().toEpochMilli()
                val sunsetMillis = todaySunset.toInstant().toEpochMilli()
                val daySpanMillis = (sunsetMillis - sunriseMillis).coerceAtLeast(60_000L)
                val rawProgress = ((nowMillis - sunriseMillis).toDouble() / daySpanMillis.toDouble())
                    .toFloat()
                    .safeClamp(0f, 1f)
                val elevation = sin(rawProgress.toDouble() * PI)
                    .coerceAtLeast(0.0)
                    .pow(0.72)
                    .toFloat()
                    .safeClamp(0f, 1f)

                val minsSinceSunrise = Duration.between(todaySunrise, nowZoned).toMinutes().coerceAtLeast(0L)
                val minsUntilSunset = Duration.between(nowZoned, todaySunset).toMinutes().coerceAtLeast(0L)

                val (phase, intensity) = when {
                    minsSinceSunrise <= GOLDEN_WINDOW_MINUTES -> {
                        val t = 1f - (minsSinceSunrise.toFloat() / GOLDEN_WINDOW_MINUTES.toFloat())
                        SolarPhase.SUNRISE to (t * t * (3f - 2f * t)).safeClamp(0f, 1f)
                    }
                    minsUntilSunset <= GOLDEN_WINDOW_MINUTES -> {
                        val t = 1f - (minsUntilSunset.toFloat() / GOLDEN_WINDOW_MINUTES.toFloat())
                        SolarPhase.SUNSET to (t * t * (3f - 2f * t)).safeClamp(0f, 1f)
                    }
                    else -> SolarPhase.DAY to 0f
                }

                val horizonVis = computeSunriseSunsetHorizonVisibility(elevation)

                LiveCelestialState(
                    isDay = true,
                    solarPhase = phase,
                    twilightIntensity = intensity,
                    horizonVisibility = horizonVis,
                    dayProgress = rawProgress,
                    solarElevation = elevation,
                    nextSolarEventLabel = "Sunset: ${formatLocalEventTime(todaySunset, is24Hour)}",
                    nextTransitionEpochMillis = sunsetMillis,
                    moonPhase = moonPhase,
                    zoneId = zoneId
                )
            }

            else -> {
                // At or after actual sunset -> Evening/Night + Moon + Tomorrow's Sunrise
                val nextSunrise = tomorrowSun.sunrise ?: todaySunrise.plusDays(1)
                LiveCelestialState(
                    isDay = false,
                    solarPhase = SolarPhase.NIGHT,
                    twilightIntensity = 0f,
                    dayProgress = 1f,
                    solarElevation = 0f,
                    nextSolarEventLabel = "Sunrise: ${formatLocalEventTime(nextSunrise, is24Hour)}",
                    nextTransitionEpochMillis = nextSunrise.toInstant().toEpochMilli(),
                    moonPhase = moonPhase,
                    zoneId = zoneId
                )
            }
        }
    }

    /**
     * Returns an updated [WeatherSnapshot] whose `isDay` and `conditionLabel` reflect the exact
     * live solar state in the location's timezone at `nowMillis` (preventing stale pre-sunrise
     * or pre-sunset cached snapshots from showing Moon during the day or Sun at night).
     */
    fun applyLiveSolarState(
        snapshot: WeatherSnapshot,
        location: SavedLocation? = null,
        nowMillis: Long = System.currentTimeMillis(),
        is24Hour: Boolean = false
    ): Pair<WeatherSnapshot, LiveCelestialState> {
        val state = resolveForSnapshot(
            snapshot = snapshot,
            location = location,
            nowMillis = nowMillis,
            is24Hour = is24Hour
        )
        val nowLocalHour = Instant.ofEpochMilli(nowMillis)
            .atZone(state.zoneId)
            .toLocalDateTime()
            .truncatedTo(ChronoUnit.HOURS)

        val liveHourly = if (snapshot.hourly.isEmpty()) {
            emptyList()
        } else {
            val remaining = snapshot.hourly.filter { item ->
                val parsed = runCatching { LocalDateTime.parse(item.isoTime) }.getOrNull()
                parsed == null || !parsed.isBefore(nowLocalHour)
            }
            val effective = (if (remaining.isNotEmpty()) remaining else snapshot.hourly).take(24)
            val hourFmt = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h a", Locale.US)
            effective.mapIndexed { idx, item ->
                if (idx == 0) {
                    if (item.displayHour != "Now") item.copy(displayHour = "Now") else item
                } else {
                    val parsed = runCatching { LocalDateTime.parse(item.isoTime) }.getOrNull()
                    val formatted = parsed?.format(hourFmt) ?: item.displayHour
                    if (formatted != item.displayHour) item.copy(displayHour = formatted) else item
                }
            }
        }

        if (snapshot.isDay == state.isDay && liveHourly == snapshot.hourly) {
            return snapshot to state
        }
        val adjustedConditionLabel = if (snapshot.isDay == state.isDay) {
            snapshot.conditionLabel
        } else {
            WeatherCondition.descriptionFromWmo(snapshot.weatherCode, state.isDay)
        }
        val adjustedUv = if (!state.isDay) 0.0 else snapshot.uvIndex
        val updatedSnapshot = snapshot.copy(
            isDay = state.isDay,
            conditionLabel = adjustedConditionLabel,
            uvIndex = adjustedUv,
            hourly = liveHourly
        )
        return updatedSnapshot to state
    }
}
