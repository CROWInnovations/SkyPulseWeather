package com.crowinnovations.skypulseweather.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import com.crowinnovations.skypulseweather.R
import com.crowinnovations.skypulseweather.domain.HorizonScene
import com.crowinnovations.skypulseweather.domain.safeClamp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class HorizonPlacement(
    val dstRect: RectF,
    val solarHorizonFraction: Float
)

/**
 * Shared 3D Sunrise & Sunset Horizon Scene renderer for both Full Screen (`SkyBackdrop`)
 * and Home-Screen Widgets (`WidgetBitmapRenderer`).
 *
 * Composites alpha-extracted 3D landscapes (`Mountain`, `Beach`, `Prairie`, `Statue of Liberty`)
 * in front of the moving photographic Sun so the Sun rises and sets behind mountain ridges,
 * into the ocean horizon behind a coastal beach chair with gentle rhythmic ocean waves,
 * over rolling prairie hills, or beyond the New York City skyline beside the Statue of Liberty.
 */
object HorizonSceneRenderer {

    private const val SRC_ASPECT = 960f / 540f

    private val sceneBitmapCache = object : LruCache<String, Bitmap>(6) {}

    private fun lerp(a: Float, b: Float, t: Float): Float =
        a + (b - a) * t.safeClamp(0f, 1f)

    private fun decodeCachedLayer(context: Context, key: String, resId: Int): Bitmap? {
        synchronized(sceneBitmapCache) {
            sceneBitmapCache.get(key)?.let { if (!it.isRecycled) return it }
        }
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            BitmapFactory.decodeResource(context.applicationContext.resources, resId, opts)
        }.getOrNull() ?: return null
        synchronized(sceneBitmapCache) {
            sceneBitmapCache.put(key, decoded)
        }
        return decoded
    }

    private fun getSceneBitmap(context: Context, scene: HorizonScene): Bitmap? {
        val (key, resId) = when (scene) {
            HorizonScene.OFF -> return null
            HorizonScene.MOUNTAIN -> "mountain" to R.drawable.horizon_mountain_3d
            HorizonScene.BEACH -> "beach" to R.drawable.horizon_beach_3d
            HorizonScene.PRAIRIE -> "prairie" to R.drawable.horizon_prairie_3d
            HorizonScene.STATUE_OF_LIBERTY -> "liberty_nyc" to R.drawable.horizon_liberty_nyc_3d
        }
        return decodeCachedLayer(context, key, resId)
    }

    private fun getBeachChairForegroundBitmap(context: Context): Bitmap? =
        decodeCachedLayer(context, "beach_chair_fg", R.drawable.horizon_beach_chair_fg)

    /**
     * Computes proportional (zero-stretch) placement of the 16:9 horizon layer and the matching
     * solar horizon Y fraction so key landmarks (mountain peaks, ocean surf & beach chair,
     * rolling prairie hills, NYC skyline & Statue of Liberty) sit unobstructed in the open
     * sky/horizon stage across Portrait, Landscape, and Home-Screen Widgets.
     */
    fun computePlacement(
        scene: HorizonScene,
        w: Float,
        h: Float,
        topReservedFraction: Float,
        baseHorizonFraction: Float
    ): HorizonPlacement {
        val safeW = w.coerceAtLeast(48f)
        val safeH = h.coerceAtLeast(48f)
        val safeTopFrac = topReservedFraction.safeClamp(0f, 0.40f)
        val safeBaseHoriz = baseHorizonFraction.safeClamp(safeTopFrac + 0.20f, 0.90f)

        if (scene == HorizonScene.OFF) {
            return HorizonPlacement(
                dstRect = RectF(0f, safeH * safeBaseHoriz, safeW, safeH),
                solarHorizonFraction = safeBaseHoriz
            )
        }

        val bandW = safeW
        val bandH = min(bandW / SRC_ASPECT, safeH * 0.88f).coerceAtLeast(28f)
        val isPortraitTall = safeW < safeH * 0.85f

        val (bandTop, solarHorizY) = if (isPortraitTall) {
            when (scene) {
                HorizonScene.MOUNTAIN -> {
                    val top = safeH * max(0.242f, safeTopFrac + 0.105f)
                    top to (top + bandH * 0.375f)
                }
                HorizonScene.BEACH -> {
                    val top = safeH * max(0.172f, safeTopFrac + 0.075f)
                    top to (top + bandH * 0.391f)
                }
                HorizonScene.PRAIRIE -> {
                    val top = safeH * max(0.235f, safeTopFrac + 0.105f)
                    top to (top + bandH * 0.402f)
                }
                HorizonScene.STATUE_OF_LIBERTY -> {
                    val minTop = safeH * max(0.142f, safeTopFrac + 0.035f)
                    minTop to (minTop + bandH * 0.555f)
                }
                HorizonScene.OFF -> (safeH * safeBaseHoriz) to (safeH * safeBaseHoriz)
            }
        } else {
            // Landscape Full Screen & Home-Screen Widgets (4x2, 5x2, 5x3, 2x2, 2x1)
            val baseY = safeH * safeBaseHoriz
            when (scene) {
                HorizonScene.MOUNTAIN -> {
                    val minTop = safeH * safeTopFrac + 2f - bandH * 0.30f
                    val top = (baseY - bandH * 0.385f).coerceAtLeast(minTop)
                    top to (top + bandH * 0.375f)
                }
                HorizonScene.BEACH -> {
                    // Place ocean + gentle surf + striped beach chair visibly above the 10-day strip
                    val minTop = safeH * safeTopFrac + 2f - bandH * 0.36f
                    val top = (baseY - bandH * 0.76f).coerceAtLeast(minTop)
                    top to (top + bandH * 0.391f)
                }
                HorizonScene.PRAIRIE -> {
                    val minTop = safeH * safeTopFrac + 2f - bandH * 0.36f
                    val top = (baseY - bandH * 0.405f).coerceAtLeast(minTop)
                    top to (top + bandH * 0.402f)
                }
                HorizonScene.STATUE_OF_LIBERTY -> {
                    // Keep Lady Liberty's torch cleanly below top clock while Manhattan skyline sits above 10-day strip
                    val minTorchY = safeH * safeTopFrac + 4f
                    val minTopForTorch = minTorchY - bandH * 0.055f
                    val desiredTop = baseY - bandH * 0.625f
                    val top = max(minTopForTorch, desiredTop)
                    top to (top + bandH * 0.555f)
                }
                HorizonScene.OFF -> baseY to baseY
            }
        }

        val clampedSolarFrac = (solarHorizY / safeH).safeClamp(
            (safeTopFrac + 0.16f).coerceAtMost(0.84f),
            0.86f
        )
        return HorizonPlacement(
            dstRect = RectF(0f, bandTop, safeW, bandTop + bandH),
            solarHorizonFraction = clampedSolarFrac
        )
    }

    fun resolveEffectiveSolarHorizonFraction(
        scene: HorizonScene,
        horizonVisibility: Float,
        w: Float,
        h: Float,
        topReservedFraction: Float,
        baseHorizonFraction: Float
    ): Float {
        val vis = horizonVisibility.safeClamp(0f, 1f)
        if (scene == HorizonScene.OFF || vis <= 0.005f) {
            return baseHorizonFraction
        }
        val placement = computePlacement(scene, w, h, topReservedFraction, baseHorizonFraction)
        return lerp(baseHorizonFraction, placement.solarHorizonFraction, vis)
    }

    /**
     * Renders the selected 3D Horizon Scene (plus gentle rhythmic ocean waves on `BEACH` and
     * shimmering harbor reflections / torch glow on `STATUE_OF_LIBERTY`) in front of the
     * rising/setting Sun.
     */
    fun drawHorizonScene(
        context: Context,
        canvas: Canvas,
        scene: HorizonScene,
        horizonVisibility: Float,
        w: Float,
        h: Float,
        sunPos: SolarArcPosition,
        topReservedFraction: Float,
        baseHorizonFraction: Float,
        wavePhase: Float = 0f
    ) {
        val vis = horizonVisibility.safeClamp(0f, 1f)
        if (scene == HorizonScene.OFF || vis <= 0.01f) return
        val bmp = getSceneBitmap(context, scene) ?: return

        val placement = computePlacement(scene, w, h, topReservedFraction, baseHorizonFraction)
        val dst = placement.dstRect
        val alpha8 = (vis * 255f).roundToInt().safeClamp(0, 255)
        if (alpha8 <= 2) return

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)

        // 1. Draw primary alpha-masked 3D Horizon Scene bitmap
        paint.alpha = alpha8
        canvas.drawBitmap(bmp, null, dst, paint)
        paint.alpha = 255

        // 2. Scene-specific living details & dynamic solar alignment
        when (scene) {
            HorizonScene.BEACH -> {
                drawGentleBeachOceanWaves(
                    context = context,
                    canvas = canvas,
                    dst = dst,
                    sunX = sunPos.sunX,
                    visibility = vis,
                    wavePhase = wavePhase
                )
            }
            HorizonScene.STATUE_OF_LIBERTY -> {
                drawNycHarborShimmerAndTorchGlow(
                    canvas = canvas,
                    dst = dst,
                    sunX = sunPos.sunX,
                    visibility = vis,
                    shimmerPhase = wavePhase
                )
            }
            HorizonScene.MOUNTAIN, HorizonScene.PRAIRIE -> {
                drawRidgeSolarRimGlow(
                    canvas = canvas,
                    dst = dst,
                    sunPos = sunPos,
                    visibility = vis,
                    isPrairie = scene == HorizonScene.PRAIRIE
                )
            }
            HorizonScene.OFF -> Unit
        }

        // 3. Seamless feathered lower terrain / sand / meadow / harbor blend from band bottom to canvas bottom
        if (dst.bottom < h - 1f) {
            val featherTop = (dst.bottom - dst.height() * 0.14f).coerceAtLeast(dst.top + dst.height() * 0.50f)
            val fadeStop = ((dst.bottom - featherTop) / (h - featherTop).coerceAtLeast(1f)).safeClamp(0.05f, 0.35f)
            val midStop = (fadeStop + (1f - fadeStop) * 0.45f).safeClamp(fadeStop + 0.05f, 0.96f)
            val (cTop, cMid, cBot) = when (scene) {
                HorizonScene.MOUNTAIN -> Triple(
                    Color.argb(alpha8, 22, 26, 36),
                    Color.argb(alpha8, 15, 20, 30),
                    Color.argb(alpha8, 10, 14, 23)
                )
                HorizonScene.BEACH -> Triple(
                    Color.argb(alpha8, 186, 140, 84),
                    Color.argb(alpha8, 148, 106, 58),
                    Color.argb(alpha8, 102, 70, 38)
                )
                HorizonScene.PRAIRIE -> Triple(
                    Color.argb(alpha8, 86, 63, 22),
                    Color.argb(alpha8, 56, 42, 16),
                    Color.argb(alpha8, 33, 25, 11)
                )
                HorizonScene.STATUE_OF_LIBERTY -> Triple(
                    Color.argb(alpha8, 30, 39, 54),
                    Color.argb(alpha8, 21, 30, 44),
                    Color.argb(alpha8, 14, 21, 34)
                )
                HorizonScene.OFF -> Triple(0, 0, 0)
            }
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, featherTop, 0f, h,
                intArrayOf(Color.TRANSPARENT, cTop, cMid, cBot),
                floatArrayOf(0f, fadeStop, midStop, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, featherTop, w, h, paint)
            paint.shader = null
        }
    }

    /**
     * Renders a calm, rhythmic ocean wave & shorebreak swash cycle across the ocean surface and
     * diagonal sandy shoreline, then composites the crisp wooden & striped beach chair in front
     * so every wave rolls gently onto the wet sand behind the chair.
     */
    private fun drawGentleBeachOceanWaves(
        context: Context,
        canvas: Canvas,
        dst: RectF,
        sunX: Float,
        visibility: Float,
        wavePhase: Float
    ) {
        val w = dst.width()
        val bandH = dst.height()
        if (w <= 8f || bandH <= 8f) return

        val oceanTopY = dst.top + bandH * 0.393f
        fun shoreYAt(x: Float): Float {
            val nx = ((x - dst.left) / w).safeClamp(0f, 1f)
            return dst.top + bandH * (0.758f - 0.196f * nx)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val screenXfer = PorterDuffXfermode(PorterDuff.Mode.SCREEN)

        // A. Shimmering golden sunset sun-path across the ocean ripples aligned beneath sunX
        val sunWaterBottom = shoreYAt(sunX)
        if (sunWaterBottom > oceanTopY + 4f) {
            val glintHalfW = (w * 0.16f).coerceAtLeast(24f)
            val glintAlpha = (84f * visibility).roundToInt().safeClamp(0, 120)
            paint.style = Paint.Style.FILL
            paint.xfermode = screenXfer
            paint.shader = RadialGradient(
                sunX,
                oceanTopY + (sunWaterBottom - oceanTopY) * 0.20f,
                max(glintHalfW, (sunWaterBottom - oceanTopY) * 0.85f),
                intArrayOf(
                    Color.argb(glintAlpha, 255, 224, 146),
                    Color.argb((glintAlpha * 0.45f).roundToInt(), 251, 164, 92),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(dst.left, oceanTopY, dst.right, sunWaterBottom, paint)
            paint.shader = null
            paint.xfermode = null
        }

        // B. Slow, gentle rhythmic rolling ocean swells & soft whitewater surf swash (3 harmonic wave sets)
        val segments = 28
        val swashPath = Path()
        val crestPath = Path()
        val troughPath = Path()

        for (waveIdx in 0 until 3) {
            val rawP = (wavePhase + waveIdx / 3f) % 1f
            // Smooth rhythmic shoreward glide + gentle pause/recede at the wet-sand swash line
            val swellProgress = if (rawP <= 0.76f) {
                val u = (rawP / 0.76f).safeClamp(0f, 1f)
                // Gentle ease-out as wave approaches shallow sand
                1f - (1f - u) * (1f - u) * 0.82f - (1f - u) * 0.18f
            } else {
                val u = ((rawP - 0.76f) / 0.24f).safeClamp(0f, 1f)
                // Softly recedes ~10% down the wet sand as foam dissolves
                1f - 0.10f * sin(u * PI.toFloat() * 0.5f)
            }

            // Envelope: builds gently from mid-ocean, crests softly near shore, fades peacefully on wet sand
            val foamEnvelope = when {
                rawP < 0.16f -> (rawP / 0.16f)
                rawP <= 0.70f -> 1.0f
                else -> (1f - (rawP - 0.70f) / 0.30f).safeClamp(0f, 1f)
            }.safeClamp(0f, 1f)

            if (foamEnvelope <= 0.02f) continue

            swashPath.reset()
            crestPath.reset()
            troughPath.reset()

            val bandDepthFrac = 0.24f + 0.74f * swellProgress
            for (s in 0..segments) {
                val fx = s.toFloat() / segments.toFloat()
                val x = dst.left + fx * w
                val shoreY = shoreYAt(x)
                val span = (shoreY - oceanTopY).coerceAtLeast(4f)
                val ripple = sin((fx * 3.2 * PI) + waveIdx * 2.1 + wavePhase * 2.0 * PI).toFloat() *
                    (bandH * 0.0065f)
                val y = oceanTopY + span * bandDepthFrac + ripple
                val troughY = (y - bandH * 0.011f).coerceAtLeast(oceanTopY)
                if (s == 0) {
                    crestPath.moveTo(x, y)
                    troughPath.moveTo(x, troughY)
                    swashPath.moveTo(x, (y - bandH * 0.018f).coerceAtLeast(oceanTopY))
                } else {
                    crestPath.lineTo(x, y)
                    troughPath.lineTo(x, troughY)
                    swashPath.lineTo(x, (y - bandH * 0.018f).coerceAtLeast(oceanTopY))
                }
            }
            for (s in segments downTo 0) {
                val fx = s.toFloat() / segments.toFloat()
                val x = dst.left + fx * w
                val shoreY = shoreYAt(x)
                val span = (shoreY - oceanTopY).coerceAtLeast(4f)
                val ripple = sin((fx * 3.2 * PI) + waveIdx * 2.1 + wavePhase * 2.0 * PI).toFloat() *
                    (bandH * 0.0065f)
                val y = oceanTopY + span * bandDepthFrac + ripple + bandH * 0.006f
                swashPath.lineTo(x, y)
            }
            swashPath.close()

            // Subtle deep turquoise-teal wave face shadow behind the crest
            val shadowAlpha = (46f * foamEnvelope * visibility).roundToInt().safeClamp(0, 72)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (bandH * 0.012f).safeClamp(1.5f, 8f)
            paint.color = Color.argb(shadowAlpha, 12, 64, 86)
            canvas.drawPath(troughPath, paint)

            // Translucent seafoam-and-sunset-cream water sheet washing gently shoreward
            val sheetAlpha = (44f * foamEnvelope * swellProgress * visibility).roundToInt().safeClamp(0, 68)
            if (sheetAlpha > 2) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(sheetAlpha, 232, 244, 248)
                canvas.drawPath(swashPath, paint)
            }

            // Soft sunlit creamy-white surf crest line
            val crestAlpha = ((38f + 92f * swellProgress) * foamEnvelope * visibility)
                .roundToInt().safeClamp(0, 142)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (bandH * (0.0045f + 0.0055f * swellProgress)).safeClamp(1.2f, 5.5f)
            paint.color = Color.argb(crestAlpha, 252, 247, 236)
            canvas.drawPath(crestPath, paint)
        }

        // C. Composite foreground wooden & striped beach chair ON TOP so waves pass cleanly behind the chair
        val chairBmp = getBeachChairForegroundBitmap(context)
        if (chairBmp != null && !chairBmp.isRecycled) {
            paint.style = Paint.Style.FILL
            paint.alpha = (visibility * 255f).roundToInt().safeClamp(0, 255)
            canvas.drawBitmap(chairBmp, null, dst, paint)
            paint.alpha = 255
        }
    }

    private fun drawNycHarborShimmerAndTorchGlow(
        canvas: Canvas,
        dst: RectF,
        sunX: Float,
        visibility: Float,
        shimmerPhase: Float
    ) {
        val w = dst.width()
        val bandH = dst.height()
        if (w <= 8f || bandH <= 8f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val screenXfer = PorterDuffXfermode(PorterDuff.Mode.SCREEN)

        // 1. Warm flickering golden beacon glow on the Statue of Liberty's raised torch (x = 0.856, y = 0.062)
        val torchX = dst.left + w * 0.856f
        val torchY = dst.top + bandH * 0.062f
        val pulse = 0.90f + 0.14f * sin(shimmerPhase * 4.0 * PI).toFloat()
        val torchR = (bandH * 0.075f * pulse).coerceAtLeast(10f)
        val torchAlpha = (135f * visibility).roundToInt().safeClamp(0, 175)

        paint.style = Paint.Style.FILL
        paint.xfermode = screenXfer
        paint.shader = RadialGradient(
            torchX, torchY, torchR,
            intArrayOf(
                Color.argb(torchAlpha, 255, 240, 168),
                Color.argb((torchAlpha * 0.45f).roundToInt(), 251, 158, 56),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(torchX, torchY, torchR, paint)

        // 2. Smoothly feathered golden sunset water reflection across New York Harbor (zero hard vertical edge)
        val harborTopY = dst.top + bandH * 0.622f
        val harborBotY = dst.bottom
        val clampedSunX = sunX.safeClamp(dst.left + w * 0.22f, dst.left + w * 0.66f)
        if (harborBotY > harborTopY + 6f) {
            val maxRightSpan = (dst.left + w * 0.80f - clampedSunX).coerceAtLeast(28f)
            val reflR = min(w * 0.26f, maxRightSpan)
            val reflAlpha = (64f * visibility).roundToInt().safeClamp(0, 92)
            paint.shader = RadialGradient(
                clampedSunX, harborTopY + (harborBotY - harborTopY) * 0.18f, reflR,
                intArrayOf(
                    Color.argb(reflAlpha, 255, 204, 120),
                    Color.argb((reflAlpha * 0.40f).roundToInt(), 234, 128, 60),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(dst.left, harborTopY, dst.right, harborBotY, paint)
        }
        paint.shader = null
        paint.xfermode = null
    }

    private fun drawRidgeSolarRimGlow(
        canvas: Canvas,
        dst: RectF,
        sunPos: SolarArcPosition,
        visibility: Float,
        isPrairie: Boolean
    ) {
        val w = dst.width()
        val bandH = dst.height()
        if (w <= 8f || bandH <= 8f) return
        val ridgeY = dst.top + bandH * (if (isPrairie) 0.415f else 0.385f)
        val glowR = max(w * 0.28f, sunPos.coreRadius * 3.4f)
        val peakAlpha = ((if (isPrairie) 58f else 52f) * visibility).roundToInt().safeClamp(0, 84)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            shader = RadialGradient(
                sunPos.sunX, ridgeY, glowR,
                intArrayOf(
                    Color.argb(peakAlpha, 255, 214, 132),
                    Color.argb((peakAlpha * 0.42f).roundToInt(), 245, 148, 72),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(dst.left, ridgeY - bandH * 0.04f, dst.right, dst.bottom, paint)
        paint.shader = null
        paint.xfermode = null
    }

    /**
     * Renders 3 pure-alpha rhythmic ocean wave frames (`0.08f`, `0.41f`, `0.74f`) for Home-Screen
     * Widgets when `HorizonScene.BEACH` is active during Sunrise/Sunset, with the foreground wooden
     * & striped beach chair composited in place so every wave rolls gently behind the chair.
     */
    fun renderWidgetBeachWaveFrames(
        context: Context,
        horizonVisibility: Float,
        sunXFrac: Float,
        widthPx: Int,
        heightPx: Int,
        topReservedFraction: Float,
        baseHorizonFraction: Float
    ): Triple<Bitmap, Bitmap, Bitmap>? {
        val vis = horizonVisibility.safeClamp(0f, 1f)
        if (vis <= 0.05f) return null
        val safeW = (widthPx * 0.56f).roundToInt().safeClamp(152, 236)
        val safeH = (heightPx * 0.56f).roundToInt().safeClamp(116, 192)
        val w = safeW.toFloat()
        val h = safeH.toFloat()
        val cornerRadiusPx = min(w, h) * 0.085f
        val placement = computePlacement(
            scene = HorizonScene.BEACH,
            w = w,
            h = h,
            topReservedFraction = topReservedFraction,
            baseHorizonFraction = baseHorizonFraction
        )
        val sunX = (w * sunXFrac.safeClamp(0.20f, 0.90f))

        fun buildWaveFrame(phase: Float): Bitmap {
            val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val clipPath = Path().apply {
                addRoundRect(RectF(0f, 0f, w, h), cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            drawGentleBeachOceanWaves(
                context = context,
                canvas = canvas,
                dst = placement.dstRect,
                sunX = sunX,
                visibility = vis,
                wavePhase = phase
            )
            return bmp
        }

        return Triple(
            buildWaveFrame(0.08f),
            buildWaveFrame(0.41f),
            buildWaveFrame(0.74f)
        )
    }
}
