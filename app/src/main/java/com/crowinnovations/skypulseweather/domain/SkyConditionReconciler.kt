package com.crowinnovations.skypulseweather.domain

import com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

data class ReconciledSkyCondition(
    val weatherCode: Int,
    val conditionLabel: String,
    val cloudCoverPercent: Int
)

/**
 * Reconciles sky & weather conditions across:
 * 1. Official NOAA / National Weather Service (`api.weather.gov`) 2.5 km NDFD gridded forecasts
 *    for US `city, state` locations.
 * 2. Physical solar beam & cloud-altitude telemetry (`cloud_cover_low`, `direct_radiation`,
 *    `shortwave_radiation`) so translucent high cirrus with bright sunshine (`direct_radiation >= 75 W/m²`,
 *    `cloud_cover_low == 0%`) is never misclassified as dark storm-like `Overcast` (`WMO 3`).
 */
object SkyConditionReconciler {

    fun validateNwsEndpointUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val cleaned = rawUrl.trim()
        val uri = runCatching { URI(cleaned) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return null
        if (host != "api.weather.gov") return null
        if (uri.rawUserInfo != null || uri.rawFragment != null) return null
        val path = uri.rawPath.orEmpty()
        if (!path.startsWith("/gridpoints/") || path.contains("..")) return null
        return cleaned
    }

    fun findMatchingNwsPeriod(
        periods: List<NwsForecastPeriodDto>,
        targetEpochMillis: Long
    ): NwsForecastPeriodDto? {
        if (periods.isEmpty()) return null
        val targetInstant = Instant.ofEpochMilli(targetEpochMillis)
        var bestFallback: NwsForecastPeriodDto? = null
        var bestDeltaSec = Long.MAX_VALUE

        for (period in periods) {
            val start = runCatching { OffsetDateTime.parse(period.startTime).toInstant() }.getOrNull() ?: continue
            val end = runCatching { OffsetDateTime.parse(period.endTime).toInstant() }.getOrNull()
            if (end != null && !targetInstant.isBefore(start) && targetInstant.isBefore(end)) {
                return period
            }
            val delta = abs(targetInstant.epochSecond - start.epochSecond)
            if (delta < bestDeltaSec && delta <= 5_400L) {
                bestDeltaSec = delta
                bestFallback = period
            }
        }
        return bestFallback
    }

    fun findDaytimeNwsPeriodForDate(
        dailyPeriods: List<NwsForecastPeriodDto>,
        date: LocalDate,
        zoneId: ZoneId
    ): NwsForecastPeriodDto? {
        return dailyPeriods.firstOrNull { period ->
            if (!period.isDaytime) return@firstOrNull false
            val startZoned = runCatching {
                OffsetDateTime.parse(period.startTime).atZoneSameInstant(zoneId)
            }.getOrNull() ?: return@firstOrNull false
            startZoned.toLocalDate() == date
        }
    }

    /**
     * Reconciles Open-Meteo raw `weather_code` with solar-radiation / low-cloud physics and
     * (for US locations) the authoritative NOAA/NWS gridded forecast period.
     */
    fun reconcileCondition(
        openMeteoWmo: Int,
        isDay: Boolean,
        precipitationMm: Double = 0.0,
        cloudCoverTotal: Int = -1,
        cloudCoverLow: Int = -1,
        directRadiationWm2: Double = -1.0,
        shortwaveRadiationWm2: Double = -1.0,
        nwsPeriod: NwsForecastPeriodDto? = null
    ): ReconciledSkyCondition {
        // 1. Physics-based high-cirrus / sunny-cloud correction (applies globally & in the US)
        val physicsBase = applyRadiationAndCloudLayerPhysics(
            wmo = openMeteoWmo,
            isDay = isDay,
            precipitationMm = precipitationMm,
            cloudCoverTotal = cloudCoverTotal,
            cloudCoverLow = cloudCoverLow,
            directRadiationWm2 = directRadiationWm2,
            shortwaveRadiationWm2 = shortwaveRadiationWm2
        )

        if (nwsPeriod == null) {
            return physicsBase
        }

        // 2. Official NOAA / NWS (`api.weather.gov`) reconciliation for US `city, state` locations
        val rawShort = InputSecurityValidator.sanitizeDisplayText(nwsPeriod.shortForecast, maxLength = 48)
        val lower = rawShort.lowercase(Locale.US)
        val iconLower = nwsPeriod.icon?.lowercase(Locale.US).orEmpty()
        val nwsPop = nwsPeriod.probabilityOfPrecipitation?.value?.toInt()?.safeClamp(0, 100) ?: -1

        val isProbabilisticPrecip = lower.contains("slight chance") ||
            lower.contains("chance") ||
            lower.contains("isolated") ||
            (lower.contains("scattered") && (lower.contains("shower") || lower.contains("rain") || lower.contains("snow") || lower.contains("thunder")))

        val hasActiveModelPrecip = precipitationMm > 0.08 ||
            openMeteoWmo in listOf(53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 81, 82, 85, 86, 95, 96, 99)

        // Definite active precipitation / severe weather from NWS (or high-PoP / active radar precip)
        if (!isProbabilisticPrecip || nwsPop >= 60 || hasActiveModelPrecip) {
            when {
                lower.contains("thunder") -> return ReconciledSkyCondition(
                    weatherCode = if (openMeteoWmo in listOf(96, 99)) openMeteoWmo else 95,
                    conditionLabel = if (lower.contains("severe")) "Severe thunderstorm" else "Thunderstorm",
                    cloudCoverPercent = 92
                )
                lower.contains("freezing rain") || lower.contains("sleet") || lower.contains("ice") -> return ReconciledSkyCondition(
                    weatherCode = 66,
                    conditionLabel = "Freezing rain",
                    cloudCoverPercent = 92
                )
                lower.contains("snow") || lower.contains("flurries") || lower.contains("blizzard") -> {
                    val code = if (lower.contains("heavy") || lower.contains("blizzard")) 75
                    else if (lower.contains("light") || lower.contains("flurries")) 71
                    else 73
                    return ReconciledSkyCondition(
                        weatherCode = code,
                        conditionLabel = WeatherCondition.descriptionFromWmo(code, isDay),
                        cloudCoverPercent = 90
                    )
                }
                lower.contains("rain") || lower.contains("shower") -> {
                    if (!isProbabilisticPrecip || nwsPop >= 60 || precipitationMm > 0.08) {
                        val code = if (lower.contains("heavy")) 65 else 61
                        return ReconciledSkyCondition(
                            weatherCode = code,
                            conditionLabel = if (lower.contains("shower")) "Rain showers" else WeatherCondition.descriptionFromWmo(code, isDay),
                            cloudCoverPercent = 90
                        )
                    }
                }
                lower.contains("drizzle") -> {
                    if (!isProbabilisticPrecip || nwsPop >= 60 || precipitationMm > 0.05) {
                        return ReconciledSkyCondition(
                            weatherCode = 51,
                            conditionLabel = "Drizzle",
                            cloudCoverPercent = 88
                        )
                    }
                }
                lower.contains("fog") && (directRadiationWm2 < 0.0 || directRadiationWm2 < 110.0) -> {
                    return ReconciledSkyCondition(
                        weatherCode = 45,
                        conditionLabel = "Foggy",
                        cloudCoverPercent = 88
                    )
                }
            }
        }

        // If Open-Meteo genuinely reports moderate/heavy precipitation right now, preserve it
        if (precipitationMm > 0.15 && openMeteoWmo >= 51) {
            return physicsBase
        }

        // Dry sky or low-PoP ("Slight Chance ...") sky cover resolution using NWS + solar radiation
        return when {
            lower.contains("mostly sunny") || lower.contains("mostly clear") -> ReconciledSkyCondition(
                weatherCode = 1,
                conditionLabel = if (isDay) "Mostly sunny" else "Mostly clear",
                cloudCoverPercent = 28
            )

            lower.contains("partly sunny") || lower.contains("partly cloudy") -> ReconciledSkyCondition(
                weatherCode = 2,
                conditionLabel = if (isDay) "Partly sunny" else "Partly cloudy",
                cloudCoverPercent = 48
            )

            lower == "sunny" || lower == "clear" || lower.startsWith("sunny") || lower.startsWith("clear") -> {
                val hasLightSunnyClouds = iconLower.contains("/few") ||
                    iconLower.contains("/sct") ||
                    (cloudCoverTotal >= 25 && cloudCoverLow <= 25)
                val code = if (hasLightSunnyClouds && cloudCoverTotal >= 35) 1 else 0
                ReconciledSkyCondition(
                    weatherCode = code,
                    conditionLabel = if (isDay) "Sunny" else "Clear",
                    cloudCoverPercent = if (code == 1) 22 else 10
                )
            }

            lower.contains("mostly cloudy") || iconLower.contains("/bkn") -> {
                // Broken clouds (5/8 - 7/8 sky): keep sun peeking behind clouds during daytime unless low stratus blocks sun
                val sunBreaksThrough = isDay && (
                    directRadiationWm2 >= 55.0 ||
                        (directRadiationWm2 < 0.0 && (cloudCoverLow in 0..72 || cloudCoverLow < 0))
                    )
                if (sunBreaksThrough) {
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 68
                    )
                } else {
                    ReconciledSkyCondition(
                        weatherCode = if (isDay) 3 else 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = if (isDay) 86 else 68
                    )
                }
            }

            lower.contains("cloudy") || lower.contains("overcast") || iconLower.contains("/ovc") -> {
                if (isDay && directRadiationWm2 >= 120.0 && cloudCoverLow in 0..30) {
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = 54
                    )
                } else {
                    ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = "Overcast",
                        cloudCoverPercent = 94
                    )
                }
            }

            // Probabilistic phrase like "Slight Chance Light Rain" where NWS icon encodes sky cover (/sct, /bkn, /ovc)
            isProbabilisticPrecip -> when {
                iconLower.contains("/skc") || iconLower.contains("/few") -> ReconciledSkyCondition(
                    weatherCode = 1,
                    conditionLabel = if (isDay) "Mostly sunny" else "Mostly clear",
                    cloudCoverPercent = 28
                )
                iconLower.contains("/sct") -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = if (isDay) "Partly sunny" else "Partly cloudy",
                    cloudCoverPercent = 50
                )
                iconLower.contains("/bkn") && isDay && directRadiationWm2 >= 55.0 -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Mostly cloudy",
                    cloudCoverPercent = 68
                )
                else -> physicsBase
            }

            else -> physicsBase
        }
    }

    private fun applyRadiationAndCloudLayerPhysics(
        wmo: Int,
        isDay: Boolean,
        precipitationMm: Double,
        cloudCoverTotal: Int,
        cloudCoverLow: Int,
        directRadiationWm2: Double,
        shortwaveRadiationWm2: Double
    ): ReconciledSkyCondition {
        val defaultClouds = if (cloudCoverTotal in 0..100) {
            cloudCoverTotal
        } else {
            WeatherSnapshot.defaultCloudCoverForWmo(wmo)
        }

        // Daytime high/mid translucent clouds where bright direct sunlight is shining onto the ground
        if (isDay && precipitationMm <= 0.08 && (wmo == 3 || wmo == 45 || wmo == 48)) {
            val lowClouds = if (cloudCoverLow in 0..100) cloudCoverLow else defaultClouds
            if (directRadiationWm2 >= 165.0 && lowClouds <= 20) {
                return ReconciledSkyCondition(
                    weatherCode = 1,
                    conditionLabel = "Mostly sunny",
                    cloudCoverPercent = lowClouds.coerceIn(22, 34)
                )
            }
            if (directRadiationWm2 >= 75.0 || (lowClouds <= 38 && shortwaveRadiationWm2 >= 135.0)) {
                return ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Partly sunny",
                    cloudCoverPercent = lowClouds.coerceIn(42, 58)
                )
            }
        }

        // Nighttime high thin cirrus without low cloud deck
        if (!isDay && precipitationMm <= 0.08 && wmo == 3 &&
            cloudCoverLow in 0..25 && cloudCoverTotal in 0..86
        ) {
            return ReconciledSkyCondition(
                weatherCode = 2,
                conditionLabel = "Partly cloudy",
                cloudCoverPercent = 50
            )
        }

        return ReconciledSkyCondition(
            weatherCode = wmo,
            conditionLabel = WeatherCondition.descriptionFromWmo(wmo, isDay),
            cloudCoverPercent = defaultClouds
        )
    }
}
