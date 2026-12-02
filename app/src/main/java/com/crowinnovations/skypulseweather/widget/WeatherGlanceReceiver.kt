package com.crowinnovations.skypulseweather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository
import com.crowinnovations.skypulseweather.domain.WidgetForecastMode
import com.crowinnovations.skypulseweather.domain.safeClamp
import com.crowinnovations.skypulseweather.sync.WeatherSyncWorker
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Dedicated lightweight no-op BroadcastReceiver for the 10-day widget `<ListView>`
 * `PendingIntentTemplate` + per-item `FillInIntent` so list items claim touch gestures cleanly
 * across all widget receiver sizes without launching Settings or MainActivity.
 */
class NoopSliderBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Intentional no-op
    }
}

abstract class BaseSkyPulseWidgetReceiver : AppWidgetProvider() {

    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == WeatherWidgetPublisher.ACTION_NOOP_SLIDER_TAP) {
            return
        }
        if (action == WeatherWidgetPublisher.ACTION_REFRESH_WIDGET) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            val locId = intent.getLongExtra(WeatherWidgetPublisher.EXTRA_LOCATION_ID, -1L)
            receiverScope.launch {
                try {
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    val repo = entryPoint.weatherRepository()
                    entryPoint.prefsRepository().setWidgetForecastDayOffset(0)
                    if (locId > 0L) {
                        repo.refreshLocation(locId, force = true)
                    } else {
                        repo.refreshAllLocations(force = true)
                    }
                    WeatherWidgetPublisher.publishAll(appContext, explicitScrollOffset = 0)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == WeatherWidgetPublisher.ACTION_SCROLL_FORECAST) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            val targetOffset = intent.getIntExtra(WeatherWidgetPublisher.EXTRA_TARGET_OFFSET, 0)
                .safeClamp(0, UserPreferencesRepository.MAX_WIDGET_SCROLL_OFFSET)
            receiverScope.launch {
                try {
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    entryPoint.prefsRepository().setWidgetForecastDayOffset(targetOffset)
                    WeatherWidgetPublisher.publishAll(appContext, explicitScrollOffset = targetOffset)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == WeatherWidgetPublisher.ACTION_SET_FORECAST_MODE) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            val rawMode = intent.getStringExtra(WeatherWidgetPublisher.EXTRA_FORECAST_MODE)
            val targetMode = runCatching {
                WidgetForecastMode.valueOf(rawMode ?: WidgetForecastMode.TEN_DAY.name)
            }.getOrDefault(WidgetForecastMode.TEN_DAY)
            receiverScope.launch {
                try {
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    entryPoint.prefsRepository().setWidgetForecastMode(targetMode)
                    WeatherWidgetPublisher.publishAll(
                        appContext,
                        explicitScrollOffset = 0,
                        explicitForecastMode = targetMode
                    )
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == WeatherWidgetPublisher.ACTION_SOLAR_TRANSITION ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_DATE_CHANGED
        ) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            receiverScope.launch {
                try {
                    val entryPoint = EntryPointAccessors.fromApplication(
                        appContext,
                        WidgetEntryPoint::class.java
                    )
                    entryPoint.weatherRepository().refreshAllLocations(force = false)
                    WeatherWidgetPublisher.publishAll(appContext)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        super.onReceive(context, intent)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherSyncWorker.schedulePeriodicSync(context)
        WeatherSyncWorker.enqueueImmediateSync(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WeatherSyncWorker.schedulePeriodicSync(context)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        receiverScope.launch {
            try {
                val entryPoint = EntryPointAccessors.fromApplication(
                    appContext,
                    WidgetEntryPoint::class.java
                )
                entryPoint.weatherRepository().refreshAllLocations(force = false)
                entryPoint.prefsRepository().setWidgetForecastDayOffset(0)
                WeatherWidgetPublisher.publishIds(appContext, appWidgetIds, explicitScrollOffset = 0)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        receiverScope.launch {
            try {
                WeatherWidgetPublisher.publishIds(appContext, intArrayOf(appWidgetId))
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(
            appContext,
            WidgetEntryPoint::class.java
        )
        val prefs = entryPoint.prefsRepository()
        receiverScope.launch {
            appWidgetIds.forEach { widgetId ->
                prefs.clearWidgetLocation(widgetId)
            }
        }
    }
}

/** 5×3 Expanded Full Weather & Swipeable 10-Day Forecast Widget */
class WeatherWidget5x3Receiver : BaseSkyPulseWidgetReceiver()

/** 5×2 Wide Full Weather & Swipeable 10-Day Forecast Widget */
class WeatherWidget5x2Receiver : BaseSkyPulseWidgetReceiver()

/** 4×2 Full Weather & Swipeable 10-Day Forecast Widget */
class WeatherGlanceReceiver : BaseSkyPulseWidgetReceiver()

/** 2×2 Square Weather Widget */
class WeatherWidget2x2Receiver : BaseSkyPulseWidgetReceiver()

/** 2×1 Compact Strip Weather Widget */
class WeatherWidget2x1Receiver : BaseSkyPulseWidgetReceiver()

/** 1×1 Mini Tile Weather Widget */
class WeatherWidget1x1Receiver : BaseSkyPulseWidgetReceiver()
