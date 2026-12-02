package com.crowinnovations.skypulseweather

import com.crowinnovations.skypulseweather.domain.DailyForecastItem
import com.crowinnovations.skypulseweather.domain.DisplayFontStyle
import com.crowinnovations.skypulseweather.domain.DisplayTextColor
import com.crowinnovations.skypulseweather.domain.InputSecurityValidator
import com.crowinnovations.skypulseweather.domain.LunarPhaseCalculator
import com.crowinnovations.skypulseweather.domain.TempUnit
import com.crowinnovations.skypulseweather.domain.UsStateAbbreviations
import com.crowinnovations.skypulseweather.domain.WeatherAlert
import com.crowinnovations.skypulseweather.domain.WeatherCondition
import com.crowinnovations.skypulseweather.domain.WeatherSnapshot
import com.crowinnovations.skypulseweather.domain.WindUnit
import com.crowinnovations.skypulseweather.domain.normalizeCacheCell
import com.crowinnovations.skypulseweather.domain.safeClamp
import com.crowinnovations.skypulseweather.widget.WidgetBitmapRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherDomainTest {

    @Test
    fun tempUnitConvertsAccurately() {
        assertEquals("68°", TempUnit.FAHRENHEIT.format(20.0))
        assertEquals("32°F", TempUnit.FAHRENHEIT.format(0.0, showUnitLetter = true))
        assertEquals("20°C", TempUnit.CELSIUS.format(20.0, showUnitLetter = true))
    }

    @Test
    fun safeClampNeverThrowsOnInvertedRange() {
        assertEquals(10f, 5f.safeClamp(10f, 2f), 0.001f)
        assertEquals(15, 25.safeClamp(15, 5))
        assertEquals(0.5, 0.5.safeClamp(0.0, 1.0), 0.001)
    }

    @Test
    fun wmoCodesMapToExpectedConditions() {
        assertEquals(WeatherCondition.CLEAR_DAY, WeatherCondition.fromWmo(0, isDay = true))
        assertEquals(WeatherCondition.CLEAR_NIGHT, WeatherCondition.fromWmo(0, isDay = false))
        assertEquals(WeatherCondition.PARTLY_CLOUDY_DAY, WeatherCondition.fromWmo(2, isDay = true))
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromWmo(63, isDay = true))
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromWmo(73, isDay = true))
        assertEquals(WeatherCondition.THUNDERSTORM, WeatherCondition.fromWmo(95, isDay = false))
    }

    @Test
    fun lunarPhaseCalculatesNewQuarterAndFullAccurately() {
        // 2000-01-06 18:14 UTC — Astronomical New Moon
        val newMoon = LunarPhaseCalculator.calculate(947_182_440_000L)
        assertEquals("New Moon", newMoon.phaseName)
        assertTrue(newMoon.illuminationPercent <= 2)

        // 2026-11-23 05:38 UTC — Waxing Gibbous (~97% illuminated)
        val nov23_2026 = java.time.Instant.parse("2026-11-23T05:38:00Z").toEpochMilli()
        val waxingGibbous = LunarPhaseCalculator.calculate(nov23_2026)
        assertEquals("Waxing Gibbous", waxingGibbous.phaseName)
        assertTrue(waxingGibbous.isWaxing)
        assertTrue(waxingGibbous.illuminationPercent in 94..99)

        // 2026-12-05 12:00 UTC — Waning Crescent
        val dec05_2026 = java.time.Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()
        val waningCrescent = LunarPhaseCalculator.calculate(dec05_2026)
        assertEquals("Waning Crescent", waningCrescent.phaseName)
        assertFalse(waningCrescent.isWaxing)
        assertTrue(waningCrescent.illuminationPercent in 5..40)
    }

    @Test
    fun tornadoWarningTriggersStrictlyOnlyForTornadoWarning() {
        fun snapWithAlerts(vararg events: String) = WeatherSnapshot(
            locationId = 1L,
            cacheCellKey = "39.30,-76.62",
            currentTempCelsius = 18.0,
            feelsLikeCelsius = 18.0,
            highCelsius = 22.0,
            lowCelsius = 12.0,
            precipProbability = 40,
            humidityPercent = 70,
            windMph = 12.0,
            weatherCode = 95,
            isDay = true,
            conditionLabel = "Thunderstorm",
            cloudCoverPercent = 90,
            hourly = emptyList(),
            daily = emptyList(),
            alerts = events.map {
                WeatherAlert(
                    id = it,
                    event = it,
                    severity = "Severe",
                    headline = it,
                    description = it
                )
            },
            timezoneId = "America/New_York",
            fetchedAtMillis = 1000L,
            forecastFetchedAtMillis = 1000L,
            alertsFetchedAtMillis = 1000L
        )

        assertFalse(snapWithAlerts().hasTornadoWarning)
        assertFalse(snapWithAlerts("Special Weather Statement", "Severe Thunderstorm Warning", "Tornado Watch").hasTornadoWarning)
        assertTrue(snapWithAlerts("Tornado Warning").hasTornadoWarning)
    }

    @Test
    fun cacheCellNormalizesNearbyPointsToSameGrid() {
        val c1 = normalizeCacheCell(39.2946, -76.6252)
        val c2 = normalizeCacheCell(39.2989, -76.6211)
        assertEquals(c1, c2)
    }

    @Test
    fun usStateAbbreviationsResolve() {
        assertEquals("MD", UsStateAbbreviations.abbreviate("Maryland"))
        assertEquals("CA", UsStateAbbreviations.abbreviate("California"))
        assertEquals("NY", UsStateAbbreviations.abbreviate("NY"))
    }

    @Test
    fun windAndUvTelemetryFormatsProfessionally() {
        fun sample(windMph: Double, uvIndex: Double, isDay: Boolean) = WeatherSnapshot(
            locationId = 1L,
            cacheCellKey = "39.30,-76.62",
            currentTempCelsius = 20.0,
            feelsLikeCelsius = 20.0,
            highCelsius = 24.0,
            lowCelsius = 14.0,
            precipProbability = 10,
            humidityPercent = 55,
            windMph = windMph,
            uvIndex = uvIndex,
            weatherCode = 1,
            isDay = isDay,
            conditionLabel = "Mostly sunny",
            cloudCoverPercent = 20,
            hourly = emptyList(),
            daily = emptyList(),
            alerts = emptyList(),
            timezoneId = "America/New_York",
            fetchedAtMillis = 1000L,
            forecastFetchedAtMillis = 1000L,
            alertsFetchedAtMillis = 1000L
        )

        val dayMod = sample(windMph = 11.4, uvIndex = 5.2, isDay = true)
        assertEquals("Wind 11 mph  ·  UV 5 (Moderate)", dayMod.formatWindAndUvLine(WindUnit.MPH, compact = false))
        assertEquals("Wind 11 mph · UV 5 (Mod)", dayMod.formatWindAndUvLine(WindUnit.MPH, compact = true))
        assertEquals("Wind 18 km/h · UV 5 (Mod)", dayMod.formatWindAndUvLine(WindUnit.KMH, compact = true))

        val nightKnownWind = sample(windMph = 6.8, uvIndex = -1.0, isDay = false)
        assertEquals("Wind 7 mph  ·  UV 0 (Low)", nightKnownWind.formatWindAndUvLine(WindUnit.MPH, compact = false))
        assertEquals("Wind 11 km/h  ·  UV 0 (Low)", nightKnownWind.formatWindAndUvLine(WindUnit.KMH, compact = false))

        val unknownWindKnownUv = sample(windMph = -1.0, uvIndex = 9.0, isDay = true)
        assertEquals("UV 9 (Very High)", unknownWindKnownUv.formatWindAndUvLine(WindUnit.MPH, compact = false))
        assertEquals("UV 9 (V.High)", unknownWindKnownUv.formatWindAndUvLine(WindUnit.KMH, compact = true))
    }

    @Test
    fun inputSecurityValidatorEnforcesStrictAllowlistAndSsrfProtection() {
        // Valid ZIPs and Unicode cities pass cleanly
        assertEquals("20001", InputSecurityValidator.validateLocationSearchQuery("  20001\u200B "))
        assertEquals("St. John's, NL", InputSecurityValidator.validateLocationSearchQuery("St. John's, NL"))
        assertEquals("München", InputSecurityValidator.validateLocationSearchQuery("München"))

        // Injection, HTML, path traversal, and control payloads rejected
        assertNull(InputSecurityValidator.validateLocationSearchQuery("<script>alert(1)</script>"))
        assertNull(InputSecurityValidator.validateLocationSearchQuery("20001; DROP TABLE saved_locations;--"))
        assertNull(InputSecurityValidator.validateLocationSearchQuery("../../etc/passwd"))
        assertNull(InputSecurityValidator.validateLocationSearchQuery("a"))

        // Coordinate bounds validation
        assertTrue(InputSecurityValidator.areValidCoordinates(39.2946, -76.6252))
        assertFalse(InputSecurityValidator.areValidCoordinates(95.0, -76.0))
        assertFalse(InputSecurityValidator.areValidCoordinates(Double.NaN, 0.0))

        // Gateway SSRF & HTTPS validation
        assertTrue(InputSecurityValidator.validateHttpsGatewayUrl("") is InputSecurityValidator.GatewayValidationResult.Valid)
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("https://api.open-meteo.com/v1/forecast")
                is InputSecurityValidator.GatewayValidationResult.Valid
        )
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("http://api.open-meteo.com/v1/forecast")
                is InputSecurityValidator.GatewayValidationResult.Invalid
        )
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("https://localhost/v1/forecast")
                is InputSecurityValidator.GatewayValidationResult.Invalid
        )
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("https://169.254.169.254/latest/meta-data")
                is InputSecurityValidator.GatewayValidationResult.Invalid
        )
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("https://192.168.1.1/v1/forecast")
                is InputSecurityValidator.GatewayValidationResult.Invalid
        )
        assertTrue(
            InputSecurityValidator.validateHttpsGatewayUrl("https://admin:secret@api.open-meteo.com/v1/forecast")
                is InputSecurityValidator.GatewayValidationResult.Invalid
        )
    }

    @Test
    fun dailyForecastFormatsMonthDayWeekAndHighPrecipCorrectly() {
        val nov23Mon = DailyForecastItem(
            isoDate = "2026-11-23",
            dayLabel = "Mon",
            shortDayLabel = "Mon",
            highCelsius = 10.0,
            lowCelsius = 1.0,
            precipProbability = 50,
            weatherCode = 61
        )
        assertEquals("11/23 Mon", nov23Mon.monthDayWeekLabel)
        assertFalse(nov23Mon.showRainPercentBesideCloud) // strictly > 50%

        val nov26ThuRain = DailyForecastItem(
            isoDate = "2026-11-26",
            dayLabel = "Thu",
            shortDayLabel = "Thu",
            highCelsius = 13.0,
            lowCelsius = 5.0,
            precipProbability = 99,
            weatherCode = 63
        )
        assertEquals("11/26 Thu", nov26ThuRain.monthDayWeekLabel)
        assertTrue(nov26ThuRain.showRainPercentBesideCloud)

        val clearDayAnomaly = nov26ThuRain.copy(weatherCode = 0)
        assertFalse(clearDayAnomaly.showRainPercentBesideCloud)
    }

    @Test
    fun widgetMoonAndSunnyStageGeometryStaysBoundedAcrossAspectRatios() {
        for ((w, h) in listOf(406f to 321f, 374f to 250f, 390f to 215f, 380f to 168f, 180f to 180f, 80f to 80f)) {
            val moonBottom = WidgetBitmapRenderer.computeMoonBottomDp(w, h)
            assertTrue(moonBottom in 20f..(h * 0.78f))
            val (sunX, sunY, cy) = WidgetBitmapRenderer.computeSunnyCropAndSunCenter(w, h)
            assertTrue(sunX in 0.50f..0.90f)
            assertTrue(sunY in 0.15f..0.48f)
            assertTrue(cy in 0f..1f)

            // When top Time display is switched ON, Moon top rim must stay strictly below reserved clock band
            val topClockFrac = 0.16f
            val (_, moonYWithClock, moonRWithClock) = WidgetBitmapRenderer.computeMoonStageGeometry(
                w = w,
                h = h,
                topReservedFraction = topClockFrac,
                maxStageBottomFraction = 0.68f
            )
            assertTrue((moonYWithClock - moonRWithClock) >= h * topClockFrac)
            if (w >= 370f && h >= 245f) {
                // Ensure the 3D Moon remains large and prominent on 4x2 / 5x2 widgets even when Time is displayed
                assertTrue(moonRWithClock * 2f >= h * 0.44f)
            }
        }
        assertEquals(0.5f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.FONT_SIZE_STEP_SP, 0.001f)
        assertEquals(74f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_TIME_FONT_SP, 0.001f)
        assertEquals(74f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_FULL_SCREEN_TEMP_FONT_SP, 0.001f)
        assertEquals(74f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_WIDGET_TEMP_FONT_SP, 0.001f)
        assertEquals(7f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MIN_FORECAST_FONT_SP, 0.001f)
        assertEquals(11f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_FORECAST_FONT_SP, 0.001f)
        assertEquals(22f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_FORECAST_FONT_SP, 0.001f)
        assertEquals(7f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MIN_WIDGET_DETAILS_FONT_SP, 0.001f)
        assertEquals(11f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_DETAILS_FONT_SP, 0.001f)
        assertEquals(18f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_WIDGET_DETAILS_FONT_SP, 0.001f)
        assertEquals(7f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MIN_WIDGET_DATA_FONT_SP, 0.001f)
        assertEquals(9f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_DATA_FONT_SP, 0.001f)
        assertEquals(17f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_WIDGET_DATA_FONT_SP, 0.001f)
        assertEquals(8f, com.crowinnovations.skypulseweather.widget.resolveWidgetSwipeArrowsPhysicalSp(9.0f), 0.001f)
        assertEquals(6f, com.crowinnovations.skypulseweather.widget.resolveWidgetSwipeArrowsPhysicalSp(7.0f), 0.001f)
        assertEquals(16f, com.crowinnovations.skypulseweather.widget.resolveWidgetSwipeArrowsPhysicalSp(17.0f), 0.001f)
        assertEquals(60f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_TEMP_FONT_SP, 0.001f)
        assertEquals(16f, com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_TIME_FONT_SP, 0.001f)
        assertEquals(0xFF6AFF25.toInt(), com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_TEMP_COLOR_ARGB)
        assertEquals(0xFF18FF18.toInt(), com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.DEFAULT_WIDGET_TIME_COLOR_ARGB)
        assertEquals("12sp", com.crowinnovations.skypulseweather.ui.components.formatFontSpLabel(12.0f))
        assertEquals("12.5sp", com.crowinnovations.skypulseweather.ui.components.formatFontSpLabel(12.5f))
        assertEquals("11.5sp", com.crowinnovations.skypulseweather.ui.components.formatFontSpLabel(11.5f))
        assertEquals(127, com.crowinnovations.skypulseweather.ui.components.HoneycombColorWheel.wheelCells.size)
        assertEquals(
            "#FFFFFF",
            com.crowinnovations.skypulseweather.ui.components.HoneycombColorWheel.formatHex(
                com.crowinnovations.skypulseweather.ui.components.HoneycombColorWheel.wheelCells
                    .first { it.q == 0 && it.r == 0 }.argb
            )
        )
        assertEquals(4, DisplayFontStyle.entries.size)
        assertEquals(6, DisplayTextColor.entries.size)
        assertEquals(
            listOf("Off", "Left of Time", "Right of Time", "Below Time"),
            com.crowinnovations.skypulseweather.domain.DateDisplayPosition.entries.map { it.label }
        )
        assertEquals(
            listOf("Darken", "Default", "Lighten"),
            com.crowinnovations.skypulseweather.domain.BackingTone.entries.map { it.label }
        )
    }

    @Test
    fun separatedFullScreenAndWidgetSettingsAndSliderBackingWorkIndependently() {
        val defaults = com.crowinnovations.skypulseweather.data.local.AppPreferences()
        // Out-of-the-box widget & full-screen defaults match verified preset with 0-100% slider positions
        assertTrue(defaults.widgetShowTimeDisplay)
        assertEquals(com.crowinnovations.skypulseweather.domain.DateDisplayPosition.LEFT_OF_TIME, defaults.widgetDateDisplayPosition)
        assertEquals(16f, defaults.widgetTimeFontSizeSp, 0.001f)
        assertEquals(DisplayFontStyle.SERIF, defaults.widgetTimeFontStyle)
        assertEquals(0xFF18FF18.toInt(), defaults.widgetTimeTextColorArgb)
        assertEquals(80, defaults.widgetTimeTransparencyPct)
        assertEquals(60f, defaults.widgetTempFontSizeSp, 0.001f)
        assertEquals(DisplayFontStyle.DEFAULT, defaults.widgetTempFontStyle)
        assertEquals(0xFF6AFF25.toInt(), defaults.widgetTempTextColorArgb)
        assertEquals(11f, defaults.widgetDetailsFontSizeSp, 0.001f)
        assertEquals(85, defaults.widgetDetailsTransparencyPct)
        assertEquals(com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT, defaults.widgetDetailsBackingTone)
        assertEquals(9f, defaults.widgetDataFontSizeSp, 0.001f)
        assertEquals(com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT, defaults.widgetSliderBackingTone)
        assertEquals(86, defaults.widgetSliderTransparencyPct)
        assertEquals(45, defaults.forecastTransparencyPct)

        // Seamless legacy DataStore migration matches exact verified defaults
        assertEquals(
            45,
            com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.migrateLegacyForecastDeltaToPct(0)
        )
        assertEquals(
            85,
            com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.migrateLegacyWidgetDetailsDeltaToPct(
                -10,
                com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT
            )
        )
        assertEquals(
            86,
            com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.migrateLegacyWidgetSliderDeltaToPct(
                20,
                com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT
            )
        )
        assertEquals(
            80,
            com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.migrateLegacyWidgetTimeDeltaToPct(80)
        )

        val updatedWidgetOnly = defaults.copy(
            widgetTempFontSizeSp = 66.5f,
            widgetTempFontStyle = DisplayFontStyle.SERIF,
            widgetTempTextColorArgb = DisplayTextColor.MINT.argb,
            widgetShowTimeDisplay = false,
            widgetTimeTextColorArgb = DisplayTextColor.GOLD.argb,
            widgetDataFontSizeSp = 11.5f,
            widgetSliderBackingTone = com.crowinnovations.skypulseweather.domain.BackingTone.LIGHTEN,
            widgetSliderTransparencyPct = 15
        )
        // Full-screen fields remain completely untouched when widget fields change
        assertEquals(46f, updatedWidgetOnly.fullScreenTempFontSizeSp, 0.001f)
        assertEquals(DisplayFontStyle.SERIF, updatedWidgetOnly.fullScreenTempFontStyle)
        assertEquals(DisplayTextColor.WHITE.argb, updatedWidgetOnly.fullScreenTempTextColorArgb)
        assertFalse(updatedWidgetOnly.fullScreenShowTimeDisplay)
        assertEquals(com.crowinnovations.skypulseweather.domain.DateDisplayPosition.OFF, updatedWidgetOnly.fullScreenDateDisplayPosition)
        assertEquals(11f, updatedWidgetOnly.forecastFontSizeSp, 0.001f)
        assertEquals(45, updatedWidgetOnly.forecastTransparencyPct)

        // Full-screen Forecast Cards: 0% = 1.0f solid, 45% = exact palette default, 100% = 0.0f surface + 0.0f border
        val darkDayPalette = com.crowinnovations.skypulseweather.ui.theme.skyPaletteFor(
            WeatherCondition.PARTLY_CLOUDY_DAY,
            isDarkTheme = true
        )
        val fsDefault = com.crowinnovations.skypulseweather.ui.components.resolveEffectiveForecastPalette(
            darkDayPalette,
            45,
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT
        )
        val fsOpaqueZero = com.crowinnovations.skypulseweather.ui.components.resolveEffectiveForecastPalette(
            darkDayPalette,
            0,
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT
        )
        val fsInvisibleHundred = com.crowinnovations.skypulseweather.ui.components.resolveEffectiveForecastPalette(
            darkDayPalette,
            100,
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT
        )
        assertEquals(darkDayPalette.cardSurface.alpha, fsDefault.cardSurface.alpha, 0.0001f)
        assertEquals(darkDayPalette.cardBorder.alpha, fsDefault.cardBorder.alpha, 0.0001f)
        assertEquals(1.0f, fsOpaqueZero.cardSurface.alpha, 0.0001f)
        assertEquals(0.0f, fsInvisibleHundred.cardSurface.alpha, 0.0001f)
        assertEquals(0.0f, fsInvisibleHundred.cardBorder.alpha, 0.0001f)

        // Widget 10-Day Slider backing: 0% = 1.0f solid, 86% = exact 0.14f default, 100% = 0.0f + 0.0f outline scale
        val defaultSlider = com.crowinnovations.skypulseweather.widget.resolveWidgetSliderBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT,
            86
        )
        val solidZeroSlider = com.crowinnovations.skypulseweather.widget.resolveWidgetSliderBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DARKEN,
            0
        )
        val fullyTransparentSlider = com.crowinnovations.skypulseweather.widget.resolveWidgetSliderBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT,
            100
        )
        val lightenedSolidSlider = com.crowinnovations.skypulseweather.widget.resolveWidgetSliderBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.LIGHTEN,
            0
        )
        assertEquals(0.14f, defaultSlider.alpha, 0.003f)
        assertEquals(1.0f, solidZeroSlider.alpha, 0.0001f)
        assertEquals(0.0f, fullyTransparentSlider.alpha, 0.0001f)
        assertEquals(1.0f, com.crowinnovations.skypulseweather.widget.resolveWidgetSliderOutlineScale(86), 0.0001f)
        assertEquals(0.0f, com.crowinnovations.skypulseweather.widget.resolveWidgetSliderOutlineScale(100), 0.0001f)
        assertTrue(lightenedSolidSlider.red > 0.85f && lightenedSolidSlider.alpha == 1.0f)

        // Widget Details Below Temp backing: 0% = 1.0f solid, 85% = exact 0.145f default, 100% = 0.0f clear
        val defaultDetails = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT,
            85
        )
        val solidZeroDetails = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DEFAULT,
            0
        )
        val clearHundredDetails = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsBackingColor(
            com.crowinnovations.skypulseweather.domain.BackingTone.DARKEN,
            100
        )
        assertEquals(0.145f, defaultDetails.alpha, 0.003f)
        assertEquals(1.0f, solidZeroDetails.alpha, 0.0001f)
        assertEquals(0.0f, clearHundredDetails.alpha, 0.0001f)
    }

    @Test
    fun radarProjectionPinchZoomSquareMilesAndMultiStateLookupWork() {
        val centerLat = 38.6270
        val centerLon = -90.1994
        val screenPos = com.crowinnovations.skypulseweather.domain.RadarProjection.latLonToScreenOffset(
            lat = 39.0997,
            lon = -94.5786,
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = 7.0f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2200f
        )
        val roundTrip = com.crowinnovations.skypulseweather.domain.RadarProjection.screenOffsetToLatLon(
            screenX = screenPos.x,
            screenY = screenPos.y,
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = 7.0f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 2200f
        )
        assertEquals(39.0997, roundTrip.latitude, 0.02)
        assertEquals(-94.5786, roundTrip.longitude, 0.02)

        // Local square-mile focus when zoomed in
        val localBounds = com.crowinnovations.skypulseweather.domain.RadarProjection.computeViewportBounds(
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = 12.5f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1800f
        )
        assertTrue(localBounds.areaSquareMiles < 120.0)
        assertTrue(localBounds.formattedCoverageBadge().contains("sq mi"))

        // Multi-state coverage when zoomed out
        val multiStateBounds = com.crowinnovations.skypulseweather.domain.RadarProjection.computeViewportBounds(
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = 6.0f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1800f
        )
        assertTrue(multiStateBounds.areaSquareMiles > 80_000.0)
        assertTrue(multiStateBounds.formattedCoverageBadge().contains("Multi-State"))

        val continentalBounds = com.crowinnovations.skypulseweather.domain.RadarProjection.computeViewportBounds(
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = 4.2f,
            viewportWidthPx = 1080f,
            viewportHeightPx = 1800f
        )
        assertTrue(continentalBounds.formattedCoverageBadge().contains("Continental"))

        val visibleStates = com.crowinnovations.skypulseweather.domain.RadarProjection.intersectingUsStates(
            bounds = multiStateBounds,
            centerLat = centerLat,
            centerLon = centerLon
        )
        assertTrue(visibleStates.contains("MO"))
        assertTrue(visibleStates.contains("IL"))
        assertTrue(visibleStates.size >= 4)

        val timeline = com.crowinnovations.skypulseweather.domain.RadarProjection.buildTimelineFrames(1_795_838_000_000L)
        assertTrue(timeline.any { !it.isForecast && it.offsetMinutes < 0 })
        assertTrue(timeline.any { !it.isForecast && it.offsetMinutes == 0 && it.relativeLabel == "LIVE NOW" })
        assertTrue(timeline.any { it.isForecast && it.forecastHourStep == 12 && it.iemHrrrLayer == "hrrr::REFD-F0720-0" })
        assertTrue(timeline.any { it.isForecast && it.forecastHourStep == 24 && it.iemHrrrLayer == "hrrr::REFD-F1440-0" })
        assertTrue(timeline.any { it.isForecast && it.forecastHourStep == 36 && it.relativeLabel == "+36h Fcst" && it.iemHrrrLayer == "hrrr::REFD-F2160-0" })
        assertEquals(36, timeline.maxOf { it.forecastHourStep })
        assertEquals(36, com.crowinnovations.skypulseweather.domain.RegionalPrecipMarker.MAX_FORECAST_HOURS)
    }

    @Test
    fun nwsTornadoWarningWatchNhcCycloneAndInchesParsingWork() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val sampleNwsGeoJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "id": "urn:oid:2.49.0.1.840.0.tor1",
                  "type": "Feature",
                  "geometry": {
                    "type": "Polygon",
                    "coordinates": [[[-94.6, 36.9], [-94.1, 36.9], [-94.1, 37.3], [-94.6, 37.3], [-94.6, 36.9]]]
                  },
                  "properties": {
                    "id": "tor-warn-1",
                    "event": "Tornado Warning",
                    "severity": "Extreme",
                    "headline": "Tornado Warning issued for Jasper County",
                    "areaDesc": "Jasper, MO",
                    "description": "At 515 PM CDT, a confirmed large and extremely dangerous tornado was located near Joplin.",
                    "parameters": {
                      "tornadoDetection": ["OBSERVED"],
                      "tornadoDamageThreat": ["CATASTROPHIC"],
                      "maxWindGust": ["95 mph"],
                      "maxHailSize": ["2.00"]
                    }
                  }
                },
                {
                  "id": "urn:oid:2.49.0.1.840.0.torwatch1",
                  "type": "Feature",
                  "geometry": {
                    "type": "Polygon",
                    "coordinates": [[[-96.0, 35.5], [-93.5, 35.5], [-93.5, 38.0], [-96.0, 38.0], [-96.0, 35.5]]]
                  },
                  "properties": {
                    "id": "tor-watch-1",
                    "event": "Tornado Watch",
                    "severity": "Severe",
                    "headline": "Tornado Watch 214 remains in effect",
                    "areaDesc": "Eastern OK; Western AR; Southwest MO",
                    "description": "Tornadoes and scattered gusts up to 75 mph expected.",
                    "parameters": {}
                  }
                }
              ]
            }
        """.trimIndent()

        val hazards = com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.parseNwsHazardGeoJson(
            json = json,
            rawGeoJson = sampleNwsGeoJson
        )
        assertEquals(2, hazards.size)
        val torWarn = hazards[0]
        assertEquals(com.crowinnovations.skypulseweather.domain.HazardPolygonKind.TORNADO_WARNING, torWarn.kind)
        assertTrue(torWarn.mapCalloutSummary().contains("CATASTROPHIC"))
        assertTrue(torWarn.mapCalloutSummary().contains("OBSERVED"))
        assertTrue(torWarn.mapCalloutSummary().contains("95 mph"))

        val torWatch = hazards[1]
        assertEquals(com.crowinnovations.skypulseweather.domain.HazardPolygonKind.TORNADO_WATCH, torWatch.kind)
        assertTrue(torWatch.mapCalloutSummary().contains("75 mph"))

        val sampleNhc = """
            {
              "activeStorms": [
                {
                  "id": "al092026",
                  "name": "Helene",
                  "classification": "HU",
                  "intensity": 115,
                  "lat": 27.4,
                  "lon": -84.2,
                  "movementDir": "NNE",
                  "movementSpeed": "16"
                }
              ]
            }
        """.trimIndent()
        val cyclones = com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.parseNhcCyclonesJson(
            json = json,
            currentStormsBody = sampleNhc
        )
        assertEquals(1, cyclones.size)
        assertEquals("CAT 4", cyclones[0].categoryBadge)
        assertTrue(cyclones[0].maxSustainedWindMph >= 130)
        assertEquals("10–20\"", cyclones[0].expectedRainfallInches)

        val snowMarker = com.crowinnovations.skypulseweather.domain.RegionalPrecipMarker(
            id = "m1",
            label = "NW Sector",
            point = com.crowinnovations.skypulseweather.domain.LatLonPoint(41.0, -90.0),
            isPrimaryLocation = false,
            expectedRainInches = 0.0,
            expectedSnowInches = 4.6,
            weatherCode = 75
        )
        assertEquals("\u2744\uFE0F Snow 4.6\"", snowMarker.formattedBadgeText())

        val rainMarker = com.crowinnovations.skypulseweather.domain.RegionalPrecipMarker(
            id = "m2",
            label = "SE Sector",
            point = com.crowinnovations.skypulseweather.domain.LatLonPoint(35.0, -89.0),
            isPrimaryLocation = false,
            expectedRainInches = 1.85,
            expectedSnowInches = 0.0,
            weatherCode = 65
        )
        assertEquals("\uD83C\uDF27\uFE0F Rain 1.9\"", rainMarker.formattedBadgeText())
    }

    @Test
    fun widgetDetailsAndSliderFontSpMatchSelectedSettingsWithoutDefaultDeltaInflation() {
        // Verify 9.0sp selected in Settings maps directly to 9.0sp (primary) and 8.8sp (secondary), NEVER 13.4sp
        val (primary9, secondary9, moon9) = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsPhysicalSp(
            selectedDetailsSp = 9.0f,
            isTall = true
        )
        assertEquals(9.0f, primary9, 0.01f)
        assertEquals(8.8f, secondary9, 0.01f)
        assertEquals(8.8f, moon9, 0.01f)

        // Verify minimum 7.0sp and maximum 18.0sp scale 1:1 without floor inflation or cap clipping
        val (primary7, secondary7, _) = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsPhysicalSp(
            selectedDetailsSp = 7.0f,
            isTall = true
        )
        assertEquals(7.0f, primary7, 0.01f)
        assertEquals(6.8f, secondary7, 0.01f)

        val (primary18, secondary18, _) = com.crowinnovations.skypulseweather.widget.resolveWidgetDetailsPhysicalSp(
            selectedDetailsSp = 18.0f,
            isTall = true
        )
        assertEquals(18.0f, primary18, 0.01f)
        assertEquals(17.8f, secondary18, 0.01f)

        // Verify virtual sp converter NEVER inflates 7.0sp or 9.0sp above desiredPhysicalSp / hostResizeRatio
        val (target7, floor7) = com.crowinnovations.skypulseweather.widget.computeTargetAndFloorVirtualSp(
            desiredPhysicalSp = 7.0f,
            minReadablePhysicalSp = 6.0f,
            hostResizeRatio = 1.0f
        )
        assertEquals(7.0f, target7, 0.01f)
        assertTrue(floor7 <= target7)

        // Verify 10-day slider 9.5sp maps directly to 9.5sp Hi/Lo and 9.0sp Date, NEVER 12.0sp / 11.4sp
        val (date95, hiLo95, rain95) = com.crowinnovations.skypulseweather.widget.resolveWidgetSliderPhysicalSp(
            selectedSliderSp = 9.5f,
            isTall = true
        )
        assertEquals(9.5f, hiLo95, 0.01f)
        assertEquals(9.0f, date95, 0.01f)
        assertEquals(9.1f, rain95, 0.01f)
    }

    @Test
    fun clearAirRadarClutterFilterStripsSlateNoiseAndPreservesTruePrecipitation() {
        // Sub-12 dBZ slate-gray / pale-lavender clear-air clutter from N0Q/HRRR is stripped
        assertTrue(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(87, 109, 164))
        assertTrue(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(116, 131, 172))
        assertTrue(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(136, 146, 178))

        // True rain/storm greens, yellows, oranges, reds, and hail magentas are preserved
        assertFalse(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(0, 220, 40))
        assertFalse(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(245, 225, 10))
        assertFalse(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(220, 30, 25))
        assertFalse(com.crowinnovations.skypulseweather.data.remote.RadarMapRepository.isSubThresholdClearAirRadarNoise(215, 40, 210))
    }

    @Test
    fun celestialTimeResolverHandlesEasternSunriseSunsetAndGlobalTimezonesAccurately() {
        val detroitLoc = com.crowinnovations.skypulseweather.domain.SavedLocation(
            id = 7L,
            name = "Detroit, MI",
            subtitle = "Michigan",
            latitude = 42.3314,
            longitude = -83.0458,
            countryCode = "US"
        )
        val staleNightCachedSnap = WeatherSnapshot(
            locationId = 7L,
            cacheCellKey = "42.33,-83.05",
            currentTempCelsius = 4.0,
            feelsLikeCelsius = 1.5,
            highCelsius = 7.8,
            lowCelsius = 1.8,
            precipProbability = 20,
            humidityPercent = 82,
            windMph = 5.0,
            uvIndex = 0.0,
            weatherCode = 0,
            isDay = false, // Stale pre-sunrise cache
            conditionLabel = "Clear",
            cloudCoverPercent = 10,
            hourly = emptyList(),
            daily = listOf(
                DailyForecastItem(
                    isoDate = "2026-11-29",
                    dayLabel = "Today",
                    shortDayLabel = "Sun",
                    highCelsius = 7.8,
                    lowCelsius = 1.8,
                    precipProbability = 20,
                    weatherCode = 0,
                    sunriseIso = "2026-11-29T07:48",
                    sunsetIso = "2026-11-29T17:02"
                ),
                DailyForecastItem(
                    isoDate = "2026-11-30",
                    dayLabel = "Mon",
                    shortDayLabel = "Mon",
                    highCelsius = 4.4,
                    lowCelsius = 0.0,
                    precipProbability = 30,
                    weatherCode = 1,
                    sunriseIso = "2026-11-30T07:49",
                    sunsetIso = "2026-11-30T17:01"
                )
            ),
            alerts = emptyList(),
            timezoneId = "America/Detroit",
            fetchedAtMillis = 1_000L,
            forecastFetchedAtMillis = 1_000L,
            alertsFetchedAtMillis = 1_000L
        )

        // 1. Before sunrise in Eastern Time (07:30 AM EST) -> Moon + Today's Sunrise
        val t0730 = java.time.ZonedDateTime.of(2026, 11, 29, 7, 30, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()
        val (snap0730, cel0730) = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.applyLiveSolarState(
            snapshot = staleNightCachedSnap,
            location = detroitLoc,
            nowMillis = t0730,
            is24Hour = false
        )
        assertFalse(snap0730.isDay)
        assertEquals(com.crowinnovations.skypulseweather.domain.SolarPhase.NIGHT, cel0730.solarPhase)
        assertEquals("Sunrise: 7:48 AM", cel0730.nextSolarEventLabel)

        // 2. 08:00 AM EST (12 mins after 7:48 AM sunrise) -> Sun (overrides stale cache!) + Sunset
        val t0800 = java.time.ZonedDateTime.of(2026, 11, 29, 8, 0, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()
        val (snap0800, cel0800) = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.applyLiveSolarState(
            snapshot = staleNightCachedSnap,
            location = detroitLoc,
            nowMillis = t0800,
            is24Hour = false
        )
        assertTrue(snap0800.isDay)
        assertEquals("Sunny", snap0800.conditionLabel)
        assertEquals(com.crowinnovations.skypulseweather.domain.SolarPhase.SUNRISE, cel0800.solarPhase)
        assertTrue(cel0800.twilightIntensity > 0.5f)
        assertEquals("Sunset: 5:02 PM", cel0800.nextSolarEventLabel)

        // 3. 05:10 PM EST (after 5:02 PM sunset) -> Moon + Tomorrow's Sunrise (never past sunset!)
        val t1710 = java.time.ZonedDateTime.of(2026, 11, 29, 17, 10, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()
        val (_, cel1710) = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.applyLiveSolarState(
            snapshot = staleNightCachedSnap.copy(isDay = true, conditionLabel = "Sunny"),
            location = detroitLoc,
            nowMillis = t1710,
            is24Hour = false
        )
        assertFalse(cel1710.isDay)
        assertEquals(com.crowinnovations.skypulseweather.domain.SolarPhase.NIGHT, cel1710.solarPhase)
        assertEquals("Sunrise: 7:49 AM", cel1710.nextSolarEventLabel)
        assertEquals("Waning Gibbous", cel1710.moonPhase.phaseName)
        assertFalse(cel1710.moonPhase.isWaxing)

        // 4. Astronomical fallback (without API sunriseIso/sunsetIso) across global timezones at 08:00 AM EST (13:00 UTC)
        val noApiDaily = emptyList<DailyForecastItem>()
        val detroitAstro = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap.copy(daily = noApiDaily),
            location = detroitLoc,
            nowMillis = t0800,
            is24Hour = false
        )
        assertTrue(detroitAstro.isDay)
        assertTrue(detroitAstro.nextSolarEventLabel.startsWith("Sunset: 5:0"))

        // Honolulu at 13:00 UTC = 03:00 AM HST -> Night + Sunrise
        val honoluluAstro = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap.copy(cacheCellKey = "21.31,-157.86", timezoneId = "Pacific/Honolulu", daily = noApiDaily),
            nowMillis = t0800,
            is24Hour = false
        )
        assertFalse(honoluluAstro.isDay)
        assertTrue(honoluluAstro.nextSolarEventLabel.startsWith("Sunrise: 6:"))

        // London at 13:00 UTC = 01:00 PM GMT -> Day + Sunset
        val londonAstro = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap.copy(cacheCellKey = "51.51,-0.13", timezoneId = "Europe/London", daily = noApiDaily),
            nowMillis = t0800,
            is24Hour = false
        )
        assertTrue(londonAstro.isDay)
        assertTrue(londonAstro.nextSolarEventLabel.startsWith("Sunset: 3:"))

        // Tokyo at 13:00 UTC = 10:00 PM JST -> Night + Next Morning's Sunrise
        val tokyoAstro = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap.copy(cacheCellKey = "35.68,139.65", timezoneId = "Asia/Tokyo", daily = noApiDaily),
            nowMillis = t0800,
            is24Hour = false
        )
        assertFalse(tokyoAstro.isDay)
        assertTrue(tokyoAstro.nextSolarEventLabel.startsWith("Sunrise: 6:"))

        // 5. Verify Sunrise -> Solar Noon -> Sunset elevation arc & horizon emergence/immersion geometry
        val tSunrise = java.time.ZonedDateTime.of(2026, 11, 29, 7, 48, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()
        val tNoon = java.time.ZonedDateTime.of(2026, 11, 29, 12, 25, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()
        val tNearSunset = java.time.ZonedDateTime.of(2026, 11, 29, 17, 0, 0, 0, java.time.ZoneId.of("America/Detroit"))
            .toInstant().toEpochMilli()

        val celSunrise = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap,
            location = detroitLoc,
            nowMillis = tSunrise
        )
        val celNoon = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap,
            location = detroitLoc,
            nowMillis = tNoon
        )
        val celNearSunset = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.resolveForSnapshot(
            snapshot = staleNightCachedSnap,
            location = detroitLoc,
            nowMillis = tNearSunset
        )

        assertEquals(0f, celSunrise.dayProgress, 0.01f)
        assertEquals(0f, celSunrise.solarElevation, 0.01f)
        assertEquals(0.50f, celNoon.dayProgress, 0.02f)
        assertTrue(celNoon.solarElevation > 0.99f)
        assertTrue(celNearSunset.dayProgress > 0.99f)
        assertTrue(celNearSunset.solarElevation < 0.06f)

        val posRise = com.crowinnovations.skypulseweather.ui.components.SolarSkyRenderer.computeSolarArcPosition(
            w = 406f,
            h = 321f,
            dayProgress = celSunrise.dayProgress,
            solarElevation = celSunrise.solarElevation,
            topReservedFraction = 0.12f,
            horizonFraction = 0.70f
        )
        val posNoon = com.crowinnovations.skypulseweather.ui.components.SolarSkyRenderer.computeSolarArcPosition(
            w = 406f,
            h = 321f,
            dayProgress = celNoon.dayProgress,
            solarElevation = celNoon.solarElevation,
            topReservedFraction = 0.12f,
            horizonFraction = 0.70f
        )
        val posSet = com.crowinnovations.skypulseweather.ui.components.SolarSkyRenderer.computeSolarArcPosition(
            w = 406f,
            h = 321f,
            dayProgress = celNearSunset.dayProgress,
            solarElevation = celNearSunset.solarElevation,
            topReservedFraction = 0.12f,
            horizonFraction = 0.70f
        )

        // At sunrise & sunset, sun sits on the horizon (larger Y) and arcs from East -> High Noon -> West
        assertTrue(posRise.sunY > posNoon.sunY + 80f)
        assertTrue(posSet.sunY > posNoon.sunY + 75f)
        assertTrue((posRise.sunY - posRise.coreRadius) < posRise.horizonY) // Upper disc peeks above horizon!
        assertTrue(posRise.sunX < posNoon.sunX && posNoon.sunX < posSet.sunX)
    }

    @Test
    fun skyConditionReconcilerFixesHighCirrusOvercastAndFusesNwsGridForecast() {
        // 1. High-cirrus case: Open-Meteo wmo=3 (81% high cirrus, 0% low clouds, 263 W/m² direct sun)
        //    + NWS LWX/97,71 (Washington, DC) reporting "Mostly Sunny" (/sct)
        val nwsMostlySunny = com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
            startTime = "2026-11-29T10:00:00-05:00",
            endTime = "2026-11-29T11:00:00-05:00",
            isDaytime = true,
            temperature = 49.0,
            probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(1.0),
            icon = "https://api.weather.gov/icons/land/day/sct?size=small",
            shortForecast = "Mostly Sunny"
        )
        val dcWithNws = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 81,
            cloudCoverLow = 0,
            directRadiationWm2 = 263.0,
            shortwaveRadiationWm2 = 342.0,
            nwsPeriod = nwsMostlySunny
        )
        assertEquals(1, dcWithNws.weatherCode)
        assertEquals("Mostly sunny", dcWithNws.conditionLabel)
        assertEquals(WeatherCondition.PARTLY_CLOUDY_DAY, WeatherCondition.fromWmo(dcWithNws.weatherCode, true))

        // 2. Even without NWS (international or NWS timeout), radiation + low-cloud physics upgrades wmo=3 -> Mostly sunny
        val dcPhysicsOnly = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 81,
            cloudCoverLow = 0,
            directRadiationWm2 = 263.0,
            shortwaveRadiationWm2 = 342.0,
            nwsPeriod = null
        )
        assertEquals(1, dcPhysicsOnly.weatherCode)
        assertEquals("Mostly sunny", dcPhysicsOnly.conditionLabel)

        // 2b. Diffused high/mid cloud deck: direct_radiation=42 W/m² (<55), shortwave=384 W/m², low=0%, NWS="Mostly Cloudy" (/bkn)
        //     Must resolve to Partly sunny (WMO 2), NEVER dark Overcast (WMO 3)!
        val nwsMostlyCloudyBkn = com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
            startTime = "2026-11-29T11:00:00-05:00",
            endTime = "2026-11-29T12:00:00-05:00",
            isDaytime = true,
            temperature = 54.0,
            probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(0.0),
            icon = "https://api.weather.gov/icons/land/day/bkn?size=small",
            shortForecast = "Mostly Cloudy"
        )
        val diffusedSunBrokenClouds = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 100,
            cloudCoverLow = 0,
            directRadiationWm2 = 42.0,
            shortwaveRadiationWm2 = 384.0,
            nwsPeriod = nwsMostlyCloudyBkn
        )
        assertEquals(2, diffusedSunBrokenClouds.weatherCode)
        assertEquals("Partly sunny", diffusedSunBrokenClouds.conditionLabel)
        assertEquals(WeatherCondition.PARTLY_CLOUDY_DAY, WeatherCondition.fromWmo(diffusedSunBrokenClouds.weatherCode, true))

        // 2c. Active rain ("Rain", pop=91%, prcp=0.20mm) resolves dynamically to Rain
        val nwsActiveRain = com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
            startTime = "2026-11-29T11:00:00-06:00",
            endTime = "2026-11-29T12:00:00-06:00",
            isDaytime = true,
            probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(91.0),
            icon = "https://api.weather.gov/icons/land/day/rain,90?size=small",
            shortForecast = "Rain"
        )
        val activeRainReconciled = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 53,
            isDay = true,
            precipitationMm = 0.20,
            cloudCoverTotal = 100,
            cloudCoverLow = 100,
            directRadiationWm2 = 0.0,
            shortwaveRadiationWm2 = 75.0,
            nwsPeriod = nwsActiveRain
        )
        assertEquals(63, activeRainReconciled.weatherCode)
        assertEquals("Rain", activeRainReconciled.conditionLabel)
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromWmo(activeRainReconciled.weatherCode, true))

        // 3. True opaque low-stratus overcast (low=100%, directRadiation=0.0, shortwave=45.0) stays overcast
        val opaqueOvercast = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 100,
            cloudCoverLow = 100,
            directRadiationWm2 = 0.0,
            shortwaveRadiationWm2 = 45.0,
            nwsPeriod = null
        )
        assertEquals(3, opaqueOvercast.weatherCode)
        assertEquals("Overcast", opaqueOvercast.conditionLabel)

        // 4. Low-PoP NWS "Slight Chance Light Rain" (20%) with /sct icon stays Partly sunny instead of pouring rain
        val nwsSlightChance = com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
            startTime = "2026-11-29T10:00:00-08:00",
            endTime = "2026-11-29T11:00:00-08:00",
            isDaytime = true,
            probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(20.0),
            icon = "https://api.weather.gov/icons/land/day/sct?size=small",
            shortForecast = "Slight Chance Light Rain"
        )
        val slightChanceReconciled = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 70,
            cloudCoverLow = 30,
            directRadiationWm2 = 110.0,
            nwsPeriod = nwsSlightChance
        )
        assertEquals(2, slightChanceReconciled.weatherCode)
        assertEquals("Partly sunny", slightChanceReconciled.conditionLabel)

        // 5. Strict SSRF allowlist on NWS gridpoint URLs
        assertEquals(
            "https://api.weather.gov/gridpoints/LWX/96,93/forecast/hourly",
            com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.validateNwsEndpointUrl(
                "https://api.weather.gov/gridpoints/LWX/96,93/forecast/hourly"
            )
        )
        assertEquals(
            null,
            com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.validateNwsEndpointUrl(
                "https://evil.example.com/gridpoints/LWX/96,93/forecast/hourly"
            )
        )
    }

    @Test
    fun widgetTopTimeDateBarTransparencyOptionPreservesDefaultAndScalesCleanly() {
        val defaults = com.crowinnovations.skypulseweather.data.local.AppPreferences()
        // Out-of-the-box default matches the 80% preset
        assertEquals(80, defaults.widgetTimeTransparencyPct)

        val (defDayTop, defDayMid) = WidgetBitmapRenderer.resolveTopTimeBarAlphas(isSolarArcDay = true, transparencyPct = 80)
        val (defNightTop, defNightMid) = WidgetBitmapRenderer.resolveTopTimeBarAlphas(isSolarArcDay = false, transparencyPct = 80)
        assertEquals(33, defDayTop)
        assertEquals(17, defDayMid)
        assertEquals(37, defNightTop)
        assertEquals(20, defNightMid)

        // 100% transparency eliminates top shading completely (0, 0)
        val (clearDayTop, clearDayMid) = WidgetBitmapRenderer.resolveTopTimeBarAlphas(isSolarArcDay = true, transparencyPct = 100)
        assertEquals(0, clearDayTop)
        assertEquals(0, clearDayMid)

        // 0% transparency renders full opaque top shading (255, 245)
        val (solidDayTop, solidDayMid) = WidgetBitmapRenderer.resolveTopTimeBarAlphas(isSolarArcDay = true, transparencyPct = 0)
        assertEquals(255, solidDayTop)
        assertEquals(245, solidDayMid)
    }

    @Test
    fun midLevelOvercastAndCloudyYetSunnyPhysicsAndHorizonScenesWorkAccurately() {
        // 1. Mid-level altostratus overcast (low=6%, mid=100%, direct=12 W/m², shortwave=247 W/m², diffuse=235 W/m²)
        //    must remain true Overcast/Cloudy (WMO 3), NEVER falsely downgraded to Sunny or Partly sunny!
        val altostratusOvercast = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 100,
            cloudCoverLow = 6,
            cloudCoverMid = 100,
            cloudCoverHigh = 40,
            directRadiationWm2 = 12.0,
            shortwaveRadiationWm2 = 247.0,
            diffuseRadiationWm2 = 235.0,
            nwsPeriod = null
        )
        assertEquals(3, altostratusOvercast.weatherCode)
        assertEquals(WeatherCondition.OVERCAST, WeatherCondition.fromWmo(altostratusOvercast.weatherCode, true))
        assertTrue(altostratusOvercast.cloudCoverPercent >= 85)

        // 2. Same mid-level overcast with NWS "Cloudy" (/ovc) also stays WMO 3 ("Cloudy")
        val nwsCloudy = com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
            startTime = "2026-12-01T12:00:00-05:00",
            endTime = "2026-12-01T13:00:00-05:00",
            isDaytime = true,
            probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(10.0),
            icon = "https://api.weather.gov/icons/land/day/ovc?size=small",
            shortForecast = "Cloudy"
        )
        val nwsMidOvercast = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 100,
            cloudCoverLow = 6,
            cloudCoverMid = 100,
            cloudCoverHigh = 40,
            directRadiationWm2 = 12.0,
            shortwaveRadiationWm2 = 247.0,
            diffuseRadiationWm2 = 235.0,
            nwsPeriod = nwsCloudy
        )
        assertEquals(3, nwsMidOvercast.weatherCode)
        assertEquals("Cloudy", nwsMidOvercast.conditionLabel)
        assertTrue(nwsMidOvercast.cloudCoverPercent >= 88)

        // 3. Cloudy-Yet-Sunny: substantial low/mid broken cumulus (low=48%, mid=28%) WITH strong direct sunbeams
        //    (direct=152 W/m², shortwave=320 W/m², ratio=0.475) -> WMO 2 (PARTLY_CLOUDY_DAY) with >= 56% cloud cover!
        val cloudyYetSunny = com.crowinnovations.skypulseweather.domain.SkyConditionReconciler.reconcileCondition(
            openMeteoWmo = 3,
            isDay = true,
            precipitationMm = 0.0,
            cloudCoverTotal = 86,
            cloudCoverLow = 48,
            cloudCoverMid = 28,
            cloudCoverHigh = 20,
            directRadiationWm2 = 152.0,
            shortwaveRadiationWm2 = 320.0,
            diffuseRadiationWm2 = 168.0,
            nwsPeriod = null
        )
        assertEquals(2, cloudyYetSunny.weatherCode)
        assertEquals(WeatherCondition.PARTLY_CLOUDY_DAY, WeatherCondition.fromWmo(cloudyYetSunny.weatherCode, true))
        assertTrue(cloudyYetSunny.cloudCoverPercent in 56..78)

        // 4. HorizonScene options, Mountain default, Sunrise/Sunset visibility window, & placement safety
        val defaults = com.crowinnovations.skypulseweather.data.local.AppPreferences()
        assertEquals(
            com.crowinnovations.skypulseweather.domain.HorizonScene.MOUNTAIN,
            defaults.horizonScene
        )
        assertEquals(
            listOf("Off", "Mountain", "Beach", "Prairie", "Statue of Liberty"),
            com.crowinnovations.skypulseweather.domain.HorizonScene.entries.map { it.label }
        )
        assertEquals(
            1.0f,
            com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.computeSunriseSunsetHorizonVisibility(
                solarElevation = 0.08f,
                isDay = true
            ),
            0.001f
        )
        assertEquals(
            0.0f,
            com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.computeSunriseSunsetHorizonVisibility(
                solarElevation = 0.92f,
                isDay = true
            ),
            0.001f
        )
        assertEquals(
            0.0f,
            com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.computeSunriseSunsetHorizonVisibility(
                solarElevation = 0.0f,
                isDay = false
            ),
            0.001f
        )

        val viewports = listOf(
            1080f to 2400f, // Portrait Full Screen
            2400f to 1080f, // Landscape Full Screen
            420f to 240f,   // 5x2 / 4x2 Home Widget
            390f to 310f    // 5x3 Home Widget
        )
        for ((vw, vh) in viewports) {
            for (scene in com.crowinnovations.skypulseweather.domain.HorizonScene.entries) {
                val effFrac = com.crowinnovations.skypulseweather.ui.components.HorizonSceneRenderer
                    .resolveEffectiveSolarHorizonFraction(
                        scene = scene,
                        horizonVisibility = 1.0f,
                        w = vw,
                        h = vh,
                        topReservedFraction = 0.14f,
                        baseHorizonFraction = if (vw < vh) 0.402f else 0.66f
                    )
                assertTrue("Expected safe solar horizon fraction for $scene at ${vw}x${vh}, got $effFrac", effFrac in 0.20f..0.88f)
            }
        }
    }

    @Test
    fun widgetHourlyAndTenDayTogglePagingAndLiveHourTrimmingWorkAccurately() {
        // 1. WidgetForecastMode labels & defaults
        val defaults = com.crowinnovations.skypulseweather.data.local.AppPreferences()
        assertEquals(
            com.crowinnovations.skypulseweather.domain.WidgetForecastMode.TEN_DAY,
            defaults.widgetForecastMode
        )
        assertEquals(
            listOf("Hourly", "10-Day"),
            com.crowinnovations.skypulseweather.domain.WidgetForecastMode.entries.map { it.label }
        )
        assertEquals(
            24,
            com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository.MAX_WIDGET_SCROLL_OFFSET
        )

        // 2. HourlyForecastItem rain % visibility rules
        val clearHour = com.crowinnovations.skypulseweather.domain.HourlyForecastItem(
            isoTime = "2026-12-01T14:00",
            displayHour = "2 PM",
            tempCelsius = 14.0,
            precipProbability = 40,
            weatherCode = 0,
            isDay = true
        )
        assertFalse(clearHour.showRainPercentBesideCloud)

        val cloudyLowPop = clearHour.copy(weatherCode = 3, precipProbability = 20)
        assertFalse(cloudyLowPop.showRainPercentBesideCloud)

        val cloudyModPop = clearHour.copy(weatherCode = 3, precipProbability = 30)
        assertTrue(cloudyModPop.showRainPercentBesideCloud)

        val lightRainPop = clearHour.copy(weatherCode = 61, precipProbability = 15)
        assertTrue(lightRainPop.showRainPercentBesideCloud)

        // 3. Live hourly slot trimming & 12h/24h formatting in CelestialTimeResolver.applyLiveSolarState
        val zone = java.time.ZoneId.of("America/New_York")
        val baseHour = java.time.LocalDateTime.of(2026, 12, 1, 6, 0)
        val rawHours = (0 until 28).map { hIdx ->
            val dt = baseHour.plusHours(hIdx.toLong())
            com.crowinnovations.skypulseweather.domain.HourlyForecastItem(
                isoTime = dt.toString(),
                displayHour = if (hIdx == 0) "Now" else dt.format(java.time.format.DateTimeFormatter.ofPattern("h a", java.util.Locale.US)),
                tempCelsius = 10.0 + hIdx * 0.5,
                precipProbability = 10,
                weatherCode = if (dt.hour in 7..16) 1 else 0,
                isDay = dt.hour in 7..16
            )
        }
        val baseSnap = WeatherSnapshot(
            locationId = 1L,
            cacheCellKey = "38.90,-77.04",
            currentTempCelsius = 11.0,
            feelsLikeCelsius = 10.0,
            highCelsius = 15.0,
            lowCelsius = 5.0,
            precipProbability = 10,
            humidityPercent = 55,
            windMph = 8.0,
            weatherCode = 1,
            isDay = true,
            conditionLabel = "Mostly sunny",
            cloudCoverPercent = 20,
            hourly = rawHours,
            daily = listOf(
                DailyForecastItem(
                    isoDate = "2026-12-01",
                    dayLabel = "Tue",
                    shortDayLabel = "Tue",
                    highCelsius = 15.0,
                    lowCelsius = 5.0,
                    precipProbability = 10,
                    weatherCode = 1,
                    sunriseIso = "2026-12-01T07:08",
                    sunsetIso = "2026-12-01T16:46"
                )
            ),
            alerts = emptyList(),
            timezoneId = "America/New_York",
            fetchedAtMillis = 1_000L,
            forecastFetchedAtMillis = 1_000L,
            alertsFetchedAtMillis = 1_000L
        )

        // Advance clock by 2h 25m -> 08:25 AM EST; elapsed 06:00 & 07:00 slots must be trimmed, 08:00 becomes "Now"!
        val now0825 = java.time.ZonedDateTime.of(2026, 12, 1, 8, 25, 0, 0, zone).toInstant().toEpochMilli()
        val (live12h, _) = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.applyLiveSolarState(
            snapshot = baseSnap,
            nowMillis = now0825,
            is24Hour = false
        )
        assertEquals(24, live12h.hourly.size)
        assertEquals("2026-12-01T08:00", live12h.hourly[0].isoTime)
        assertEquals("Now", live12h.hourly[0].displayHour)
        assertEquals("9 AM", live12h.hourly[1].displayHour)

        val (live24h, _) = com.crowinnovations.skypulseweather.domain.CelestialTimeResolver.applyLiveSolarState(
            snapshot = baseSnap,
            nowMillis = now0825,
            is24Hour = true
        )
        assertEquals("Now", live24h.hourly[0].displayHour)
        assertEquals("09:00", live24h.hourly[1].displayHour)

        // 4. Verify Next 5 › / ‹ First 5 paging offsets for both 10-Day (10 items) and Hourly (24 items)
        fun nextButtonTargetOffset(totalItems: Int, visibleCount: Int, currentOffset: Int): Int {
            val maxOffset = (totalItems - visibleCount).coerceAtLeast(0)
            val safeOffset = currentOffset.safeClamp(0, maxOffset)
            val canScrollRight = safeOffset < maxOffset
            val nextRightOffset = (safeOffset + visibleCount).coerceAtMost(maxOffset)
            return if (canScrollRight) nextRightOffset else 0
        }

        // 10-Day strip: 0 -> 5 -> 0
        assertEquals(5, nextButtonTargetOffset(totalItems = 10, visibleCount = 5, currentOffset = 0))
        assertEquals(0, nextButtonTargetOffset(totalItems = 10, visibleCount = 5, currentOffset = 5))

        // Hourly strip (24 hours): 0 -> 5 -> 10 -> 15 -> 19 -> 0
        val hourlySteps = mutableListOf(0)
        repeat(5) {
            hourlySteps += nextButtonTargetOffset(totalItems = 24, visibleCount = 5, currentOffset = hourlySteps.last())
        }
        assertEquals(listOf(0, 5, 10, 15, 19, 0), hourlySteps)
    }

    @Test
    fun fallbackForecastMapperSynthesizesComplete10DayAndHourlyOnOpenMeteo503() {
        val zone = java.time.ZoneId.of("America/New_York")
        val nowZoned = java.time.ZonedDateTime.of(2026, 12, 1, 9, 15, 0, 0, zone)
        val nowMillis = nowZoned.toInstant().toEpochMilli()

        // 1. Symbol-to-WMO mapping verification
        assertEquals(0, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("clearsky_day", 0.0, 0.0))
        assertEquals(1, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("fair_day", 0.0, 20.0))
        assertEquals(2, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("partlycloudy_day", 0.0, 55.0))
        assertEquals(3, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("cloudy", 0.0, 95.0))
        assertEquals(45, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("fog", 80.0, 100.0))
        assertEquals(63, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("rain", 0.0, 90.0))
        assertEquals(73, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("snow", 0.0, 90.0))
        assertEquals(95, com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.symbolToWmo("heavyrainandthunder", 0.0, 100.0))

        // 2. MET Norway + NWS combined fallback builds 10 full days, >= 30 hourly slots, sun times, and valid UV
        val metSeries = (0 until 40).map { h ->
            val inst = nowZoned.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(h.toLong()).toInstant()
            com.crowinnovations.skypulseweather.data.remote.MetNoTimeseriesDto(
                time = inst.toString(),
                data = com.crowinnovations.skypulseweather.data.remote.MetNoDataDto(
                    instant = com.crowinnovations.skypulseweather.data.remote.MetNoInstantDto(
                        details = com.crowinnovations.skypulseweather.data.remote.MetNoInstantDetailsDto(
                            airTemperature = 4.0 + (h % 6),
                            apparentAirTemperature = 1.5 + (h % 6),
                            cloudAreaFraction = 40.0,
                            cloudAreaFractionLow = 15.0,
                            cloudAreaFractionMedium = 20.0,
                            cloudAreaFractionHigh = 10.0,
                            relativeHumidity = 68.0,
                            uvIndexClearSky = 2.4,
                            windSpeedMs = 3.5
                        )
                    ),
                    next1Hours = com.crowinnovations.skypulseweather.data.remote.MetNoPeriodDto(
                        summary = com.crowinnovations.skypulseweather.data.remote.MetNoSummaryDto(symbolCode = "partlycloudy_day"),
                        details = com.crowinnovations.skypulseweather.data.remote.MetNoPeriodDetailsDto(
                            precipitationAmount = 0.0,
                            probabilityOfPrecipitation = 15.0
                        )
                    )
                )
            )
        }
        val metResp = com.crowinnovations.skypulseweather.data.remote.MetNoForecastResponse(
            properties = com.crowinnovations.skypulseweather.data.remote.MetNoPropertiesDto(timeseries = metSeries)
        )

        val synthesized = com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.buildFallbackForecastResponse(
            metNoResponse = metResp,
            nwsHourlyPeriods = emptyList(),
            nwsDailyPeriods = emptyList(),
            timezoneId = "America/New_York",
            latitude = 38.9072,
            longitude = -77.0369,
            nowMillis = nowMillis
        )
        assertTrue(synthesized != null)
        assertEquals("America/New_York", synthesized!!.timezone)
        assertEquals(10, synthesized.daily!!.time.size)
        assertTrue(synthesized.daily!!.sunrise.all { !it.isNullOrBlank() })
        assertTrue(synthesized.daily!!.sunset.all { !it.isNullOrBlank() })
        assertEquals(36, synthesized.hourly!!.time.size)
        assertTrue(synthesized.current!!.uvIndex >= 0.0)
        assertTrue(synthesized.current!!.windSpeed10m > 7.5)

        // 3. Pure NWS fallback still succeeds even if BOTH Open-Meteo and MET Norway are unreachable
        val nwsHourly = (0 until 36).map { h ->
            val start = nowZoned.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(h.toLong())
            val end = start.plusHours(1)
            com.crowinnovations.skypulseweather.data.remote.NwsForecastPeriodDto(
                startTime = start.toOffsetDateTime().toString(),
                endTime = end.toOffsetDateTime().toString(),
                isDaytime = start.hour in 7..16,
                temperature = 42.0 + (h % 8),
                temperatureUnit = "F",
                probabilityOfPrecipitation = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(20.0),
                relativeHumidity = com.crowinnovations.skypulseweather.data.remote.NwsQuantitativeValueDto(60.0),
                windSpeed = "10 to 15 mph",
                shortForecast = "Partly Sunny"
            )
        }
        val pureNwsSynthesized = com.crowinnovations.skypulseweather.data.repository.FallbackForecastMapper.buildFallbackForecastResponse(
            metNoResponse = null,
            nwsHourlyPeriods = nwsHourly,
            nwsDailyPeriods = emptyList(),
            timezoneId = "America/New_York",
            latitude = 38.9072,
            longitude = -77.0369,
            nowMillis = nowMillis
        )
        assertTrue(pureNwsSynthesized != null)
        assertEquals(10, pureNwsSynthesized!!.daily!!.time.size)
        assertEquals(36, pureNwsSynthesized.hourly!!.time.size)
        assertEquals(12.5, pureNwsSynthesized.current!!.windSpeed10m, 0.01)

        // 4. Verify InputSecurityValidator allows api.met.no and api.weather.gov through OkHttp interceptor
        assertTrue(com.crowinnovations.skypulseweather.domain.InputSecurityValidator.isSafePublicHost("api.met.no"))
        assertTrue(com.crowinnovations.skypulseweather.domain.InputSecurityValidator.isSafePublicHost("api.weather.gov"))
    }
}
