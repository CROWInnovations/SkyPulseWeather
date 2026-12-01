<p align="center">
  <img src="./docs/images/hero_banner.jpg" alt="SkyPulse Weather App Banner" width="100%" />
</p>

<h1 align="center">SkyPulse Weather App</h1>

<p align="center">
  <em>"No Ads. No Data Collection. No Paywalls."</em>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-38BDF8?logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Version-2.1.0-3B82F6" alt="Version 2.1.0" />
  <a href="https://github.com/CROWInnovations/SkyPulseWeather/releases/latest/download/SkyPulseWeather-v2.1.0.apk"><img src="https://img.shields.io/badge/Download-Android%20APK%20(v2.1.0)-10B981?logo=android&logoColor=white" alt="Download Android APK v2.1.0" /></a>
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-22C55E" alt="Apache 2.0 License" /></a>
  <a href="https://crowinnovations.com/apps/"><img src="https://img.shields.io/badge/Built%20By-CROW%20Innovations-F59E0B" alt="CROW Innovations" /></a>
</p>

---

**SkyPulse Weather App** is a fast, clean, privacy-first Android weather app and home-screen widget suite built for people who want accurate 10-day forecasts, live animated 36-hour radar & cloud movement maps, rich 3D sky visuals, and flexible widget sizes—without pop-up ads, data collection, or paywalls.

### Direct Android Installation (APK)

- **Latest Signed Release APK (`v2.1.0`)**: [**Download `SkyPulseWeather-v2.1.0.apk`**](https://github.com/CROWInnovations/SkyPulseWeather/releases/latest/download/SkyPulseWeather-v2.1.0.apk) *(or view [GitHub Releases](https://github.com/CROWInnovations/SkyPulseWeather/releases/latest))*
- Signed with the production release key (`com.crowinnovations.skypulseweather`, `Android 8.0+ / API 26–36`), allowing clean manual installation and seamless in-place updates alongside future releases.

---

## Screenshots (Washington, DC)

| Hourly & 10-Day Swipeable Home Widget | Full-Screen Forecast | Live 36h Radar & Moving Clouds Map |
| :---: | :---: | :---: |
| <img src="./docs/images/washington_dc_widget.png" alt="Washington DC Hourly and 10-Day Swipeable Home Screen Widget" width="255" /> | <img src="./docs/images/washington_dc_fullscreen.png" alt="Washington DC Full Screen Forecast" width="255" /> | <img src="./docs/images/washington_dc_radar.png" alt="Washington DC Live Animated 36h Radar and Cloud Map" width="255" /> |

| `v2.1.0` Full-Screen & Horizon Settings | `v2.1.0` Widget Display Settings | Widescreen / Landscape View |
| :---: | :---: | :---: |
| <img src="./docs/images/washington_dc_settings.png" alt="SkyPulse Weather v2.1.0 Full Screen and Horizon Settings" width="245" /> | <img src="./docs/images/washington_dc_widget_settings.png" alt="SkyPulse Weather v2.1.0 Widget Display Settings" width="245" /> | <img src="./docs/images/washington_dc_landscape.png" alt="Washington DC Landscape Forecast" width="380" /> |

---

## What It Does

- **Interactive Pinch-Zoom Live Radar, 36-Hour Moving Clouds & Severe Storm Map**: Open the top-bar **Radar** button from any saved `City, State` or `ZIP` to view volumetric geostationary & forecast cloud motion + color-coded precipitation type & storm severity (`❄️ Snow`, `Mix/Ice`, `🌧️ Rain`, `Heavy`, `🌪️ Severe`) animated from the past 2 hours (`LIVE NOW`) all the way out to **`+36h Fcst`**. Pinch-zoom smoothly from neighborhood square miles (`~XX sq mi · Local`) out to `Multi-State` and `Continental` views, toggle **Satellite** ↔ **Street Map**, and inspect live **NOAA/NWS** tornado/flood/winter watch & warning polygons (with threat tiers and wind gusts), **NOAA NHC** hurricanes/tropical storms (category, wind speed, forecast cones, and expected rain), and regional expected snow & rain accumulation in inches.
- **Swipeable Hourly & 10-Day Home Widget + Full-Screen Forecast**: Toggle directly on the home-screen widget header between highlighted **`Hourly`** (`Now` through 24 live hours with 3D Moon glyphs at night) and **`10-Day`** (`M/d EEE` date labels with high/low and rain `%` callouts) forecast strips alongside `Sunrise`/`Sunset` telemetry, `Next 5 ›` / `‹ First 5` paging, a centered bottom `⇄` swipe indicator, and smooth horizontal finger swiping directly on the widget without triggering widget settings or launcher popups.
- **6 Dedicated Widget Size Options (`5×3`, `5×2`, `4×2`, `2×2`, `2×1`, `1×1`)**: Choose the expanded 10-day forecast card (`5×3`), widescreen 10-day forecast card (`5×2`), classic 10-day forecast card (`4×2`), square weather card (`2×2`), compact horizontal strip (`2×1`), or mini temperature tile (`1×1`)—each tailored cleanly to its allotted space and freely resizable.
- **Separated Full-Screen & Widget Display Styling (`0.5sp` Precision, `0%–100%` Transparency Sliders & 1-Tap Section Resets)**: Independently configure **Full Screen Display** vs. **Widget Display** sections with true `1:1` `sp` sizing in `0.5sp` (`−` / `+`) increments across Temperature (`20sp`–`74sp`), Top Centered Clock & Date (`10sp`–`74sp`, with its own `0%`–`100%` top-bar transparency slider on the widget), Full-Screen Hourly & 10-Day Forecast (`7sp`–`22sp`), **Widget Details Below Temp** (`7sp`–`18sp`), and **Widget 10-Day Forecast Slider** (`7sp`–`17sp`). Smooth **`0%–100%` Transparency Sliders** (`0%` solid dark/light shading to `100%` completely clear with zero box outline) include dedicated slider reset buttons plus compact **`↻ Reset`** buttons on every Settings section to restore verified defaults at any time.
- **15-Minute Automatic Sync & Multi-Altitude Sky Physics**: Background updates run every **15 minutes** via Android `WorkManager` alongside instant 1-tap refresh, fusing U.S. **NOAA/NWS** 2.5 km gridded hourly & daily sky forecasts (`api.weather.gov`) with Open-Meteo `cloud_cover_low`, `cloud_cover_mid`, `cloud_cover_high`, `direct_radiation`, `shortwave_radiation`, and `diffuse_radiation` physics so opaque daytime cloudy skies display rich 3D daylight clouds while broken cumulus with sunbeams accurately displays **Cloudy-Yet-Sunny** skies with solid sunlit 3D clouds and a peeking Sun.
- **Customizable 3D Sunrise & Sunset Horizon Scenes, Moving Photographic Sun & Prominent 3D Moon Phases**: Choose your Sunrise & Sunset horizon scene in Settings (**Mountain** default, **Beach** with a striped wooden beach chair & slow gentle rhythmic ocean waves, **Prairie** with gentle rolling golden hills, **Statue of Liberty** with the Sun setting beyond the New York City skyline, or **Off**)—shared across full screen and home widgets alongside live `Sunrise: <time>` / `Sunset: <time>` telemetry, continuous 3D falling rain, U.S. NOAA severe weather alerts, and astronomically accurate 3D evening/night moon phases.
- **Flexible Units & Multi-City Support**: Toggle Fahrenheit (`°F`) or Celsius (`°C`), wind speed in `mph` or `km/h`, and save multiple U.S. ZIP codes, global cities, or optional foreground GPS.

---

## Security & Privacy — Built In from the Ground Up

SkyPulse Weather applies modern mobile security standards so your phone and location stay private:

- **No Ads, No Data Collection, No Paywalls**: Contains zero advertising SDKs, zero behavioral analytics trackers, zero account walls, and zero subscription gates.
- **Foreground-Only Location & Neighborhood Rounding**: If you choose to use GPS, the app checks your location only while open on screen (never in the background), rounds coordinates to a general ~2 km area before requesting weather or radar data, and excludes local location caches from cloud backups.
- **Encrypted Connections Only**: All weather, radar tile, satellite cloud, and alert updates are locked to modern encrypted HTTPS (`TLS 1.2 / 1.3`) using trusted system certificates, blocking unencrypted traffic and unsafe redirects.
- **Sanitized Inputs & Anti-Hijack Protection**: Every search entry and optional custom server link is automatically cleaned and validated before use to block malformed inputs or local-network probing, while touch-overlay protection prevents malicious apps from spoofing taps over the screen.

---

## Build from Source

Requires **JDK 17** and the **Android SDK (`compileSdk 36`, `minSdk 26`)**:

```bash
./gradlew testDebugUnitTest assembleRelease bundleRelease
```

- **Architecture & Widget Touch Specification**: [docs/ARCHITECTURE_AND_WIDGET_SPEC.md](./docs/ARCHITECTURE_AND_WIDGET_SPEC.md)

---

## License & Attribution

- Licensed under the [Apache License, Version 2.0](./LICENSE) (see [NOTICE](./NOTICE)).
- Forecast & geocoding data by [Open-Meteo.com](https://open-meteo.com) · U.S. severe weather alerts, MRMS/HRRR radar & tropical advisories by [NOAA / National Weather Service / NHC](https://www.weather.gov) & [Iowa Environmental Mesonet](https://mesonet.agron.iastate.edu) · Satellite imagery by [NASA GIBS](https://earthdata.nasa.gov/eosdis/science-system-description/eosdis-components/gibs) · Base map imagery by [Esri](https://www.esri.com).
- Official Apps Directory: [https://crowinnovations.com/apps/](https://crowinnovations.com/apps/)
- Privacy Policy: [https://crowinnovations.com/apps/skypulseweather/privacy/](https://crowinnovations.com/apps/skypulseweather/privacy/)
