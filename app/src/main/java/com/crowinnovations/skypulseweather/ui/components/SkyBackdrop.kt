package com.crowinnovations.skypulseweather.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.crowinnovations.skypulseweather.R
import com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository
import com.crowinnovations.skypulseweather.domain.HorizonScene
import com.crowinnovations.skypulseweather.domain.LunarPhaseCalculator
import com.crowinnovations.skypulseweather.domain.MoonPhaseInfo
import com.crowinnovations.skypulseweather.domain.SolarPhase
import com.crowinnovations.skypulseweather.domain.WeatherCondition
import com.crowinnovations.skypulseweather.domain.safeClamp
import com.crowinnovations.skypulseweather.ui.theme.SkyPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@DrawableRes
fun sceneDrawableFor(
    condition: WeatherCondition,
    isDay: Boolean,
    hasTornadoWarning: Boolean = false,
    cloudCoverPercent: Int = 50
): Int {
    if (hasTornadoWarning) return R.drawable.sky_storm_crow_tornado
    return when (condition) {
        WeatherCondition.CLEAR_DAY -> R.drawable.sky_sunny_clear_3d
        WeatherCondition.PARTLY_CLOUDY_DAY -> R.drawable.sky_partly_sunny_3d
        WeatherCondition.OVERCAST, WeatherCondition.FOG -> {
            if (isDay) R.drawable.sky_cloudy_3d else R.drawable.sky_cloudy_night_3d
        }
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> R.drawable.sky_rain_3d
        WeatherCondition.THUNDERSTORM -> R.drawable.sky_thunderstorm_3d
        WeatherCondition.CLEAR_NIGHT -> {
            if (cloudCoverPercent >= 28) R.drawable.sky_cloudy_night_3d else R.drawable.sky_clear_night_3d
        }
        WeatherCondition.PARTLY_CLOUDY_NIGHT -> R.drawable.sky_cloudy_night_3d
        WeatherCondition.SNOW -> R.drawable.sky_snow_3d
    }
}

/**
 * Full-screen 3D weather scene engine:
 * - Strictly matches expected weather (tornado shown ONLY during an active Tornado Warning)
 * - Photorealistic 3D Radiant Sun & sunbeams when sunny/partly sunny
 * - Photorealistic 3D Spherical Waxing/Waning Moon (`LunarBitmapRenderer`) across ALL nighttime skies
 * - Real volumetric 3D cloud layers (`cloud_volumetric_3d`) reflecting directional moonlight / sunlight
 */
@Composable
fun SkyBackdrop(
    condition: WeatherCondition,
    isDay: Boolean,
    cloudCoverPercent: Int,
    dayProgress: Float = 0.5f,
    solarElevation: Float = 1.0f,
    solarPhase: SolarPhase = if (isDay) SolarPhase.DAY else SolarPhase.NIGHT,
    twilightIntensity: Float = 0f,
    horizonVisibility: Float = 0f,
    horizonScene: HorizonScene = UserPreferencesRepository.DEFAULT_HORIZON_SCENE,
    moonPhaseOverride: MoonPhaseInfo? = null,
    hasTornadoWarning: Boolean = false,
    topClockReserveDp: Float = 0f,
    palette: SkyPalette,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val safeCloudCover = cloudCoverPercent.safeClamp(0, 100)
    val sceneRes = sceneDrawableFor(
        condition = condition,
        isDay = isDay,
        hasTornadoWarning = hasTornadoWarning,
        cloudCoverPercent = safeCloudCover
    )
    val moonEpochBucket = System.currentTimeMillis() / 900_000L
    val moonPhase = moonPhaseOverride ?: remember(condition, isDay, moonEpochBucket) {
        LunarPhaseCalculator.calculate()
    }

    val moonBitmap: ImageBitmap? = remember(isDay, moonPhase.phaseAngleDeg.roundToInt(), moonPhase.isWaxing) {
        if (!isDay) {
            LunarBitmapRenderer.renderMoonBitmap(context, moonPhase, sizePx = 384).asImageBitmap()
        } else {
            null
        }
    }

    val isStormCondition = condition == WeatherCondition.RAIN ||
        condition == WeatherCondition.DRIZZLE ||
        condition == WeatherCondition.THUNDERSTORM

    val cloudOpacityBoost = when {
        !isDay || isStormCondition -> 1.0f
        condition == WeatherCondition.OVERCAST || condition == WeatherCondition.FOG -> 2.15f
        condition == WeatherCondition.PARTLY_CLOUDY_DAY && safeCloudCover >= 68 -> 2.25f
        condition == WeatherCondition.PARTLY_CLOUDY_DAY && safeCloudCover >= 40 -> 2.10f
        condition == WeatherCondition.PARTLY_CLOUDY_DAY -> 1.60f
        else -> 1.0f
    }
    val isOvercastDayCloud = isDay && (
        condition == WeatherCondition.OVERCAST ||
            condition == WeatherCondition.FOG ||
            (condition == WeatherCondition.PARTLY_CLOUDY_DAY && safeCloudCover >= 68)
        )
    val cloudBoostBucket = (cloudOpacityBoost * 10f).roundToInt()

    val volumetricCloudWisp0: ImageBitmap = remember(isDay, isStormCondition, isOvercastDayCloud, cloudBoostBucket) {
        LunarBitmapRenderer.renderVolumetricWispBitmap(
            context = context,
            isMoonlit = !isDay,
            isStorm = isStormCondition,
            variant = 0,
            opacityBoost = cloudOpacityBoost,
            isOvercastDay = isOvercastDayCloud
        ).asImageBitmap()
    }
    val volumetricCloudWisp1: ImageBitmap = remember(isDay, isStormCondition, isOvercastDayCloud, cloudBoostBucket) {
        LunarBitmapRenderer.renderVolumetricWispBitmap(
            context = context,
            isMoonlit = !isDay,
            isStorm = isStormCondition,
            variant = 1,
            opacityBoost = cloudOpacityBoost,
            isOvercastDay = isOvercastDayCloud
        ).asImageBitmap()
    }
    val volumetricCloudWisp2: ImageBitmap = remember(isDay, isStormCondition, isOvercastDayCloud, cloudBoostBucket) {
        LunarBitmapRenderer.renderVolumetricWispBitmap(
            context = context,
            isMoonlit = !isDay,
            isStorm = isStormCondition,
            variant = 2,
            opacityBoost = cloudOpacityBoost,
            isOvercastDay = isOvercastDayCloud
        ).asImageBitmap()
    }
    val sculptedDayCloud: ImageBitmap? = remember(isDay, condition, isOvercastDayCloud) {
        if (isDay && (
                condition == WeatherCondition.PARTLY_CLOUDY_DAY ||
                    condition == WeatherCondition.OVERCAST ||
                    condition == WeatherCondition.FOG
                )
        ) {
            LunarBitmapRenderer.renderCloudIconBitmap(
                context = context,
                isMoonlit = false,
                isStorm = false,
                isOvercastDay = isOvercastDayCloud
            ).asImageBitmap()
        } else {
            null
        }
    }

    val infinite = rememberInfiniteTransition(label = "sky3dMotion")

    val cameraPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 36_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cameraPhase"
    )

    val cloudPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 52_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cloudPhase"
    )

    val precipPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "precipPhase"
    )

    val lightCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7_500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lightCycle"
    )

    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9_600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    val daylightOvercastColorFilter = remember(isDay, condition, hasTornadoWarning) {
        if (isDay && !hasTornadoWarning &&
            (condition == WeatherCondition.OVERCAST || condition == WeatherCondition.FOG)
        ) {
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        1.26f, 0f, 0f, 0f, 18f,
                        0f, 1.31f, 0f, 0f, 20f,
                        0f, 0f, 1.38f, 0f, 24f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.gradientTop, palette.gradientMid, palette.gradientBottom)
                )
            )
    ) {
        val camAngle = cameraPhase * 2f * PI.toFloat()
        val zoom = 1.09f + 0.022f * sin(camAngle)

        Crossfade(
            targetState = sceneRes,
            animationSpec = tween(durationMillis = 750),
            label = "sceneCrossfade"
        ) { resId ->
            val photoFilter = if (resId == R.drawable.sky_cloudy_3d) daylightOvercastColorFilter else null
            Image(
                painter = painterResource(id = resId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = photoFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = sin(camAngle) * (size.width * 0.028f)
                        translationY = cos(camAngle) * (size.height * 0.012f)
                    }
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val isLandscape = w > h
            val minTopClearancePx = if (topClockReserveDp > 0f) {
                topClockReserveDp * density + 18f
            } else {
                0f
            }
            // Giant Moon occupying >= 35-40% of the upper-right display area across all screen sizes
            val celestialRadius = if (isLandscape) {
                (h * 0.215f).safeClamp(48f, w * 0.175f)
            } else {
                (w * 0.195f).safeClamp(52f, h * 0.175f)
            }
            val minCenterY = (celestialRadius + minTopClearancePx.coerceAtLeast(if (isLandscape) 8f else 24f))
            val celestialCenter = if (isLandscape) {
                Offset(
                    x = (w - celestialRadius - w * 0.03f).safeClamp(w * 0.65f, w * 0.90f),
                    y = (h * 0.30f).safeClamp(minCenterY, (h * 0.56f).coerceAtLeast(minCenterY))
                )
            } else {
                Offset(
                    x = (w - celestialRadius - w * 0.03f).safeClamp(w * 0.66f, w * 0.86f),
                    y = (h * 0.245f).safeClamp(minCenterY, (h * 0.42f).coerceAtLeast(minCenterY))
                )
            }

            val isDynamicSolarDay = isDay && !hasTornadoWarning &&
                (condition == WeatherCondition.CLEAR_DAY || condition == WeatherCondition.PARTLY_CLOUDY_DAY)
            val isDaytimeOvercast = isDay && !hasTornadoWarning &&
                (condition == WeatherCondition.OVERCAST || condition == WeatherCondition.FOG)
            val safeHorizVis = horizonVisibility.safeClamp(0f, 1f)
            val is3dHorizonActive = isDay && !hasTornadoWarning && !isStormCondition &&
                condition != WeatherCondition.SNOW &&
                horizonScene != HorizonScene.OFF && safeHorizVis > 0.01f
            val topReservedFrac = (minTopClearancePx / h.coerceAtLeast(1f)).safeClamp(0f, 0.32f)
            val baseFullScreenHorizonFrac = if (isLandscape) 0.62f else 0.402f
            val effectiveHorizonFrac = HorizonSceneRenderer.resolveEffectiveSolarHorizonFraction(
                scene = horizonScene,
                horizonVisibility = safeHorizVis,
                w = w,
                h = h,
                topReservedFraction = topReservedFrac,
                baseHorizonFraction = baseFullScreenHorizonFrac
            )
            val solarIntensityScale = when {
                condition == WeatherCondition.CLEAR_DAY -> 1.0f
                safeCloudCover >= 68 -> 0.72f
                safeCloudCover >= 40 -> 0.88f
                else -> 0.96f
            }
            val daylightBackdropOpacity = when {
                condition == WeatherCondition.CLEAR_DAY -> 1.0f
                safeCloudCover < 40 -> max(0.68f, safeHorizVis * 0.86f)
                safeCloudCover < 68 -> if (is3dHorizonActive) (0.30f + 0.48f * safeHorizVis) else 0.28f
                else -> if (is3dHorizonActive) (0.34f + 0.44f * safeHorizVis) else 0.32f
            }
            val dynamicSunPos = if (isDynamicSolarDay || isDaytimeOvercast) {
                val pos = SolarSkyRenderer.computeSolarArcPosition(
                    w = w,
                    h = h,
                    dayProgress = dayProgress,
                    solarElevation = solarElevation,
                    topReservedFraction = topReservedFrac,
                    horizonFraction = effectiveHorizonFrac
                )
                drawIntoCanvas { c ->
                    if (isDaytimeOvercast) {
                        SolarSkyRenderer.drawDaytimeOvercastBackdrop(
                            canvas = c.nativeCanvas,
                            w = w,
                            h = h,
                            dayProgress = dayProgress,
                            solarElevation = solarElevation,
                            pos = pos,
                            isFog = condition == WeatherCondition.FOG,
                            backdropOpacity = if (condition == WeatherCondition.FOG) 0.46f else 0.28f
                        )
                    } else {
                        SolarSkyRenderer.drawDaylightSkyBackdrop(
                            canvas = c.nativeCanvas,
                            w = w,
                            h = h,
                            dayProgress = dayProgress,
                            solarElevation = solarElevation,
                            pos = pos,
                            sunIntensityScale = solarIntensityScale,
                            backdropOpacity = daylightBackdropOpacity,
                            suppressLeftPhotoSunFlare = condition == WeatherCondition.PARTLY_CLOUDY_DAY
                        )
                    }
                }
                pos
            } else {
                null
            }

            // Readability scrim behind foreground celestial & cloud layers
            drawRect(
                color = if (isDynamicSolarDay || isDaytimeOvercast) {
                    palette.scrimOverlay.copy(alpha = (palette.scrimOverlay.alpha * 0.48f).safeClamp(0.05f, 0.18f))
                } else {
                    palette.scrimOverlay
                }
            )

            if (hasTornadoWarning) {
                drawLightningFlashOverlay(w, h, lightCycle)
                for (i in 0 until 20) {
                    val t = (precipPhase + i * 0.05f) % 1f
                    val y = h * (0.85f - t * 0.62f)
                    val funnelRadius = w * (0.04f + t * 0.18f)
                    val spin = (precipPhase * 2f + i * 0.21f) * 2f * PI.toFloat()
                    val x = w * 0.48f + cos(spin) * funnelRadius
                    drawCircle(
                        color = if (i % 4 == 0) Color(0x99FBBF24) else Color(0x8894A3B8),
                        radius = if (i % 3 == 0) 3.2f else 2.1f,
                        center = Offset(x, y)
                    )
                }
                drawRainStreaksOverlay(w, h, precipPhase, count = 30, windFactor = 0.18f)
                return@Canvas
            }

            if (!isDay) {
                // =========================================================================
                // NIGHTTIME PHOTOREALISTIC 3D MOON & MOONLIT VOLUMETRIC CLOUDS
                // =========================================================================
                val starAlphaScale = (1f - safeCloudCover / 135f).safeClamp(0.18f, 1f)
                drawTwinklingStars(w, h, lightCycle, starAlphaScale)

                val illum = moonPhase.illuminationFraction
                val moonVisibility = when (condition) {
                    WeatherCondition.CLEAR_NIGHT -> 1.0f
                    WeatherCondition.PARTLY_CLOUDY_NIGHT -> 0.98f
                    WeatherCondition.OVERCAST, WeatherCondition.FOG -> 0.93f
                    else -> 0.84f
                }

                // 1. Multi-layered soft optical lunar corona (pure atmospheric scatter, zero hard edges)
                val haloPower = (0.38f + 0.62f * illum) * moonVisibility
                val outerHaloR = celestialRadius * (2.8f + 1.2f * illum)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFE0F2FE).copy(alpha = 0.44f * haloPower),
                            Color(0xFFBAE6FD).copy(alpha = 0.24f * haloPower),
                            Color(0xFF38BDF8).copy(alpha = 0.09f * haloPower),
                            Color.Transparent
                        ),
                        center = celestialCenter,
                        radius = outerHaloR
                    ),
                    radius = outerHaloR,
                    center = celestialCenter
                )

                // 2. Photorealistic 3D Spherical Lunar Bitmap (exact astronomical waxing/waning phase)
                if (moonBitmap != null) {
                    val moonDia = (celestialRadius * 2f).roundToInt().coerceAtLeast(24)
                    val topLeft = IntOffset(
                        (celestialCenter.x - moonDia * 0.5f).roundToInt(),
                        (celestialCenter.y - moonDia * 0.5f).roundToInt()
                    )
                    drawImage(
                        image = moonBitmap,
                        dstOffset = topLeft,
                        dstSize = IntSize(moonDia, moonDia),
                        alpha = moonVisibility,
                        filterQuality = FilterQuality.High
                    )
                }

                // 3. Real 3D Volumetric Cloud Variations drifting across the sky & lower rim of the giant Moon
                if (safeCloudCover >= 15 || condition != WeatherCondition.CLEAR_NIGHT) {
                    drawDriftingVolumetricCloud(
                        wisp = volumetricCloudWisp0,
                        w = w,
                        h = h,
                        progress = cloudPhase,
                        yCenterFrac = if (isLandscape) 0.52f else 0.355f,
                        widthFrac = 0.80f,
                        baseAlpha = (0.34f + (safeCloudCover / 100f) * 0.28f).safeClamp(0.32f, 0.64f),
                        lightSource = celestialCenter,
                        isMoonlight = true
                    )
                    drawDriftingVolumetricCloud(
                        wisp = volumetricCloudWisp1,
                        w = w,
                        h = h,
                        progress = (cloudPhase * 0.78f + 0.36f) % 1f,
                        yCenterFrac = if (isLandscape) 0.44f else 0.295f,
                        widthFrac = 0.72f,
                        baseAlpha = (0.28f + (safeCloudCover / 100f) * 0.24f).safeClamp(0.26f, 0.56f),
                        lightSource = celestialCenter,
                        isMoonlight = true
                    )

                    if (safeCloudCover >= 45 || condition == WeatherCondition.OVERCAST || isStormCondition) {
                        // Deeper parallax 3D moonlit cloud bank (distinct towering asymmetric cumulus variation)
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp2,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.62f + 0.68f) % 1f,
                            yCenterFrac = if (isLandscape) 0.68f else 0.52f,
                            widthFrac = 0.90f,
                            baseAlpha = (0.30f + (safeCloudCover / 100f) * 0.26f).safeClamp(0.28f, 0.58f),
                            lightSource = celestialCenter,
                            isMoonlight = true
                        )
                    }
                }

                // 4. Nighttime precipitation / lightning
                when (condition) {
                    WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> {
                        drawRainStreaksOverlay(w, h, precipPhase, count = 40, windFactor = 0.11f)
                    }
                    WeatherCondition.THUNDERSTORM -> {
                        drawLightningFlashOverlay(w, h, lightCycle)
                        drawRainStreaksOverlay(w, h, precipPhase, count = 36, windFactor = 0.14f)
                    }
                    WeatherCondition.SNOW -> {
                        drawSnowflakesOverlay(w, h, cloudPhase, lightCycle)
                    }
                    else -> Unit
                }
            } else {
                // =========================================================================
                // DAYTIME PHOTOREALISTIC 3D SUN, MULTI-TIER CLOUDS & SUNRISE/SUNSET HORIZON
                // =========================================================================
                val safeTwilight = twilightIntensity.safeClamp(0f, 1f)
                val isGoldenHour = (solarPhase == SolarPhase.SUNRISE || solarPhase == SolarPhase.SUNSET) &&
                    safeTwilight > 0.02f && !isStormCondition
                val occludedByHorizon = is3dHorizonActive && safeHorizVis > 0.15f

                when (condition) {
                    WeatherCondition.CLEAR_DAY -> {
                        val sunPos = dynamicSunPos ?: SolarSkyRenderer.computeSolarArcPosition(
                            w = w,
                            h = h,
                            dayProgress = dayProgress,
                            solarElevation = solarElevation,
                            topReservedFraction = topReservedFrac,
                            horizonFraction = effectiveHorizonFrac
                        )
                        val sunAnchor = Offset(sunPos.sunX, sunPos.sunY)
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp1,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = if (is3dHorizonActive) 0.22f else 0.50f,
                            widthFrac = 0.50f,
                            baseAlpha = 0.15f,
                            lightSource = sunAnchor,
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp0,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.68f + 0.37f) % 1f,
                            yCenterFrac = if (is3dHorizonActive) 0.28f else 0.62f,
                            widthFrac = 0.44f,
                            baseAlpha = 0.13f,
                            lightSource = sunAnchor,
                            isMoonlight = false
                        )
                        if (!is3dHorizonActive) {
                            drawDriftingVolumetricCloud(
                                wisp = volumetricCloudWisp2,
                                w = w,
                                h = h,
                                progress = (cloudPhase * 0.52f + 0.74f) % 1f,
                                yCenterFrac = 0.72f,
                                widthFrac = 0.42f,
                                baseAlpha = 0.12f,
                                lightSource = sunAnchor,
                                isMoonlight = false
                            )
                        }
                        drawIntoCanvas { c ->
                            SolarSkyRenderer.drawMovingFullScreenSun(
                                context = context,
                                canvas = c.nativeCanvas,
                                w = w,
                                h = h,
                                dayProgress = dayProgress,
                                solarElevation = solarElevation,
                                pos = sunPos,
                                topReservedFraction = topReservedFrac,
                                sunIntensityScale = 1.0f,
                                shimmerPhase = lightCycle,
                                occludedBy3dHorizon = occludedByHorizon
                            )
                            if (is3dHorizonActive) {
                                HorizonSceneRenderer.drawHorizonScene(
                                    context = context,
                                    canvas = c.nativeCanvas,
                                    scene = horizonScene,
                                    horizonVisibility = safeHorizVis,
                                    w = w,
                                    h = h,
                                    sunPos = sunPos,
                                    topReservedFraction = topReservedFrac,
                                    baseHorizonFraction = baseFullScreenHorizonFrac,
                                    wavePhase = wavePhase
                                )
                            }
                        }
                    }

                    WeatherCondition.PARTLY_CLOUDY_DAY -> {
                        val sunPos = dynamicSunPos ?: SolarSkyRenderer.computeSolarArcPosition(
                            w = w,
                            h = h,
                            dayProgress = dayProgress,
                            solarElevation = solarElevation,
                            topReservedFraction = topReservedFrac,
                            horizonFraction = effectiveHorizonFrac
                        )
                        val sunAnchor = Offset(sunPos.sunX, sunPos.sunY)
                        val isCloudyYetSunny = safeCloudCover >= 40
                        val isMostlyCloudyDay = safeCloudCover >= 68

                        // 1. Background high stratocumulus / cumulus bank behind the Sun
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp1,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.78f + 0.34f) % 1f,
                            yCenterFrac = if (isLandscape) 0.24f else 0.18f,
                            widthFrac = if (isCloudyYetSunny) 0.88f else 0.74f,
                            baseAlpha = when {
                                isMostlyCloudyDay -> 0.86f
                                isCloudyYetSunny -> 0.76f
                                else -> 0.52f
                            },
                            lightSource = sunAnchor,
                            isMoonlight = false
                        )

                        // 2. Radiant 3D Sun + sunbeams peeking behind/through the clouds
                        drawIntoCanvas { c ->
                            SolarSkyRenderer.drawMovingFullScreenSun(
                                context = context,
                                canvas = c.nativeCanvas,
                                w = w,
                                h = h,
                                dayProgress = dayProgress,
                                solarElevation = solarElevation,
                                pos = sunPos,
                                topReservedFraction = topReservedFrac,
                                sunIntensityScale = solarIntensityScale,
                                shimmerPhase = lightCycle,
                                occludedBy3dHorizon = occludedByHorizon
                            )
                        }

                        // 3. Solid-bodied sunlit 3D cumulus cloud bank framing the lower rim of the Sun
                        //    on Cloudy-Yet-Sunny (40-67%) and Mostly Cloudy (68%+) days
                        if (isCloudyYetSunny && sculptedDayCloud != null) {
                            val sway = sin(cloudPhase * 2f * PI.toFloat()) * (w * 0.045f)
                            val bankW = (sunPos.coreRadius * (if (isMostlyCloudyDay) 4.10f else 3.45f))
                                .roundToInt().coerceAtLeast(96)
                            val bankAspect = sculptedDayCloud.height.toFloat() /
                                sculptedDayCloud.width.coerceAtLeast(1).toFloat()
                            val bankH = (bankW * bankAspect).roundToInt().coerceAtLeast(64)
                            val rawBankTop = sunPos.sunY + sunPos.coreRadius *
                                (if (isMostlyCloudyDay) 0.10f else 0.32f) - bankH * 0.36f
                            val maxBankTop = if (is3dHorizonActive) {
                                (sunPos.horizonY - bankH * 0.58f).coerceAtLeast(h * topReservedFrac + 8f)
                            } else {
                                h * 0.52f
                            }
                            val bankTop = rawBankTop.coerceAtMost(maxBankTop)
                                .coerceAtLeast(h * topReservedFrac + 6f)
                            val bankLeft = (sunPos.sunX - bankW * 0.62f + sway)
                                .safeClamp(w * 0.24f, (w - bankW * 0.78f).coerceAtLeast(w * 0.24f))
                            drawImage(
                                image = sculptedDayCloud,
                                dstOffset = IntOffset(bankLeft.roundToInt(), bankTop.roundToInt()),
                                dstSize = IntSize(bankW, bankH),
                                alpha = if (isMostlyCloudyDay) 0.94f else 0.88f,
                                filterQuality = FilterQuality.High
                            )
                        }

                        // 4. Multi-tier sunlit foreground cumulus decks drifting across the sky
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp0,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = if (is3dHorizonActive) 0.26f else 0.30f,
                            widthFrac = if (isCloudyYetSunny) 0.90f else 0.78f,
                            baseAlpha = when {
                                isMostlyCloudyDay -> 0.90f
                                isCloudyYetSunny -> 0.82f
                                else -> 0.56f
                            },
                            lightSource = sunAnchor,
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp2,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.60f + 0.71f) % 1f,
                            yCenterFrac = if (is3dHorizonActive) 0.34f else 0.46f,
                            widthFrac = if (isCloudyYetSunny) 0.94f else 0.82f,
                            baseAlpha = when {
                                isMostlyCloudyDay -> 0.88f
                                isCloudyYetSunny -> 0.78f
                                else -> 0.46f
                            },
                            lightSource = sunAnchor,
                            isMoonlight = false
                        )
                        if (!is3dHorizonActive && isCloudyYetSunny) {
                            drawDriftingVolumetricCloud(
                                wisp = volumetricCloudWisp1,
                                w = w,
                                h = h,
                                progress = (cloudPhase * 0.48f + 0.16f) % 1f,
                                yCenterFrac = 0.60f,
                                widthFrac = 0.92f,
                                baseAlpha = if (isMostlyCloudyDay) 0.84f else 0.72f,
                                lightSource = sunAnchor,
                                isMoonlight = false
                            )
                        }

                        // 5. Sunrise / Sunset 3D Horizon Scene occluding lower Sun & sky clouds
                        if (is3dHorizonActive) {
                            drawIntoCanvas { c ->
                                HorizonSceneRenderer.drawHorizonScene(
                                    context = context,
                                    canvas = c.nativeCanvas,
                                    scene = horizonScene,
                                    horizonVisibility = safeHorizVis,
                                    w = w,
                                    h = h,
                                    sunPos = sunPos,
                                    topReservedFraction = topReservedFrac,
                                    baseHorizonFraction = baseFullScreenHorizonFrac,
                                    wavePhase = wavePhase
                                )
                            }
                        }
                    }

                    WeatherCondition.OVERCAST, WeatherCondition.FOG -> {
                        if (isGoldenHour && !is3dHorizonActive) {
                            drawSunriseSunsetHorizonGlow(
                                w = w,
                                h = h,
                                isSunrise = solarPhase == SolarPhase.SUNRISE,
                                intensity = safeTwilight * 0.38f,
                                sunAnchor = null,
                                sunRadius = 0f
                            )
                        }
                        val overcastPos = dynamicSunPos ?: SolarSkyRenderer.computeSolarArcPosition(
                            w = w,
                            h = h,
                            dayProgress = dayProgress,
                            solarElevation = solarElevation,
                            topReservedFraction = topReservedFrac,
                            horizonFraction = effectiveHorizonFrac
                        )
                        val overcastLight = Offset(
                            overcastPos.sunX,
                            overcastPos.sunY.coerceAtMost(h * 0.36f)
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp0,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = 0.20f,
                            widthFrac = 0.94f,
                            baseAlpha = 0.88f,
                            lightSource = overcastLight,
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp1,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.72f + 0.42f) % 1f,
                            yCenterFrac = 0.34f,
                            widthFrac = 0.90f,
                            baseAlpha = 0.84f,
                            lightSource = overcastLight,
                            isMoonlight = false
                        )
                        if (!is3dHorizonActive) {
                            drawDriftingVolumetricCloud(
                                wisp = volumetricCloudWisp2,
                                w = w,
                                h = h,
                                progress = (cloudPhase * 0.55f + 0.78f) % 1f,
                                yCenterFrac = 0.50f,
                                widthFrac = 0.94f,
                                baseAlpha = 0.78f,
                                lightSource = overcastLight,
                                isMoonlight = false
                            )
                        } else {
                            drawIntoCanvas { c ->
                                HorizonSceneRenderer.drawHorizonScene(
                                    context = context,
                                    canvas = c.nativeCanvas,
                                    scene = horizonScene,
                                    horizonVisibility = (safeHorizVis * 0.90f).safeClamp(0f, 1f),
                                    w = w,
                                    h = h,
                                    sunPos = overcastPos,
                                    topReservedFraction = topReservedFrac,
                                    baseHorizonFraction = baseFullScreenHorizonFrac,
                                    wavePhase = wavePhase
                                )
                            }
                        }
                    }

                    WeatherCondition.DRIZZLE, WeatherCondition.RAIN -> {
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp0,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = 0.21f,
                            widthFrac = 0.92f,
                            baseAlpha = 0.54f,
                            lightSource = Offset(w * 0.5f, 0f),
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp2,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.68f + 0.48f) % 1f,
                            yCenterFrac = 0.36f,
                            widthFrac = 0.86f,
                            baseAlpha = 0.46f,
                            lightSource = Offset(w * 0.5f, 0f),
                            isMoonlight = false
                        )
                        drawRainStreaksOverlay(w, h, precipPhase, count = 42, windFactor = 0.11f)
                    }

                    WeatherCondition.THUNDERSTORM -> {
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp2,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = 0.21f,
                            widthFrac = 0.94f,
                            baseAlpha = 0.58f,
                            lightSource = Offset(w * 0.55f, h * 0.2f),
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp1,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.70f + 0.46f) % 1f,
                            yCenterFrac = 0.35f,
                            widthFrac = 0.88f,
                            baseAlpha = 0.48f,
                            lightSource = Offset(w * 0.55f, h * 0.2f),
                            isMoonlight = false
                        )
                        drawLightningFlashOverlay(w, h, lightCycle)
                        drawRainStreaksOverlay(w, h, precipPhase, count = 38, windFactor = 0.14f)
                    }

                    WeatherCondition.SNOW -> {
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp0,
                            w = w,
                            h = h,
                            progress = cloudPhase,
                            yCenterFrac = 0.23f,
                            widthFrac = 0.82f,
                            baseAlpha = 0.48f,
                            lightSource = Offset(w * 0.7f, h * 0.1f),
                            isMoonlight = false
                        )
                        drawDriftingVolumetricCloud(
                            wisp = volumetricCloudWisp1,
                            w = w,
                            h = h,
                            progress = (cloudPhase * 0.66f + 0.50f) % 1f,
                            yCenterFrac = 0.38f,
                            widthFrac = 0.78f,
                            baseAlpha = 0.40f,
                            lightSource = Offset(w * 0.7f, h * 0.1f),
                            isMoonlight = false
                        )
                        drawSnowflakesOverlay(w, h, cloudPhase, lightCycle)
                    }

                    else -> Unit
                }
            }
        }

        content()
    }
}

/**
 * Drifts a photorealistic 3D volumetric cloud bitmap smoothly across the viewport, dynamically
 * boosting silver-cyan moonlight glow (or warm sunlit crown scatter) when passing near `lightSource`.
 */
private fun DrawScope.drawDriftingVolumetricCloud(
    wisp: ImageBitmap,
    w: Float,
    h: Float,
    progress: Float,
    yCenterFrac: Float,
    widthFrac: Float,
    baseAlpha: Float,
    lightSource: Offset,
    isMoonlight: Boolean
) {
    val dstW = (w * widthFrac).roundToInt().coerceAtLeast(64)
    val aspect = wisp.height.toFloat() / wisp.width.coerceAtLeast(1).toFloat()
    val dstH = (dstW * aspect).roundToInt().coerceAtLeast(36)

    val span = w + dstW * 1.30f
    val leftF = -dstW * 0.65f + progress * span
    val topF = h * yCenterFrac - dstH * 0.5f

    val cx = leftF + dstW * 0.5f
    val cy = topF + dstH * 0.42f
    val dist = hypot(lightSource.x - cx, lightSource.y - cy)
    val proximity = (1f - dist / (w * 0.85f)).safeClamp(0f, 1f)

    // Subtle atmospheric moonlight or warm golden-ivory sunlight scatter on cloud crown near light source
    if (isMoonlight && proximity > 0.15f) {
        val glowR = dstW * 0.42f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFBAE6FD).copy(alpha = 0.20f * proximity * baseAlpha),
                    Color(0xFF38BDF8).copy(alpha = 0.08f * proximity * baseAlpha),
                    Color.Transparent
                ),
                center = Offset(cx + (lightSource.x - cx) * 0.25f, cy - dstH * 0.12f),
                radius = glowR
            ),
            radius = glowR,
            center = Offset(cx + (lightSource.x - cx) * 0.25f, cy - dstH * 0.12f)
        )
    } else if (!isMoonlight && proximity > 0.22f && baseAlpha >= 0.45f) {
        val glowR = dstW * 0.38f
        val crownCenter = Offset(cx + (lightSource.x - cx) * 0.28f, cy - dstH * 0.14f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFFFBEB).copy(alpha = 0.18f * proximity * baseAlpha),
                    Color(0xFFFDE68A).copy(alpha = 0.07f * proximity * baseAlpha),
                    Color.Transparent
                ),
                center = crownCenter,
                radius = glowR
            ),
            radius = glowR,
            center = crownCenter
        )
    }

    val effectiveAlpha = (baseAlpha * (0.88f + 0.18f * proximity)).safeClamp(0.05f, 0.96f)
    drawImage(
        image = wisp,
        dstOffset = IntOffset(leftF.roundToInt(), topF.roundToInt()),
        dstSize = IntSize(dstW, dstH),
        alpha = effectiveAlpha,
        filterQuality = FilterQuality.Medium
    )
}

/**
 * Adds a gentle living golden aura shimmer to complement (never cover) the photorealistic 3D Sun
 * in `sky_sunny_clear_3d` and `sky_partly_sunny_3d`.
 */
private fun DrawScope.drawSunriseSunsetHorizonGlow(
    w: Float,
    h: Float,
    isSunrise: Boolean,
    intensity: Float,
    sunAnchor: Offset?,
    sunRadius: Float
) {
    val safeI = intensity.safeClamp(0f, 1f)
    val midColor = if (isSunrise) Color(0xFFFDBA74) else Color(0xFFFB923C)
    val lowColor = if (isSunrise) Color(0xFFF472B6) else Color(0xFFEA580C)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                midColor.copy(alpha = 0.14f * safeI),
                lowColor.copy(alpha = 0.22f * safeI)
            ),
            startY = h * 0.46f,
            endY = h
        ),
        topLeft = Offset(0f, h * 0.46f),
        size = Size(w, h * 0.54f)
    )
    if (sunAnchor != null && sunRadius > 8f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFFDE68A).copy(alpha = 0.20f * safeI),
                    midColor.copy(alpha = 0.12f * safeI),
                    Color.Transparent
                ),
                center = sunAnchor,
                radius = sunRadius
            ),
            radius = sunRadius,
            center = sunAnchor
        )
    }
}

private fun DrawScope.drawSubtleSolarShimmer(
    cx: Float,
    cy: Float,
    radius: Float,
    lightCycle: Float
) {
    val pulse = 0.92f + 0.10f * sin(lightCycle * 2f * PI.toFloat())
    val center = Offset(cx, cy)
    val r = radius * 2.8f * pulse
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0x30FEF08A),
                Color(0x18FB923C),
                Color(0x0AF472B6),
                Color.Transparent
            ),
            center = center,
            radius = r
        ),
        radius = r,
        center = center
    )
}

private fun DrawScope.drawTwinklingStars(
    w: Float,
    h: Float,
    lightCycle: Float,
    alphaScale: Float
) {
    val stars = listOf(
        0.10f to 0.07f, 0.24f to 0.13f, 0.39f to 0.06f,
        0.54f to 0.11f, 0.62f to 0.07f, 0.16f to 0.22f,
        0.48f to 0.19f, 0.91f to 0.10f, 0.31f to 0.17f,
        0.08f to 0.29f, 0.58f to 0.26f
    )
    stars.forEachIndexed { idx, (fx, fy) ->
        val twinkle = (0.28f + 0.68f * (0.5f + 0.5f * sin((lightCycle + idx * 0.17f) * 2f * PI.toFloat()))) * alphaScale
        drawCircle(
            color = Color(0xFFE0F2FE).copy(alpha = twinkle.safeClamp(0f, 1f)),
            radius = if (idx % 3 == 0) 2.6f else 1.7f,
            center = Offset(w * fx, h * fy)
        )
    }
}

private fun DrawScope.drawSnowflakesOverlay(
    w: Float,
    h: Float,
    cloudPhase: Float,
    lightCycle: Float
) {
    for (i in 0 until 34) {
        val near = i % 3 == 0
        val seedX = ((i * 47 + 11) % 100) / 100f
        val p = (cloudPhase * (if (near) 5f else 3f) + i * 0.11f) % 1f
        val sway = sin((lightCycle + i * 0.14f) * 2f * PI.toFloat()) * (if (near) 22f else 12f)
        val x = w * seedX + sway
        val y = p * h
        val r = if (near) 5.2f else 2.8f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (near) 0.88f else 0.62f),
                    Color(0xFFBAE6FD).copy(alpha = 0.25f),
                    Color.Transparent
                ),
                center = Offset(x, y),
                radius = r * 1.8f
            ),
            radius = r * 1.8f,
            center = Offset(x, y)
        )
    }
}

private fun DrawScope.drawLightningFlashOverlay(w: Float, h: Float, lightCycle: Float) {
    val flashIntensity = when {
        lightCycle in 0.14f..0.17f -> 0.34f
        lightCycle in 0.19f..0.23f -> 0.50f
        lightCycle in 0.64f..0.67f -> 0.28f
        else -> 0f
    }
    if (flashIntensity > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFC4B5FD).copy(alpha = flashIntensity),
                    Color(0xFF38BDF8).copy(alpha = flashIntensity * 0.55f),
                    Color.Transparent
                ),
                center = Offset(w * 0.55f, h * 0.24f),
                radius = w * 0.95f
            )
        )
    }
}

private fun DrawScope.drawRainStreaksOverlay(
    w: Float,
    h: Float,
    precipPhase: Float,
    count: Int,
    windFactor: Float
) {
    for (i in 0 until count) {
        val depthLayer = i % 3
        val speedMult = if (depthLayer == 2) 2f else 1f
        val seedX = ((i * 53 + 17) % 100) / 100f
        val seedT = ((i * 29) % 100) / 100f
        val p = ((precipPhase * speedMult) + seedT) % 1f
        val x = (w * (seedX * 1.14f)) - p * w * windFactor
        val y = p * (h + 80f) - 40f

        val streakLen = when (depthLayer) {
            0 -> 24f
            1 -> 40f
            else -> 60f
        }
        val strokeW = when (depthLayer) {
            0 -> 1.4f
            1 -> 2.3f
            else -> 3.3f
        }
        val alpha = when (depthLayer) {
            0 -> 0.28f
            1 -> 0.46f
            else -> 0.72f
        }
        val end = Offset(x - streakLen * 0.18f, y + streakLen)
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFF7DD3FC).copy(alpha = alpha * 0.7f),
                    Color(0xFFE0F2FE).copy(alpha = alpha)
                ),
                start = Offset(x, y),
                end = end
            ),
            start = Offset(x, y),
            end = end,
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        if (depthLayer == 2) {
            drawCircle(
                color = Color.White.copy(alpha = 0.75f),
                radius = 2.1f,
                center = end
            )
        }
    }
}
