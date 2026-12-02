package com.crowinnovations.skypulseweather.data.repository

import com.crowinnovations.skypulseweather.data.remote.MetNoForecastResponse
import com.crowinnovations.skypulseweather.data.remote.MetNoTimeseriesDto
import com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto
import com.crowinnovations.skypulseweather.data.remote.OpenMeteoCurrentDto
import com.crowinnovations.skypulseweather.data.remote.OpenMeteoDailyDto
import com.crowinnovations.skypulseweather.data.remote.OpenMeteoForecastResponse
import com.crowinnovations.skypulseweather.data.remote.OpenMeteoHourlyDto
import com.crowinnovations.skypulseweather.domain.CelestialTimeResolver
import com.crowinnovations.skypulseweather.domain.SkyConditionReconciler
import com.crowinnovations.skypulseweather.domain.safeClamp
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Builds a complete [OpenMeteoForecastResponse] from official secondary weather providers
 * (MET Norway `api.met.no` ECMWF 10-day global forecast + NOAA/NWS `api.weather.gov` 2.5km NDFD
 * for U.S. locations) whenever Open-Meteo experiences an outage (e.g. HTTP 502/503/429 or timeout).
 */
internal object FallbackForecastMapper {

    private const val MS_TO_MPH = 2.23693629
    private val LOCAL_MINUTE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.US)
    private val NUMBER_REGEX = Regex("\\d+(?:\\.\\d+)?")

    private data class ParsedMetPoint(
        val epochMillis: Long,
        val zoned: ZonedDateTime,
        val raw: MetNoTimeseriesDto
    )

    fun buildFallbackForecastResponse(
        metNoResponse: MetNoForecastResponse?,
        nwsHourlyPeriods: List<NwsForecastPeriodDto>,
        nwsDailyPeriods: List<NwsForecastPeriodDto>,
        timezoneId: String?,
        latitude: Double,
        longitude: Double,
        nowMillis: Long
    ): OpenMeteoForecastResponse? {
        val zoneId = CelestialTimeResolver.resolveZoneId(timezoneId, longitude)
        val metPoints = metNoResponse?.properties?.timeseries.orEmpty().mapNotNull { ts ->
            val inst = runCatching { Instant.parse(ts.time) }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(ts.time).toInstant() }.getOrNull()
                ?: return@mapNotNull null
            ParsedMetPoint(
                epochMillis = inst.toEpochMilli(),
                zoned = inst.atZone(zoneId),
                raw = ts
            )
        }.sortedBy { it.epochMillis }

        if (metPoints.isEmpty() && nwsHourlyPeriods.isEmpty() && nwsDailyPeriods.isEmpty()) {
            return null
        }

        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val nowHourZoned = nowZoned.truncatedTo(ChronoUnit.HOURS)
        val todayDate = nowZoned.toLocalDate()

        // 1. Build 10-Day Daily Forecast (with exact NOAA astronomical sunrise/sunset in local zone)
        val dailyDates = mutableListOf<String>()
        val dailyCodes = mutableListOf<Int?>()
        val dailyMaxC = mutableListOf<Double?>()
        val dailyMinC = mutableListOf<Double?>()
        val dailyPopMax = mutableListOf<Int?>()
        val dailySunrise = mutableListOf<String?>()
        val dailySunset = mutableListOf<String?>()

        var lastValidHigh = 20.0
        var lastValidLow = 10.0
        var lastValidCode = 1
        var lastValidPop = 0

        for (dayOffset in 0 until 10) {
            val date = todayDate.plusDays(dayOffset.toLong())
            val sunTimes = CelestialTimeResolver.calculateAstronomicalSunTimes(
                latitude = latitude,
                longitude = longitude,
                date = date,
                zoneId = zoneId
            )
            val sunriseStr = sunTimes.sunrise?.toLocalDateTime()?.format(LOCAL_MINUTE_FMT)
                ?: date.atTime(6, 30).format(LOCAL_MINUTE_FMT)
            val sunsetStr = sunTimes.sunset?.toLocalDateTime()?.format(LOCAL_MINUTE_FMT)
                ?: date.atTime(18, 30).format(LOCAL_MINUTE_FMT)

            val dayMet = metPoints.filter { it.zoned.toLocalDate() == date }
            val dayNwsPeriods = nwsDailyPeriods.filter { p ->
                val pDate = runCatching {
                    OffsetDateTime.parse(p.startTime).atZoneSameInstant(zoneId).toLocalDate()
                }.getOrNull()
                pDate == date
            }
            val dayNwsHourly = nwsHourlyPeriods.filter { p ->
                val pDate = runCatching {
                    OffsetDateTime.parse(p.startTime).atZoneSameInstant(zoneId).toLocalDate()
                }.getOrNull()
                pDate == date
            }

            val tempsC = mutableListOf<Double>()
            dayMet.forEach { pt ->
                val det = pt.raw.data?.instant?.details
                det?.airTemperature?.takeIf { it.isFinite() }?.let { tempsC += it }
                pt.raw.data?.next6Hours?.details?.airTemperatureMax?.takeIf { it.isFinite() }?.let { tempsC += it }
                pt.raw.data?.next6Hours?.details?.airTemperatureMin?.takeIf { it.isFinite() }?.let { tempsC += it }
            }
            dayNwsPeriods.forEach { p -> nwsTempToCelsius(p)?.let { tempsC += it } }
            if (tempsC.isEmpty()) {
                dayNwsHourly.forEach { p -> nwsTempToCelsius(p)?.let { tempsC += it } }
            }

            val highC = tempsC.maxOrNull() ?: lastValidHigh
            val lowC = tempsC.minOrNull()?.coerceAtMost(highC) ?: lastValidLow.coerceAtMost(highC)

            val pops = mutableListOf<Int>()
            dayMet.forEach { pt ->
                extractMetPop(pt.raw)?.let { pops += it }
            }
            dayNwsPeriods.forEach { p ->
                p.probabilityOfPrecipitation?.value?.roundToInt()?.safeClamp(0, 100)?.let { pops += it }
            }
            dayNwsHourly.forEach { p ->
                p.probabilityOfPrecipitation?.value?.roundToInt()?.safeClamp(0, 100)?.let { pops += it }
            }
            val popMax = pops.maxOrNull() ?: if (dayMet.isEmpty() && dayNwsPeriods.isEmpty()) lastValidPop else 0

            val nwsDayPeriod = SkyConditionReconciler.findDaytimeNwsPeriodForDate(nwsDailyPeriods, date, zoneId)
                ?: dayNwsPeriods.firstOrNull()
            val middayMet = dayMet.minByOrNull { abs(it.zoned.hour - 13) } ?: dayMet.firstOrNull()
            val dayCode = when {
                middayMet != null -> {
                    val det = middayMet.raw.data?.instant?.details
                    val symbol = middayMet.raw.data?.next6Hours?.summary?.symbolCode
                        ?: middayMet.raw.data?.next12Hours?.summary?.symbolCode
                        ?: middayMet.raw.data?.next1Hours?.summary?.symbolCode
                    val baseWmo = symbolToWmo(symbol, det?.fogAreaFraction, det?.cloudAreaFraction)
                    if (nwsDayPeriod != null) {
                        SkyConditionReconciler.reconcileCondition(
                            openMeteoWmo = baseWmo,
                            isDay = true,
                            cloudCoverTotal = det?.cloudAreaFraction?.roundToInt() ?: -1,
                            cloudCoverLow = det?.cloudAreaFractionLow?.roundToInt() ?: -1,
                            cloudCoverMid = det?.cloudAreaFractionMedium?.roundToInt() ?: -1,
                            cloudCoverHigh = det?.cloudAreaFractionHigh?.roundToInt() ?: -1,
                            nwsPeriod = nwsDayPeriod
                        ).weatherCode
                    } else {
                        baseWmo
                    }
                }
                nwsDayPeriod != null -> SkyConditionReconciler.reconcileCondition(
                    openMeteoWmo = 0,
                    isDay = true,
                    nwsPeriod = nwsDayPeriod
                ).weatherCode
                else -> lastValidCode
            }

            lastValidHigh = highC
            lastValidLow = lowC
            lastValidCode = dayCode
            lastValidPop = popMax

            dailyDates += date.toString()
            dailyCodes += dayCode
            dailyMaxC += highC
            dailyMinC += lowC
            dailyPopMax += popMax
            dailySunrise += sunriseStr
            dailySunset += sunsetStr
        }

        // 2. Build 36-Hour Hourly Forecast starting at nowHourZoned
        val hourlyTimes = mutableListOf<String>()
        val hourlyTempC = mutableListOf<Double?>()
        val hourlyPop = mutableListOf<Int?>()
        val hourlyCode = mutableListOf<Int?>()
        val hourlyCloud = mutableListOf<Int?>()
        val hourlyCloudLow = mutableListOf<Int?>()
        val hourlyCloudMid = mutableListOf<Int?>()
        val hourlyCloudHigh = mutableListOf<Int?>()
        val hourlyDirectRad = mutableListOf<Double?>()
        val hourlyShortwaveRad = mutableListOf<Double?>()
        val hourlyDiffuseRad = mutableListOf<Double?>()
        val hourlyIsDay = mutableListOf<Int?>()

        for (h in 0 until 36) {
            val slotZoned = nowHourZoned.plusHours(h.toLong())
            val slotMillis = slotZoned.toInstant().toEpochMilli()
            val metPt = findNearestMetPoint(metPoints, slotMillis, maxDeltaMillis = 4L * 3_600_000L)
            val nwsPt = SkyConditionReconciler.findMatchingNwsPeriod(nwsHourlyPeriods, slotMillis)
            if (metPt == null && nwsPt == null) continue

            val sunTimes = CelestialTimeResolver.calculateAstronomicalSunTimes(
                latitude = latitude,
                longitude = longitude,
                date = slotZoned.toLocalDate(),
                zoneId = zoneId
            )
            val isDaySlot = if (sunTimes.sunrise != null && sunTimes.sunset != null) {
                !slotZoned.isBefore(sunTimes.sunrise) && slotZoned.isBefore(sunTimes.sunset)
            } else {
                sunTimes.isPolarDay || (nwsPt?.isDaytime ?: true)
            }

            val det = metPt?.raw?.data?.instant?.details
            val tempC = interpolateMetTemp(metPoints, slotMillis)
                ?: det?.airTemperature
                ?: nwsPt?.let { nwsTempToCelsius(it) }
                ?: continue

            val pop = nwsPt?.probabilityOfPrecipitation?.value?.roundToInt()?.safeClamp(0, 100)
                ?: metPt?.let { extractMetPop(it.raw) }
                ?: 0

            val symbol = metPt?.raw?.data?.next1Hours?.summary?.symbolCode
                ?: metPt?.raw?.data?.next6Hours?.summary?.symbolCode
                ?: metPt?.raw?.data?.next12Hours?.summary?.symbolCode
            val wmo = if (metPt != null) {
                symbolToWmo(symbol, det?.fogAreaFraction, det?.cloudAreaFraction)
            } else if (nwsPt != null) {
                SkyConditionReconciler.reconcileCondition(openMeteoWmo = 0, isDay = isDaySlot, nwsPeriod = nwsPt).weatherCode
            } else {
                0
            }

            hourlyTimes += slotZoned.toLocalDateTime().format(LOCAL_MINUTE_FMT)
            hourlyTempC += tempC
            hourlyPop += pop
            hourlyCode += wmo
            hourlyCloud += det?.cloudAreaFraction?.roundToInt()?.safeClamp(0, 100) ?: -1
            hourlyCloudLow += det?.cloudAreaFractionLow?.roundToInt()?.safeClamp(0, 100) ?: -1
            hourlyCloudMid += det?.cloudAreaFractionMedium?.roundToInt()?.safeClamp(0, 100) ?: -1
            hourlyCloudHigh += det?.cloudAreaFractionHigh?.roundToInt()?.safeClamp(0, 100) ?: -1
            hourlyDirectRad += -1.0
            hourlyShortwaveRad += -1.0
            hourlyDiffuseRad += -1.0
            hourlyIsDay += if (isDaySlot) 1 else 0
        }

        if (hourlyTimes.isEmpty()) return null

        // 3. Build Current Weather Snapshot DTO
        val currentMet = findNearestMetPoint(metPoints, nowMillis, maxDeltaMillis = 3L * 3_600_000L)
        val currentDet = currentMet?.raw?.data?.instant?.details
        val currentNws = SkyConditionReconciler.findMatchingNwsPeriod(nwsHourlyPeriods, nowMillis)
            ?: nwsHourlyPeriods.firstOrNull()

        val todaySun = CelestialTimeResolver.calculateAstronomicalSunTimes(
            latitude = latitude,
            longitude = longitude,
            date = todayDate,
            zoneId = zoneId
        )
        val isDayNow = if (todaySun.sunrise != null && todaySun.sunset != null) {
            !nowZoned.isBefore(todaySun.sunrise) && nowZoned.isBefore(todaySun.sunset)
        } else {
            todaySun.isPolarDay || (currentNws?.isDaytime ?: true)
        }

        val currentTempC = currentDet?.airTemperature
            ?: currentNws?.let { nwsTempToCelsius(it) }
            ?: hourlyTempC.firstOrNull()
            ?: 20.0

        val windMph = currentDet?.windSpeedMs?.takeIf { it >= 0.0 }?.let { it * MS_TO_MPH }
            ?: parseNwsWindMph(currentNws?.windSpeed)
        val humidityPct = currentDet?.relativeHumidity?.roundToInt()?.safeClamp(0, 100)
            ?: currentNws?.relativeHumidity?.value?.roundToInt()?.safeClamp(0, 100)
            ?: 50
        val apparentC = currentDet?.apparentAirTemperature
            ?: computeApparentTempCelsius(currentTempC, windMph.coerceAtLeast(0.0), humidityPct)

        val precipMm = currentMet?.raw?.data?.next1Hours?.details?.precipitationAmount
            ?: currentMet?.raw?.data?.next6Hours?.details?.precipitationAmount?.div(6.0)
            ?: 0.0

        val curSymbol = currentMet?.raw?.data?.next1Hours?.summary?.symbolCode
            ?: currentMet?.raw?.data?.next6Hours?.summary?.symbolCode
        val curWmo = if (currentMet != null) {
            symbolToWmo(curSymbol, currentDet?.fogAreaFraction, currentDet?.cloudAreaFraction)
        } else if (currentNws != null) {
            SkyConditionReconciler.reconcileCondition(openMeteoWmo = 0, isDay = isDayNow, nwsPeriod = currentNws).weatherCode
        } else {
            hourlyCode.firstOrNull() ?: 0
        }

        val cloudTotal = currentDet?.cloudAreaFraction?.roundToInt()?.safeClamp(0, 100) ?: -1
        val uvNow = if (!isDayNow) {
            0.0
        } else {
            val clearUv = currentDet?.uvIndexClearSky
            if (clearUv != null && clearUv >= 0.0) {
                val cloudFactor = if (cloudTotal in 0..100) {
                    1.0 - 0.72 * (cloudTotal / 100.0).pow(1.4)
                } else {
                    1.0
                }
                (clearUv * cloudFactor).coerceAtLeast(0.0)
            } else {
                0.0
            }
        }

        val currentDto = OpenMeteoCurrentDto(
            time = nowZoned.toLocalDateTime().format(LOCAL_MINUTE_FMT),
            temperature2m = currentTempC,
            apparentTemperature = apparentC,
            isDay = if (isDayNow) 1 else 0,
            precipitation = precipMm,
            weatherCode = curWmo,
            cloudCover = cloudTotal,
            cloudCoverLow = currentDet?.cloudAreaFractionLow?.roundToInt()?.safeClamp(0, 100) ?: -1,
            cloudCoverMid = currentDet?.cloudAreaFractionMedium?.roundToInt()?.safeClamp(0, 100) ?: -1,
            cloudCoverHigh = currentDet?.cloudAreaFractionHigh?.roundToInt()?.safeClamp(0, 100) ?: -1,
            directRadiation = -1.0,
            shortwaveRadiation = -1.0,
            diffuseRadiation = -1.0,
            windSpeed10m = windMph,
            relativeHumidity2m = humidityPct,
            uvIndex = uvNow
        )

        return OpenMeteoForecastResponse(
            latitude = latitude,
            longitude = longitude,
            timezone = zoneId.id,
            current = currentDto,
            hourly = OpenMeteoHourlyDto(
                time = hourlyTimes,
                temperature2m = hourlyTempC,
                precipitationProbability = hourlyPop,
                weatherCode = hourlyCode,
                cloudCover = hourlyCloud,
                cloudCoverLow = hourlyCloudLow,
                cloudCoverMid = hourlyCloudMid,
                cloudCoverHigh = hourlyCloudHigh,
                directRadiation = hourlyDirectRad,
                shortwaveRadiation = hourlyShortwaveRad,
                diffuseRadiation = hourlyDiffuseRad,
                isDay = hourlyIsDay
            ),
            daily = OpenMeteoDailyDto(
                time = dailyDates,
                weatherCode = dailyCodes,
                temperatureMax = dailyMaxC,
                temperatureMin = dailyMinC,
                precipitationProbabilityMax = dailyPopMax,
                sunrise = dailySunrise,
                sunset = dailySunset
            )
        )
    }

    internal fun symbolToWmo(symbolCode: String?, fogFraction: Double?, cloudFraction: Double?): Int {
        val s = symbolCode?.lowercase(Locale.US).orEmpty()
        if (s.isNotBlank()) {
            when {
                s.contains("thunder") -> return 95
                s.contains("sleet") -> return 66
                s.contains("heavysnow") -> return 75
                s.contains("lightsnow") -> return 71
                s.contains("snow") -> return 73
                s.contains("heavyrain") -> return 65
                s.contains("lightrain") -> return 61
                s.contains("rainshowers") -> return 80
                s.contains("drizzle") -> return 51
                s.contains("rain") -> return 63
                s.contains("fog") -> return 45
                s.contains("partlycloudy") -> return 2
                s.contains("cloudy") -> return 3
                s.contains("fair") -> return 1
                s.contains("clearsky") -> return 0
            }
        }
        if (fogFraction != null && fogFraction >= 50.0) return 45
        val cloud = cloudFraction ?: return 0
        return when {
            cloud >= 85.0 -> 3
            cloud >= 45.0 -> 2
            cloud >= 18.0 -> 1
            else -> 0
        }
    }

    private fun extractMetPop(ts: MetNoTimeseriesDto): Int? {
        val directPop = ts.data?.next1Hours?.details?.probabilityOfPrecipitation
            ?: ts.data?.next6Hours?.details?.probabilityOfPrecipitation
            ?: ts.data?.next12Hours?.details?.probabilityOfPrecipitation
        if (directPop != null && directPop.isFinite()) {
            return directPop.roundToInt().safeClamp(0, 100)
        }
        val precip1h = ts.data?.next1Hours?.details?.precipitationAmount
        if (precip1h != null && precip1h.isFinite()) {
            return when {
                precip1h >= 2.5 -> 85
                precip1h >= 0.8 -> 65
                precip1h >= 0.1 -> 40
                else -> 0
            }
        }
        val precip6h = ts.data?.next6Hours?.details?.precipitationAmount
        if (precip6h != null && precip6h.isFinite()) {
            return when {
                precip6h >= 5.0 -> 80
                precip6h >= 1.5 -> 60
                precip6h >= 0.2 -> 35
                else -> 0
            }
        }
        return null
    }

    private fun findNearestMetPoint(
        points: List<ParsedMetPoint>,
        targetMillis: Long,
        maxDeltaMillis: Long
    ): ParsedMetPoint? {
        if (points.isEmpty()) return null
        val best = points.minByOrNull { abs(it.epochMillis - targetMillis) } ?: return null
        return if (abs(best.epochMillis - targetMillis) <= maxDeltaMillis) best else null
    }

    private fun interpolateMetTemp(points: List<ParsedMetPoint>, targetMillis: Long): Double? {
        if (points.isEmpty()) return null
        val exact = points.firstOrNull { abs(it.epochMillis - targetMillis) <= 30 * 60_000L }
        if (exact != null) {
            return exact.raw.data?.instant?.details?.airTemperature
        }
        val before = points.lastOrNull { it.epochMillis <= targetMillis }
        val after = points.firstOrNull { it.epochMillis >= targetMillis }
        val tBefore = before?.raw?.data?.instant?.details?.airTemperature
        val tAfter = after?.raw?.data?.instant?.details?.airTemperature
        if (before != null && after != null && tBefore != null && tAfter != null && after.epochMillis > before.epochMillis) {
            val span = (after.epochMillis - before.epochMillis).toDouble()
            if (span <= 7L * 3_600_000L) {
                val frac = ((targetMillis - before.epochMillis) / span).safeClamp(0.0, 1.0)
                return tBefore + (tAfter - tBefore) * frac
            }
        }
        return null
    }

    private fun nwsTempToCelsius(period: NwsForecastPeriodDto): Double? {
        val raw = period.temperature?.takeIf { it.isFinite() } ?: return null
        return if (period.temperatureUnit.equals("C", ignoreCase = true)) {
            raw
        } else {
            (raw - 32.0) * 5.0 / 9.0
        }
    }

    private fun parseNwsWindMph(rawWind: String?): Double {
        if (rawWind.isNullOrBlank()) return -1.0
        val nums = NUMBER_REGEX.findAll(rawWind).mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (nums.isEmpty()) return -1.0
        val avg = nums.average()
        return if (rawWind.contains("km", ignoreCase = true)) avg * 0.621371 else avg
    }

    private fun computeApparentTempCelsius(tempC: Double, windMph: Double, humidityPct: Int): Double {
        val windKmh = windMph * 1.60934
        if (tempC <= 10.0 && windKmh > 4.8) {
            val vPow = windKmh.pow(0.16)
            return 13.12 + 0.6215 * tempC - 11.37 * vPow + 0.3965 * tempC * vPow
        }
        val windMs = windMph / MS_TO_MPH
        val vaporPressureHpa = (humidityPct.safeClamp(0, 100) / 100.0) * 6.105 * exp((17.27 * tempC) / (237.7 + tempC))
        return tempC + 0.33 * vaporPressureHpa - 0.70 * windMs - 4.00
    }
}
