package com.crowinnovations.skypulseweather.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.wrapContentHeight
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.crowinnovations.skypulseweather.MainActivity
import com.crowinnovations.skypulseweather.R
import com.crowinnovations.skypulseweather.data.local.AppPreferences
import com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository
import com.crowinnovations.skypulseweather.data.repository.WeatherRepository
import com.crowinnovations.skypulseweather.domain.BackingTone
import com.crowinnovations.skypulseweather.domain.CelestialTimeResolver
import com.crowinnovations.skypulseweather.domain.DateDisplayPosition
import com.crowinnovations.skypulseweather.domain.DisplayFontStyle
import com.crowinnovations.skypulseweather.domain.DisplayTextColor
import com.crowinnovations.skypulseweather.domain.HorizonScene
import com.crowinnovations.skypulseweather.domain.LunarPhaseCalculator
import com.crowinnovations.skypulseweather.domain.MoonPhaseInfo
import com.crowinnovations.skypulseweather.domain.SavedLocation
import com.crowinnovations.skypulseweather.domain.SolarPhase
import com.crowinnovations.skypulseweather.domain.TempUnit
import com.crowinnovations.skypulseweather.domain.WeatherCondition
import com.crowinnovations.skypulseweather.domain.WeatherSnapshot
import com.crowinnovations.skypulseweather.domain.WidgetForecastMode
import com.crowinnovations.skypulseweather.domain.WindUnit
import com.crowinnovations.skypulseweather.domain.safeClamp
import com.crowinnovations.skypulseweather.ui.components.HorizonSceneRenderer
import com.crowinnovations.skypulseweather.ui.components.SolarSkyRenderer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun weatherRepository(): WeatherRepository
    fun prefsRepository(): UserPreferencesRepository
}

internal data class WidgetDayUi(
    val dateDayLabel: String,
    val glyph: Bitmap,
    val highLowLabel: String,
    val precipPercent: Int,
    val showRainPercentBesideCloud: Boolean
)

internal data class WidgetDataModel(
    val locationId: Long,
    val locationName: String,
    val currentTemp: String,
    val highLowCompact: String,
    val highLowLabeled: String,
    val conditionOnly: String,
    val feelsOnly: String,
    val humidityLine: String,
    val subtitleSmall: String,
    val highLowSkyFeelsWide: String,
    val highLowSkyFeelsCompact: String,
    val windAndUvLine: String,
    val updatedLabel: String,
    val alertSummary: String?,
    val condition: WeatherCondition,
    val isDay: Boolean,
    val cloudCoverPercent: Int,
    val dayProgress: Float = 0.5f,
    val solarElevation: Float = 1.0f,
    val solarPhase: SolarPhase = SolarPhase.DAY,
    val twilightIntensity: Float = 0f,
    val horizonVisibility: Float = 0f,
    val solarEventLine: String = "",
    val nextTransitionEpochMillis: Long = 0L,
    val hasTornadoWarning: Boolean,
    val moonPhase: MoonPhaseInfo,
    val fetchedAtMillis: Long,
    val days: List<WidgetDayUi>,
    val hours: List<WidgetDayUi> = emptyList()
)

/**
 * Publishes exact-sized Jetpack Glance `RemoteViews` for all SkyPulse widget receivers
 * (`5x3`, `5x2`, `4x2`, `2x2`, `2x1`, `1x1`) and attaches the root-level `RemoteCollectionItems` adapter
 * onto `R.id.widget_ten_day_list` so the Hourly or 10-Day forecast row can be swiped right and left natively.
 */
object WeatherWidgetPublisher {

    const val ACTION_REFRESH_WIDGET = "com.crowinnovations.skypulseweather.ACTION_REFRESH_WIDGET"
    const val EXTRA_LOCATION_ID = "extra_location_id"
    const val ACTION_SCROLL_FORECAST = "com.crowinnovations.skypulseweather.ACTION_SCROLL_FORECAST"
    const val EXTRA_TARGET_OFFSET = "extra_target_day_offset"
    const val ACTION_SET_FORECAST_MODE = "com.crowinnovations.skypulseweather.ACTION_SET_FORECAST_MODE"
    const val EXTRA_FORECAST_MODE = "extra_forecast_mode"
    const val ACTION_SOLAR_TRANSITION = "com.crowinnovations.skypulseweather.ACTION_SOLAR_TRANSITION"
    const val ACTION_NOOP_SLIDER_TAP = "com.crowinnovations.skypulseweather.ACTION_NOOP_SLIDER_TAP"
    const val EXTRA_NOOP_DAY_INDEX = "extra_noop_day_index"

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private val glanceComposer = GlanceRemoteViews()

    private val receiverClasses = listOf(
        WeatherWidget5x3Receiver::class.java,
        WeatherWidget5x2Receiver::class.java,
        WeatherGlanceReceiver::class.java,
        WeatherWidget2x2Receiver::class.java,
        WeatherWidget2x1Receiver::class.java,
        WeatherWidget1x1Receiver::class.java
    )

    suspend fun publishAll(
        context: Context,
        explicitScrollOffset: Int? = null,
        explicitForecastMode: WidgetForecastMode? = null
    ) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val allIds = receiverClasses.flatMap { cls ->
            runCatching {
                manager.getAppWidgetIds(ComponentName(appContext, cls)).toList()
            }.getOrDefault(emptyList())
        }.distinct()
        if (allIds.isNotEmpty()) {
            publishIds(appContext, allIds.toIntArray(), explicitScrollOffset, explicitForecastMode)
        }
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    suspend fun publishIds(
        context: Context,
        appWidgetIds: IntArray,
        explicitScrollOffset: Int? = null,
        explicitForecastMode: WidgetForecastMode? = null
    ) = withContext(Dispatchers.IO) {
        if (appWidgetIds.isEmpty()) return@withContext
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(
            appContext,
            WidgetEntryPoint::class.java
        )
        val repository = entryPoint.weatherRepository()
        val (locations, weatherMap, rawPrefs) = repository.getWidgetInitialState()
        val prefs = if (explicitForecastMode != null) {
            rawPrefs.copy(widgetForecastMode = explicitForecastMode)
        } else {
            rawPrefs
        }
        val activeScrollOffset = (explicitScrollOffset ?: prefs.widgetForecastDayOffset)
            .safeClamp(0, UserPreferencesRepository.MAX_WIDGET_SCROLL_OFFSET)

        val chosenLocation = locations.firstOrNull { it.id == prefs.activeLocationId }
            ?: locations.firstOrNull()
        val chosenSnapshot = chosenLocation?.let { weatherMap[it.id] }
        val model = buildWidgetDataModel(
            context = appContext,
            resolved = chosenLocation?.let { it to chosenSnapshot },
            tempUnit = prefs.tempUnit,
            windUnit = prefs.windUnit
        )
        scheduleNextSolarTransitionAlarm(appContext, model.nextTransitionEpochMillis, model.isDay)

        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_LOCATION_ID, model.locationId)
        }
        val safeFontScale = appContext.resources.configuration.fontScale.safeClamp(0.85f, 1.45f)
        val manager = AppWidgetManager.getInstance(appContext)

        for (widgetId in appWidgetIds) {
            runCatching {
                val options = manager.getAppWidgetOptions(widgetId) ?: Bundle()
                val providerInfo = manager.getAppWidgetInfo(widgetId)
                val targetSizes = resolveTargetWidgetSizesDp(appContext, options, providerInfo?.provider?.className)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && targetSizes.size > 1) {
                    val sizeMap = LinkedHashMap<SizeF, RemoteViews>()
                    for ((wDp, hDp) in targetSizes) {
                        val rv = composeSingleSizeRemoteViews(
                            context = appContext,
                            options = options,
                            model = model,
                            prefs = prefs,
                            scrollOffset = activeScrollOffset,
                            wDp = wDp,
                            hDp = hDp,
                            safeFontScale = safeFontScale,
                            launchIntent = launchIntent
                        )
                        sizeMap[SizeF(wDp, hDp)] = rv
                    }
                    manager.updateAppWidget(widgetId, RemoteViews(sizeMap))
                } else {
                    val (wDp, hDp) = targetSizes.first()
                    val rv = composeSingleSizeRemoteViews(
                        context = appContext,
                        options = options,
                        model = model,
                        prefs = prefs,
                        scrollOffset = activeScrollOffset,
                        wDp = wDp,
                        hDp = hDp,
                        safeFontScale = safeFontScale,
                        launchIntent = launchIntent
                    )
                    manager.updateAppWidget(widgetId, rv)
                }
            }
        }
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private suspend fun composeSingleSizeRemoteViews(
        context: Context,
        options: Bundle,
        model: WidgetDataModel,
        prefs: AppPreferences,
        scrollOffset: Int,
        wDp: Float,
        hDp: Float,
        safeFontScale: Float,
        launchIntent: Intent
    ): RemoteViews {
        val effectiveForecastMode = if (
            prefs.widgetForecastMode == WidgetForecastMode.HOURLY && model.hours.isNotEmpty()
        ) {
            WidgetForecastMode.HOURLY
        } else {
            WidgetForecastMode.TEN_DAY
        }
        val activeStripItems = if (effectiveForecastMode == WidgetForecastMode.HOURLY) {
            model.hours
        } else {
            model.days
        }
        val isLargeForecastMode = wDp > 212f && hDp >= 145f && activeStripItems.isNotEmpty()
        val isTall = hDp >= 225f
        val isCompactHeight = !isTall
        val topPadFloat = if (wDp < 108f) 4f else if (isCompactHeight) 5f else 6f
        val rawHostRatio = options.getFloat("hsResizeRatio", 1f)
        val hostResizeRatio = if (rawHostRatio in 0.5f..1.5f) {
            rawHostRatio.safeClamp(0.65f, 1.25f)
        } else {
            1f
        }
        val maxVirtualClockSpCap = (74f / hostResizeRatio).safeClamp(44f, 114f)
        val safeSliderFontSp = prefs.widgetDataFontSizeSp.safeClamp(
            UserPreferencesRepository.MIN_WIDGET_DATA_FONT_SP,
            UserPreferencesRepository.MAX_WIDGET_DATA_FONT_SP
        )
        val sliderLayoutDelta = safeSliderFontSp - WIDGET_SLIDER_LAYOUT_REF_SP
        val safeDetailsFontSp = prefs.widgetDetailsFontSizeSp.safeClamp(
            UserPreferencesRepository.MIN_WIDGET_DETAILS_FONT_SP,
            UserPreferencesRepository.MAX_WIDGET_DETAILS_FONT_SP
        )
        val detailsLayoutDelta = safeDetailsFontSp - WIDGET_DETAILS_LAYOUT_REF_SP
        val sliderBackingColor = resolveWidgetSliderBackingColor(
            tone = prefs.widgetSliderBackingTone,
            transparencyPct = prefs.widgetSliderTransparencyPct
        )
        val isLightOpaqueSlider = prefs.widgetSliderBackingTone == BackingTone.LIGHTEN &&
            sliderBackingColor.alpha >= 0.45f
        val sliderPrimaryTextArgb = if (isLightOpaqueSlider) 0xFF0B1324.toInt() else 0xFFF8FAFC.toInt()
        val sliderRainTextArgb = if (isLightOpaqueSlider) 0xFF0369A1.toInt() else 0xFF7DD3FC.toInt()

        val hasInlineDate = prefs.widgetDateDisplayPosition == DateDisplayPosition.LEFT_OF_TIME ||
            prefs.widgetDateDisplayPosition == DateDisplayPosition.RIGHT_OF_TIME
        val hasBelowDate = prefs.widgetDateDisplayPosition == DateDisplayPosition.BELOW_TIME
        val is24h = android.text.format.DateFormat.is24HourFormat(context)
        val (stripHeightFloat, _) = computeTightSwipeStripHeightAndBottomSlackDp(
            context = context,
            selectedSliderSp = safeSliderFontSp,
            isTall = isTall,
            hostResizeRatio = hostResizeRatio,
            fontScale = safeFontScale,
            maxWidgetHeightDp = hDp
        )

        val maxHeightClockSp = when {
            wDp < 106f || hDp < 106f -> if (hasBelowDate) 11f else 15f
            hDp < 145f -> if (hasBelowDate) 14f else 22f
            !isLargeForecastMode -> {
                val budget = (hDp - 88f).coerceAtLeast(18f)
                val rawMax = if (hasBelowDate) {
                    (budget - 5f) / (2.04f * safeFontScale)
                } else {
                    (budget - 3f) / (1.22f * safeFontScale)
                }
                rawMax.safeClamp(10f, (44f / hostResizeRatio).coerceAtLeast(10f))
            }
            else -> {
                val extraHeaderFooterDp = sliderLayoutDelta.coerceAtLeast(0f) * 2.0f
                val tenDayOverhead = stripHeightFloat +
                    (if (activeStripItems.isNotEmpty()) (if (isTall) 35f else 28f) + extraHeaderFooterDp else 10f)
                val alertOverhead = if (isTall && model.alertSummary != null) 28f else 0f
                val minTelemetryAndHeroH = ((if (isCompactHeight) 98f else 130f) + detailsLayoutDelta * 5.5f).coerceAtLeast(80f)
                val budget = (hDp - topPadFloat * 2f - tenDayOverhead - alertOverhead - minTelemetryAndHeroH)
                    .coerceAtLeast(18f)
                val rawMax = if (hasBelowDate) {
                    (budget - 5f) / (2.04f * safeFontScale)
                } else {
                    (budget - 3f) / (1.22f * safeFontScale)
                }
                rawMax.safeClamp(10f, maxVirtualClockSpCap)
            }
        }
        val availClockWidthDp = (wDp - 20f).coerceAtLeast(52f)
        val charCountEst = when {
            hasInlineDate && is24h -> 14.5f
            hasInlineDate -> 17.5f
            is24h -> 5.5f
            else -> 8.5f
        }
        val inlineCharUnits = charCountEst * 0.56f * safeFontScale
        val maxWidthClockSp = (availClockWidthDp / inlineCharUnits.coerceAtLeast(1.8f))
            .safeClamp(7.5f, maxVirtualClockSpCap)
        val minAllowedClockSp = if (wDp < 106f) 7.5f else 8.5f
        val effectiveMaxClockSp = minOf(maxHeightClockSp, maxWidthClockSp).coerceAtLeast(minAllowedClockSp)
        val desiredVirtualClockSp = prefs.widgetTimeFontSizeSp / hostResizeRatio
        val effectiveClockSp = desiredVirtualClockSp.safeClamp(minAllowedClockSp, effectiveMaxClockSp)
        val effectiveDateBelowSp = (effectiveClockSp * 0.72f).safeClamp(8.5f, 48f)

        val clockRowHeightFloat = if (hasBelowDate) {
            (effectiveClockSp + effectiveDateBelowSp) * safeFontScale * 1.20f + 5f
        } else {
            effectiveClockSp * safeFontScale * 1.22f + 3f
        }
        val clockRowHeightDp = clockRowHeightFloat.dp
        val clockRemoteViews = if (!prefs.widgetShowTimeDisplay) {
            null
        } else {
            buildStyledTopClockRemoteViews(
                context = context,
                fontSizeSp = effectiveClockSp,
                belowDateFontSizeSp = effectiveDateBelowSp,
                fontStyle = prefs.widgetTimeFontStyle,
                textColorArgb = prefs.widgetTimeTextColorArgb,
                datePosition = prefs.widgetDateDisplayPosition
            )
        }

        // Top fraction reserved strictly for the centered Time/Date display so Moon, Sun & clouds sit below it
        val topReservedFraction = if (prefs.widgetShowTimeDisplay) {
            ((topPadFloat + clockRowHeightFloat + 2f) / hDp.coerceAtLeast(60f)).safeClamp(0.10f, 0.40f)
        } else {
            0f
        }

        // Use the full open right-hand celestial space down to right above the 10-day header (+ Moon Phase label)
        val extraHeaderFooterStageDp = sliderLayoutDelta.coerceAtLeast(0f) * 1.8f
        val maxMoonBottomFraction = if (isLargeForecastMode) {
            val tenDayH = stripHeightFloat +
                (if (activeStripItems.isNotEmpty()) (if (isTall) 35f else 28f) + extraHeaderFooterStageDp else 10f)
            val alertH = if (isTall && model.alertSummary != null) 29f else 0f
            val moonPhaseLabelH = if (!model.isDay) (16f + detailsLayoutDelta * 1.2f).coerceAtLeast(11f) else 0f
            val maxBottomDp = (hDp - topPadFloat - tenDayH - alertH - moonPhaseLabelH - 6f)
                .coerceAtLeast(hDp * (topReservedFraction + 0.18f))
            (maxBottomDp / hDp.coerceAtLeast(80f)).safeClamp(topReservedFraction + 0.18f, 0.74f)
        } else {
            ((hDp - 44f) / hDp.coerceAtLeast(60f)).safeClamp(topReservedFraction + 0.18f, 0.72f)
        }

        val horizonFraction = if (isLargeForecastMode) {
            val tenDayActualH = stripHeightFloat +
                (if (activeStripItems.isNotEmpty()) (if (isTall) 28f else 23f) + extraHeaderFooterStageDp else 8f)
            ((hDp - 4f - tenDayActualH) / hDp.coerceAtLeast(80f))
                .safeClamp(topReservedFraction + 0.25f, 0.80f)
        } else {
            0.82f
        }

        val isLargerThan2x2 = (wDp > 212f && hDp >= 108f) || (wDp >= 108f && hDp > 212f)
        val (targetW, targetH) = WidgetBitmapRenderer.targetCanvasSizeForAspect(wDp, hDp)
        val sceneBitmap = WidgetBitmapRenderer.renderWidgetSceneBackdrop(
            context = context,
            condition = model.condition,
            isDay = model.isDay,
            cloudCoverPercent = model.cloudCoverPercent,
            hasTornadoWarning = model.hasTornadoWarning,
            moonPhase = model.moonPhase,
            dayProgress = model.dayProgress,
            solarElevation = model.solarElevation,
            solarPhase = model.solarPhase,
            twilightIntensity = model.twilightIntensity,
            horizonVisibility = model.horizonVisibility,
            horizonScene = prefs.horizonScene,
            widthPx = targetW,
            heightPx = targetH,
            topReservedFraction = topReservedFraction,
            topBarTransparencyPct = prefs.widgetTimeTransparencyPct,
            maxMoonBottomFraction = maxMoonBottomFraction,
            horizonFraction = horizonFraction,
            suppressStaticRainStreaks = isLargerThan2x2
        )

        val isTiny1x1 = wDp < 106f && hDp < 106f
        val motionRemoteViews = if (isTiny1x1) {
            null
        } else {
            val cloudFrames = WidgetBitmapRenderer.renderDriftingCloudFrames(
                context = context,
                condition = model.condition,
                isDay = model.isDay,
                cloudCoverPercent = model.cloudCoverPercent,
                widthPx = targetW,
                heightPx = targetH,
                topReservedFraction = topReservedFraction,
                horizonVisibility = model.horizonVisibility,
                horizonScene = prefs.horizonScene,
                baseHorizonFraction = horizonFraction
            )
            val sunRayFrames = WidgetBitmapRenderer.renderSolarRayFrames(
                condition = model.condition,
                isDay = model.isDay,
                hasTornadoWarning = model.hasTornadoWarning,
                dayProgress = model.dayProgress,
                solarElevation = model.solarElevation,
                horizonVisibility = model.horizonVisibility,
                horizonScene = prefs.horizonScene,
                widthPx = targetW,
                heightPx = targetH,
                topReservedFraction = topReservedFraction,
                topBarTransparencyPct = prefs.widgetTimeTransparencyPct,
                horizonFraction = horizonFraction
            )
            val isStormWidget = model.condition == WeatherCondition.RAIN ||
                model.condition == WeatherCondition.DRIZZLE ||
                model.condition == WeatherCondition.THUNDERSTORM
            val beachWaveFrames = if (
                model.isDay && !model.hasTornadoWarning && !isStormWidget &&
                model.condition != WeatherCondition.SNOW &&
                prefs.horizonScene == HorizonScene.BEACH &&
                model.horizonVisibility > 0.05f
            ) {
                val effHoriz = HorizonSceneRenderer.resolveEffectiveSolarHorizonFraction(
                    scene = prefs.horizonScene,
                    horizonVisibility = model.horizonVisibility,
                    w = targetW.toFloat(),
                    h = targetH.toFloat(),
                    topReservedFraction = topReservedFraction,
                    baseHorizonFraction = horizonFraction
                )
                val sunArc = SolarSkyRenderer.computeSolarArcPosition(
                    w = targetW.toFloat(),
                    h = targetH.toFloat(),
                    dayProgress = model.dayProgress,
                    solarElevation = model.solarElevation,
                    topReservedFraction = topReservedFraction,
                    horizonFraction = effHoriz
                )
                HorizonSceneRenderer.renderWidgetBeachWaveFrames(
                    context = context,
                    horizonVisibility = if (
                        model.condition == WeatherCondition.OVERCAST ||
                        model.condition == WeatherCondition.FOG
                    ) {
                        model.horizonVisibility * 0.90f
                    } else {
                        model.horizonVisibility
                    },
                    sunXFrac = (sunArc.sunX / targetW.coerceAtLeast(1).toFloat()).safeClamp(0.20f, 0.90f),
                    widthPx = targetW,
                    heightPx = targetH,
                    topReservedFraction = topReservedFraction,
                    baseHorizonFraction = horizonFraction
                )
            } else {
                null
            }
            val fallingRainCurtain = WidgetBitmapRenderer.renderSeamlessFallingRainCurtain(
                condition = model.condition,
                hasTornadoWarning = model.hasTornadoWarning,
                isLargerThan2x2 = isLargerThan2x2,
                widthPx = targetW,
                heightPx = targetH
            )
            if (cloudFrames == null && sunRayFrames == null && fallingRainCurtain == null && beachWaveFrames == null) {
                null
            } else {
                RemoteViews(context.packageName, R.layout.widget_cloud_motion).apply {
                    if (cloudFrames != null) {
                        setViewVisibility(R.id.widget_cloud_flipper, View.VISIBLE)
                        setImageViewBitmap(R.id.widget_cloud_frame_1, cloudFrames.first)
                        setImageViewBitmap(R.id.widget_cloud_frame_2, cloudFrames.second)
                        setImageViewBitmap(R.id.widget_cloud_frame_3, cloudFrames.third)
                    } else {
                        setViewVisibility(R.id.widget_cloud_flipper, View.GONE)
                    }

                    if (sunRayFrames != null) {
                        setViewVisibility(R.id.widget_sun_pulse_flipper, View.VISIBLE)
                        setImageViewBitmap(R.id.widget_sun_pulse_frame_1, sunRayFrames.first)
                        setImageViewBitmap(R.id.widget_sun_pulse_frame_2, sunRayFrames.second)
                        setImageViewBitmap(R.id.widget_sun_pulse_frame_3, sunRayFrames.third)
                    } else {
                        setViewVisibility(R.id.widget_sun_pulse_flipper, View.GONE)
                    }

                    if (fallingRainCurtain != null) {
                        setViewVisibility(R.id.widget_rain_splash_flipper, View.VISIBLE)
                        setImageViewBitmap(R.id.widget_rain_splash_frame_1, fallingRainCurtain)
                        setImageViewBitmap(R.id.widget_rain_splash_frame_2, fallingRainCurtain)
                    } else {
                        setViewVisibility(R.id.widget_rain_splash_flipper, View.GONE)
                    }

                    if (beachWaveFrames != null) {
                        setViewVisibility(R.id.widget_ocean_wave_flipper, View.VISIBLE)
                        setImageViewBitmap(R.id.widget_ocean_wave_frame_1, beachWaveFrames.first)
                        setImageViewBitmap(R.id.widget_ocean_wave_frame_2, beachWaveFrames.second)
                        setImageViewBitmap(R.id.widget_ocean_wave_frame_3, beachWaveFrames.third)
                    } else {
                        setViewVisibility(R.id.widget_ocean_wave_flipper, View.GONE)
                    }
                }
            }
        }

        val stripWidthDp = (wDp - 12f).coerceAtLeast(140f)
        val useNativeSwipeStrip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isLargeForecastMode
        val stripContainerRemoteViews = if (useNativeSwipeStrip) {
            createSwipeStripShellRemoteViews(context, stripWidthDp, stripHeightFloat)
        } else {
            null
        }

        val compositionResult = glanceComposer.compose(
            context = context,
            size = DpSize(wDp.dp, hDp.dp),
            appWidgetOptions = options
        ) {
            GlanceTheme {
                WidgetCardSurface(
                    context = context,
                    model = model,
                    prefs = prefs,
                    sceneBackdrop = sceneBitmap,
                    cloudMotionRemoteViews = motionRemoteViews,
                    topClockRemoteViews = clockRemoteViews,
                    topClockHeightDp = clockRowHeightDp,
                    topReservedFraction = topReservedFraction,
                    maxMoonBottomFraction = maxMoonBottomFraction,
                    swipeStripShellRemoteViews = stripContainerRemoteViews,
                    dayOffset = scrollOffset,
                    widthDp = wDp,
                    heightDp = hDp,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = safeFontScale,
                    launchIntent = launchIntent
                )
            }
        }

        val rootRv = compositionResult.remoteViews
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && useNativeSwipeStrip) {
            val stableIdBase = if (effectiveForecastMode == WidgetForecastMode.HOURLY) 2_000L else 1_000L
            attachSwipeableTenDayAdapterToRoot(
                context = context,
                rootRv = rootRv,
                days = activeStripItems,
                stableIdBase = stableIdBase,
                stripWidthDp = stripWidthDp,
                stripHeightDp = stripHeightFloat,
                selectedSliderFontSp = safeSliderFontSp,
                primaryTextArgb = sliderPrimaryTextArgb,
                rainTextArgb = sliderRainTextArgb,
                hostResizeRatio = hostResizeRatio,
                fontScale = safeFontScale,
                isTall = isTall,
                scrollOffset = scrollOffset,
                launchIntent = launchIntent
            )
        }
        return rootRv
    }

    private fun resolveTargetWidgetSizesDp(
        context: Context,
        options: Bundle,
        providerClassName: String?
    ): List<Pair<Float, Float>> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val reported = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                ?.filter { it.width > 32f && it.height > 32f }
                .orEmpty()
            if (reported.isNotEmpty()) {
                return reported
                    .distinctBy { "${(it.width / 8f).toInt()}_${(it.height / 8f).toInt()}" }
                    .take(2)
                    .map { it.width to it.height }
            }
        }

        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).toFloat()
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0).toFloat()
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).toFloat()
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).toFloat()

        val isLandscape = context.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val chosenW = if (isLandscape && maxW > 32f) maxW else if (minW > 32f) minW else maxW
        val chosenH = if (isLandscape && minH > 32f) minH else if (maxH > 32f) maxH else minH
        if (chosenW > 32f && chosenH > 32f) {
            return listOf(chosenW to chosenH)
        }

        return when {
            providerClassName?.endsWith("WeatherWidget1x1Receiver") == true -> listOf(76f to 76f)
            providerClassName?.endsWith("WeatherWidget2x1Receiver") == true -> listOf(165f to 82f)
            providerClassName?.endsWith("WeatherWidget2x2Receiver") == true -> listOf(165f to 165f)
            providerClassName?.endsWith("WeatherWidget5x2Receiver") == true -> listOf(390f to 215f)
            providerClassName?.endsWith("WeatherWidget5x3Receiver") == true -> listOf(390f to 310f)
            else -> listOf(320f to 215f)
        }
    }

    private fun scheduleNextSolarTransitionAlarm(
        context: Context,
        transitionEpochMillis: Long,
        isDay: Boolean
    ) {
        val now = System.currentTimeMillis()
        val nextArcStepMillis = if (isDay) {
            minOf(
                if (transitionEpochMillis > now + 2_000L) transitionEpochMillis + 3_000L else now + 15L * 60_000L,
                now + 15L * 60_000L
            )
        } else {
            if (transitionEpochMillis <= now + 2_000L) return
            transitionEpochMillis + 3_000L
        }
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, WeatherGlanceReceiver::class.java).apply {
                action = ACTION_SOLAR_TRANSITION
                data = Uri.parse("skypulse://widget/solar_transition")
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, 9409, intent, flags)
            alarmManager.setWindow(
                AlarmManager.RTC,
                nextArcStepMillis,
                45_000L,
                pi
            )
        }
    }
}

private fun buildStyledTopClockRemoteViews(
    context: Context,
    fontSizeSp: Float,
    belowDateFontSizeSp: Float,
    fontStyle: DisplayFontStyle,
    textColorArgb: Int,
    datePosition: DateDisplayPosition
): RemoteViews {
    val safeColorArgb = textColorArgb or 0xFF000000.toInt()
    val allClockIds = listOf(
        R.id.widget_clock_default,
        R.id.widget_clock_serif,
        R.id.widget_clock_mono,
        R.id.widget_clock_italic
    )
    val activeClockId = when (fontStyle) {
        DisplayFontStyle.DEFAULT -> R.id.widget_clock_default
        DisplayFontStyle.SERIF -> R.id.widget_clock_serif
        DisplayFontStyle.MONO -> R.id.widget_clock_mono
        DisplayFontStyle.ITALIC -> R.id.widget_clock_italic
    }
    val allBelowDateIds = listOf(
        R.id.widget_date_below_default,
        R.id.widget_date_below_serif,
        R.id.widget_date_below_mono,
        R.id.widget_date_below_italic
    )
    val activeBelowDateId = when (fontStyle) {
        DisplayFontStyle.DEFAULT -> R.id.widget_date_below_default
        DisplayFontStyle.SERIF -> R.id.widget_date_below_serif
        DisplayFontStyle.MONO -> R.id.widget_date_below_mono
        DisplayFontStyle.ITALIC -> R.id.widget_date_below_italic
    }

    val (fmt12, fmt24) = when (datePosition) {
        DateDisplayPosition.OFF -> "h:mm a" to "HH:mm"
        DateDisplayPosition.LEFT_OF_TIME -> "MMM d   h:mm a" to "MMM d   HH:mm"
        DateDisplayPosition.RIGHT_OF_TIME -> "h:mm a   MMM d" to "HH:mm   MMM d"
        DateDisplayPosition.BELOW_TIME -> "h:mm a" to "HH:mm"
    }

    return RemoteViews(context.packageName, R.layout.widget_top_clock).apply {
        for (id in allClockIds) {
            setViewVisibility(id, if (id == activeClockId) View.VISIBLE else View.GONE)
        }
        setCharSequence(activeClockId, "setFormat12Hour", fmt12)
        setCharSequence(activeClockId, "setFormat24Hour", fmt24)
        setTextViewTextSize(activeClockId, TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
        setTextColor(activeClockId, safeColorArgb)

        if (datePosition == DateDisplayPosition.BELOW_TIME) {
            setViewVisibility(R.id.widget_date_below_container, View.VISIBLE)
            for (id in allBelowDateIds) {
                setViewVisibility(id, if (id == activeBelowDateId) View.VISIBLE else View.GONE)
            }
            setTextViewTextSize(activeBelowDateId, TypedValue.COMPLEX_UNIT_SP, belowDateFontSizeSp)
            setTextColor(activeBelowDateId, safeColorArgb)
        } else {
            setViewVisibility(R.id.widget_date_below_container, View.GONE)
        }
    }
}

private const val SWIPE_LIST_SCALE = 1.0f
internal const val WIDGET_SLIDER_LAYOUT_REF_SP = 12.0f
internal const val WIDGET_DETAILS_LAYOUT_REF_SP = 13.0f
internal const val WIDGET_TEMP_MINI_REF_SP = 46.0f

internal fun resolveWidgetDetailsPhysicalSp(
    selectedDetailsSp: Float,
    isTall: Boolean
): Triple<Float, Float, Float> {
    val safeSp = selectedDetailsSp.safeClamp(
        UserPreferencesRepository.MIN_WIDGET_DETAILS_FONT_SP,
        UserPreferencesRepository.MAX_WIDGET_DETAILS_FONT_SP
    )
    // Direct WYSIWYG physical sp mapping (no DEFAULT_WIDGET_DETAILS_FONT_SP delta coupling!)
    val primaryLineSp = if (isTall) safeSp else (safeSp - 0.4f).coerceAtLeast(6.5f)
    val secondaryLineSp = (primaryLineSp - 0.2f).coerceAtLeast(6.2f)
    val moonPhaseSp = (safeSp - 0.2f).safeClamp(6.2f, 13.5f)
    return Triple(primaryLineSp, secondaryLineSp, moonPhaseSp)
}

internal fun resolveWidgetSliderPhysicalSp(
    selectedSliderSp: Float,
    isTall: Boolean
): Triple<Float, Float, Float> {
    val safeSp = selectedSliderSp.safeClamp(
        UserPreferencesRepository.MIN_WIDGET_DATA_FONT_SP,
        UserPreferencesRepository.MAX_WIDGET_DATA_FONT_SP
    )
    // Direct WYSIWYG physical sp mapping (no DEFAULT_WIDGET_DATA_FONT_SP delta coupling!)
    val hiLoSp = if (isTall) safeSp else (safeSp - 0.4f).coerceAtLeast(6.5f)
    val dateSp = (hiLoSp - 0.5f).coerceAtLeast(6.0f)
    val rainSp = (hiLoSp - 0.4f).coerceAtLeast(6.0f)
    return Triple(dateSp, hiLoSp, rainSp)
}

internal fun resolveWidgetSwipeArrowsPhysicalSp(
    selectedSliderSp: Float
): Float {
    val safeSp = selectedSliderSp.safeClamp(
        UserPreferencesRepository.MIN_WIDGET_DATA_FONT_SP,
        UserPreferencesRepository.MAX_WIDGET_DATA_FONT_SP
    )
    // 8.0sp at the 9.0sp slider default, scaling 1:1 with 10-Day Slider Font Size
    return (safeSp - 1.0f).safeClamp(6.0f, 16.0f)
}

internal fun computeTightSwipeStripHeightAndBottomSlackDp(
    context: Context,
    selectedSliderSp: Float,
    isTall: Boolean,
    hostResizeRatio: Float,
    fontScale: Float,
    maxWidgetHeightDp: Float
): Pair<Float, Float> {
    val safeRatio = hostResizeRatio.safeClamp(0.65f, 1.25f)
    val (datePhysSp, hiLoPhysSp, _) = resolveWidgetSliderPhysicalSp(selectedSliderSp, isTall)
    val virtualDateSp = (datePhysSp / safeRatio).safeClamp(5.8f, 24.0f)
    val virtualHiLoSp = (hiLoPhysSp / safeRatio).safeClamp(6.0f, 24.5f)
    val (dateLineDp, _) = WidgetBitmapRenderer.measureNoPadBoldLineMetricsDp(context, virtualDateSp, fontScale)
    val (hiLoLineDp, hiLoDescentDp) = WidgetBitmapRenderer.measureNoPadBoldLineMetricsDp(context, virtualHiLoSp, fontScale)
    val iconDp = if (isTall) 20f else 17f
    val exactItemsDp = dateLineDp + iconDp + 2f + hiLoLineDp
    val maxCapDp = (maxWidgetHeightDp * if (isTall) 0.34f else 0.40f).coerceAtLeast(64f)
    val stripHeightDp = (exactItemsDp + 2.0f).safeClamp(36f, maxCapDp)
    val centeredBottomPadDp = ((stripHeightDp - exactItemsDp).coerceAtLeast(0f)) * 0.5f
    val bottomSlackFromDigitInkDp = hiLoDescentDp + centeredBottomPadDp
    return stripHeightDp to bottomSlackFromDigitInkDp
}

internal fun computeTargetAndFloorVirtualSp(
    desiredPhysicalSp: Float,
    minReadablePhysicalSp: Float,
    hostResizeRatio: Float
): Pair<Float, Float> {
    val safeRatio = hostResizeRatio.safeClamp(0.65f, 1.25f)
    val targetVirtual = desiredPhysicalSp.coerceAtLeast(5.5f) / safeRatio
    val shrinkFloorVirtual = minOf(targetVirtual, minReadablePhysicalSp.coerceAtLeast(5.5f) / safeRatio)
    return targetVirtual to shrinkFloorVirtual
}

@RequiresApi(Build.VERSION_CODES.S)
private fun createSwipeStripShellRemoteViews(
    context: Context,
    stripWidthDp: Float,
    stripHeightDp: Float
): RemoteViews {
    val invScale = 1f / SWIPE_LIST_SCALE
    return RemoteViews(context.packageName, R.layout.widget_ten_day_strip).apply {
        setViewLayoutWidth(R.id.widget_ten_day_list, stripHeightDp * invScale, TypedValue.COMPLEX_UNIT_DIP)
        setViewLayoutHeight(R.id.widget_ten_day_list, stripWidthDp * invScale, TypedValue.COMPLEX_UNIT_DIP)
    }
}

private fun autoFitWidgetLineSp(
    context: Context,
    text: String,
    availWidthDp: Float,
    desiredPhysicalSp: Float,
    minReadablePhysicalSp: Float = 6.0f,
    hostResizeRatio: Float,
    fontScale: Float
): Float {
    val (targetVirtual, shrinkFloorVirtual) = computeTargetAndFloorVirtualSp(
        desiredPhysicalSp = desiredPhysicalSp,
        minReadablePhysicalSp = minReadablePhysicalSp,
        hostResizeRatio = hostResizeRatio
    )
    if (text.isEmpty()) return targetVirtual
    val safeAvailW = availWidthDp.coerceAtLeast(24f)
    val measuredW = WidgetBitmapRenderer.measureTightBoldTextWidthDp(
        context = context,
        text = text,
        virtualFontSizeSp = targetVirtual,
        fontScale = fontScale
    )
    if (measuredW <= safeAvailW) return targetVirtual
    val scaled = targetVirtual * (safeAvailW / measuredW.coerceAtLeast(1f))
    return scaled.safeClamp(shrinkFloorVirtual, targetVirtual)
}

private fun autoFitWidgetForecastHeaderSp(
    context: Context,
    leftText: String,
    rightPillText: String,
    innerHeaderWidthDp: Float,
    desiredPhysicalSp: Float,
    minReadablePhysicalSp: Float = 5.8f,
    hostResizeRatio: Float,
    fontScale: Float
): Float {
    val (targetVirtual, shrinkFloorVirtual) = computeTargetAndFloorVirtualSp(
        desiredPhysicalSp = desiredPhysicalSp,
        minReadablePhysicalSp = minReadablePhysicalSp,
        hostResizeRatio = hostResizeRatio
    )
    val safeAvailW = innerHeaderWidthDp.coerceAtLeast(110f)
    val leftW = if (leftText.isNotEmpty()) {
        WidgetBitmapRenderer.measureTightBoldTextWidthDp(
            context = context,
            text = leftText,
            virtualFontSizeSp = targetVirtual,
            fontScale = fontScale
        )
    } else {
        0f
    }
    val hourlyW = WidgetBitmapRenderer.measureTightBoldTextWidthDp(
        context = context,
        text = WidgetForecastMode.HOURLY.label,
        virtualFontSizeSp = targetVirtual,
        fontScale = fontScale
    )
    val tenDayW = WidgetBitmapRenderer.measureTightBoldTextWidthDp(
        context = context,
        text = WidgetForecastMode.TEN_DAY.label,
        virtualFontSizeSp = targetVirtual,
        fontScale = fontScale
    )
    val rightTextW = if (rightPillText.isNotEmpty()) {
        WidgetBitmapRenderer.measureTightBoldTextWidthDp(
            context = context,
            text = rightPillText,
            virtualFontSizeSp = targetVirtual,
            fontScale = fontScale
        )
    } else {
        0f
    }
    // Pill horizontal paddings (16 + 16 + 14 = 46dp) + 8dp gap between Hourly & 10-Day + 16dp side clearances
    val fixedOverheadDp = 70f
    val availForTextDp = (safeAvailW - fixedOverheadDp).coerceAtLeast(48f)
    val totalTextW = (leftW + hourlyW + tenDayW + rightTextW).coerceAtLeast(1f)
    val scale = minOf(1f, availForTextDp / totalTextW)
    if (scale >= 0.999f) return targetVirtual
    return (targetVirtual * scale).safeClamp(shrinkFloorVirtual, targetVirtual)
}

internal fun resolveWidgetDetailsBackingColor(
    tone: BackingTone,
    transparencyPct: Int
): Color {
    val defPct = UserPreferencesRepository.DEFAULT_WIDGET_DETAILS_TRANSPARENCY_PCT
    val safePct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    val (baseRgb, defAlpha) = when (tone) {
        BackingTone.DEFAULT -> Color(0xFF0B172A) to 0.145f
        BackingTone.DARKEN -> Color(0xFF030712) to 0.30f
        BackingTone.LIGHTEN -> Color(0xFFEFF6FF) to 0.22f
    }
    val alpha = when {
        safePct == defPct -> defAlpha
        safePct < defPct -> {
            val t = (safePct.toFloat() / defPct.coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
            (1.0f + (defAlpha - 1.0f) * t).safeClamp(0f, 1f)
        }
        else -> {
            val t = ((safePct - defPct).toFloat() / (100 - defPct).coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
            (defAlpha * (1.0f - t)).safeClamp(0f, 1f)
        }
    }
    return baseRgb.copy(alpha = alpha)
}

internal fun resolveWidgetSliderOutlineScale(transparencyPct: Int): Float {
    val defPct = UserPreferencesRepository.DEFAULT_WIDGET_SLIDER_TRANSPARENCY_PCT
    val safePct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    return if (safePct <= defPct) {
        1f
    } else {
        ((100 - safePct).toFloat() / (100 - defPct).coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
    }
}

internal fun resolveWidgetSliderBackingColor(
    tone: BackingTone,
    transparencyPct: Int
): Color {
    val defPct = UserPreferencesRepository.DEFAULT_WIDGET_SLIDER_TRANSPARENCY_PCT
    val safePct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    val (baseRgb, defAlpha) = when (tone) {
        BackingTone.DEFAULT -> Color(0xFF0B172A) to 0.14f
        BackingTone.DARKEN -> Color(0xFF030712) to 0.36f
        BackingTone.LIGHTEN -> Color(0xFFEFF6FF) to 0.14f
    }
    val alpha = when {
        safePct == defPct -> defAlpha
        safePct < defPct -> {
            val t = (safePct.toFloat() / defPct.coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
            (1.0f + (defAlpha - 1.0f) * t).safeClamp(0f, 1f)
        }
        else -> {
            val t = ((safePct - defPct).toFloat() / (100 - defPct).coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
            (defAlpha * (1.0f - t)).safeClamp(0f, 1f)
        }
    }
    return baseRgb.copy(alpha = alpha)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun attachSwipeableTenDayAdapterToRoot(
    context: Context,
    rootRv: RemoteViews,
    days: List<WidgetDayUi>,
    stableIdBase: Long = 1_000L,
    stripWidthDp: Float,
    stripHeightDp: Float,
    selectedSliderFontSp: Float,
    primaryTextArgb: Int,
    rainTextArgb: Int,
    hostResizeRatio: Float,
    fontScale: Float,
    isTall: Boolean,
    scrollOffset: Int,
    launchIntent: Intent
) {
    val invScale = 1f / SWIPE_LIST_SCALE
    val visibleSlotCount = minOf(5, days.size).coerceAtLeast(1)
    val defaultColWidthDp = (stripWidthDp / visibleSlotCount).coerceAtLeast(42f)
    val rawIconDp = if (isTall) 20f else 17f
    val widestDate = days.maxByOrNull { it.dateDayLabel.length }?.dateDayLabel ?: "12/28 Wed"
    val widestHiLo = days.maxByOrNull { it.highLowLabel.length }?.highLowLabel ?: "99° / 99°"

    val safeRatio = hostResizeRatio.safeClamp(0.65f, 1.25f)
    val (desiredDatePhysicalSp, desiredHiLoPhysicalSp, desiredRainPhysicalSp) =
        resolveWidgetSliderPhysicalSp(selectedSliderFontSp, isTall)
    val sliderLayoutDelta = selectedSliderFontSp - WIDGET_SLIDER_LAYOUT_REF_SP

    // Dynamically widen swipeable day columns when font size exceeds 5-column natural width
    val targetVirtualDateSp = (desiredDatePhysicalSp / safeRatio).safeClamp(5.8f, 24.0f)
    val targetVirtualHiLoSp = (desiredHiLoPhysicalSp / safeRatio).safeClamp(6.0f, 24.5f)
    val neededDateW = (WidgetBitmapRenderer.measureTightBoldTextWidthDp(
        context = context,
        text = widestDate,
        virtualFontSizeSp = targetVirtualDateSp,
        fontScale = fontScale
    ) * 1.12f) + 12f
    val neededHiLoW = (WidgetBitmapRenderer.measureTightBoldTextWidthDp(
        context = context,
        text = widestHiLo,
        virtualFontSizeSp = targetVirtualHiLoSp,
        fontScale = fontScale
    ) * 1.12f) + 12f
    val maxSingleColWidthDp = (stripWidthDp / 2.5f).coerceAtLeast(defaultColWidthDp)
    val colWidthDp = if (sliderLayoutDelta > 0f) {
        maxOf(defaultColWidthDp, neededDateW, neededHiLoW).safeClamp(defaultColWidthDp, maxSingleColWidthDp)
    } else {
        defaultColWidthDp
    }

    val safeTextFitColW = (colWidthDp - if (sliderLayoutDelta > 0f) 9f else 5f).coerceAtLeast(32f)
    var baseDateSp = autoFitWidgetLineSp(
        context = context,
        text = widestDate,
        availWidthDp = safeTextFitColW,
        desiredPhysicalSp = desiredDatePhysicalSp,
        minReadablePhysicalSp = 5.8f,
        hostResizeRatio = hostResizeRatio,
        fontScale = fontScale
    )
    var baseHiLoSp = autoFitWidgetLineSp(
        context = context,
        text = widestHiLo,
        availWidthDp = safeTextFitColW,
        desiredPhysicalSp = desiredHiLoPhysicalSp,
        minReadablePhysicalSp = 6.0f,
        hostResizeRatio = hostResizeRatio,
        fontScale = fontScale
    )
    val baseRainPctSp = autoFitWidgetLineSp(
        context = context,
        text = "100%",
        availWidthDp = (colWidthDp - rawIconDp - 2.5f).coerceAtLeast(22f),
        desiredPhysicalSp = desiredRainPhysicalSp,
        minReadablePhysicalSp = 5.8f,
        hostResizeRatio = hostResizeRatio,
        fontScale = fontScale
    )

    // Guarantee vertical height safety across all OS fontScale settings without inflating smaller sp choices
    val availTextVerticalDp = (stripHeightDp - rawIconDp - 2.5f).coerceAtLeast(18f)
    val (estDateH, _) = WidgetBitmapRenderer.measureNoPadBoldLineMetricsDp(context, baseDateSp, fontScale)
    val (estHiLoH, _) = WidgetBitmapRenderer.measureNoPadBoldLineMetricsDp(context, baseHiLoSp, fontScale)
    val combinedMeasuredH = estDateH + estHiLoH
    if (combinedMeasuredH > availTextVerticalDp) {
        val vScale = (availTextVerticalDp / combinedMeasuredH.coerceAtLeast(1f)).safeClamp(0.55f, 1f)
        baseDateSp = (baseDateSp * vScale).coerceAtLeast(minOf(baseDateSp, 5.8f))
        baseHiLoSp = (baseHiLoSp * vScale).coerceAtLeast(minOf(baseHiLoSp, 6.0f))
    }

    val dateSp = baseDateSp * invScale
    val rainPctSp = minOf(baseRainPctSp, baseHiLoSp) * invScale
    val hiLoSp = baseHiLoSp * invScale
    val iconSizeDp = rawIconDp * invScale
    val scaledColW = colWidthDp * invScale
    val scaledStripH = stripHeightDp * invScale

    val builder = RemoteViews.RemoteCollectionItems.Builder()
        .setHasStableIds(true)
        .setViewTypeCount(1)

    days.forEachIndexed { idx, day ->
        val itemRv = RemoteViews(context.packageName, R.layout.widget_ten_day_item).apply {
            setViewLayoutWidth(R.id.day_item_root, scaledStripH, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.day_item_root, scaledColW, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutWidth(R.id.day_item_upright, scaledColW, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.day_item_upright, scaledStripH, TypedValue.COMPLEX_UNIT_DIP)

            setTextViewText(R.id.day_item_date, day.dateDayLabel)
            setTextViewTextSize(R.id.day_item_date, TypedValue.COMPLEX_UNIT_SP, dateSp)
            setTextColor(R.id.day_item_date, primaryTextArgb)

            setImageViewBitmap(R.id.day_item_icon, day.glyph)
            setViewLayoutWidth(R.id.day_item_icon, iconSizeDp, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.day_item_icon, iconSizeDp, TypedValue.COMPLEX_UNIT_DIP)

            if (day.showRainPercentBesideCloud) {
                setViewVisibility(R.id.day_item_rain_pct, View.VISIBLE)
                setTextViewText(R.id.day_item_rain_pct, "${day.precipPercent}%")
                setTextViewTextSize(R.id.day_item_rain_pct, TypedValue.COMPLEX_UNIT_SP, rainPctSp)
                setTextColor(R.id.day_item_rain_pct, rainTextArgb)
            } else {
                setViewVisibility(R.id.day_item_rain_pct, View.GONE)
            }

            setTextViewText(R.id.day_item_hilo, day.highLowLabel)
            setTextViewTextSize(R.id.day_item_hilo, TypedValue.COMPLEX_UNIT_SP, hiLoSp)
            setTextColor(R.id.day_item_hilo, primaryTextArgb)

            val fillIn = Intent().apply {
                putExtra(WeatherWidgetPublisher.EXTRA_NOOP_DAY_INDEX, idx)
            }
            setOnClickFillInIntent(R.id.day_item_root, fillIn)
        }
        builder.addItem(stableIdBase + idx.toLong(), itemRv)
    }

    val noopTemplateIntent = Intent(context, NoopSliderBroadcastReceiver::class.java).apply {
        action = WeatherWidgetPublisher.ACTION_NOOP_SLIDER_TAP
    }
    val noopFlags = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
    val noopTemplatePendingIntent = PendingIntent.getBroadcast(
        context,
        9401,
        noopTemplateIntent,
        noopFlags
    )

    val actualVisibleCols = (stripWidthDp / colWidthDp.coerceAtLeast(1f)).toInt().safeClamp(1, visibleSlotCount)
    val targetAdapterPosition = if (scrollOffset <= 0) {
        0
    } else {
        (scrollOffset + actualVisibleCols - 1).safeClamp(0, (days.size - 1).coerceAtLeast(0))
    }
    rootRv.setPendingIntentTemplate(R.id.widget_ten_day_list, noopTemplatePendingIntent)
    rootRv.setRemoteAdapter(R.id.widget_ten_day_list, builder.build())
    rootRv.setScrollPosition(R.id.widget_ten_day_list, targetAdapterPosition)
}

internal fun buildWidgetDataModel(
    context: Context,
    resolved: Pair<SavedLocation, WeatherSnapshot?>?,
    tempUnit: TempUnit,
    windUnit: WindUnit
): WidgetDataModel {
    val moonPhase = LunarPhaseCalculator.calculate()

    if (resolved == null) {
        return WidgetDataModel(
            locationId = -1L,
            locationName = "SkyPulse",
            currentTemp = "--°",
            highLowCompact = "--° / --°",
            highLowLabeled = "H: --° / L: --°",
            conditionOnly = "Tap to set up",
            feelsOnly = "Feels --°",
            humidityLine = "Humidity --%",
            subtitleSmall = "Tap to add a ZIP or GPS location",
            highLowSkyFeelsWide = "H: --° / L: --°   ·   Tap to add a ZIP or GPS location",
            highLowSkyFeelsCompact = "H: --° / L: --° · Tap to set up",
            windAndUvLine = "",
            updatedLabel = "",
            alertSummary = null,
            condition = WeatherCondition.PARTLY_CLOUDY_DAY,
            isDay = true,
            cloudCoverPercent = 35,
            hasTornadoWarning = false,
            moonPhase = moonPhase,
            fetchedAtMillis = 0L,
            days = emptyList()
        )
    }

    val (location, snapshot) = resolved
    if (snapshot == null) {
        return WidgetDataModel(
            locationId = location.id,
            locationName = location.name,
            currentTemp = "--°",
            highLowCompact = "--° / --°",
            highLowLabeled = "H: --° / L: --°",
            conditionOnly = "Syncing…",
            feelsOnly = "Feels --°",
            humidityLine = "Humidity --%",
            subtitleSmall = "Tap to load forecast",
            highLowSkyFeelsWide = "H: --° / L: --°   ·   Syncing forecast…",
            highLowSkyFeelsCompact = "H: --° / L: --° · Syncing…",
            windAndUvLine = "",
            updatedLabel = "Offline",
            alertSummary = null,
            condition = WeatherCondition.PARTLY_CLOUDY_DAY,
            isDay = true,
            cloudCoverPercent = 35,
            hasTornadoWarning = false,
            moonPhase = moonPhase,
            fetchedAtMillis = 0L,
            days = emptyList()
        )
    }

    val nowMillis = System.currentTimeMillis()
    val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
    val (liveSnap, celestial) = CelestialTimeResolver.applyLiveSolarState(
        snapshot = snapshot,
        location = location,
        nowMillis = nowMillis,
        is24Hour = is24Hour
    )

    val curStr = tempUnit.format(liveSnap.currentTempCelsius)
    val feelsStr = tempUnit.format(liveSnap.feelsLikeCelsius)
    val highStr = tempUnit.format(liveSnap.highCelsius)
    val lowStr = tempUnit.format(liveSnap.lowCelsius)
    val safeHumidity = liveSnap.humidityPercent.safeClamp(0, 100)
    val windUv = liveSnap.formatWindAndUvLine(windUnit = windUnit, compact = true)

    val timeFmt = SimpleDateFormat("h:mm a", Locale.US)
    val updatedTime = timeFmt.format(Date(liveSnap.fetchedAtMillis))

    val glyphCache = mutableMapOf<WeatherCondition, Bitmap>()
    val dayItems = liveSnap.daily.take(10).map { d ->
        val glyph = glyphCache.getOrPut(d.condition) {
            WidgetBitmapRenderer.renderMiniGlyph(context, d.condition, 72, celestial.moonPhase)
        }
        val hiVal = tempUnit.convert(d.highCelsius)
        val loVal = tempUnit.convert(d.lowCelsius)
        WidgetDayUi(
            dateDayLabel = d.monthDayWeekLabel,
            glyph = glyph,
            highLowLabel = "${hiVal}° / ${loVal}°",
            precipPercent = d.precipProbability.safeClamp(0, 100),
            showRainPercentBesideCloud = d.showRainPercentBesideCloud
        )
    }
    val hourItems = liveSnap.hourly.take(24).map { h ->
        val glyph = glyphCache.getOrPut(h.condition) {
            WidgetBitmapRenderer.renderMiniGlyph(context, h.condition, 72, celestial.moonPhase)
        }
        WidgetDayUi(
            dateDayLabel = h.displayHour,
            glyph = glyph,
            highLowLabel = tempUnit.format(h.tempCelsius),
            precipPercent = h.precipProbability.safeClamp(0, 100),
            showRainPercentBesideCloud = h.showRainPercentBesideCloud
        )
    }

    val firstAlert = liveSnap.alerts.firstOrNull()?.let { alert ->
        "⚠ ${alert.event}"
    }

    val hlLabeled = "H: $highStr / L: $lowStr"
    return WidgetDataModel(
        locationId = location.id,
        locationName = location.name,
        currentTemp = curStr,
        highLowCompact = "$highStr / $lowStr",
        highLowLabeled = hlLabeled,
        conditionOnly = liveSnap.conditionLabel,
        feelsOnly = "Feels $feelsStr",
        humidityLine = "Humidity $safeHumidity%",
        subtitleSmall = "${liveSnap.conditionLabel} · Feels $feelsStr",
        highLowSkyFeelsWide = "$hlLabeled   ·   ${liveSnap.conditionLabel}   ·   Feels $feelsStr",
        highLowSkyFeelsCompact = "$hlLabeled  ·  ${liveSnap.conditionLabel}  ·  Feels $feelsStr",
        windAndUvLine = windUv,
        updatedLabel = "$updatedTime ↻",
        alertSummary = firstAlert,
        condition = liveSnap.condition,
        isDay = liveSnap.isDay,
        cloudCoverPercent = liveSnap.effectiveCloudCover,
        dayProgress = celestial.dayProgress,
        solarElevation = celestial.solarElevation,
        solarPhase = celestial.solarPhase,
        twilightIntensity = celestial.twilightIntensity,
        horizonVisibility = celestial.horizonVisibility,
        solarEventLine = celestial.nextSolarEventLabel,
        nextTransitionEpochMillis = celestial.nextTransitionEpochMillis,
        hasTornadoWarning = liveSnap.hasTornadoWarning,
        moonPhase = celestial.moonPhase,
        fetchedAtMillis = liveSnap.fetchedAtMillis,
        days = dayItems,
        hours = hourItems
    )
}

private fun createRefreshWidgetBroadcastIntent(context: Context, locationId: Long): Intent {
    return Intent(context, WeatherGlanceReceiver::class.java).apply {
        action = WeatherWidgetPublisher.ACTION_REFRESH_WIDGET
        data = Uri.parse("skypulse://widget/refresh/$locationId")
        putExtra(WeatherWidgetPublisher.EXTRA_LOCATION_ID, locationId)
    }
}

private fun createScrollForecastBroadcastIntent(context: Context, targetOffset: Int): Intent {
    return Intent(context, WeatherGlanceReceiver::class.java).apply {
        action = WeatherWidgetPublisher.ACTION_SCROLL_FORECAST
        data = Uri.parse("skypulse://widget/scroll/$targetOffset")
        putExtra(WeatherWidgetPublisher.EXTRA_TARGET_OFFSET, targetOffset)
    }
}

private fun createSetForecastModeBroadcastIntent(context: Context, mode: WidgetForecastMode): Intent {
    return Intent(context, WeatherGlanceReceiver::class.java).apply {
        action = WeatherWidgetPublisher.ACTION_SET_FORECAST_MODE
        data = Uri.parse("skypulse://widget/mode/${mode.name}")
        putExtra(WeatherWidgetPublisher.EXTRA_FORECAST_MODE, mode.name)
    }
}

@Composable
private fun WidgetCardSurface(
    context: Context,
    model: WidgetDataModel,
    prefs: AppPreferences,
    sceneBackdrop: Bitmap,
    cloudMotionRemoteViews: RemoteViews?,
    topClockRemoteViews: RemoteViews?,
    topClockHeightDp: androidx.compose.ui.unit.Dp,
    topReservedFraction: Float,
    maxMoonBottomFraction: Float,
    swipeStripShellRemoteViews: RemoteViews?,
    dayOffset: Int,
    widthDp: Float,
    heightDp: Float,
    hostResizeRatio: Float,
    fontScale: Float,
    launchIntent: Intent
) {
    val primaryColor = ColorProvider(Color(0xFFF8FAFC))
    val humidityColor = ColorProvider(Color(0xFFBAE6FD))
    val windUvColor = ColorProvider(Color(0xFFE2E8F0))
    val secondaryColor = ColorProvider(Color(0xFFDCE7F5))
    val dividerColor = ColorProvider(Color(0x42FFFFFF))
    val pillBgColor = ColorProvider(Color(0x520F172A))
    val rainTint = ColorProvider(Color(0xFF7DD3FC))
    val alertTint = ColorProvider(Color(0xFFFDE68A))

    val isMini1x1 = widthDp < 108f
    val isStrip2x1 = widthDp >= 108f && heightDp < 108f
    val isSquare2x2 = widthDp in 108f..212f && heightDp >= 108f
    val cornerRad = if (isMini1x1 || isStrip2x1) 18.dp else 24.dp

    val tempScaleRatio = prefs.widgetTempFontSizeSp / WIDGET_TEMP_MINI_REF_SP
    val safeHostRatio = hostResizeRatio.safeClamp(0.65f, 1.25f)

    // Independent 10-Day Slider font size (direct sp mapping)
    val safeSliderFontSp = prefs.widgetDataFontSizeSp.safeClamp(
        UserPreferencesRepository.MIN_WIDGET_DATA_FONT_SP,
        UserPreferencesRepository.MAX_WIDGET_DATA_FONT_SP
    )
    val sliderLayoutDelta = safeSliderFontSp - WIDGET_SLIDER_LAYOUT_REF_SP

    // Independent Details Below Temp font size & backing (direct sp mapping)
    val safeDetailsFontSp = prefs.widgetDetailsFontSizeSp.safeClamp(
        UserPreferencesRepository.MIN_WIDGET_DETAILS_FONT_SP,
        UserPreferencesRepository.MAX_WIDGET_DETAILS_FONT_SP
    )
    val detailsLayoutDelta = safeDetailsFontSp - WIDGET_DETAILS_LAYOUT_REF_SP

    val detailsBackingColor = resolveWidgetDetailsBackingColor(
        tone = prefs.widgetDetailsBackingTone,
        transparencyPct = prefs.widgetDetailsTransparencyPct
    )
    val hasDetailsBacking = detailsBackingColor.alpha > 0.005f
    val isLightOpaqueDetails = prefs.widgetDetailsBackingTone == BackingTone.LIGHTEN &&
        detailsBackingColor.alpha >= 0.45f
    val detailsPrimaryColor = ColorProvider(
        if (isLightOpaqueDetails) Color(0xFF0B1324) else Color(0xFFF8FAFC)
    )
    val detailsHumidityColor = ColorProvider(
        if (isLightOpaqueDetails) Color(0xFF0369A1) else Color(0xFFBAE6FD)
    )
    val detailsWindUvColor = ColorProvider(
        if (isLightOpaqueDetails) Color(0xFF1E293B) else Color(0xFFE2E8F0)
    )

    val sliderBackingColor = resolveWidgetSliderBackingColor(
        tone = prefs.widgetSliderBackingTone,
        transparencyPct = prefs.widgetSliderTransparencyPct
    )
    val sliderOutlineScale = resolveWidgetSliderOutlineScale(prefs.widgetSliderTransparencyPct)
    val isLightOpaqueSlider = prefs.widgetSliderBackingTone == BackingTone.LIGHTEN &&
        sliderBackingColor.alpha >= 0.45f
    val sliderPrimaryColor = ColorProvider(
        if (isLightOpaqueSlider) Color(0xFF0B1324) else Color(0xFFF8FAFC)
    )
    val sliderSecondaryColor = ColorProvider(
        if (isLightOpaqueSlider) Color(0xFF1E293B) else Color(0xFFDCE7F5)
    )
    val sliderRainTint = ColorProvider(
        if (isLightOpaqueSlider) Color(0xFF0369A1) else Color(0xFF7DD3FC)
    )
    val sliderDividerAlpha = ((if (isLightOpaqueSlider) 0x38 / 255f else 0x42 / 255f) * sliderOutlineScale)
        .safeClamp(0f, 1f)
    val sliderDividerColor = ColorProvider(
        if (isLightOpaqueSlider) {
            Color(0xFF0F172A).copy(alpha = sliderDividerAlpha)
        } else {
            Color(0xFFFFFFFF).copy(alpha = sliderDividerAlpha)
        }
    )
    val sliderPillAlpha = ((0x52 / 255f) * sliderOutlineScale).safeClamp(0f, 1f)
    val sliderPillBgColor = ColorProvider(Color(0xFF0F172A).copy(alpha = sliderPillAlpha))

    val rootBoxModifier = if (swipeStripShellRemoteViews != null) {
        GlanceModifier
            .fillMaxSize()
            .cornerRadius(cornerRad)
    } else {
        GlanceModifier
            .fillMaxSize()
            .cornerRadius(cornerRad)
            .clickable(actionStartActivity(launchIntent))
    }

    Box(
        modifier = rootBoxModifier
    ) {
        Image(
            provider = ImageProvider(sceneBackdrop),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize()
        )

        if (cloudMotionRemoteViews != null) {
            AndroidRemoteViews(
                remoteViews = cloudMotionRemoteViews,
                modifier = GlanceModifier.fillMaxSize()
            )
        }

        when {
            // 1. 1×1 Mini Tile Layout: Optional Top Time + Styled Temp + City/H-L
            isMini1x1 -> {
                val maxMiniSp = ((minOf(widthDp, heightDp) * 0.34f) / fontScale).safeClamp(15f, 26f)
                val miniTempSp = (maxMiniSp * tempScaleRatio.safeClamp(0.75f, 1.25f)).safeClamp(14f, maxMiniSp * 1.15f)
                val miniClockUsedH = if (topClockRemoteViews != null) topClockHeightDp.value else 13f
                val miniHlUsedH = if (heightDp >= 64f) 13f else 0f
                val miniAvailH = (heightDp - 10f - miniClockUsedH - miniHlUsedH).coerceAtLeast(16f)
                val miniCityShort = model.locationName.substringBefore(",")
                val miniCitySp = ((widthDp - 10f) / ((miniCityShort.length * 0.60f + 1.4f) * fontScale))
                    .safeClamp(7.6f, 9.8f).sp
                val miniTempBmp = WidgetBitmapRenderer.renderStyledTemperatureBitmap(
                    context = context,
                    tempText = model.currentTemp,
                    requestedRealSp = miniTempSp * hostResizeRatio,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    maxWidthDp = (widthDp - 10f).coerceAtLeast(28f),
                    maxHeightDp = miniAvailH,
                    fontStyle = prefs.widgetTempFontStyle,
                    textColorArgb = prefs.widgetTempTextColorArgb
                )
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.Top
                ) {
                    if (topClockRemoteViews != null) {
                        AndroidRemoteViews(
                            remoteViews = topClockRemoteViews,
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(topClockHeightDp)
                        )
                    } else {
                        Text(
                            text = miniCityShort,
                            maxLines = 1,
                            style = TextStyle(
                                color = secondaryColor,
                                fontSize = miniCitySp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        )
                    }
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Image(
                        provider = ImageProvider(miniTempBmp.bitmap),
                        contentDescription = model.currentTemp,
                        contentScale = ContentScale.Fit,
                        modifier = GlanceModifier
                            .width(miniTempBmp.widthDp.dp)
                            .height(miniTempBmp.heightDp.dp)
                    )
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    if (heightDp >= 64f) {
                        val miniHlSp = autoFitWidgetLineSp(
                            context = context,
                            text = model.highLowCompact,
                            availWidthDp = (widthDp - 10f).coerceAtLeast(32f),
                            desiredPhysicalSp = (safeDetailsFontSp * 0.92f).safeClamp(6.2f, 12.5f),
                            minReadablePhysicalSp = 5.8f,
                            hostResizeRatio = hostResizeRatio,
                            fontScale = fontScale
                        ).sp
                        Text(
                            text = model.highLowCompact,
                            maxLines = 1,
                            style = TextStyle(
                                color = humidityColor,
                                fontSize = miniHlSp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        )
                    }
                }
            }

            // 2. 2×1 Horizontal Strip Layout
            isStrip2x1 -> {
                val maxStripSp = ((heightDp * 0.40f) / fontScale).safeClamp(18f, 36f)
                val stripTempSp = (maxStripSp * tempScaleRatio.safeClamp(0.75f, 1.30f)).safeClamp(16f, maxStripSp * 1.20f)
                val stripClockUsedH = if (topClockRemoteViews != null) topClockHeightDp.value else 0f
                val stripAvailH = (heightDp - 10f - stripClockUsedH).coerceAtLeast(18f)
                val stripTempBmp = WidgetBitmapRenderer.renderStyledTemperatureBitmap(
                    context = context,
                    tempText = model.currentTemp,
                    requestedRealSp = stripTempSp * hostResizeRatio,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    maxWidthDp = (widthDp * 0.40f).coerceAtLeast(42f),
                    maxHeightDp = stripAvailH,
                    fontStyle = prefs.widgetTempFontStyle,
                    textColorArgb = prefs.widgetTempTextColorArgb
                )
                val stripAvailCityW = (widthDp - stripTempBmp.widthDp - 26f).coerceAtLeast(56f)
                val stripCitySp = autoFitWidgetLineSp(
                    context = context,
                    text = model.locationName,
                    availWidthDp = stripAvailCityW,
                    desiredPhysicalSp = 12.2f,
                    minReadablePhysicalSp = 9.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                val fullStripSub = "${model.highLowLabeled} · ${model.conditionOnly}"
                val fullStripSubW = WidgetBitmapRenderer.measureTightBoldTextWidthDp(
                    context = context,
                    text = fullStripSub,
                    virtualFontSizeSp = (safeDetailsFontSp / safeHostRatio).safeClamp(6.5f, 18.0f),
                    fontScale = fontScale
                )
                val chosenStripSub = if (fullStripSubW <= stripAvailCityW) {
                    fullStripSub
                } else {
                    model.highLowLabeled
                }
                val stripSubSp = autoFitWidgetLineSp(
                    context = context,
                    text = chosenStripSub,
                    availWidthDp = stripAvailCityW,
                    desiredPhysicalSp = safeDetailsFontSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    if (topClockRemoteViews != null) {
                        AndroidRemoteViews(
                            remoteViews = topClockRemoteViews,
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(topClockHeightDp)
                        )
                    }
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = model.locationName,
                                maxLines = 1,
                                modifier = GlanceModifier.fillMaxWidth(),
                                style = TextStyle(
                                    color = primaryColor,
                                    fontSize = stripCitySp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                text = chosenStripSub,
                                maxLines = 1,
                                style = TextStyle(
                                    color = humidityColor,
                                    fontSize = stripSubSp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Image(
                            provider = ImageProvider(stripTempBmp.bitmap),
                            contentDescription = model.currentTemp,
                            contentScale = ContentScale.Fit,
                            modifier = GlanceModifier
                                .width(stripTempBmp.widthDp.dp)
                                .height(stripTempBmp.heightDp.dp)
                        )
                    }
                }
            }

            // 3. 2×2 Square Card Layout: Optional Top Centered Time -> Top-Left City & Centered Temp -> Bottom H/L/Feels + Sky/Humidity + Wind/UV
            isSquare2x2 -> {
                val sqClockUsedH = if (topClockRemoteViews != null) topClockHeightDp.value + 2f else 0f
                val sqFullRowW = (widthDp - 20f).coerceAtLeast(88f)
                val sqShowWind = heightDp >= 152f && model.windAndUvLine.isNotEmpty()
                val sqHlLineText = if (model.locationId == -1L || model.days.isEmpty()) {
                    model.highLowSkyFeelsCompact
                } else {
                    "${model.highLowLabeled} · ${model.feelsOnly}"
                }
                val sqCondHumText = if (model.locationId == -1L || model.days.isEmpty()) {
                    model.humidityLine
                } else {
                    "${model.conditionOnly} · ${model.humidityLine}"
                }
                val sqDetailsPadH = if (hasDetailsBacking) 12f else 0f
                val sqDetailsPadV = if (hasDetailsBacking) 6f else 0f
                val sqSafeRowW = (sqFullRowW - sqDetailsPadH).coerceAtLeast(72f)
                val (sqPrimaryDetailsSp, sqSecondaryDetailsSp, _) =
                    resolveWidgetDetailsPhysicalSp(safeDetailsFontSp, isTall = false)
                val sqHlSp = autoFitWidgetLineSp(
                    context = context,
                    text = sqHlLineText,
                    availWidthDp = sqSafeRowW,
                    desiredPhysicalSp = sqPrimaryDetailsSp,
                    minReadablePhysicalSp = 6.2f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )
                val sqCondHumSp = autoFitWidgetLineSp(
                    context = context,
                    text = sqCondHumText,
                    availWidthDp = sqSafeRowW,
                    desiredPhysicalSp = sqSecondaryDetailsSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )
                val sqWindSp = autoFitWidgetLineSp(
                    context = context,
                    text = model.windAndUvLine,
                    availWidthDp = sqSafeRowW,
                    desiredPhysicalSp = sqSecondaryDetailsSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )
                val sqTelemetryH = ((sqHlSp + sqCondHumSp + (if (sqShowWind) sqWindSp else 0f)) * fontScale * 1.24f) + 4f + sqDetailsPadV
                val sqAvailH = (heightDp - 12f - sqClockUsedH - 18f - sqTelemetryH - 4f).coerceAtLeast(22f)
                val sqAvailCityRowW = (widthDp - 42f).coerceAtLeast(72f)
                val sqMaxCitySp = (13.0f / hostResizeRatio).safeClamp(11.5f, 16.0f)
                val sqCitySpFloat = (sqAvailCityRowW / ((model.locationName.length * 0.62f + 1.6f) * fontScale))
                    .safeClamp(10.0f, sqMaxCitySp)
                val sqAvailLeftW = (widthDp * 0.64f).coerceAtLeast(64f)
                val sqTempBmp = WidgetBitmapRenderer.renderStyledTemperatureBitmap(
                    context = context,
                    tempText = model.currentTemp,
                    requestedRealSp = prefs.widgetTempFontSizeSp * 0.80f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    maxWidthDp = sqAvailLeftW,
                    maxHeightDp = sqAvailH,
                    fontStyle = prefs.widgetTempFontStyle,
                    textColorArgb = prefs.widgetTempTextColorArgb
                )
                val sqCityWidthDp = WidgetBitmapRenderer.measureWidgetTextWidthDp(
                    context = context,
                    text = model.locationName,
                    virtualFontSizeSp = sqCitySpFloat,
                    fontScale = fontScale
                ).coerceAtMost(sqAvailCityRowW)
                val sqOpticalLeadDp = (sqTempBmp.heightDp * 0.10f).safeClamp(0f, 8f)
                val sqTempVisualW = sqTempBmp.widthDp + sqOpticalLeadDp
                val sqCityLeadDp = ((sqTempVisualW - sqCityWidthDp) * 0.5f).coerceAtLeast(0f)
                val sqTempLeadDp = if (sqCityWidthDp >= sqTempVisualW) {
                    ((sqCityWidthDp - sqTempBmp.widthDp) * 0.5f + sqOpticalLeadDp * 0.5f).coerceAtLeast(0f)
                } else {
                    sqOpticalLeadDp
                }

                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    if (topClockRemoteViews != null) {
                        Column(modifier = GlanceModifier.fillMaxWidth()) {
                            AndroidRemoteViews(
                                remoteViews = topClockRemoteViews,
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .height(topClockHeightDp)
                            )
                            Spacer(modifier = GlanceModifier.height(2.dp))
                        }
                    }
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (sqCityLeadDp > 0.5f) {
                            Spacer(modifier = GlanceModifier.width(sqCityLeadDp.dp))
                        }
                        Text(
                            text = model.locationName,
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight(),
                            style = TextStyle(
                                color = primaryColor,
                                fontSize = sqCitySpFloat.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Start
                            )
                        )
                        Text(
                            text = "↻",
                            maxLines = 1,
                            modifier = GlanceModifier
                                .clickable(
                                    actionSendBroadcast(
                                        createRefreshWidgetBroadcastIntent(context, model.locationId)
                                    )
                                )
                                .padding(horizontal = 3.dp),
                            style = TextStyle(
                                color = rainTint,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (sqTempLeadDp > 0.5f) {
                            Spacer(modifier = GlanceModifier.width(sqTempLeadDp.dp))
                        }
                        Image(
                            provider = ImageProvider(sqTempBmp.bitmap),
                            contentDescription = model.currentTemp,
                            contentScale = ContentScale.Fit,
                            modifier = GlanceModifier
                                .width(sqTempBmp.widthDp.dp)
                                .height(sqTempBmp.heightDp.dp)
                        )
                    }

                    Spacer(modifier = GlanceModifier.defaultWeight())

                    val sqDetailsModifier = if (hasDetailsBacking) {
                        GlanceModifier
                            .fillMaxWidth()
                            .cornerRadius(11.dp)
                            .background(ColorProvider(detailsBackingColor))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    } else {
                        GlanceModifier.fillMaxWidth()
                    }
                    Column(modifier = sqDetailsModifier) {
                        Text(
                            text = sqHlLineText,
                            maxLines = 1,
                            style = TextStyle(
                                color = detailsPrimaryColor,
                                fontSize = sqHlSp.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = sqCondHumText,
                            maxLines = 1,
                            style = TextStyle(
                                color = detailsHumidityColor,
                                fontSize = sqCondHumSp.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        if (sqShowWind) {
                            Text(
                                text = model.windAndUvLine,
                                maxLines = 1,
                                style = TextStyle(
                                    color = detailsWindUvColor,
                                    fontSize = sqWindSp.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }

            // 4. 5×2 / 4×2 / 4×3 Full Forecast Card with Horizontally Swipeable Hourly / 10-Day Forecast Strip
            else -> {
                val effectiveForecastMode = if (
                    prefs.widgetForecastMode == WidgetForecastMode.HOURLY && model.hours.isNotEmpty()
                ) {
                    WidgetForecastMode.HOURLY
                } else {
                    WidgetForecastMode.TEN_DAY
                }
                val activeStripItems = if (effectiveForecastMode == WidgetForecastMode.HOURLY) {
                    model.hours
                } else {
                    model.days
                }
                val showTenDayStrip = heightDp >= 145f && activeStripItems.isNotEmpty()
                val isTall = heightDp >= 225f
                val isCompactHeight = !isTall
                val topPadFloat = if (isCompactHeight) 5f else 6f
                val clockOverhead = if (topClockRemoteViews != null) {
                    topClockHeightDp.value + 2f
                } else {
                    0f
                }
                val effectiveH = (heightDp - clockOverhead).coerceAtLeast(110f)

                // Exact Moon horizontal center `(moonX)` so Moon Phase centers directly under the Moon
                val (moonX, _, _) = WidgetBitmapRenderer.computeMoonStageGeometry(
                    w = widthDp,
                    h = heightDp,
                    topReservedFraction = topReservedFraction,
                    maxStageBottomFraction = maxMoonBottomFraction
                )
                val innerRightEdgeX = (widthDp - 10f).coerceAtLeast(60f)
                val halfSpanToRightEdge = (innerRightEdgeX - moonX).coerceAtLeast(46f)
                val rightSpaceFloat = (halfSpanToRightEdge * 2f)
                    .safeClamp(92f, (widthDp * 0.45f).coerceAtLeast(92f))
                val rightCelestialColDp = rightSpaceFloat.dp

                val availLeftWidthDp = (widthDp - rightSpaceFloat - 22f).coerceAtLeast(80f)
                val hasNightMoonStage = !model.isDay && !model.hasTornadoWarning && model.highLowLabeled.isNotEmpty()
                val isSunnyDayStage = model.isDay && model.condition == WeatherCondition.CLEAR_DAY && !model.hasTornadoWarning
                val availCityRowWidthDp = when {
                    hasNightMoonStage -> (availLeftWidthDp - 24f).coerceAtLeast(110f)
                    isSunnyDayStage -> (widthDp * 0.66f).coerceAtLeast(130f)
                    else -> (widthDp - 48f).coerceAtLeast(140f)
                }
                val maxCitySpCap = (16.5f / hostResizeRatio).safeClamp(14.5f, 20.0f)
                val locNameSpFloat = (availCityRowWidthDp / ((model.locationName.length * 0.62f + 1.8f) * fontScale))
                    .safeClamp(11.0f, maxCitySpCap)
                val locNameSp = locNameSpFloat.sp

                val (stripHeightFloat, bottomSlackInsideListDp) = computeTightSwipeStripHeightAndBottomSlackDp(
                    context = context,
                    selectedSliderSp = safeSliderFontSp,
                    isTall = isTall,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    maxWidgetHeightDp = heightDp
                )
                val extraHeaderFooterDp = sliderLayoutDelta.coerceAtLeast(0f) * 2.0f
                val stripSectionOverhead = if (showTenDayStrip) {
                    stripHeightFloat +
                        (if (activeStripItems.isNotEmpty()) (if (isTall) 35f else 28f) + extraHeaderFooterDp else 10f)
                } else {
                    0f
                }
                val alertOverhead = if (isTall && model.alertSummary != null) {
                    (28f + detailsLayoutDelta * 0.9f).coerceAtLeast(22f)
                } else {
                    0f
                }
                val showWindLine = model.windAndUvLine.isNotEmpty() && (isTall || effectiveH >= 152f)
                val stripWidthFloat = (widthDp - 20f).coerceAtLeast(150f)
                val telemetryWidthFloat = availLeftWidthDp

                // Direct WYSIWYG 3-line Details Below Temp sizing matching selected sp in Settings
                val hlPrimaryLineText = if (model.locationId == -1L || model.days.isEmpty()) {
                    model.highLowSkyFeelsCompact
                } else {
                    "${model.highLowLabeled} · ${model.feelsOnly}"
                }
                val condHumidityLineText = if (model.locationId == -1L || model.days.isEmpty()) {
                    model.humidityLine
                } else {
                    "${model.conditionOnly} · ${model.humidityLine}"
                }
                val detailsBoxPadH = if (hasDetailsBacking) 14f else 0f
                val detailsBoxPadV = if (hasDetailsBacking) 6f else 0f
                val safeTelemetryAvailW = (telemetryWidthFloat - 6f - detailsBoxPadH).coerceAtLeast(64f)
                val (detailsPrimaryPhysicalSp, detailsSecondaryPhysicalSp, moonPhasePhysicalSp) =
                    resolveWidgetDetailsPhysicalSp(safeDetailsFontSp, isTall = isTall)

                var hlPrimarySpFloat = autoFitWidgetLineSp(
                    context = context,
                    text = hlPrimaryLineText,
                    availWidthDp = safeTelemetryAvailW,
                    desiredPhysicalSp = detailsPrimaryPhysicalSp,
                    minReadablePhysicalSp = 6.2f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )
                var condHumiditySpFloat = autoFitWidgetLineSp(
                    context = context,
                    text = condHumidityLineText,
                    availWidthDp = safeTelemetryAvailW,
                    desiredPhysicalSp = detailsSecondaryPhysicalSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )
                var windUvSpFloat = autoFitWidgetLineSp(
                    context = context,
                    text = model.windAndUvLine,
                    availWidthDp = safeTelemetryAvailW,
                    desiredPhysicalSp = detailsSecondaryPhysicalSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )

                var lowerTelemetryOverhead = ((hlPrimarySpFloat + condHumiditySpFloat +
                    (if (showWindLine) windUvSpFloat else 0f)) * fontScale * 1.38f) + 9f + detailsBoxPadV
                val cityHeaderOverhead = (locNameSpFloat * fontScale * 1.34f) + 6f

                val stageAvailableHeightDp = (heightDp - topPadFloat - 4f - clockOverhead -
                    stripSectionOverhead - alertOverhead - 2f)
                    .coerceAtLeast(64f)
                // Prevent large 16sp–18sp details choices on compact widgets from overflowing vertical stage
                val maxAllowedDetailsBudgetDp = (stageAvailableHeightDp - cityHeaderOverhead - 26f).coerceAtLeast(24f)
                if (lowerTelemetryOverhead > maxAllowedDetailsBudgetDp) {
                    val vFit = (maxAllowedDetailsBudgetDp / lowerTelemetryOverhead).safeClamp(0.55f, 1.0f)
                    hlPrimarySpFloat *= vFit
                    condHumiditySpFloat *= vFit
                    windUvSpFloat *= vFit
                    lowerTelemetryOverhead = ((hlPrimarySpFloat + condHumiditySpFloat +
                        (if (showWindLine) windUvSpFloat else 0f)) * fontScale * 1.38f) + 9f + detailsBoxPadV
                }
                val maxHeroTempHeightDp = (stageAvailableHeightDp - cityHeaderOverhead - lowerTelemetryOverhead - 4f)
                    .coerceAtLeast(22f)

                val heroTempBmp = WidgetBitmapRenderer.renderStyledTemperatureBitmap(
                    context = context,
                    tempText = model.currentTemp,
                    requestedRealSp = prefs.widgetTempFontSizeSp,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    maxWidthDp = (availLeftWidthDp - 8f).coerceAtLeast(52f),
                    maxHeightDp = maxHeroTempHeightDp,
                    fontStyle = prefs.widgetTempFontStyle,
                    textColorArgb = prefs.widgetTempTextColorArgb
                )

                val cityTextWidthDp = WidgetBitmapRenderer.measureWidgetTextWidthDp(
                    context = context,
                    text = model.locationName,
                    virtualFontSizeSp = locNameSpFloat,
                    fontScale = fontScale
                ).coerceAtMost(availCityRowWidthDp)
                // Optical balance for trailing superscript '°' so the digits sit visually dead-center under City, State
                val tempOpticalLeadDp = if (model.currentTemp.endsWith("°")) {
                    (heroTempBmp.heightDp * 0.11f).safeClamp(2f, 12f)
                } else {
                    0f
                }
                val tempVisualWidthDp = heroTempBmp.widthDp + tempOpticalLeadDp
                val cityLeadOffsetDp = ((tempVisualWidthDp - cityTextWidthDp) * 0.5f).coerceAtLeast(0f)
                val tempLeadOffsetDp = if (cityTextWidthDp >= tempVisualWidthDp) {
                    ((cityTextWidthDp - heroTempBmp.widthDp) * 0.5f + tempOpticalLeadDp * 0.5f).coerceAtLeast(0f)
                } else {
                    tempOpticalLeadDp
                }

                // Moon Phase centered directly in the right-hand celestial space (Sunrise/Sunset lives in 10-Day header)
                val moonPhaseSpFloat = autoFitWidgetLineSp(
                    context = context,
                    text = model.moonPhase.phaseName,
                    availWidthDp = (rightSpaceFloat - 4f).coerceAtLeast(72f),
                    desiredPhysicalSp = moonPhasePhysicalSp,
                    minReadablePhysicalSp = 6.2f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                )

                val actualStripOverhead = if (showTenDayStrip) {
                    stripHeightFloat +
                        (if (activeStripItems.isNotEmpty()) (if (isTall) 28f else 23f) + extraHeaderFooterDp else 8f)
                } else {
                    0f
                }
                val actualStageAvailDp = (heightDp - topPadFloat - 4f - clockOverhead -
                    actualStripOverhead - alertOverhead)
                    .coerceAtLeast(64f)
                val estNightLabelsHeightDp = moonPhaseSpFloat * fontScale * 1.24f + 2f
                val rawMoonBottomDp = WidgetBitmapRenderer.computeMoonBottomDp(
                    widthDp = widthDp,
                    heightDp = heightDp,
                    topReservedFraction = topReservedFraction,
                    maxStageBottomFraction = maxMoonBottomFraction
                )
                val desiredMoonPhaseTop = rawMoonBottomDp - topPadFloat - clockOverhead + 1.5f
                val moonPhaseTopSpacerDp = desiredMoonPhaseTop
                    .safeClamp(6f, (actualStageAvailDp - estNightLabelsHeightDp - 1f).coerceAtLeast(6f)).dp

                val moonPhaseRemoteViews = if (hasNightMoonStage) {
                    RemoteViews(context.packageName, R.layout.widget_celestial_labels).apply {
                        setViewVisibility(R.id.widget_moon_phase_label, View.VISIBLE)
                        setTextViewText(R.id.widget_moon_phase_label, model.moonPhase.phaseName)
                        setTextViewTextSize(
                            R.id.widget_moon_phase_label,
                            TypedValue.COMPLEX_UNIT_SP,
                            moonPhaseSpFloat
                        )
                        setViewVisibility(R.id.widget_celestial_hilo_label, View.GONE)
                    }
                } else {
                    null
                }

                val fallbackSlots = if (sliderLayoutDelta >= 3f && stripWidthFloat < 340f) {
                    minOf(4, activeStripItems.size)
                } else {
                    minOf(5, activeStripItems.size)
                }
                val visibleCount = fallbackSlots.coerceAtLeast(1)
                val maxOffset = (activeStripItems.size - visibleCount).coerceAtLeast(0)
                val safeOffset = dayOffset.safeClamp(0, maxOffset)
                val visibleDays = activeStripItems.drop(safeOffset).take(visibleCount)
                val canScrollLeft = safeOffset > 0
                val canScrollRight = safeOffset < maxOffset
                val nextLeftOffset = (safeOffset - visibleCount).coerceAtLeast(0)
                val nextRightOffset = (safeOffset + visibleCount).coerceAtMost(maxOffset)

                val useNativeSwipeStrip = swipeStripShellRemoteViews != null
                val navControlWidth = if (!useNativeSwipeStrip && maxOffset > 0) 24f else 0f
                val colWidthDp = ((stripWidthFloat - navControlWidth) / visibleCount.coerceAtLeast(1))
                    .coerceAtLeast(34f)
                val widestDateLabel = visibleDays.maxByOrNull { it.dateDayLabel.length }?.dateDayLabel ?: "12/28 Wed"
                val widestHiLoLabel = visibleDays.maxByOrNull { it.highLowLabel.length }?.highLowLabel ?: "99° / 99°"
                val (sliderDatePhysicalSp, sliderHiLoPhysicalSp, sliderRainPhysicalSp) =
                    resolveWidgetSliderPhysicalSp(safeSliderFontSp, isTall = isTall)
                val fallbackDateSp = autoFitWidgetLineSp(
                    context = context,
                    text = widestDateLabel,
                    availWidthDp = colWidthDp - 3f,
                    desiredPhysicalSp = sliderDatePhysicalSp,
                    minReadablePhysicalSp = 5.8f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                val dayHiLoSp = autoFitWidgetLineSp(
                    context = context,
                    text = widestHiLoLabel,
                    availWidthDp = colWidthDp - 3f,
                    desiredPhysicalSp = sliderHiLoPhysicalSp,
                    minReadablePhysicalSp = 6.0f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                val dayRainPctSp = autoFitWidgetLineSp(
                    context = context,
                    text = "100%",
                    availWidthDp = (colWidthDp - (if (isTall) 20f else 17f) - 2.5f).coerceAtLeast(22f),
                    desiredPhysicalSp = sliderRainPhysicalSp,
                    minReadablePhysicalSp = 5.8f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                val headerRightPillLabel = if (activeStripItems.size > visibleCount) {
                    if (canScrollRight) "Next 5 ›" else "‹ First 5"
                } else {
                    ""
                }
                val tenDayHeaderSp = autoFitWidgetForecastHeaderSp(
                    context = context,
                    leftText = model.solarEventLine,
                    rightPillText = headerRightPillLabel,
                    innerHeaderWidthDp = stripWidthFloat.coerceAtLeast(120f),
                    desiredPhysicalSp = (safeSliderFontSp + 0.1f).safeClamp(7.0f, 14.5f),
                    minReadablePhysicalSp = 5.8f,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale
                ).sp
                val desiredSwipeArrowsPhysicalSp = resolveWidgetSwipeArrowsPhysicalSp(safeSliderFontSp)
                val sliderSecondaryArgb = if (isLightOpaqueSlider) 0xFF1E293B.toInt() else 0xFFDCE7F5.toInt()
                val swipeArrowsBmp = WidgetBitmapRenderer.renderSwipeArrowsBitmap(
                    context = context,
                    requestedRealSp = desiredSwipeArrowsPhysicalSp,
                    hostResizeRatio = hostResizeRatio,
                    fontScale = fontScale,
                    textColorArgb = sliderSecondaryArgb
                )
                val widgetOuterBottomPadDp = 2.5f
                val sliderBottomPadDp = 2.0f
                // Equalize visible gap from 10-day forecast Hi/Lo digits -> "⇄" with gap from "⇄" -> widget bottom
                val targetGapBelowArrowsDp = 0.6f + sliderBottomPadDp + widgetOuterBottomPadDp
                val naturalGapAboveArrowsDp = bottomSlackInsideListDp + 0.6f
                val topArrowEqualizerSpacerDp = (targetGapBelowArrowsDp - naturalGapAboveArrowsDp).safeClamp(0f, 8f)

                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .padding(top = topPadFloat.dp, bottom = widgetOuterBottomPadDp.dp)
                ) {
                    // Upper clickable weather stage (tapping opens full-screen app; bottom 10-day slider stays pure swipe)
                    Column(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight()
                            .padding(horizontal = 10.dp)
                            .clickable(actionStartActivity(launchIntent))
                    ) {
                        // 1. Optional Top Centered Time Display — sits strictly above City/State, Temp & Moon/Sun
                        if (topClockRemoteViews != null) {
                            Column(modifier = GlanceModifier.fillMaxWidth()) {
                                AndroidRemoteViews(
                                    remoteViews = topClockRemoteViews,
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .height(topClockHeightDp)
                                )
                                Spacer(modifier = GlanceModifier.height(2.dp))
                            }
                        }

                    if (moonPhaseRemoteViews != null) {
                        // Nighttime 2-column stage: Left holds unconstrained City, centered Temp & Telemetry;
                        // Right gives the 3D Moon the open starry stage with Moon Phase centered underneath it.
                        Row(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = GlanceModifier
                                    .defaultWeight()
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Row(
                                    modifier = GlanceModifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (cityLeadOffsetDp > 0.5f) {
                                        Spacer(modifier = GlanceModifier.width(cityLeadOffsetDp.dp))
                                    }
                                    Text(
                                        text = model.locationName,
                                        maxLines = 1,
                                        modifier = GlanceModifier.defaultWeight(),
                                        style = TextStyle(
                                            color = primaryColor,
                                            fontSize = locNameSp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Start
                                        )
                                    )
                                    if (model.updatedLabel.isNotEmpty()) {
                                        Text(
                                            text = "↻",
                                            maxLines = 1,
                                            modifier = GlanceModifier
                                                .clickable(
                                                    actionSendBroadcast(
                                                        createRefreshWidgetBroadcastIntent(context, model.locationId)
                                                    )
                                                )
                                                .padding(horizontal = 4.dp),
                                            style = TextStyle(
                                                color = rainTint,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                    }
                                }
                                Spacer(modifier = GlanceModifier.height(2.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (tempLeadOffsetDp > 0.5f) {
                                        Spacer(modifier = GlanceModifier.width(tempLeadOffsetDp.dp))
                                    }
                                    Image(
                                        provider = ImageProvider(heroTempBmp.bitmap),
                                        contentDescription = model.currentTemp,
                                        contentScale = ContentScale.Fit,
                                        modifier = GlanceModifier
                                            .width(heroTempBmp.widthDp.dp)
                                            .height(heroTempBmp.heightDp.dp)
                                    )
                                }

                                Spacer(modifier = GlanceModifier.defaultWeight())

                                val nightDetailsModifier = if (hasDetailsBacking) {
                                    GlanceModifier
                                        .fillMaxWidth()
                                        .cornerRadius(12.dp)
                                        .background(ColorProvider(detailsBackingColor))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                } else {
                                    GlanceModifier.fillMaxWidth()
                                }
                                Column(modifier = nightDetailsModifier) {
                                    Text(
                                        text = hlPrimaryLineText,
                                        maxLines = 1,
                                        modifier = GlanceModifier.fillMaxWidth(),
                                        style = TextStyle(
                                            color = detailsPrimaryColor,
                                            fontSize = hlPrimarySpFloat.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = condHumidityLineText,
                                        maxLines = 1,
                                        modifier = GlanceModifier.fillMaxWidth(),
                                        style = TextStyle(
                                            color = detailsHumidityColor,
                                            fontSize = condHumiditySpFloat.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    if (showWindLine) {
                                        Text(
                                            text = model.windAndUvLine,
                                            maxLines = 1,
                                            modifier = GlanceModifier.fillMaxWidth(),
                                            style = TextStyle(
                                                color = detailsWindUvColor,
                                                fontSize = windUvSpFloat.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = GlanceModifier
                                    .width(rightCelestialColDp)
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Spacer(modifier = GlanceModifier.height(moonPhaseTopSpacerDp))
                                AndroidRemoteViews(
                                    remoteViews = moonPhaseRemoteViews,
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .wrapContentHeight()
                                )
                            }
                        }
                    } else {
                        // Daytime / Storm layout: Full-width unconstrained City + top-right Refresh, Centered Temp, Bottom Telemetry + Sunset
                        Column(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight(),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Row(
                                modifier = GlanceModifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (cityLeadOffsetDp > 0.5f) {
                                    Spacer(modifier = GlanceModifier.width(cityLeadOffsetDp.dp))
                                }
                                Text(
                                    text = model.locationName,
                                    maxLines = 1,
                                    modifier = GlanceModifier.defaultWeight(),
                                    style = TextStyle(
                                        color = primaryColor,
                                        fontSize = locNameSp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Start
                                    )
                                )
                                if (model.updatedLabel.isNotEmpty()) {
                                    Text(
                                        text = "↻",
                                        maxLines = 1,
                                        modifier = GlanceModifier
                                            .clickable(
                                                actionSendBroadcast(
                                                    createRefreshWidgetBroadcastIntent(context, model.locationId)
                                                )
                                            )
                                            .padding(horizontal = 4.dp),
                                        style = TextStyle(
                                            color = rainTint,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                            Spacer(modifier = GlanceModifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (tempLeadOffsetDp > 0.5f) {
                                    Spacer(modifier = GlanceModifier.width(tempLeadOffsetDp.dp))
                                }
                                Image(
                                    provider = ImageProvider(heroTempBmp.bitmap),
                                    contentDescription = model.currentTemp,
                                    contentScale = ContentScale.Fit,
                                    modifier = GlanceModifier
                                        .width(heroTempBmp.widthDp.dp)
                                        .height(heroTempBmp.heightDp.dp)
                                )
                            }
                        }

                        val dayLeftDetailsModifier = if (hasDetailsBacking) {
                            GlanceModifier
                                .width(availLeftWidthDp.dp)
                                .cornerRadius(12.dp)
                                .background(ColorProvider(detailsBackingColor))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        } else {
                            GlanceModifier.width(availLeftWidthDp.dp)
                        }
                        Column(
                            modifier = dayLeftDetailsModifier,
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text(
                                text = hlPrimaryLineText,
                                maxLines = 1,
                                style = TextStyle(
                                    color = detailsPrimaryColor,
                                    fontSize = hlPrimarySpFloat.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Text(
                                text = condHumidityLineText,
                                maxLines = 1,
                                style = TextStyle(
                                    color = detailsHumidityColor,
                                    fontSize = condHumiditySpFloat.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            if (showWindLine) {
                                Text(
                                    text = model.windAndUvLine,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = detailsWindUvColor,
                                        fontSize = windUvSpFloat.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }

                        if (isTall && model.alertSummary != null) {
                            Spacer(modifier = GlanceModifier.height(2.dp))
                            Box(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(ImageProvider(R.drawable.widget_alert_bg))
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = model.alertSummary,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = alertTint,
                                        fontSize = safeDetailsFontSp.safeClamp(7.5f, 12.5f).sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }

                    // 4. Bottom Hourly / 10-Day Forecast Strip with customizable Backing Tone & Transparency
                    if (showTenDayStrip) {
                        Spacer(modifier = GlanceModifier.height(2.dp))
                        val sliderBackingModifier = if (sliderBackingColor.alpha > 0.005f) {
                            GlanceModifier
                                .fillMaxWidth()
                                .cornerRadius(16.dp)
                                .background(ColorProvider(sliderBackingColor))
                                .padding(top = 3.dp, bottom = sliderBottomPadDp.dp)
                        } else {
                            GlanceModifier
                                .fillMaxWidth()
                                .padding(top = 3.dp, bottom = sliderBottomPadDp.dp)
                        }
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Column(modifier = sliderBackingModifier) {
                                if (activeStripItems.isNotEmpty()) {
                                    val isHourlySelected = effectiveForecastMode == WidgetForecastMode.HOURLY
                                    val isTenDaySelected = effectiveForecastMode == WidgetForecastMode.TEN_DAY
                                    val activeModePillBg = ColorProvider(
                                        if (isLightOpaqueSlider) Color(0xFF0284C7) else Color(0xFF38BDF8)
                                    )
                                    val activeModeTextColor = ColorProvider(
                                        if (isLightOpaqueSlider) Color(0xFFF8FAFC) else Color(0xFF041326)
                                    )
                                    val inactiveModePillBg = ColorProvider(
                                        if (isLightOpaqueSlider) Color(0x280F172A) else Color(0x780F172A)
                                    )
                                    val inactiveModeTextColor = ColorProvider(
                                        if (isLightOpaqueSlider) Color(0xFF334155) else Color(0xFFDCE7F5)
                                    )
                                    val nextActionPillBg = ColorProvider(
                                        if (isLightOpaqueSlider) Color(0x220F172A) else Color(0x680F172A)
                                    )

                                    Row(
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (model.solarEventLine.isNotEmpty()) {
                                            Text(
                                                text = model.solarEventLine,
                                                maxLines = 1,
                                                style = TextStyle(
                                                    color = sliderSecondaryColor,
                                                    fontSize = tenDayHeaderSp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Start
                                                )
                                            )
                                            Spacer(modifier = GlanceModifier.width(4.dp))
                                        }

                                        Spacer(modifier = GlanceModifier.defaultWeight())

                                        if (model.hours.isNotEmpty()) {
                                            Text(
                                                text = WidgetForecastMode.HOURLY.label,
                                                maxLines = 1,
                                                modifier = GlanceModifier
                                                    .cornerRadius(9.dp)
                                                    .background(if (isHourlySelected) activeModePillBg else inactiveModePillBg)
                                                    .clickable(
                                                        actionSendBroadcast(
                                                            createSetForecastModeBroadcastIntent(
                                                                context,
                                                                WidgetForecastMode.HOURLY
                                                            )
                                                        )
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = TextStyle(
                                                    color = if (isHourlySelected) activeModeTextColor else inactiveModeTextColor,
                                                    fontSize = tenDayHeaderSp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center
                                                )
                                            )
                                        }

                                        if (model.hours.isNotEmpty() && model.days.isNotEmpty()) {
                                            Spacer(modifier = GlanceModifier.width(8.dp))
                                        }

                                        if (model.days.isNotEmpty()) {
                                            Text(
                                                text = WidgetForecastMode.TEN_DAY.label,
                                                maxLines = 1,
                                                modifier = GlanceModifier
                                                    .cornerRadius(9.dp)
                                                    .background(if (isTenDaySelected) activeModePillBg else inactiveModePillBg)
                                                    .clickable(
                                                        actionSendBroadcast(
                                                            createSetForecastModeBroadcastIntent(
                                                                context,
                                                                WidgetForecastMode.TEN_DAY
                                                            )
                                                        )
                                                    )
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = TextStyle(
                                                    color = if (isTenDaySelected) activeModeTextColor else inactiveModeTextColor,
                                                    fontSize = tenDayHeaderSp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center
                                                )
                                            )
                                        }

                                        Spacer(modifier = GlanceModifier.defaultWeight())

                                        if (activeStripItems.size > visibleCount) {
                                            Spacer(modifier = GlanceModifier.width(4.dp))
                                            val toggleScrollAction = actionSendBroadcast(
                                                createScrollForecastBroadcastIntent(
                                                    context,
                                                    if (canScrollRight) nextRightOffset else 0
                                                )
                                            )
                                            Text(
                                                text = headerRightPillLabel,
                                                maxLines = 1,
                                                modifier = GlanceModifier
                                                    .cornerRadius(8.dp)
                                                    .background(nextActionPillBg)
                                                    .clickable(toggleScrollAction)
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                                style = TextStyle(
                                                    color = sliderRainTint,
                                                    fontSize = tenDayHeaderSp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.End
                                                )
                                            )
                                        }
                                    }
                                    Spacer(modifier = GlanceModifier.height(2.dp))
                                }

                                if (sliderDividerAlpha > 0.005f) {
                                    Box(
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp)
                                            .height(1.dp)
                                            .background(sliderDividerColor)
                                    ) {}
                                } else {
                                    Spacer(modifier = GlanceModifier.height(1.dp))
                                }

                                if (swipeStripShellRemoteViews != null) {
                                    AndroidRemoteViews(
                                        remoteViews = swipeStripShellRemoteViews,
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 2.dp)
                                            .height(stripHeightFloat.dp)
                                    )
                                } else {
                                    Spacer(modifier = GlanceModifier.height(2.dp))
                                    Row(
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (canScrollLeft) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = GlanceModifier
                                                    .width(22.dp)
                                                    .height(if (isTall) 50.dp else 40.dp)
                                                    .cornerRadius(8.dp)
                                                    .background(sliderPillBgColor)
                                                    .clickable(
                                                        actionSendBroadcast(
                                                            createScrollForecastBroadcastIntent(context, nextLeftOffset)
                                                        )
                                                    )
                                            ) {
                                                Text(
                                                    text = "‹",
                                                    maxLines = 1,
                                                    style = TextStyle(
                                                        color = ColorProvider(Color(0xFF7DD3FC)),
                                                        fontSize = 17.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        textAlign = TextAlign.Center
                                                    )
                                                )
                                            }
                                            Spacer(modifier = GlanceModifier.width(2.dp))
                                        }

                                        visibleDays.forEach { day ->
                                            Column(
                                                modifier = GlanceModifier.defaultWeight(),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = day.dateDayLabel,
                                                    maxLines = 1,
                                                    style = TextStyle(
                                                        color = sliderPrimaryColor,
                                                        fontSize = fallbackDateSp,
                                                        fontWeight = FontWeight.Bold,
                                                        textAlign = TextAlign.Center
                                                    )
                                                )
                                                Spacer(modifier = GlanceModifier.height(if (isCompactHeight) 1.dp else 2.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Image(
                                                        provider = ImageProvider(day.glyph),
                                                        contentDescription = day.dateDayLabel,
                                                        modifier = GlanceModifier.size(if (isTall) 20.dp else 17.dp)
                                                    )
                                                    if (day.showRainPercentBesideCloud) {
                                                        Spacer(modifier = GlanceModifier.width(2.dp))
                                                        Text(
                                                            text = "${day.precipPercent}%",
                                                            maxLines = 1,
                                                            style = TextStyle(
                                                                color = sliderRainTint,
                                                                fontSize = dayRainPctSp,
                                                                fontWeight = FontWeight.Bold
                                                            )
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = GlanceModifier.height(if (isCompactHeight) 1.dp else 2.dp))
                                                Text(
                                                    text = day.highLowLabel,
                                                    maxLines = 1,
                                                    style = TextStyle(
                                                        color = sliderPrimaryColor,
                                                        fontSize = dayHiLoSp,
                                                        fontWeight = FontWeight.Bold,
                                                        textAlign = TextAlign.Center
                                                    )
                                                )
                                            }
                                        }

                                        if (canScrollRight) {
                                            Spacer(modifier = GlanceModifier.width(2.dp))
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = GlanceModifier
                                                    .width(22.dp)
                                                    .height(if (isTall) 50.dp else 40.dp)
                                                    .cornerRadius(8.dp)
                                                    .background(sliderPillBgColor)
                                                    .clickable(
                                                        actionSendBroadcast(
                                                            createScrollForecastBroadcastIntent(context, nextRightOffset)
                                                        )
                                                    )
                                            ) {
                                                Text(
                                                    text = "›",
                                                    maxLines = 1,
                                                    style = TextStyle(
                                                        color = ColorProvider(Color(0xFF7DD3FC)),
                                                        fontSize = 17.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        textAlign = TextAlign.Center
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                if (activeStripItems.size > visibleCount) {
                                    if (topArrowEqualizerSpacerDp > 0.25f) {
                                        Spacer(modifier = GlanceModifier.height(topArrowEqualizerSpacerDp.dp))
                                    }
                                    Box(
                                        modifier = GlanceModifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            provider = ImageProvider(swipeArrowsBmp.bitmap),
                                            contentDescription = "Swipe forecast",
                                            contentScale = ContentScale.Fit,
                                            modifier = GlanceModifier
                                                .width(swipeArrowsBmp.widthDp.dp)
                                                .height(swipeArrowsBmp.heightDp.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
