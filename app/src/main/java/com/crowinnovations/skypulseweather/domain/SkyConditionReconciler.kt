package com.crowinnovations.skypulseweather.domain

import com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
     * Computes optically opaque cloud percentage from low + mid-level water/mixed-phase clouds
     * (`stratus`, `cumulus`, `stratocumulus`, `altostratus`, `altocumulus`) using random overlap,
     * excluding translucent high-altitude ice cirrus (`cloudCoverHigh`).
     */
    internal fun computeOpaqueLowMidCloudPct(cloudCoverLow: Int, cloudCoverMid: Int): Int {
        val hasLow = cloudCoverLow in 0..100
        val hasMid = cloudCoverMid in 0..100
        if (!hasLow && !hasMid) return -1
        if (hasLow && !hasMid) return cloudCoverLow
        if (!hasLow) return (cloudCoverMid * 0.90).roundToInt().safeClamp(0, 100)
        val lowFrac = cloudCoverLow / 100.0
        val midFrac = (cloudCoverMid * 0.90) / 100.0
        return ((1.0 - (1.0 - lowFrac) * (1.0 - midFrac)) * 100.0).roundToInt().safeClamp(0, 100)
    }

    /**
     * Computes the ratio of direct solar beam irradiance (`direct_radiation`) to total global
     * shortwave irradiance (`shortwave_radiation`) so scattered grey-sky overcast light (`ratio < 0.18`)
     * is cleanly distinguished from genuine sunbeams breaking through clouds (`ratio >= 0.25`).
     */
    internal fun computeDirectBeamRatio(
        directRadiationWm2: Double,
        shortwaveRadiationWm2: Double,
        diffuseRadiationWm2: Double = -1.0
    ): Double {
        if (directRadiationWm2 < 0.0) return -1.0
        val totalSw = when {
            shortwaveRadiationWm2 > 15.0 -> shortwaveRadiationWm2
            diffuseRadiationWm2 >= 0.0 && (directRadiationWm2 + diffuseRadiationWm2) > 15.0 ->
                directRadiationWm2 + diffuseRadiationWm2
            else -> -1.0
        }
        return when {
            totalSw > 0.0 -> (directRadiationWm2 / totalSw).safeClamp(0.0, 1.0)
            directRadiationWm2 >= 60.0 -> 0.55
            else -> -1.0
        }
    }

    /**
     * Reconciles Open-Meteo raw `weather_code` with low/mid cloud opacity, direct-vs-diffuse
     * solar radiation physics, and (for U.S. locations) the authoritative NOAA/NWS gridded period.
     */
    fun reconcileCondition(
        openMeteoWmo: Int,
        isDay: Boolean,
        precipitationMm: Double = 0.0,
        cloudCoverTotal: Int = -1,
        cloudCoverLow: Int = -1,
        cloudCoverMid: Int = -1,
        cloudCoverHigh: Int = -1,
        directRadiationWm2: Double = -1.0,
        shortwaveRadiationWm2: Double = -1.0,
        diffuseRadiationWm2: Double = -1.0,
        nwsPeriod: NwsForecastPeriodDto? = null
    ): ReconciledSkyCondition {
        val opaqueLowMid = computeOpaqueLowMidCloudPct(cloudCoverLow, cloudCoverMid)
        val directBeamRatio = computeDirectBeamRatio(
            directRadiationWm2 = directRadiationWm2,
            shortwaveRadiationWm2 = shortwaveRadiationWm2,
            diffuseRadiationWm2 = diffuseRadiationWm2
        )
        val physicsBase = applyRadiationAndCloudLayerPhysics(
            wmo = openMeteoWmo,
            isDay = isDay,
            precipitationMm = precipitationMm,
            cloudCoverTotal = cloudCoverTotal,
            opaqueLowMidClouds = opaqueLowMid,
            cloudCoverHigh = cloudCoverHigh,
            directRadiationWm2 = directRadiationWm2,
            shortwaveRadiationWm2 = shortwaveRadiationWm2,
            directBeamRatio = directBeamRatio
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

        val hasHighCloudFilteredSun = isDay &&
            (opaqueLowMid in 0..32) &&
            (directRadiationWm2 >= 35.0 ||
                (directRadiationWm2 < 0.0 && shortwaveRadiationWm2 >= 210.0))
        val hasTrueDirectSunbeam = isDay &&
            directRadiationWm2 >= 65.0 &&
            (directBeamRatio < 0.0 || directBeamRatio >= 0.24)
        val hasNoTelemetry = opaqueLowMid < 0 && directRadiationWm2 < 0.0 && shortwaveRadiationWm2 < 0.0

        // 2. Non-precipitating sky cover resolution combining NWS + live low/mid cloud & direct-beam physics
        return when {
            lower.contains("mostly sunny") || lower.contains("mostly clear") -> {
                if (isDay && opaqueLowMid >= 72 && !hasTrueDirectSunbeam && directRadiationWm2 in 0.0..45.0) {
                    // Live thick low/mid clouds currently passing overhead with sun blocked
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = opaqueLowMid.coerceIn(72, 82)
                    )
                } else if (isDay && opaqueLowMid >= 50) {
                    // Cloudy yet sunny: substantial live clouds + sun
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = opaqueLowMid.coerceIn(50, 68)
                    )
                } else {
                    ReconciledSkyCondition(
                        weatherCode = 1,
                        conditionLabel = if (isDay) "Mostly sunny" else "Mostly clear",
                        cloudCoverPercent = if (opaqueLowMid in 22..42) opaqueLowMid else 28
                    )
                }
            }

            lower.contains("partly sunny") || lower.contains("partly cloudy") -> {
                if (isDay && opaqueLowMid >= 82 && !hasTrueDirectSunbeam && directRadiationWm2 in 0.0..35.0) {
                    ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = "Cloudy",
                        cloudCoverPercent = opaqueLowMid.coerceIn(85, 95)
                    )
                } else {
                    val pct = when {
                        opaqueLowMid in 45..78 -> opaqueLowMid
                        cloudCoverTotal in 45..75 -> cloudCoverTotal
                        else -> 56
                    }
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = if (isDay) "Partly sunny" else "Partly cloudy",
                        cloudCoverPercent = pct
                    )
                }
            }

            lower == "sunny" || lower == "clear" || lower.startsWith("sunny") || lower.startsWith("clear") -> {
                if (isDay && opaqueLowMid >= 52) {
                    ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = opaqueLowMid.coerceIn(52, 70)
                    )
                } else {
                    val hasLightSunnyClouds = iconLower.contains("/few") ||
                        iconLower.contains("/sct") ||
                        (cloudCoverTotal >= 25 && (opaqueLowMid in 0..35 || opaqueLowMid < 0))
                    val code = if (hasLightSunnyClouds && (cloudCoverTotal >= 35 || opaqueLowMid >= 22)) 1 else 0
                    ReconciledSkyCondition(
                        weatherCode = code,
                        conditionLabel = if (isDay) (if (code == 1) "Mostly sunny" else "Sunny") else "Clear",
                        cloudCoverPercent = if (code == 1) 26 else 10
                    )
                }
            }

            lower.contains("mostly cloudy") || iconLower.contains("/bkn") -> {
                when {
                    // Minimal low/mid clouds + bright sky (high thin cirrus with bright sun)
                    hasHighCloudFilteredSun -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = 50
                    )
                    // Cloudy yet sunny: broken/thick clouds WITH genuine direct sunbeam breaking through
                    hasTrueDirectSunbeam -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = if ((opaqueLowMid in 0..64)) "Partly sunny" else "Mostly cloudy",
                        cloudCoverPercent = (if (opaqueLowMid >= 0) opaqueLowMid else 70).coerceIn(58, 78)
                    )
                    !isDay -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 74
                    )
                    // Daily forecast reconciliation (no hourly radiation telemetry) when Open-Meteo also says Overcast
                    hasNoTelemetry && openMeteoWmo == 3 -> ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 86
                    )
                    // Moderate broken clouds with partial sky brightness
                    opaqueLowMid in 0..68 || (hasNoTelemetry && openMeteoWmo <= 2) -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = (if (opaqueLowMid >= 0) opaqueLowMid else 72).coerceIn(66, 78)
                    )
                    // Thick low/mid cloud deck (>= 69%) blocking direct sunlight -> true Cloudy sky
                    else -> ReconciledSkyCondition(
                        weatherCode = 3,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = (if (opaqueLowMid >= 0) opaqueLowMid else 88).coerceIn(85, 95)
                    )
                }
            }

            lower.contains("cloudy") || lower.contains("overcast") || iconLower.contains("/ovc") -> {
                when {
                    // High cirrus only + real direct sunlight
                    hasHighCloudFilteredSun && directRadiationWm2 >= 65.0 -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = 54
                    )
                    // Strong direct sunbeams breaking through a cloudy deck ("Cloudy yet sunny")
                    hasTrueDirectSunbeam && directRadiationWm2 >= 115.0 && directBeamRatio >= 0.34 -> ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Mostly cloudy",
                        cloudCoverPercent = 76
                    )
                    else -> {
                        val label = if (lower.contains("cloudy")) "Cloudy" else "Overcast"
                        ReconciledSkyCondition(
                            weatherCode = 3,
                            conditionLabel = label,
                            cloudCoverPercent = (if (opaqueLowMid >= 85) opaqueLowMid else 94).coerceIn(88, 98)
                        )
                    }
                }
            }

            // Probabilistic phrase like "Slight Chance Light Rain" (low PoP, zero active precip)
            isProbabilisticPrecip -> when {
                iconLower.contains("/skc") || iconLower.contains("/few") -> ReconciledSkyCondition(
                    weatherCode = 1,
                    conditionLabel = if (isDay) "Mostly sunny" else "Mostly clear",
                    cloudCoverPercent = 28
                )
                iconLower.contains("/sct") || hasHighCloudFilteredSun -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = if (isDay) "Partly sunny" else "Partly cloudy",
                    cloudCoverPercent = 50
                )
                hasTrueDirectSunbeam -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Mostly cloudy",
                    cloudCoverPercent = (if (opaqueLowMid >= 0) opaqueLowMid else 72).coerceIn(64, 78)
                )
                !isDay && (opaqueLowMid in 0..68 || openMeteoWmo <= 2) -> ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = "Partly cloudy",
                    cloudCoverPercent = 66
                )
                else -> ReconciledSkyCondition(
                    weatherCode = 3,
                    conditionLabel = "Cloudy",
                    cloudCoverPercent = 90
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
        opaqueLowMidClouds: Int,
        cloudCoverHigh: Int,
        directRadiationWm2: Double,
        shortwaveRadiationWm2: Double,
        directBeamRatio: Double
    ): ReconciledSkyCondition {
        val defaultClouds = when {
            opaqueLowMidClouds in 0..100 && wmo in 1..3 -> {
                if (wmo == 3 && opaqueLowMidClouds >= 70) maxOf(cloudCoverTotal, opaqueLowMidClouds)
                else if (cloudCoverTotal in 0..100) ((opaqueLowMidClouds * 0.72 + cloudCoverTotal * 0.28).roundToInt())
                else opaqueLowMidClouds
            }
            cloudCoverTotal in 0..100 -> cloudCoverTotal
            else -> WeatherSnapshot.defaultCloudCoverForWmo(wmo)
        }.safeClamp(0, 100)

        val hasTrueDirectSunbeam = isDay &&
            directRadiationWm2 >= 70.0 &&
            (directBeamRatio < 0.0 || directBeamRatio >= 0.26)

        // Trace model drizzle (wmo == 51 with <= 0.12 mm) when sky has real direct sun and is dry
        if (wmo == 51 && precipitationMm <= 0.12 && hasTrueDirectSunbeam) {
            return ReconciledSkyCondition(
                weatherCode = 2,
                conditionLabel = if (isDay) "Mostly cloudy" else "Partly cloudy",
                cloudCoverPercent = 72
            )
        }

        if (isDay && precipitationMm <= 0.12) {
            // If Open-Meteo sent wmo = 2 (Partly cloudy) but low/mid clouds are >= 84% with near-zero direct sun, it's Cloudy!
            if (wmo == 2 && opaqueLowMidClouds >= 84 && directRadiationWm2 in 0.0..30.0 &&
                (directBeamRatio < 0.0 || directBeamRatio < 0.16)
            ) {
                return ReconciledSkyCondition(
                    weatherCode = 3,
                    conditionLabel = "Cloudy",
                    cloudCoverPercent = opaqueLowMidClouds.coerceIn(86, 96)
                )
            }

            // Daytime wmo = 3 (Overcast) or Fog: distinguish high thin cirrus vs cloudy-yet-sunny vs true overcast
            if (wmo == 3 || wmo == 45 || wmo == 48) {
                val effectiveOpaque = if (opaqueLowMidClouds in 0..100) opaqueLowMidClouds else defaultClouds
                // 1. High thin cirrus only (minimal low + mid clouds) with strong direct sun -> Mostly sunny
                if (directRadiationWm2 >= 150.0 && effectiveOpaque <= 25 &&
                    (directBeamRatio < 0.0 || directBeamRatio >= 0.40)
                ) {
                    val highHint = if (cloudCoverHigh > 50) 28 else 24
                    return ReconciledSkyCondition(
                        weatherCode = 1,
                        conditionLabel = "Mostly sunny",
                        cloudCoverPercent = effectiveOpaque.coerceIn(highHint, 34)
                    )
                }
                // 2. Light/moderate low+mid clouds (<= 38%) with real direct sunlight -> Partly sunny
                if (effectiveOpaque <= 38 &&
                    (directRadiationWm2 >= 45.0 || (directRadiationWm2 >= 25.0 && shortwaveRadiationWm2 >= 150.0))
                ) {
                    return ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = "Partly sunny",
                        cloudCoverPercent = effectiveOpaque.coerceIn(46, 58)
                    )
                }
                // 3. Cloudy yet sunny: heavy cloud cover (40%..95%) BUT genuine direct solar beam (>= 95 W/m² & ratio >= 0.30)
                if (wmo == 3 && directRadiationWm2 >= 95.0 &&
                    (directBeamRatio < 0.0 || directBeamRatio >= 0.30)
                ) {
                    return ReconciledSkyCondition(
                        weatherCode = 2,
                        conditionLabel = if (effectiveOpaque <= 64) "Partly sunny" else "Mostly cloudy",
                        cloudCoverPercent = effectiveOpaque.coerceIn(60, 78)
                    )
                }
                // Otherwise: diffuse grey light without direct sunbeam -> stays true Overcast / Cloudy (wmo = 3)!
            }

            // Daytime wmo = 2 (Partly cloudy): preserve accurate cloud percentage so 50%-78% clouds look substantial
            if (wmo == 2) {
                val pct = (if (opaqueLowMidClouds >= 0) maxOf(opaqueLowMidClouds, defaultClouds) else defaultClouds)
                    .coerceIn(48, 80)
                val label = if (pct >= 68) "Mostly cloudy" else "Partly sunny"
                return ReconciledSkyCondition(
                    weatherCode = 2,
                    conditionLabel = label,
                    cloudCoverPercent = pct
                )
            }
        }

        // Nighttime high thin cirrus without low or mid cloud deck
        if (!isDay && precipitationMm <= 0.10 && wmo == 3 &&
            opaqueLowMidClouds in 0..25 && cloudCoverTotal in 0..86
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
