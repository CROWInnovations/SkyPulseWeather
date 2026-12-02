package com.crowinnovations.skypulseweather

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crowinnovations.skypulseweather.ui.WeatherScreen
import com.crowinnovations.skypulseweather.ui.WeatherViewModel
import com.crowinnovations.skypulseweather.ui.theme.SkyPulseTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_LOCATION_ID = "extra_location_id"
    }

    private val viewModel: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.filterTouchesWhenObscured = true
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleWidgetDeepLink(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            SkyPulseTheme(themeMode = uiState.preferences.themeMode) {
                WeatherScreen(
                    uiState = uiState,
                    radarRepository = viewModel.radarMapRepository,
                    onSelectLocation = viewModel::selectLocation,
                    onRefresh = { viewModel.refreshWeather(force = true, updateGps = true) },
                    onOpenLocations = viewModel::openLocationsSheet,
                    onCloseLocations = viewModel::closeLocationsSheet,
                    onOpenRadar = viewModel::openRadarMap,
                    onCloseRadar = viewModel::closeRadarMap,
                    onOpenSettings = viewModel::openSettingsDialog,
                    onCloseSettings = viewModel::closeSettingsDialog,
                    onSearchQueryChange = viewModel::onSearchQueryChange,
                    onExecuteSearch = viewModel::executeSearch,
                    onSelectCandidate = viewModel::addCandidateLocation,
                    onEnableGps = viewModel::enableOrRefreshGpsLocation,
                    onPermissionDenied = viewModel::onLocationPermissionDenied,
                    onDeleteLocation = viewModel::deleteLocation,
                    onTempUnitSelect = viewModel::setTempUnit,
                    onWindUnitSelect = viewModel::setWindUnit,
                    onThemeModeSelect = viewModel::setThemeMode,
                    onHorizonSceneSelect = viewModel::setHorizonScene,
                    onFullScreenShowTimeSelect = viewModel::setFullScreenShowTimeDisplay,
                    onFullScreenDatePositionSelect = viewModel::setFullScreenDateDisplayPosition,
                    onAdjustFullScreenTimeFontSize = viewModel::adjustFullScreenTimeFontSize,
                    onFullScreenTimeFontStyleSelect = viewModel::setFullScreenTimeFontStyle,
                    onFullScreenTimeTextColorSelect = viewModel::setFullScreenTimeTextColorArgb,
                    onAdjustFullScreenTempFontSize = viewModel::adjustFullScreenTempFontSize,
                    onFullScreenTempFontStyleSelect = viewModel::setFullScreenTempFontStyle,
                    onFullScreenTempTextColorSelect = viewModel::setFullScreenTempTextColorArgb,
                    onSetForecastTransparencyPct = viewModel::setForecastTransparencyPct,
                    onForecastBackingToneSelect = viewModel::setForecastBackingTone,
                    onAdjustForecastFontSize = viewModel::adjustForecastFontSize,
                    onWidgetShowTimeSelect = viewModel::setWidgetShowTimeDisplay,
                    onWidgetDatePositionSelect = viewModel::setWidgetDateDisplayPosition,
                    onAdjustWidgetTimeFontSize = viewModel::adjustWidgetTimeFontSize,
                    onWidgetTimeFontStyleSelect = viewModel::setWidgetTimeFontStyle,
                    onWidgetTimeTextColorSelect = viewModel::setWidgetTimeTextColorArgb,
                    onSetWidgetTimeTransparencyPct = viewModel::setWidgetTimeTransparencyPct,
                    onAdjustWidgetTempFontSize = viewModel::adjustWidgetTempFontSize,
                    onWidgetTempFontStyleSelect = viewModel::setWidgetTempFontStyle,
                    onWidgetTempTextColorSelect = viewModel::setWidgetTempTextColorArgb,
                    onAdjustWidgetDetailsFontSize = viewModel::adjustWidgetDetailsFontSize,
                    onSetWidgetDetailsTransparencyPct = viewModel::setWidgetDetailsTransparencyPct,
                    onWidgetDetailsBackingToneSelect = viewModel::setWidgetDetailsBackingTone,
                    onAdjustWidgetDataFontSize = viewModel::adjustWidgetDataFontSize,
                    onSetWidgetSliderTransparencyPct = viewModel::setWidgetSliderTransparencyPct,
                    onWidgetSliderBackingToneSelect = viewModel::setWidgetSliderBackingTone,
                    onResetGeneralUnitsSection = viewModel::resetGeneralUnitsSection,
                    onResetHorizonSceneSection = viewModel::resetHorizonSceneSection,
                    onResetFullScreenForecastThemeSection = viewModel::resetFullScreenForecastThemeSection,
                    onResetFullScreenTempSection = viewModel::resetFullScreenTempSection,
                    onResetFullScreenTimeSection = viewModel::resetFullScreenTimeSection,
                    onResetWidgetDetailsSection = viewModel::resetWidgetDetailsSection,
                    onResetWidgetSliderSection = viewModel::resetWidgetSliderSection,
                    onResetWidgetTempSection = viewModel::resetWidgetTempSection,
                    onResetWidgetTimeSection = viewModel::resetWidgetTimeSection,
                    onGatewaySave = viewModel::setGatewayBaseUrl,
                    onAutoSyncTick = viewModel::refreshIfStale
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.resetWidgetSliderToStart()
        viewModel.refreshIfStale()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetDeepLink(intent)
    }

    private fun handleWidgetDeepLink(intent: Intent?) {
        val locId = runCatching {
            intent?.getLongExtra(EXTRA_LOCATION_ID, -1L) ?: -1L
        }.getOrDefault(-1L)
        if (locId in 1L..1_000_000L) {
            viewModel.selectLocation(locId)
        }
    }
}
