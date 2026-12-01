package com.crowinnovations.skypulseweather.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.crowinnovations.skypulseweather.R
import com.crowinnovations.skypulseweather.domain.safeClamp
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class SolarArcPosition(
    val sunX: Float,
    val sunY: Float,
    val coreRadius: Float,
    val horizonY: Float
)

/**
 * Unified photorealistic daytime sky & solar engine shared by both Full Screen (`SkyBackdrop`)
 * and Home-Screen Widgets (`WidgetBitmapRenderer`).
 *
 * Extracts the exact photographic sun, warm peach-gold lens aureole, and diagonal sunbeams
 * directly from `R.drawable.sky_sunny_clear_3d` via inverse-SCREEN decomposition so widgets and
 * full screen share the exact same photographic sun, while moving smoothly along each location's
 * live daytime arc:
 * - Sunrise (`dayProgress = 0.0`): Rises up out of the glowing dawn horizon.
 * - Midday (`dayProgress = 0.5`): High radiant overhead sun over deep royal-cerulean blue sky.
 * - Sunset (`dayProgress = 1.0`): Descends down into the glowing amber-coral dusk horizon.
 */
object SolarSkyRenderer {

    private const val SPRITE_SIZE = 512
    private const val SPRITE_CORE_RADIUS_FRAC = 0.082f
    private const val SRC_SUN_X_NORM = 0.7486f
    private const val SRC_SUN_Y_NORM = 0.2030f
    private const val SRC_CORE_R_NORM = 0.096f

    @Volatile
    private var cachedSunScreenSprite: Bitmap? = null

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.safeClamp(0f, 1f)

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge0 == edge1) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).safeClamp(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerpColor(c0: Int, c1: Int, t: Float): Int {
        val f = t.safeClamp(0f, 1f)
        val a = (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * f).roundToInt().safeClamp(0, 255)
        val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * f).roundToInt().safeClamp(0, 255)
        val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * f).roundToInt().safeClamp(0, 255)
        val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * f).roundToInt().safeClamp(0, 255)
        return Color.argb(a, r, g, b)
    }

    /**
     * Extracts and caches a seamless `512x512` inverse-SCREEN photographic solar sprite from
     * `R.drawable.sky_sunny_clear_3d` so compositing it with `PorterDuff.Mode.SCREEN` over a blue
     * sky reproduces the exact Full-Screen photographic sun, warm golden-peach aureole, and
     * soft diagonal sunbeams at any `(sunX, sunY)` position on screen.
     */
    private fun getPhotographicSunSprite(context: Context): Bitmap? {
        cachedSunScreenSprite?.let { if (!it.isRecycled) return it }
        synchronized(this) {
            cachedSunScreenSprite?.let { if (!it.isRecycled) return it }
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val srcBmp = runCatching {
                BitmapFactory.decodeResource(
                    context.applicationContext.resources,
                    R.drawable.sky_sunny_clear_3d,
                    opts
                )
            }.getOrNull() ?: return null

            val w = srcBmp.width
            val h = srcBmp.height
            if (w < 64 || h < 64) {
                srcBmp.recycle()
                return null
            }
            val px = IntArray(w * h)
            srcBmp.getPixels(px, 0, w, 0, 0, w, h)
            srcBmp.recycle()

            fun sampleBilinear(fx: Float, fy: Float): FloatArray {
                val cx = fx.safeClamp(0f, (w - 1).toFloat())
                val cy = fy.safeClamp(0f, (h - 1).toFloat())
                val x0 = cx.toInt().coerceIn(0, w - 1)
                val y0 = cy.toInt().coerceIn(0, h - 1)
                val x1 = min(w - 1, x0 + 1)
                val y1 = min(h - 1, y0 + 1)
                val tx = cx - x0
                val ty = cy - y0

                val c00 = px[y0 * w + x0]
                val c10 = px[y0 * w + x1]
                val c01 = px[y1 * w + x0]
                val c11 = px[y1 * w + x1]

                val r = lerp(
                    lerp(((c00 ushr 16) and 0xFF).toFloat(), ((c10 ushr 16) and 0xFF).toFloat(), tx),
                    lerp(((c01 ushr 16) and 0xFF).toFloat(), ((c11 ushr 16) and 0xFF).toFloat(), tx),
                    ty
                )
                val g = lerp(
                    lerp(((c00 ushr 8) and 0xFF).toFloat(), ((c10 ushr 8) and 0xFF).toFloat(), tx),
                    lerp(((c01 ushr 8) and 0xFF).toFloat(), ((c11 ushr 8) and 0xFF).toFloat(), tx),
                    ty
                )
                val b = lerp(
                    lerp((c00 and 0xFF).toFloat(), (c10 and 0xFF).toFloat(), tx),
                    lerp((c01 and 0xFF).toFloat(), (c11 and 0xFF).toFloat(), tx),
                    ty
                )
                return floatArrayOf(r, g, b)
            }

            // Clean sun-free sky curve sampled at unlit anchor points along the left column
            val skyTop = sampleBilinear(w * 0.04f, h * 0.02f)
            val skyUpper = sampleBilinear(w * 0.04f, h * 0.18f)
            val skyLower = sampleBilinear(w * 0.04f, h * 0.94f)

            fun cleanSkyAtY(fy: Float): FloatArray {
                val yn = (fy / h.toFloat()).safeClamp(0f, 1f)
                return if (yn <= 0.18f) {
                    val t = (yn / 0.18f).safeClamp(0f, 1f)
                    floatArrayOf(
                        lerp(skyTop[0], skyUpper[0], t),
                        lerp(skyTop[1], skyUpper[1], t),
                        lerp(skyTop[2], skyUpper[2], t)
                    )
                } else {
                    val t = ((yn - 0.18f) / 0.76f).safeClamp(0f, 1f)
                    floatArrayOf(
                        lerp(skyUpper[0], skyLower[0], t),
                        lerp(skyUpper[1], skyLower[1], t),
                        lerp(skyUpper[2], skyLower[2], t)
                    )
                }
            }

            val sunSrcX = w * SRC_SUN_X_NORM
            val sunSrcY = h * SRC_SUN_Y_NORM
            val srcCoreR = w * SRC_CORE_R_NORM
            val spriteCoreR = SPRITE_SIZE * SPRITE_CORE_RADIUS_FRAC
            val srcPerSpritePx = srcCoreR / spriteCoreR
            val center = (SPRITE_SIZE - 1) * 0.5f
            val maxRadiusSrc = center * srcPerSpritePx
            val featherInnerSrc = maxRadiusSrc * 0.62f

            val rightMarginStart = w - 96f
            val rightMarginEnd = w - 12f
            val topMarginStart = 76f
            val topMarginEnd = 10f

            val outPx = IntArray(SPRITE_SIZE * SPRITE_SIZE)
            for (oy in 0 until SPRITE_SIZE) {
                val dySrc = (oy - center) * srcPerSpritePx
                val rowOff = oy * SPRITE_SIZE
                for (ox in 0 until SPRITE_SIZE) {
                    val dxSrc = (ox - center) * srcPerSpritePx
                    val distSrc = hypot(dxSrc, dySrc)
                    if (distSrc >= maxRadiusSrc) {
                        outPx[rowOff + ox] = 0xFF000000.toInt()
                        continue
                    }

                    val radialFade = 1f - smoothstep(featherInnerSrc, maxRadiusSrc, distSrc)
                    val rawSx = sunSrcX + dxSrc
                    val rawSy = sunSrcY + dySrc

                    // Seamlessly mirror-blend near the right or top source borders so the aureole is 360° complete
                    val mirrorXWeight = if (rawSx > rightMarginStart) {
                        smoothstep(rightMarginStart, rightMarginEnd, rawSx)
                    } else {
                        0f
                    }
                    val mirrorYWeight = if (rawSy < topMarginStart) {
                        smoothstep(topMarginStart, topMarginEnd, rawSy)
                    } else {
                        0f
                    }

                    val directSample = sampleBilinear(rawSx, rawSy)
                    val mxSx = (sunSrcX - kotlin.math.abs(dxSrc)).safeClamp(12f, w - 12f)
                    val mySy = (sunSrcY + kotlin.math.abs(dySrc)).safeClamp(12f, h - 12f)

                    val blendedX = if (mirrorXWeight > 0.001f) {
                        val ms = sampleBilinear(mxSx, rawSy.safeClamp(12f, h - 12f))
                        floatArrayOf(
                            lerp(directSample[0], ms[0], mirrorXWeight),
                            lerp(directSample[1], ms[1], mirrorXWeight),
                            lerp(directSample[2], ms[2], mirrorXWeight)
                        )
                    } else {
                        directSample
                    }

                    val finalSample = if (mirrorYWeight > 0.001f) {
                        val effX = lerp(rawSx.safeClamp(12f, w - 12f), mxSx, mirrorXWeight)
                        val ms = sampleBilinear(effX, mySy)
                        floatArrayOf(
                            lerp(blendedX[0], ms[0], mirrorYWeight),
                            lerp(blendedX[1], ms[1], mirrorYWeight),
                            lerp(blendedX[2], ms[2], mirrorYWeight)
                        )
                    } else {
                        blendedX
                    }

                    val bg = cleanSkyAtY(lerp(rawSy.safeClamp(0f, h - 1f), mySy, mirrorYWeight))

                    // Inverse SCREEN decomposition: reproduces exact photographic sun + aureole + sunbeams
                    val sr = (((finalSample[0] - bg[0]) / (255f - bg[0]).coerceAtLeast(36f)).safeClamp(0f, 1f) * radialFade)
                    val sg = (((finalSample[1] - bg[1]) / (255f - bg[1]).coerceAtLeast(36f)).safeClamp(0f, 1f) * radialFade)
                    val sb = (((finalSample[2] - bg[2]) / (255f - bg[2]).coerceAtLeast(36f)).safeClamp(0f, 1f) * radialFade)

                    val r8 = (sr * 255f).roundToInt().safeClamp(0, 255)
                    val g8 = (sg * 255f).roundToInt().safeClamp(0, 255)
                    val b8 = (sb * 255f).roundToInt().safeClamp(0, 255)
                    outPx[rowOff + ox] = (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
                }
            }

            val sprite = Bitmap.createBitmap(SPRITE_SIZE, SPRITE_SIZE, Bitmap.Config.ARGB_8888)
            sprite.setPixels(outPx, 0, SPRITE_SIZE, 0, 0, SPRITE_SIZE, SPRITE_SIZE)
            cachedSunScreenSprite = sprite
            return sprite
        }
    }

    /**
     * Computes exact `(sunX, sunY, coreRadius, horizonY)` along the daytime arc from
     * Sunrise (`dayProgress = 0.0`, rising out of `horizonY`) -> Solar Noon (`0.5`, high apex)
     * -> Sunset (`1.0`, sinking down into `horizonY`).
     */
    fun computeSolarArcPosition(
        w: Float,
        h: Float,
        dayProgress: Float,
        solarElevation: Float,
        topReservedFraction: Float = 0f,
        horizonFraction: Float = 0.68f
    ): SolarArcPosition {
        val safeW = w.coerceAtLeast(48f)
        val safeH = h.coerceAtLeast(48f)
        val p = dayProgress.safeClamp(0f, 1f)
        val elev = solarElevation.safeClamp(0f, 1f)
        val safeTopFrac = topReservedFraction.safeClamp(0f, 0.40f)
        val safeHorizonFrac = horizonFraction.safeClamp(safeTopFrac + 0.24f, 0.92f)

        val minDim = min(safeW, safeH)
        val coreR = (minDim * 0.112f).safeClamp(10f, safeW * 0.15f)
        val horizonY = safeH * safeHorizonFrac

        // Midday apex sits cleanly below any top clock bar and matches the full-screen upper-right sun
        val minApexY = safeH * safeTopFrac + coreR * 1.65f + safeH * 0.025f
        val naturalApexY = if (safeW > safeH * 1.35f) safeH * 0.26f else safeH * 0.203f
        val apexY = max(minApexY, naturalApexY).coerceAtMost((horizonY - coreR * 1.25f).coerceAtLeast(minApexY))

        // At elevation = 0 (exact sunrise / sunset), ~65% of the glowing solar core peeks above horizonY
        val horizonSunY = horizonY + coreR * 0.25f
        val sunY = lerp(horizonSunY, apexY, elev)

        // Subtle East -> High South -> West perspective arc within the open right-hand sky stage
        val rawXFrac = lerp(0.685f, 0.805f, p)
        val middayWeight = sin(p.toDouble() * PI).toFloat().safeClamp(0f, 1f)
        val blendedXFrac = lerp(rawXFrac, SRC_SUN_X_NORM, middayWeight * 0.55f)
        val sunX = (safeW * blendedXFrac).safeClamp(
            coreR * 1.4f,
            (safeW - coreR * 1.35f).coerceAtLeast(coreR * 1.4f)
        )

        return SolarArcPosition(
            sunX = sunX,
            sunY = sunY,
            coreRadius = coreR,
            horizonY = horizonY
        )
    }

    /**
     * Step 1 (drawn beneath readability scrim): Dynamic daytime sky gradient & dawn/dusk horizon glow.
     * Supports `backdropOpacity` (`0.0f..1.0f`) so partly-sunny / cloudy-yet-sunny scenes preserve
     * the underlying 3D cumulus photography (`sky_partly_sunny_3d`) instead of wiping it out!
     */
    fun drawDaylightSkyBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        dayProgress: Float,
        solarElevation: Float,
        pos: SolarArcPosition,
        sunIntensityScale: Float = 1.0f,
        backdropOpacity: Float = 1.0f,
        suppressLeftPhotoSunFlare: Boolean = false
    ) {
        val op = backdropOpacity.safeClamp(0f, 1f)
        if (op <= 0.01f) return
        val p = dayProgress.safeClamp(0f, 1f)
        val elev = solarElevation.safeClamp(0f, 1f)
        val isMorning = p < 0.5f
        val horizonWarmth = ((0.46f - elev) / 0.46f).safeClamp(0f, 1f).pow(1.30f)
        val sunScale = sunIntensityScale.safeClamp(0.25f, 1.15f)

        // Exact azure -> cerulean -> turquoise sky tones from sky_sunny_clear_3d.jpg at midday
        val middayTop = Color.parseColor("#01367A")
        val middayUpperMid = Color.parseColor("#0B6AB8")
        val middayLowerMid = Color.parseColor("#1B9BD6")
        val middayBot = Color.parseColor("#3CC5E0")

        val twilightTop = if (isMorning) Color.parseColor("#08295E") else Color.parseColor("#091F48")
        val twilightUpperMid = if (isMorning) Color.parseColor("#1F62A6") else Color.parseColor("#24497E")
        val twilightLowerMid = if (isMorning) Color.parseColor("#DA8B6D") else Color.parseColor("#CF6A3B")
        val twilightBot = if (isMorning) Color.parseColor("#FBC27D") else Color.parseColor("#F58236")

        fun withOp(color: Int): Int = Color.argb(
            (Color.alpha(color) * op).roundToInt().safeClamp(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

        val skyTop = withOp(lerpColor(middayTop, twilightTop, horizonWarmth))
        val skyUpperMid = withOp(lerpColor(middayUpperMid, twilightUpperMid, horizonWarmth))
        val skyLowerMid = withOp(lerpColor(middayLowerMid, twilightLowerMid, horizonWarmth))
        val skyBot = withOp(lerpColor(middayBot, twilightBot, horizonWarmth))

        val hFrac = (pos.horizonY / h.coerceAtLeast(1f)).safeClamp(0.22f, 0.95f)
        val subHorizonMidColor = withOp(
            lerpColor(
                middayLowerMid,
                if (isMorning) Color.parseColor("#4A3656") else Color.parseColor("#3F2A47"),
                horizonWarmth * 0.90f
            )
        )
        val belowHorizonColor = withOp(
            lerpColor(
                middayBot,
                if (isMorning) Color.parseColor("#24223A") else Color.parseColor("#1F1B33"),
                horizonWarmth * 0.94f
            )
        )
        val subHorizonMidStop = (hFrac + 0.11f).safeClamp(hFrac + 0.02f, 0.97f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(skyTop, skyUpperMid, skyLowerMid, skyBot, subHorizonMidColor, belowHorizonColor),
                floatArrayOf(
                    0f,
                    (hFrac * 0.42f).safeClamp(0.08f, hFrac * 0.60f),
                    (hFrac * 0.80f).safeClamp(0.18f, hFrac * 0.92f),
                    hFrac,
                    subHorizonMidStop,
                    1f
                ),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        if (suppressLeftPhotoSunFlare && op < 0.90f) {
            val coverAlpha = ((1f - op) * 0.88f * 255f).roundToInt().safeClamp(0, 232)
            val cleanUpperColor = lerpColor(middayUpperMid, twilightUpperMid, horizonWarmth)
            val coreCover = Color.argb(
                coverAlpha,
                Color.red(cleanUpperColor),
                Color.green(cleanUpperColor),
                Color.blue(cleanUpperColor)
            )
            val midCover = Color.argb(
                (coverAlpha * 0.56f).roundToInt(),
                Color.red(cleanUpperColor),
                Color.green(cleanUpperColor),
                Color.blue(cleanUpperColor)
            )
            val rWash = max(w * 0.58f, h * 0.34f)
            paint.shader = RadialGradient(
                w * 0.04f,
                h * 0.14f,
                rWash,
                intArrayOf(coreCover, midCover, Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w * 0.72f, h * 0.52f, paint)
            paint.shader = null
        }

        if (horizonWarmth > 0.02f) {
            val domeRx = max(w * 0.72f, pos.coreRadius * 7.5f)
            val domeRy = max(h * 0.36f, pos.coreRadius * 4.5f)
            val peakA = (168f * horizonWarmth * sunScale * (0.45f + 0.55f * op)).roundToInt().safeClamp(0, 200)
            val midA = (94f * horizonWarmth * sunScale * (0.45f + 0.55f * op)).roundToInt().safeClamp(0, 135)
            val domeCore = if (isMorning) Color.argb(peakA, 255, 226, 142) else Color.argb(peakA, 255, 196, 108)
            val domeMid = if (isMorning) Color.argb(midA, 251, 146, 120) else Color.argb(midA, 234, 88, 36)

            canvas.save()
            canvas.translate(pos.sunX, pos.horizonY)
            canvas.scale(1f, (domeRy / domeRx.coerceAtLeast(1f)).safeClamp(0.25f, 1f))
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            paint.shader = RadialGradient(
                0f, 0f, domeRx,
                intArrayOf(domeCore, domeMid, Color.TRANSPARENT),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(0f, 0f, domeRx, paint)
            paint.shader = null
            paint.xfermode = null
            canvas.restore()
        }
    }

    /**
     * Grades a daytime overcast / cloudy / foggy sky (`sky_cloudy_3d`) with natural cool silver-slate
     * daylight luminance (preserving the underlying 3D billowing cloud deck via translucent atmospheric
     * tinting rather than painting an opaque flat wall over the clouds!).
     */
    fun drawDaytimeOvercastBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        dayProgress: Float,
        solarElevation: Float,
        pos: SolarArcPosition,
        isFog: Boolean = false,
        backdropOpacity: Float = 0.36f
    ) {
        val op = backdropOpacity.safeClamp(0f, 1f)
        val p = dayProgress.safeClamp(0f, 1f)
        val elev = solarElevation.safeClamp(0f, 1f)
        val isMorning = p < 0.5f
        val horizonWarmth = ((0.38f - elev) / 0.38f).safeClamp(0f, 1f).pow(1.35f) * 0.55f

        fun withOp(color: Int): Int = Color.argb(
            (Color.alpha(color) * op).roundToInt().safeClamp(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

        val baseTop = if (isFog) Color.parseColor("#68829B") else Color.parseColor("#4D6B88")
        val baseUpperMid = if (isFog) Color.parseColor("#869FB4") else Color.parseColor("#6E8CA8")
        val baseLowerMid = if (isFog) Color.parseColor("#A5BACB") else Color.parseColor("#8CA6BD")
        val baseBot = if (isFog) Color.parseColor("#C2D0DC") else Color.parseColor("#A6BCCF")

        val warmTint = if (isMorning) Color.parseColor("#D6A79A") else Color.parseColor("#C98E76")
        val skyTop = withOp(lerpColor(baseTop, Color.parseColor("#3E5470"), horizonWarmth))
        val skyUpperMid = withOp(lerpColor(baseUpperMid, Color.parseColor("#627894"), horizonWarmth))
        val skyLowerMid = withOp(lerpColor(baseLowerMid, warmTint, horizonWarmth * 0.70f))
        val skyBot = withOp(lerpColor(baseBot, warmTint, horizonWarmth * 0.85f))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(skyTop, skyUpperMid, skyLowerMid, skyBot),
                floatArrayOf(0f, 0.36f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        if (op > 0.01f) {
            canvas.drawRect(0f, 0f, w, h, paint)
        }
        paint.shader = null

        // Soft diffused silver-white daylight lifting the 3D cloud deck (no exposed sun disc)
        val diffR = max(w * 0.68f, pos.coreRadius * 5.6f)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        paint.shader = RadialGradient(
            pos.sunX,
            pos.sunY.coerceAtMost(h * 0.42f),
            diffR,
            intArrayOf(
                Color.argb(92, 232, 242, 252),
                Color.argb(52, 198, 216, 236),
                Color.argb(22, 168, 190, 214),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.xfermode = null
    }

    /**
     * Step 2: Composites the extracted photographic Full-Screen Sun sprite (`sky_sunny_clear_3d`)
     * at `pos` with `PorterDuff.Mode.SCREEN`, smoothly warming its color temperature near sunrise
     * and sunset. When a 3D Horizon Scene (`Mountain`, `Beach`, `Prairie`, `Statue of Liberty`) is
     * active (`occludedBy3dHorizon = true`), the 3D horizon layer naturally occludes the lower sun
     * along real mountain/hill/ocean/skyline contours instead of a flat horizontal line.
     */
    fun drawMovingFullScreenSun(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        dayProgress: Float,
        solarElevation: Float,
        pos: SolarArcPosition,
        topReservedFraction: Float = 0f,
        topBarSunBleedFraction: Float = 0f,
        sunIntensityScale: Float = 1.0f,
        shimmerPhase: Float = 0f,
        occludedBy3dHorizon: Boolean = false
    ) {
        val sprite = getPhotographicSunSprite(context) ?: return
        val p = dayProgress.safeClamp(0f, 1f)
        val elev = solarElevation.safeClamp(0f, 1f)
        val isMorning = p < 0.5f
        val horizonWarmth = ((0.46f - elev) / 0.46f).safeClamp(0f, 1f).pow(1.30f)
        val sunScale = sunIntensityScale.safeClamp(0.25f, 1.15f)
        val bleedFrac = topBarSunBleedFraction.safeClamp(0f, 1f)
        val pulse = 1.0f + 0.025f * sin(shimmerPhase * 2.0 * PI).toFloat()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
        val screenXfer = PorterDuffXfermode(PorterDuff.Mode.SCREEN)

        val clipAtHorizon = !occludedBy3dHorizon && elev < 0.48f
        val rawTopClipY = if (topReservedFraction > 0.01f) h * topReservedFraction * 0.86f else 0f
        val topClipY = if (bleedFrac >= 0.999f) 0f else rawTopClipY
        val botClipY = if (clipAtHorizon) pos.horizonY else h

        // Scale the 512x512 photographic sprite so its core matches `pos.coreRadius`
        val halfSpan = (pos.coreRadius * pulse) / (SPRITE_CORE_RADIUS_FRAC * 2f)
        val dst = RectF(
            pos.sunX - halfSpan,
            pos.sunY - halfSpan,
            pos.sunX + halfSpan,
            pos.sunY + halfSpan
        )

        fun drawSunWithGain(gainScale: Float) {
            val rGain = (1.0f + 0.06f * horizonWarmth) * sunScale * gainScale
            val gGain = (1.0f - 0.10f * horizonWarmth) * sunScale * gainScale
            val bGain = (1.0f - 0.36f * horizonWarmth) * sunScale * gainScale
            paint.colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        rGain, 0f, 0f, 0f, 0f,
                        0f, gGain, 0f, 0f, 0f,
                        0f, 0f, bGain, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            paint.xfermode = screenXfer
            canvas.drawBitmap(sprite, null, dst, paint)
            paint.colorFilter = null
            paint.xfermode = null
        }

        val saveClip = canvas.save()
        if (topClipY > 0f || clipAtHorizon) {
            canvas.clipRect(0f, topClipY, w, botClipY.coerceAtLeast(topClipY + 1f))
        }
        drawSunWithGain(1.0f)
        canvas.restoreToCount(saveClip)

        // When top time/date bar transparency is increased (+10%..+90%), progressively reveal solar glow in [0, topClipY]
        if (topClipY > 0f && bleedFrac > 0.001f) {
            val saveTop = canvas.save()
            canvas.clipRect(0f, 0f, w, topClipY.coerceAtMost(botClipY))
            drawSunWithGain(bleedFrac)
            canvas.restoreToCount(saveTop)
        }

        // Glowing atmospheric horizon rim right where the rising/setting sun meets the flat classic horizon
        if (!occludedBy3dHorizon && horizonWarmth > 0.12f) {
            val rimHalfH = (pos.coreRadius * 0.32f).safeClamp(3f, 15f)
            val rimAlpha = (135f * horizonWarmth * sunScale).roundToInt().safeClamp(0, 175)
            val rimPeak = if (isMorning) {
                Color.argb(rimAlpha, 255, 236, 170)
            } else {
                Color.argb(rimAlpha, 255, 196, 112)
            }
            paint.style = Paint.Style.FILL
            paint.xfermode = screenXfer
            paint.shader = LinearGradient(
                0f, pos.horizonY - rimHalfH, 0f, pos.horizonY + rimHalfH * 0.85f,
                intArrayOf(Color.TRANSPARENT, rimPeak, Color.TRANSPARENT),
                floatArrayOf(0f, 0.54f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, pos.horizonY - rimHalfH, w, pos.horizonY + rimHalfH * 0.85f, paint)
            paint.shader = null
            paint.xfermode = null
        }
    }
}
