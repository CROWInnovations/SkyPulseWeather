# SkyPulse Weather — Google Play Store Submission Guide

## 1. Store Listing Copy & Metadata
- **Developer**: `CROW Innovations`
- **Public Support Email**: `dev@crowinnovations.com`
- **App Name** *(30 chars max)*: `SkyPulse Weather` (`16 chars`)
- **Website URL**: `https://crowinnovations.com/apps/skypulseweather/`
- **Privacy Policy URL**: `https://crowinnovations.com/apps/skypulseweather/privacy/`
- **Short Description** *(80 chars max)*:
  `Live radar & clouds, 10-day 3D weather, 1x1–5x3 widgets. No ads/paywalls.` (`73 chars`)
- **Full Description**:
  ```text
  SkyPulse Weather — "No Ads. No Data Collection. No Paywalls."

  SkyPulse Weather combines live animated weather radar & moving satellite clouds, rich 3D atmospheric visuals, fast 15-minute forecast updates, swipeable 10-day outlooks, and clean home-screen widgets in every size.

  FEATURES
  • Live Pinch-Zoom Radar, 36-Hour Moving Clouds & Severe Storm Map: Tap the top-bar Radar button to view volumetric moving satellite & forecast clouds and color-coded rain, snow, mix/ice, and storm severity from the past 2 hours all the way up to +36h forecast. Pinch-zoom from local square miles out to multi-state weather patterns, switch between Satellite and Street Map, and inspect live NOAA/NWS tornado/flood/winter watch & warning polygons, NOAA NHC tropical cyclones, and expected snow & rain in inches.
  • Swipeable Hourly & 10-Day Home Widget: Toggle directly on the widget header between highlighted Hourly (24 live hours) and 10-Day temperature & precipitation forecasts with M/d date labels, rain % callouts, Sunrise/Sunset header times, Next 5 › / ‹ First 5 paging, and smooth popup-free left/right finger swiping directly on your home-screen widget.
  • 6 Widget Size Options (5×3, 5×2, 4×2, 2×2, 2×1, 1×1): Pick from Mini (1×1), Compact Strip (2×1), Square (2×2), Classic 10-Day (4×2), Widescreen 10-Day (5×2), or Expanded 10-Day (5×3) widgets—each formatted cleanly for its size.
  • Separated Full-Screen & Widget Display Styling (0.5sp Precision & 0%–100% Transparency Sliders): Independently configure Full Screen Display and Widget Display sections—all font size controls use true 1:1 sp sizing with fine 0.5sp (− / +) increments across Temperature (20sp–74sp), Top Centered Clock & Date (10sp–74sp), Full-Screen Forecast Cards (7sp–22sp), Widget Details Below Temp (7sp–18sp), and Widget 10-Day Forecast Slider (7sp–17sp), paired with smooth 0%–100% Transparency Sliders (0% solid shading to 100% outline-free clear), Darken/Default/Lighten backing tones, full-spectrum hexagonal color-wheel selection, and 1-tap Reset buttons on every section.
  • 3D Sunrise & Sunset Horizon Scenes, Moving Photographic Sun & True Moon Phases: Choose Mountain (default), Beach with gentle ocean waves, Prairie, Statue of Liberty with the NYC skyline, or Off for dawn/dusk—shared across full screen and widgets alongside Sunrise/Sunset times, continuous 3D falling rain, and astronomical 3D lunar phases.
  • 24/7 15-Minute Sync, Multi-Provider Failover & NOAA/NWS Sky Physics: Updates every 15 minutes day and night fuse U.S. NOAA/NWS 2.5 km gridded forecasts with Open-Meteo multi-altitude cloud & solar-radiation physics—and automatically fail over to MET Norway + NOAA/NWS during upstream outages—alongside wind speed (mph or km/h), UV index, and active U.S. NOAA severe weather alerts.
  • Multiple Locations (GPS, ZIP Code, or City): Track optional foreground GPS alongside saved U.S. 5-digit ZIP codes and global cities.
  • Privacy-First Security: Encrypted TLS 1.2/1.3 connections, strict input sanitization, zero accounts, zero ad networks, zero data collection, and zero paywalls.

  ATTRIBUTION
  Forecast & geocoding data by Open-Meteo.com & MET Norway (CC BY 4.0) · Radar, tropical & severe weather alerts by NOAA/NWS/NHC & Iowa Environmental Mesonet · Satellite imagery by NASA GIBS · Map imagery by Esri.
  ```

## 2. Graphic Assets Included in `play_store_assets/`
- **App Icon (`512 × 512`, 32-bit PNG, `< 1 MB`)**: `icon_512x512.png`
- **Feature Graphic (`1024 × 500`, PNG & `< 1 MB` JPEG)**: `feature_graphic_1024x500.jpg` / `feature_graphic_1024x500.png`
- **Phone & Landscape Screenshots**: `../docs/images/` & `screenshots/`
- **Hosted Privacy Policy URL**: `https://crowinnovations.com/apps/skypulseweather/privacy/` (local copy: `PRIVACY_POLICY.html`)

## 3. Google Play Data Safety Questionnaire Answers
- **Does your app collect or share any of the required user data types?**
  - **Location (Approximate / Precise)**:
    - *Processed ephemerally* over TLS 1.2/1.3 HTTPS solely to return weather forecasts, radar layers, and U.S. weather alerts when the user taps foreground GPS.
    - *Optional*: Users can use all features via manual ZIP/city search without granting location permission.
    - *Shared with third-party advertisers / data brokers*: **No**.
  - **Personal Info / Financial / Contacts / Identifiers / App Activity**: **None collected**.
- **Security Practices**:
  - Data is encrypted in transit (`TLS 1.2/1.3 HTTPS` enforced via `network_security_config.xml` and `usesCleartextTraffic="false"`): **Yes**.

## 4. Technical Release Checklist (v2.1.1 — `versionCode 27`)
- **Signed Release App Bundle (`.aab`)**: `app/build/outputs/bundle/release/app-release.aab`
- **Signed Release APK (`.apk`)**: `app/build/outputs/apk/release/app-release.apk`
- **R8 Deobfuscation Mapping File**: `app/build/outputs/mapping/release/mapping.txt`
- **Target SDK**: `API 36 (Android 16)`, `minSdk 26 (Android 8.0+)`
- **Permissions Audit**: Only `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` (foreground-only; `android.hardware.location.gps` marked `required="false"` for Wi-Fi tablet & Chromebook compatibility).
