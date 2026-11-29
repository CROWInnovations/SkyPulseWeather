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
 * Dynamically reconciles live sky & weather conditions per `City, State` across:
 * 1. Official NOAA / National Weather Service (`api.weather.gov`) 2.5 km NDFD gridded forecasts
 *    for U.S. locations.
 * 2. Physical solar radiation & cloud-altitude telemetry (`cloud_cover_low`, `direct_radiation`,
 *    `shortwave_radiation`) so translucent mid/high clouds with bright sky daylight are classified
 *    accurately as `Sunny`, `Mostly sunny`, `Partly sunny`, or `Mostly cloudy`—while true low-stratus
 *    overcast (`Cloudy` / `Overcast`), `Foggy`, `Rain`, `Snow`, and `Thunderstorm` each display
 *    when genuinely occurring.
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
     * (for U.S. locations) the authoritative NOAA/NWS gridded forecast period.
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

        val rawShort = InputSecurityValidator.sanitizeDisplayText(nwsPeriod.shortForecast, maxLength = 48)
        val lower = rawShort.lowercase(Locale.US)
        val iconLower = nwsPeriod.icon?.lowercase(Locale.US).orEmpty()
        val nwsPop = nwsPeriod.probabilityOfPrecipitation?.value?.toInt()?.safeClamp(0, 100) ?: -1

        val isProbabilisticPrecip = lower.contains("slight chance") ||
            lower.contains("chance") ||
            lower.contains("isolated") ||
            (lower.contains("scattered") && (
                lower.contains("shower") ||
                    lower.contains("rain") ||
                    lower.contains("snow") ||
                    lower.contains("flurries") ||
                    lower.contains("thunder")
                ))

        val hasMeasurablePrecip = precipitationMm > 0.14 ||
            openMeteoWmo in listOf(53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 81, 82, 85, 86, 95, 96, 99)

        // 1. Definite active precipitation / severe weather from NWS (or high-PoP / measurable precipitation)
        if (!isProbabilisticPrecip || nwsPop >= 55 || hasMeasurablePrecip) {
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
                    if (!isProbabilisticPrecip || nwsPop >= 55 || precipitationMm > 0.14) {
                        val code = if (lower.contains("heavy")) 65 else if (lower.contains("light")) 61 else 63
                        val label = when {
                            lower.contains("shower") -> "Rain showers"
                            lower.contains("heavy") -> "Heavy rain"
                            lower.contains("light") -> "Light rain"
                            else -> "Rain"
                        }
                        return ReconciledSkyCondition(
                            weatherCode = code,
                            conditionLabel = label,
                            cloudCoverPercent = 92
                        )
                    }
                }
                lower.contains("drizzle") -> {
                    if (!isProbabilisticPrecip || nwsPop >= 55 || precipitationMm > 0.10) {
                        return ReconciledSkyCondition(
                            weatherCode = 51,
                            conditionLabel = "Drizzle",
                            cloudCoverPercent = 88
                        )
                    }
                }
                lower.contains("fog") &&
                    (directRadiationWm2 < 0.0 || directRadiationWm2 < 80.0) &&
                    (shortwaveRadiationWm2 < 0.0 || shortwaveRadiationWm2 < 160.0) -> {
                    return ReconciledSkyCondition(
                        weatherCode = 45,
                        conditionLabel = "Foggy",
                        cloudCoverPercent = 88
                    )
                }
            }
        }

        // Preserve active Open-Meteo precipitation if measurable right now
        if (precipitationMm > 0.18 && openMeteoWmo >= 51) {
            return physicsBase
        }

        val lowClouds = if (cloudCoverLow in 0..100) cloudCoverLow else -1
        val hasBrightHighCloudSun = isDay &&
            (lowClouds in 0..35) &&
            (directRadiationWm2 >= 35.0 || shortwaveRadiationWm2 >= 210.0)
        val hasDaylightBreakthrough = isDay && (
            directRadiationWm2 >= 25.0 ||
                shortwaveRadiationWm2 >= 95.0 ||
                (lowClouds in 0..68) ||
                (directRadiationWm2 < 0.0 && shortwaveRadiationWm2 < 0.0 && lowClouds < 0)
            )

        // 2. Non-precipitating sky cover resolution combining NWS + live cloud/radiation physics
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
                    (cloudCoverTotal >= 25 && (lowClouds in 0..25 || lowClouds < 0))
                val code = if (hasLightSunnyClouds && cloudCoverTotal >= 35) 1 else 0
                ReconciledSkyCondition(
                    weatherCode = code,
                    conditionLabel = if (isDay) "Sunny" else "Clear",
                    cloudCoverPercent = if (code == 1) 22 else 10
                )
            }

            lower.contains("mostly cloudy") || iconLower.contains("/bkn") -> {
                when {
                    // Zero/minimal low clouds + strong sky irradiance (e.g. high thin cirrus/altocumulus with bright sun)
                    hasBrightHighCloudSun -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = 48
                    )
                    // Broken clouds where diffused daylight / sun breaks through
                    hasDaylightBreakthrough || !isDay -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 70
                    )
                    // Thick low stratus deck blocking sunlight (shortwave < 95 W/m² and lowClouds > 68%)
                    else -> ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 86
                    )
                }
            }

            lower.contains("cloudy") || lower.contains("overcast") || iconLower.contains("/ovc") -> {
                if (hasBrightHighCloudSun) {
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = 52
                    )
                } else {
                    val label = if (lower.contains("cloudy")) "Cloudy" else "Overcast"
                    ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = label,
                        cloudCoverPercent = 92
                    )
                }
            }

            // Probabilistic phrase like "Slight Chance Light Rain" (low PoP, zero active precip)
            isProbabilisticPrecip -> when {
                iconLower.contains("/skc") || iconLower.contains("/few") -> ReconciledSkyCondition(
                    weatherCode = 1,
                    conditionLabel = if (isDay) "Mostly sunny" else "Mostly clear",
                    cloudCoverPercent = 28
                )
                iconLower.contains("/sct") || hasBrightHighCloudSun -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = if (isDay) "Partly sunny" else "Partly cloudy",
                    cloudCoverPercent = 48
                )
                hasDaylightBreakthrough -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Mostly cloudy",
                    cloudCoverPercent = 72
                )
                else -> ReconciledSkyCondition(
                    weatherCode = 3,
                    conditionLabel = "Cloudy",
                    cloudCoverPercent = 88
                )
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

        // Trace model drizzle (wmo == 51 with <= 0.12 mm) when sky is bright and dry
        if (wmo == 51 && precipitationMm <= 0.12 && (directRadiationWm2 >= 45.0 || shortwaveRadiationWm2 >= 160.0)) {
            return ReconciledSkyCondition(
                weatherCode = 2,
                conditionLabel = if (isDay) "Mostly cloudy" else "Partly cloudy",
                cloudCoverPercent = 68
            )
        }

        // Daytime mid/high clouds where sunlight is shining through (prevents false dark Overcast)
        if (isDay && precipitationMm <= 0.12 && (wmo == 3 || wmo == 45 || wmo == 48)) {
            val lowClouds = if (cloudCoverLow in 0..100) cloudCoverLow else defaultClouds
            if (directRadiationWm2 >= 150.0 && lowClouds <= 25) {
                return ReconciledSkyCondition(
                    weatherCode = 1,
                    conditionLabel = "Mostly sunny",
                    cloudCoverPercent = lowClouds.coerceIn(22, 34)
                )
            }
            if (directRadiationWm2 >= 50.0 ||
                (lowClouds <= 38 && (shortwaveRadiationWm2 >= 130.0 || directRadiationWm2 >= 25.0))
            ) {
                return ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Partly sunny",
                    cloudCoverPercent = lowClouds.coerceIn(44, 56)
                )
            }
            if (shortwaveRadiationWm2 >= 165.0 && wmo == 3) {
                return ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Mostly cloudy",
                    cloudCoverPercent = 72
                )
            }
        }

        // Nighttime high thin cirrus without low cloud deck
        if (!isDay && precipitationMm <= 0.10 && wmo == 3 &&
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
