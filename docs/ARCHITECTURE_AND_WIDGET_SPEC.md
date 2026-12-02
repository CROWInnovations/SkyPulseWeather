# SkyPulse Weather v2.1.1 — Architecture & Widget Touch Specification

This document defines the exact, verified architecture of **SkyPulse Weather `v2.1.1` (`versionCode = 27`)**, with special emphasis on the **Home-Screen Widget Two-Zone Touch & Toggleable Hourly / 10-Day Slider System** so future updates never regress upper-widget click access or popup-free horizontal swiping.

---

## 1. Non-Negotiable Home-Screen Widget Touch Architecture (`4×2`, `5×2`, `5×3`)

Expanded widgets (`4×2`, `5×2`, `5×3`) must simultaneously satisfy **both** user interactions on Samsung One UI (`HoneySpace`) and stock Android launchers (`Launcher3` / `Pixel Launcher`):

1. **Tapping anywhere on the upper section of the widget** (top clock/date, city/state, temperature, moon/sun sky area, H/L, feels-like, humidity, wind, UV) **MUST open `MainActivity`** so the user can view the full-screen forecast and open **Settings** (with the `↻` icon triggering `ACTION_REFRESH_WIDGET`).
2. **Swiping left/right with a finger on the bottom 10-day forecast slider** **MUST smoothly scroll the 10-day strip** without opening `MainActivity`, without opening a widget Settings/Reconfigure screen, and without triggering Samsung One UI's `QuickOptionPopup` context menu.

### 1.1 Exact Structural Layout (`WeatherGlanceWidget.kt`)

Inside `WidgetCardSurface`, expanded 10-day widgets are structured as an **unclickable** outer root `Box` -> `Column`, containing **two sibling zones**:

```text
Root Box (NO .clickable — background sky Image only)
 └── Outer Column (fillMaxSize, NO .clickable)
      ├── ZONE 1: Upper Weather Stage Column
      │    └── GlanceModifier.fillMaxWidth().defaultWeight().padding(horizontal = 10.dp)
      │        .clickable(actionStartActivity(launchIntent))   <-- REQUIRED! Opens MainActivity & Settings
      │         ├── Optional Top Clock & Date (AndroidRemoteViews)
      │         ├── City/State + Refresh ("↻" -> ACTION_REFRESH_WIDGET)
      │         └── Temperature, Moon/Sky Stage, H/L, Feels Like, Humidity, Wind, UV
      │
      └── ZONE 2: Bottom Hourly / 10-Day Forecast Slider Strip (Sibling BELOW Zone 1)
           └── Column (fillMaxWidth, NO .clickable!)
                ├── Single-Row Header: Sunrise/Sunset (Start) · [Hourly]  [10-Day] (Center, 8dp apart) · [Next 5 ›] (End)
                ├── Optional subtle divider + backing Box (hidden cleanly at 100% transparency)
                ├── AndroidRemoteViews(swipeTenDayStripRv)     <-- Isolated 1.0x ListView (Hourly or 10-Day)
                └── Centered bottom "⇄" indicator (equal vertical spacing above & below)
```

> [!CAUTION]
> **NEVER** add `.clickable(...)` to the outer `Box` or outer `Column` (doing so intercepts touches over the 10-day slider and launches `MainActivity`), and **NEVER** remove `.clickable(actionStartActivity(launchIntent))` from **Zone 1** (doing so locks users out of tapping the upper widget to open the full-screen app and Settings).

---

### 1.2 Exact Samsung One UI 7 (`HoneySpace`) Touch-Slop Physics & Why `SWIPE_LIST_SCALE = 1.0f` Is Mandatory

On high-density Samsung One UI 7 devices (e.g., `450 dpi`, `120Hz` / `8ms` touch cadence), `com.sec.android.app.launcher` (`HoneySpace`) enforces **two different touch-slop thresholds** simultaneously when a finger touches an `AppWidgetHostView`:

1. **`HoneySpace.LongPressTouchController` (`QuickOptionPopup` / Widget Settings Menu)**:
   - Starts a `387ms` long-press coroutine on `ACTION_DOWN`.
   - Cancels that timer inside `HomeView.onInterceptTouchEvent(ACTION_MOVE)` **only when** horizontal/vertical movement reaches standard `ViewConfiguration.scaledTouchSlop` (**`23px`** at `450 dpi`), or on `ACTION_UP` if interception was not disallowed.
2. **`HoneySpace.WorkspaceFastRecyclerView` (Home-Screen Page Flipping)**:
   - Sets **`useLongTouchSlop = true`** (`1.5 × scaledTouchSlop` = **`34.5px` / `35px`**) whenever the touch originates inside an `AppWidgetHostView`.

#### Why ANY `< 1.0x` Downscaling (`0.025x`, `0.25x`, `0.5x`) Fails on One UI 7:
- Scaling `<ListView>` by `< 1.0f` divides its effective screen-space touch slop (`23px × scale` -> `0.6px`, `5.7px`, or `11.5px`).
- As soon as the user's finger moves `6px–12px` (`< 23px`), `<ListView>` detects scroll and calls `parent.requestDisallowInterceptTouchEvent(true)`, setting `FLAG_DISALLOW_INTERCEPT` on `HomeView`.
- Once `FLAG_DISALLOW_INTERCEPT` is set, Android `ViewGroup.dispatchTouchEvent` **completely skips** `HomeView.onInterceptTouchEvent` for all subsequent `ACTION_MOVE` and `ACTION_UP` events!
- Because `HomeView.onInterceptTouchEvent` never sees `diffX >= 23px` or `ACTION_UP`, `LongPressTouchController`'s `387ms` coroutine timer **never cancels**, popping up the One UI widget settings menu right after the slider scrolls!

#### Why True `1.0x` (`SWIPE_LIST_SCALE = 1.0f`) Works Every Time:
- With `SWIPE_LIST_SCALE = 1.0f` (no `scaleX` / `scaleY` in `widget_ten_day_strip.xml`), `<ListView>`'s touch slop is the native **`23px`**.
- During a finger drag across the 10-day slider:
  - For `0px .. 22px`: `FLAG_DISALLOW_INTERCEPT` is `false`, so `HomeView.onInterceptTouchEvent` receives every `ACTION_MOVE`.
  - At **`23px`**: `LongPressTouchController` sees `diffX >= 23px` and **immediately cancels** the `QuickOptionPopup` / widget settings timer, AND `<ListView>` hits its `23px` touch slop and calls `requestDisallowInterceptTouchEvent(true)` **inside the `[23px, 35px)` window**—before `WorkspaceFastRecyclerView` reaches `35px` (`useLongTouchSlop`) to flip home-screen pages!

---

### 1.3 Required 4-Part Slider Isolation Checklist

All four components below must remain intact together:

1. **No Widget Reconfigure Activity (`AndroidManifest.xml` & `res/xml/weather_widget_*_info.xml`)**:
   - Do **not** register `WidgetConfigActivity` / `android.appwidget.action.APPWIDGET_CONFIGURE` in `AndroidManifest.xml`.
   - Do **not** set `android:configure` or `android:widgetFeatures="reconfigurable"` in any `res/xml/weather_widget_*_info.xml` provider file.
2. **True `1.0x` Unscaled Rotated `<ListView>` (`res/layout/widget_ten_day_strip.xml` & `WeatherGlanceWidget.kt`)**:
   - `SWIPE_LIST_SCALE = 1.0f` in `WeatherGlanceWidget.kt`.
   - `<ListView android:id="@+id/widget_ten_day_list">` uses `android:rotation="270"` with **no `android:scaleX` or `android:scaleY` attributes**, `android:longClickable="false"`, `android:overScrollMode="never"`, and `android:scrollbars="none"`.
   - `RemoteViews.setViewLayoutWidth` / `setViewLayoutHeight` size the pre-rotation `<ListView>` directly to `heightDp` × `widthDp` (`1:1` dp).
3. **Dedicated No-Op `PendingIntentTemplate` Receiver (`NoopSliderBroadcastReceiver`)**:
   - Registered in `AndroidManifest.xml` as `<receiver android:name=".widget.NoopSliderBroadcastReceiver" android:exported="false">` handling `com.crowinnovations.skypulseweather.ACTION_NOOP_SLIDER_TAP`.
   - Bound to the `<ListView>` via `rootRv.setPendingIntentTemplate(R.id.widget_ten_day_list, noopTemplatePi)` (`FLAG_UPDATE_CURRENT or FLAG_MUTABLE`).
4. **Per-Item `FillInIntent` (`res/layout/widget_ten_day_item.xml` & `WeatherGlanceWidget.kt`)**:
   - `day_item_root` has `android:rotation="90"`, `android:clickable="true"`, `android:longClickable="false"`.
   - Each item binds `setOnClickFillInIntent(R.id.day_item_root, fillIn)` with `EXTRA_NOOP_DAY_INDEX` so accidental taps on individual day columns are absorbed silently by `NoopSliderBroadcastReceiver` without bubbling up or launching Settings.

---

## 2. True `1:1` Typography & Responsive Layout Invariants

1. **Direct `1:1` `sp` Font Mapping (`WeatherGlanceWidget.kt` & `WeatherScreen.kt`)**:
   - User-selected font sizes (`0.5sp` increments) map directly to physical `sp` (`prefs.widgetDetailsFontSizeSp` -> `detailsSp`; `prefs.widgetDataFontSizeSp` -> `hiLoSp`, `(sliderSp - 0.5f)` date label, & `(sliderSp - 1.0f)` bottom `⇄` arrows).
   - Layout allocation reference constants (`WIDGET_SLIDER_LAYOUT_REF_SP = 12.0f`, `WIDGET_DETAILS_LAYOUT_REF_SP = 13.0f`, `WIDGET_TEMP_MINI_REF_SP = 46.0f`) remain strictly decoupled from `UserPreferencesRepository` default values so changing default preferences never shifts physical font rendering.
2. **Single-Line Non-Wrapping Headers & Safe Range Clamping**:
   - Every header, status row, settings group header, and radar pill enforces `maxLines = 1`, `softWrap = false`, and `TextOverflow.Ellipsis` with constrained `Modifier.weight(1f)` flex groups.
   - Dynamic layout ranges always guard `maxVal >= minVal` (`safeClamp(minVal, maxVal)`) so narrow widgets or landscape viewports never throw `IllegalArgumentException`.

---

## 3. Live 36-Hour Radar, Moving Clouds & Severe Weather Pipeline

- **Entry Point**: Top header bar Radar icon in `ui/WeatherScreen.kt` opens `ui/components/WeatherRadarMapScreen.kt` centered on the active location (`City, State` or `ZIP`).
- **Base Maps (`RadarTileLoader`)**: Non-cancelling `SupervisorJob + Dispatchers.IO` tile loader with memory `LruCache` + disk cache serving keyless ArcGIS `World_Imagery` + single-zoom (`fallbackParentLookup = false`) `World_Boundaries_and_Places` labels for **Satellite** mode and `World_Street_Map` for **Street Map** mode.
- **Weather Layers (`data/remote/RadarMapRepository.kt` & `domain/RadarMapModels.kt`)**:
  - `-2h` through `LIVE NOW` out to **`+36h Fcst`** timeline combining volumetric GOES IR clouds (past/live) + continuous `5×5` (`forecast_days=3`) Hermite-interpolated hourly forecast cloud-deck & precipitation fields across both **Satellite** and **Street Map** (`lightBaseMap` contrast-tuned), quality-controlled NOAA MRMS (`q2-hsr`) / NEXRAD / HRRR (`hrrr::REFD-F0060-0` .. `hrrr::REFD-F2160-0`) contoured precipitation & winter-precip radar (with `< 12 dBZ` clear-air clutter stripping and despeckling), live NOAA/NWS alert polygons, NOAA NHC tropical cyclones, and 36-hour Open-Meteo regional rain/snow accumulation badges.

---

## 4. Unified Photographic Solar Arc, 3D Sunrise/Sunset Horizon Scenes & Balanced 10-Day Widget Header (`v2.0.9`)

- **Resolver (`domain/CelestialTime.kt`) & Renderers (`ui/components/SolarSkyRenderer.kt`, `ui/components/HorizonSceneRenderer.kt`)**:
  - Combines Open-Meteo localized `daily.sunrise` & `daily.sunset` timestamps with NOAA Astronomical Solar Position equations (`90.833°` zenith) in each location's own IANA timezone (`ZoneId.of(timezoneId)`).
  - Extracts a seamless inverse-`SCREEN` photographic sun sprite directly from `R.drawable.sky_sunny_clear_3d` so both Full Screen (`SkyBackdrop`) and Home-Screen Widgets (`WidgetBitmapRenderer`) render the exact same photographic white-hot core, golden-peach aureole, and diagonal sunbeams.
  - Computes continuous `dayProgress` (`0.0` Sunrise -> `0.5` Solar Noon -> `1.0` Sunset), `solarElevation`, and `horizonVisibility` (`computeSunriseSunsetHorizonVisibility`: `1.0f` during dawn/dusk `solarElevation <= 0.38f`, smoothstep fade `0.38f..0.54f` to `0.0f` at midday and `0.0f` at night).
  - Shared **`SUNRISE & SUNSET HORIZON`** setting (`HorizonScene`: `Off`, `Mountain` Default, `Beach`, `Prairie`, `Statue of Liberty`) renders alpha-extracted 3D landscapes in front of the rising/setting Sun across both Full Screen and Home-Screen Widgets—including a slow, gentle rhythmic ocean wave & wet-sand swash cycle passing behind the foreground wooden & striped beach chair on `Beach`, rolling golden hills on `Prairie`, and Lady Liberty off to the right with the Sun setting/rising beyond the New York City skyline on `Statue of Liberty`.
  - Dynamically evaluates `isDay`, evening/night `LunarPhaseCalculator` true selenocentric elongation, and upcoming `Sunrise: <time>` / `Sunset: <time>` (showing today's `Sunset: <time>` after actual sunrise and the next `Sunrise: <time>` after actual sunset), paired with 15-minute daytime arc & sunrise/sunset `AlarmManager.setWindow` widget transitions.
- **Expanded Widget 10-Day Header & Equalized `"⇄"` Footer (`WeatherGlanceWidget.kt`, `WidgetBitmapRenderer.kt`)**:
  - Header row aligns `Sunrise: <time>` / `Sunset: <time>` on the left, centers `"10-Day Forecast"`, and keeps `"Next 5 ›"` / `"‹ First 5"` on the right (`autoFitBalancedTenDayHeaderSp`).
  - Bottom `"⇄"` swipe indicator (`renderSwipeArrowsBitmap`, `8sp` at `9sp` slider default) sits centered below the 10-day `<ListView>` with equalized vertical gap above `"⇄"` (to Hi/Lo digit ink) and below `"⇄"` (to bottom edge of widget).

---

## 5. Multi-Altitude Cloud Opacity, Direct-vs-Diffuse Sky Reconciliation & 3D Cloud Rendering (`v2.0.9`)

- **Reconciler (`domain/SkyConditionReconciler.kt`) & Repository (`data/repository/WeatherRepository.kt`)**:
  - Concurrently fetches official U.S. **NOAA / National Weather Service (`api.weather.gov`)** 2.5 km NDFD gridded `forecastHourly` and `forecast` periods (with strict `https://api.weather.gov/gridpoints/...` SSRF host validation and per-cell endpoint caching) alongside Open-Meteo `cloud_cover`, `cloud_cover_low`, `cloud_cover_mid`, `cloud_cover_high`, `direct_radiation`, `shortwave_radiation`, and `diffuse_radiation`.
  - Computes random-overlap opaque cloud fraction `computeOpaqueLowMidCloudPct(cloudCoverLow, cloudCoverMid)` and `computeDirectBeamRatio(direct, shortwave, diffuse)` so optically thick mid-level altostratus or low stratus (`direct / shortwave < 0.18`) stay true `Cloudy` / `Overcast` (`WMO 3`) and are never falsely downgraded to `Sunny` by diffuse grey-sky shortwave light, while genuine sunbeams breaking through substantial low/mid cumulus (`direct >= 65–95+ W/m²` & `ratio >= 0.24–0.30`) resolve accurately to **Cloudy-Yet-Sunny** (`WMO 2`, `50%–78%` cloud cover).
  - Preserves underlying 3D cumulus (`sky_partly_sunny_3d`) and daylight-lifted overcast (`sky_cloudy_3d`) photography via calibrated `backdropOpacity` + opaque-core 3D cloud banks (`LunarBitmapRenderer` `opacityBoost` + vertical self-shadowing) across both Full Screen and Home-Screen Widgets.

---

## 6. `0%–100%` Piecewise Transparency Sliders & Per-Section Reset Defaults (`v2.0.8`)

- **Defaults & Migration (`data/local/UserPreferencesRepository.kt`)**:
  - Verified default slider positions: `Full Screen Forecast = 45%` (`11sp`), `Widget Details Below Temp = 85%` (`11sp`), `Widget 10-Day Forecast Slider = 86%` (`9sp`), `Widget Top Time & Date = 80%` (`16sp` Serif `#18FF18` `Left of Time`), `Widget Temp = 60sp` Default `#6AFF25`, `Full Screen Temp = 46sp` Serif `#FFFFFF`, `Full Screen Time = Off`.
  - Legacy `*_delta_pct` DataStore keys migrate seamlessly in `preferencesFlow` to those exact percentages.
- **Piecewise-Linear Alpha & Zero-Outline `100%` Rendering (`ForecastCards.kt`, `WeatherGlanceWidget.kt`, `WidgetBitmapRenderer.kt`)**:
  - `0%` renders `1.0f` (`255`) solid dark or light shading per the section's Backing Tone / Theme.
  - Default percentage renders the exact calibrated glassmorphic alpha (`0.55f`, `0.145f`, `0.14f`, `33/17` day or `37/20` night).
  - `100%` renders `0.0f` (`0`) shading **and** fades `cardBorder`, inner hourly pills, 10-day dividers, and slider header pill shading to `0.0f` so zero box outline is visible.
- **Settings UX (`ui/components/DialogsAndSheets.kt`)**:
  - Each transparency row provides a smooth `0%–100%` Material3 `Slider` with live percentage readout and a dedicated far-right slider reset button, and all 8 customizable `SettingsGroupCard` headers include a compact `↻ Reset` pill to restore section defaults in a single tap.

---

## 7. Multi-Provider Forecast Failover & 24/7 15-Minute Sync (`v2.1.1`)

- **3-Tier Forecast Resilience (`WeatherRepository.kt` & `FallbackForecastMapper.kt`)**:
  - Primary forecast requests target Open-Meteo (`api.open-meteo.com/v1/forecast`) with automatic retry on transient failures.
  - When Open-Meteo returns `5xx` / `429` or times out, `FallbackForecastMapper` seamlessly synthesizes a full 36-hour hourly + 10-day forecast from **MET Norway (`api.met.no` global ECMWF)** + **NOAA/NWS (`api.weather.gov` U.S. 2.5 km NDFD)** (with pure-NWS fallback if MET Norway is also unreachable), computing local astronomical `sunrise`/`sunset` via `CelestialTimeResolver`.
- **Unified Full-Screen & Widget Sync Cadence (`WeatherViewModel.kt`, `WeatherSyncWorker.kt`, `WeatherGlanceReceiver.kt`, `WeatherGlanceWidget.kt`)**:
  - `WeatherViewModel` clears `offlineMessage` automatically whenever Room emits a newer `fetchedAtMillis` (including refreshes triggered from home-screen widgets or background workers) and runs `refreshIfStale()` on `MainActivity.onResume()` and foreground 15-minute intervals.
  - `WeatherSyncWorker.schedulePeriodicSync` uses `ExistingPeriodicWorkPolicy.KEEP`, `WeatherGlanceReceiver.onUpdate()` refreshes stale locations directly inside `goAsync()`, and `scheduleNextSolarTransitionAlarm` enforces a `<= 15m` cap both day and night.
