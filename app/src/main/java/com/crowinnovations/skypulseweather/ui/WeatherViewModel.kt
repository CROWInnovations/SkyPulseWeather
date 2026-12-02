package com.crowinnovations.skypulseweather.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.crowinnovations.skypulseweather.data.local.AppPreferences
import com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository
import com.crowinnovations.skypulseweather.data.remote.RadarMapRepository
import com.crowinnovations.skypulseweather.data.repository.SyncResult
import com.crowinnovations.skypulseweather.data.repository.WeatherRepository
import com.crowinnovations.skypulseweather.domain.DateDisplayPosition
import com.crowinnovations.skypulseweather.domain.DisplayFontStyle
import com.crowinnovations.skypulseweather.domain.DisplayTextColor
import com.crowinnovations.skypulseweather.domain.HorizonScene
import com.crowinnovations.skypulseweather.domain.InputSecurityValidator
import com.crowinnovations.skypulseweather.domain.LocationSearchCandidate
import com.crowinnovations.skypulseweather.domain.SavedLocation
import com.crowinnovations.skypulseweather.domain.TempUnit
import com.crowinnovations.skypulseweather.domain.ThemeMode
import com.crowinnovations.skypulseweather.domain.WeatherSnapshot
import com.crowinnovations.skypulseweather.domain.WindUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TransientUiState(
    val isRefreshing: Boolean = false,
    val offlineMessage: String? = null,
    val lastOfflineFailureAtMillis: Long = 0L,
    val showLocationsSheet: Boolean = false,
    val showRadarMap: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<LocationSearchCandidate> = emptyList(),
    val isSearching: Boolean = false,
    val isLocatingGps: Boolean = false,
    val searchError: String? = null
)

data class WeatherUiState(
    val locations: List<SavedLocation> = emptyList(),
    val weatherByLocation: Map<Long, WeatherSnapshot> = emptyMap(),
    val preferences: AppPreferences = AppPreferences(),
    val activeLocationId: Long = -1L,
    val isRefreshing: Boolean = false,
    val offlineMessage: String? = null,
    val showLocationsSheet: Boolean = false,
    val showRadarMap: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<LocationSearchCandidate> = emptyList(),
    val isSearching: Boolean = false,
    val isLocatingGps: Boolean = false,
    val searchError: String? = null
) {
    val activeLocation: SavedLocation?
        get() = locations.firstOrNull { it.id == activeLocationId } ?: locations.firstOrNull()

    val activeSnapshot: WeatherSnapshot?
        get() = activeLocation?.let { weatherByLocation[it.id] }
}

@HiltViewModel
class WeatherViewModel @Inject constructor(
    private val repository: WeatherRepository,
    private val prefsRepository: UserPreferencesRepository,
    val radarMapRepository: RadarMapRepository
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientUiState())
    private var debounceSearchJob: Job? = null
    private var widgetNotifyDebounceJob: Job? = null

    private fun notifyWidgetsDebounced(delayMs: Long = 80L) {
        widgetNotifyDebounceJob?.cancel()
        widgetNotifyDebounceJob = viewModelScope.launch {
            delay(delayMs)
            repository.notifyWidgetsChanged()
        }
    }

    val uiState: StateFlow<WeatherUiState> = combine(
        repository.locationsFlow,
        repository.weatherMapFlow,
        prefsRepository.preferencesFlow,
        transientState
    ) { locations, weatherMap, prefs, transient ->
        val resolvedActiveId = locations.firstOrNull { it.id == prefs.activeLocationId }?.id
            ?: locations.firstOrNull()?.id
            ?: -1L
        val activeSnap = weatherMap[resolvedActiveId]
        val effectiveOfflineMessage = if (
            activeSnap != null &&
            transient.lastOfflineFailureAtMillis > 0L &&
            activeSnap.fetchedAtMillis > transient.lastOfflineFailureAtMillis
        ) {
            null
        } else {
            transient.offlineMessage
        }

        WeatherUiState(
            locations = locations,
            weatherByLocation = weatherMap,
            preferences = prefs,
            activeLocationId = resolvedActiveId,
            isRefreshing = transient.isRefreshing,
            offlineMessage = effectiveOfflineMessage,
            showLocationsSheet = transient.showLocationsSheet,
            showRadarMap = transient.showRadarMap,
            showSettingsDialog = transient.showSettingsDialog,
            searchQuery = transient.searchQuery,
            searchResults = transient.searchResults,
            isSearching = transient.isSearching,
            isLocatingGps = transient.isLocatingGps,
            searchError = transient.searchError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WeatherUiState(isRefreshing = true)
    )

    init {
        viewModelScope.launch {
            repository.ensureInitialSeedIfNeeded()
            refreshWeather(force = false, updateGps = true)
        }
    }

    private var refreshJob: Job? = null

    fun refreshWeather(force: Boolean = true, updateGps: Boolean = true) {
        if (refreshJob?.isActive == true && !force) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            transientState.update { it.copy(isRefreshing = true) }
            val result = repository.refreshAllLocations(
                force = force,
                updateGpsIfPermitted = updateGps
            )
            val failureNow = System.currentTimeMillis()
            transientState.update {
                when (result) {
                    is SyncResult.OfflineFallback -> it.copy(
                        isRefreshing = false,
                        offlineMessage = "Offline · Showing cached forecast",
                        lastOfflineFailureAtMillis = failureNow
                    )
                    else -> it.copy(
                        isRefreshing = false,
                        offlineMessage = null,
                        lastOfflineFailureAtMillis = 0L
                    )
                }
            }
        }
    }

    fun refreshIfStale() {
        if (transientState.value.isRefreshing || refreshJob?.isActive == true) return
        val currentState = uiState.value
        val activeSnap = currentState.activeSnapshot
        val now = System.currentTimeMillis()
        val isStale = activeSnap == null ||
            (now - activeSnap.fetchedAtMillis) >= WeatherRepository.CURRENT_CADENCE_MS
        if (isStale || currentState.offlineMessage != null) {
            refreshWeather(force = currentState.offlineMessage != null, updateGps = false)
        }
    }

    fun selectLocation(locationId: Long) {
        if (locationId <= 0L) return
        transientState.update { it.copy(showLocationsSheet = false) }
        repository.selectActiveLocation(locationId)
    }

    fun openLocationsSheet() {
        transientState.update {
            it.copy(showLocationsSheet = true, searchError = null)
        }
    }

    fun closeLocationsSheet() {
        transientState.update {
            it.copy(
                showLocationsSheet = false,
                searchError = null
            )
        }
    }

    fun openSettingsDialog() {
        transientState.update { it.copy(showSettingsDialog = true) }
    }

    fun closeSettingsDialog() {
        transientState.update { it.copy(showSettingsDialog = false) }
    }

    fun openRadarMap() {
        transientState.update { it.copy(showRadarMap = true) }
    }

    fun closeRadarMap() {
        transientState.update { it.copy(showRadarMap = false) }
    }

    fun onSearchQueryChange(newQuery: String) {
        val sanitized = InputSecurityValidator.sanitizeSearchInput(newQuery)
        transientState.update { it.copy(searchQuery = sanitized, searchError = null) }
        debounceSearchJob?.cancel()
        val trimmed = sanitized.trim()
        if (trimmed.length < 2) {
            transientState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        debounceSearchJob = viewModelScope.launch {
            delay(350L)
            executeSearch()
        }
    }

    fun executeSearch() {
        val raw = transientState.value.searchQuery.trim()
        if (raw.isBlank()) return
        val validated = InputSecurityValidator.validateLocationSearchQuery(raw)
        if (validated == null) {
            transientState.update {
                it.copy(
                    isSearching = false,
                    searchResults = emptyList(),
                    searchError = "Enter at least 2 valid letters or digits (e.g. 20001 or Washington)."
                )
            }
            return
        }
        debounceSearchJob?.cancel()
        viewModelScope.launch {
            transientState.update { it.copy(isSearching = true, searchError = null) }
            val result = repository.searchLocations(validated)
            result.fold(
                onSuccess = { list ->
                    transientState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = list,
                            searchError = if (list.isEmpty()) {
                                "No matching ZIP code or city found for \"$validated\"."
                            } else null
                        )
                    }
                },
                onFailure = { err ->
                    val msg = if (err is IllegalArgumentException) {
                        err.message ?: "Invalid search input."
                    } else {
                        "Search unavailable offline (check network connection)."
                    }
                    transientState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchError = msg
                        )
                    }
                }
            )
        }
    }

    fun addCandidateLocation(candidate: LocationSearchCandidate) {
        viewModelScope.launch {
            transientState.update { it.copy(isRefreshing = true, searchError = null) }
            repository.addManualLocation(candidate)
            transientState.update {
                it.copy(
                    isRefreshing = false,
                    showLocationsSheet = false,
                    searchQuery = "",
                    searchResults = emptyList()
                )
            }
        }
    }

    fun enableOrRefreshGpsLocation() {
        viewModelScope.launch {
            transientState.update { it.copy(isLocatingGps = true, searchError = null) }
            val res = repository.upsertAndRefreshGpsLocation()
            res.fold(
                onSuccess = {
                    transientState.update {
                        it.copy(
                            isLocatingGps = false,
                            showLocationsSheet = false,
                            offlineMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isLocatingGps = false,
                            searchError = err.message ?: "Unable to determine GPS location."
                        )
                    }
                }
            )
        }
    }

    fun onLocationPermissionDenied() {
        transientState.update {
            it.copy(
                isLocatingGps = false,
                searchError = "Location permission denied. Enter a 5-digit ZIP code or city name instead."
            )
        }
    }

    fun deleteLocation(locationId: Long) {
        viewModelScope.launch {
            repository.deleteLocation(locationId)
        }
    }

    fun setTempUnit(unit: TempUnit) {
        viewModelScope.launch {
            prefsRepository.setTempUnit(unit)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWindUnit(unit: WindUnit) {
        viewModelScope.launch {
            prefsRepository.setWindUnit(unit)
            repository.notifyWidgetsChanged()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            prefsRepository.setThemeMode(mode)
        }
    }

    fun setHorizonScene(scene: HorizonScene) {
        viewModelScope.launch {
            prefsRepository.setHorizonScene(scene)
            repository.notifyWidgetsChanged()
        }
    }

    fun resetHorizonSceneSection() {
        viewModelScope.launch {
            prefsRepository.resetHorizonSceneSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun resetWidgetSliderToStart() {
        viewModelScope.launch {
            repository.notifyWidgetsChanged()
        }
    }

    // Full Screen Display handlers
    fun setFullScreenShowTimeDisplay(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setFullScreenShowTimeDisplay(enabled)
        }
    }

    fun setFullScreenDateDisplayPosition(position: DateDisplayPosition) {
        viewModelScope.launch {
            prefsRepository.setFullScreenDateDisplayPosition(position)
        }
    }

    fun adjustFullScreenTimeFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustFullScreenTimeFontSize(deltaSp)
        }
    }

    fun setFullScreenTimeFontStyle(style: DisplayFontStyle) {
        viewModelScope.launch {
            prefsRepository.setFullScreenTimeFontStyle(style)
        }
    }

    fun setFullScreenTimeTextColorArgb(argb: Int) {
        viewModelScope.launch {
            prefsRepository.setFullScreenTimeTextColorArgb(argb)
        }
    }

    fun adjustFullScreenTempFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustFullScreenTempFontSize(deltaSp)
        }
    }

    fun setFullScreenTempFontStyle(style: DisplayFontStyle) {
        viewModelScope.launch {
            prefsRepository.setFullScreenTempFontStyle(style)
        }
    }

    fun setFullScreenTempTextColorArgb(argb: Int) {
        viewModelScope.launch {
            prefsRepository.setFullScreenTempTextColorArgb(argb)
        }
    }

    fun setForecastTransparencyPct(pct: Int) {
        viewModelScope.launch {
            prefsRepository.setForecastTransparencyPct(pct)
        }
    }

    fun setForecastBackingTone(tone: com.crowinnovations.skypulseweather.domain.BackingTone) {
        viewModelScope.launch {
            prefsRepository.setForecastBackingTone(tone)
        }
    }

    fun adjustForecastFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustForecastFontSize(deltaSp)
        }
    }

    // Widget Display handlers
    fun setWidgetShowTimeDisplay(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setWidgetShowTimeDisplay(enabled)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetDateDisplayPosition(position: DateDisplayPosition) {
        viewModelScope.launch {
            prefsRepository.setWidgetDateDisplayPosition(position)
            repository.notifyWidgetsChanged()
        }
    }

    fun adjustWidgetTimeFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustWidgetTimeFontSize(deltaSp)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetTimeFontStyle(style: DisplayFontStyle) {
        viewModelScope.launch {
            prefsRepository.setWidgetTimeFontStyle(style)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetTimeTextColorArgb(argb: Int) {
        viewModelScope.launch {
            prefsRepository.setWidgetTimeTextColorArgb(argb)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetTimeTransparencyPct(pct: Int) {
        viewModelScope.launch {
            prefsRepository.setWidgetTimeTransparencyPct(pct)
            notifyWidgetsDebounced()
        }
    }

    fun adjustWidgetTempFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustWidgetTempFontSize(deltaSp)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetTempFontStyle(style: DisplayFontStyle) {
        viewModelScope.launch {
            prefsRepository.setWidgetTempFontStyle(style)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetTempTextColorArgb(argb: Int) {
        viewModelScope.launch {
            prefsRepository.setWidgetTempTextColorArgb(argb)
            repository.notifyWidgetsChanged()
        }
    }

    fun adjustWidgetDetailsFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustWidgetDetailsFontSize(deltaSp)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetDetailsTransparencyPct(pct: Int) {
        viewModelScope.launch {
            prefsRepository.setWidgetDetailsTransparencyPct(pct)
            notifyWidgetsDebounced()
        }
    }

    fun setWidgetDetailsBackingTone(tone: com.crowinnovations.skypulseweather.domain.BackingTone) {
        viewModelScope.launch {
            prefsRepository.setWidgetDetailsBackingTone(tone)
            repository.notifyWidgetsChanged()
        }
    }

    fun adjustWidgetDataFontSize(deltaSp: Float) {
        viewModelScope.launch {
            prefsRepository.adjustWidgetDataFontSize(deltaSp)
            repository.notifyWidgetsChanged()
        }
    }

    fun setWidgetSliderTransparencyPct(pct: Int) {
        viewModelScope.launch {
            prefsRepository.setWidgetSliderTransparencyPct(pct)
            notifyWidgetsDebounced()
        }
    }

    fun setWidgetSliderBackingTone(tone: com.crowinnovations.skypulseweather.domain.BackingTone) {
        viewModelScope.launch {
            prefsRepository.setWidgetSliderBackingTone(tone)
            repository.notifyWidgetsChanged()
        }
    }

    // Per-Section Reset-to-Default handlers
    fun resetGeneralUnitsSection() {
        viewModelScope.launch {
            prefsRepository.resetGeneralUnitsSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun resetFullScreenForecastThemeSection() {
        viewModelScope.launch {
            prefsRepository.resetFullScreenForecastThemeSection()
        }
    }

    fun resetFullScreenTempSection() {
        viewModelScope.launch {
            prefsRepository.resetFullScreenTempSection()
        }
    }

    fun resetFullScreenTimeSection() {
        viewModelScope.launch {
            prefsRepository.resetFullScreenTimeSection()
        }
    }

    fun resetWidgetDetailsSection() {
        widgetNotifyDebounceJob?.cancel()
        viewModelScope.launch {
            prefsRepository.resetWidgetDetailsSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun resetWidgetSliderSection() {
        widgetNotifyDebounceJob?.cancel()
        viewModelScope.launch {
            prefsRepository.resetWidgetSliderSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun resetWidgetTempSection() {
        viewModelScope.launch {
            prefsRepository.resetWidgetTempSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun resetWidgetTimeSection() {
        widgetNotifyDebounceJob?.cancel()
        viewModelScope.launch {
            prefsRepository.resetWidgetTimeSection()
            repository.notifyWidgetsChanged()
        }
    }

    fun setGatewayBaseUrl(url: String) {
        viewModelScope.launch {
            prefsRepository.setGatewayBaseUrl(url)
            refreshWeather(force = true, updateGps = false)
        }
    }
}
