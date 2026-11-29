package com.crowinnovations.skypulseweather.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import com.crowinnovations.skypulseweather.R
import com.crowinnovations.skypulseweather.domain.safeClamp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Photorealistic 3D Molten Solar Sphere & UV-Reactive Corona Renderer shared by Jetpack Compose
 * (`SkyBackdrop`) and Jetpack Glance Home-Screen Widgets (`WidgetBitmapRenderer`).
 *
 * - Decodes normalized `R.drawable.sun_molten_3d` (`512x512`, exact photosphere radius `512 / 2.56 = 200px`).
 * - Renders a dual-layer counter-advecting 3D spherical molten plasma core so the center of the Sun
 *   has a living, churning liquid-magma look rather than flat glare or static speckles.
 * - Gradually scales molten core incandescence, chromospheric rim brilliance, curling solar
 *   prominences, and crepuscular coronal rays across `UV 1` -> `UV 11+`.
 */
object SolarBitmapRenderer {

    const val SOLAR_CANVAS_MULTIPLIER = 3.10f
    private const val NORM_EXTENT_RATIO = 1.28f

    private class SolarTexData(
        val size: Int,
        val lum: FloatArray
    )

    @Volatile
    private var cachedTex: SolarTexData? = null

    private val sunBitmapCache = object : LruCache<String, Bitmap>(28) {}

    private fun getSolarTex(context: Context): SolarTexData? {
        cachedTex?.let { return it }
        synchronized(this) {
            cachedTex?.let { return it }
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeResource(
                context.applicationContext.resources,
                R.drawable.sun_molten_3d,
                opts
            ) ?: return null
            val s = min(bmp.width, bmp.height)
            val px = IntArray(s * s)
            bmp.getPixels(px, 0, s, 0, 0, s, s)
            bmp.recycle()

            val lumArr = FloatArray(s * s)
            for (i in px.indices) {
                val c = px[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                lumArr[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
            return SolarTexData(s, lumArr).also { cachedTex = it }
        }
    }

    /**
     * Maps live `uvIndex` (`0..11+`, defaulting to `3.0` if `< 0` or non-finite) to:
     * - `first` (`uvLin` in `[0f, 1f]`): linear progress from `UV 1.0` to `UV 11.5`
     * - `second` (`uvCurve` in `[0f, 1f]`): smooth convex `uvLin^1.38` ramp so intensity builds slowly and steadily.
     */
    fun computeUvProgression(uvIndex: Double): Pair<Float, Float> {
        val safeUv = if (uvIndex.isFinite() && uvIndex >= 0.0) uvIndex else 3.0
        val uvLin = ((safeUv - 1.0) / 10.5).safeClamp(0.0, 1.0).toFloat()
        val uvCurve = uvLin.pow(1.38f).safeClamp(0f, 1f)
        return uvLin to uvCurve
    }

    /**
     * Pure blackbody-inspired molten solar color ramp `[0..1.25]` -> packed `RGB` floats `[0..1]`:
     * - `0.00`: Deep glowing liquid lava crimson-orange (`#C83E06`, never dark brown/black)
     * - `0.42`: Fiery molten tangerine-amber (`#F46D0B`)
     * - `0.78`: Luminous liquid solar gold (`#FDBB24`)
     * - `1.00+`: Incandescent white-gold solar heart (`#FFF7AE` -> `#FFFFFF` at high UV core fissures)
     */
    internal fun mapMoltenHeatToRgb(tVal: Float, uvCurve: Float): Triple<Float, Float, Float> {
        val clamped = tVal.safeClamp(0f, 1.25f)
        return when {
            clamped < 0.42f -> {
                val k = clamped / 0.42f
                Triple(
                    0.78f + (0.96f - 0.78f) * k,
                    0.24f + (0.43f - 0.24f) * k,
                    0.03f + (0.05f - 0.03f) * k
                )
            }
            clamped < 0.78f -> {
                val k = (clamped - 0.42f) / 0.36f
                Triple(
                    0.96f + (1.00f - 0.96f) * k,
                    0.43f + (0.76f - 0.43f) * k,
                    0.05f + (0.16f - 0.05f) * k
                )
            }
            else -> {
                val k = ((clamped - 0.78f) / 0.42f).safeClamp(0f, 1f)
                Triple(
                    1.00f,
                    0.76f + (0.98f - 0.76f) * k,
                    0.16f + ((0.64f + 0.30f * uvCurve) - 0.16f) * k
                )
            }
        }
    }

    /**
     * Renders a cached `ARGB_8888` 3D Molten Sun sprite whose total width/height is
     * `discDiameterPx * SOLAR_CANVAS_MULTIPLIER` so outer corona, curling prominences, and UV rays
     * never clip against bitmap bounds.
     */
    fun renderMoltenSunBitmap(
        context: Context,
        uvIndex: Double,
        discDiameterPx: Int = 152,
        phaseStep: Int = 0,
        totalPhaseSteps: Int = 8
    ): Bitmap {
        val safeDia = discDiameterPx.safeClamp(44, 224)
        val safeTotalSteps = totalPhaseSteps.coerceAtLeast(1)
        val safeStep = ((phaseStep % safeTotalSteps) + safeTotalSteps) % safeTotalSteps
        val (uvLin, uvCurve) = computeUvProgression(uvIndex)
        val uvBucket = (uvLin * 22f).roundToInt()

        val cacheKey = "$safeDia:$uvBucket:$safeStep:$safeTotalSteps"
        sunBitmapCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
        }

        val tex = getSolarTex(context)
        val canvasSize = (safeDia * SOLAR_CANVAS_MULTIPLIER).roundToInt().coerceAtLeast(96)
        val half = canvasSize * 0.5f
        val rad = safeDia * 0.5f

        val texSize = tex?.size ?: 0
        val texLum = tex?.lum
        val tHalf = texSize * 0.5f
        val tDiscR = texSize / (2f * NORM_EXTENT_RATIO)

        val phase = safeStep.toFloat() / safeTotalSteps.toFloat()
        val ang = phase * 2f * PI.toFloat()
        val rotA = 0.11f * sin(ang)
        val cosA = cos(rotA)
        val sinA = sin(rotA)
        val rotB = -0.14f * cos(ang)
        val cosB = cos(rotB)
        val sinB = sin(rotB)
        val pulse = 0.5f + 0.5f * sin(ang)

        val coronaReach = 1.18f + 1.60f * uvCurve
        val coronaDenom = (coronaReach - 0.90f).coerceAtLeast(0.02f)
        val maxOuterR = max(coronaReach, if (uvLin > 0.18f) 2.75f else coronaReach)

        val innerR = 1.00f
        val innerG = 0.78f + 0.16f * uvCurve
        val innerB = 0.24f + 0.34f * uvCurve
        val midR = 0.99f
        val midG = 0.52f + 0.14f * uvCurve
        val midB = 0.09f + 0.10f * uvCurve
        val outRc = 0.92f
        val outGc = 0.38f
        val outBc = 0.05f

        val hasBeams = uvLin > 0.18f
        val uvBeamScale = if (hasBeams) ((uvLin - 0.18f) / 0.82f).pow(1.55f) else 0f
        val phaseS1 = 0.35f + 0.35f * sin(ang)
        val phaseS2 = -1.15f - 0.30f * cos(ang)
        val phaseS3 = 2.10f + 0.25f * sin(ang)

        val outPixels = IntArray(canvasSize * canvasSize)
        var pIdx = 0

        for (y in 0 until canvasSize) {
            val dy = (y - half) / rad
            val dy2 = dy * dy
            for (x in 0 until canvasSize) {
                val dx = (x - half) / rad
                val r2 = dx * dx + dy2
                if (r2 > maxOuterR * maxOuterR) {
                    pIdx++
                    continue
                }
                val r = sqrt(r2)

                // 1. Gradual UV Corona + Crepuscular Rays
                val ct = ((r - 0.90f) / coronaDenom).safeClamp(0f, 1f)
                val oneMinusCt = 1f - ct
                val cFall = exp(-ct * (4.8f - 1.75f * uvCurve)) * oneMinusCt * sqrt(oneMinusCt)

                var beam = 0f
                if (hasBeams && r > 0.94f && r < 2.75f) {
                    val theta = atan2(dy, dx)
                    val s1 = sin(theta * 11f + phaseS1)
                    val s2 = sin(theta * 7f + phaseS2)
                    val s3 = sin(theta * 17f + phaseS3)
                    val rayMod = 0.48f * (s1 * s1) + 0.34f * (s2 * s2) + 0.18f * (s3 * s3)
                    val fadeR = ((2.75f - r) / 1.80f).safeClamp(0f, 1f)
                    beam = (0.45f * uvBeamScale) * rayMod *
                        exp(-max(0f, r - 0.97f) * (2.60f - 0.85f * uvCurve)) * fadeR
                }

                val glowA = min(0.86f, cFall * (0.10f + 0.56f * uvCurve * (0.94f + 0.06f * pulse)) + beam)

                val bm = ((r - 0.95f) / 0.80f).safeClamp(0f, 1f)
                val bo = ((r - 1.50f) / 1.15f).safeClamp(0f, 1f)
                var gr = innerR * (1f - bm) + midR * bm
                var gg = innerG * (1f - bm) + midG * bm
                var gb = innerB * (1f - bm) + midB * bm
                gr = gr * (1f - bo) + outRc * bo
                gg = gg * (1f - bo) + outGc * bo
                gb = gb * (1f - bo) + outBc * bo

                var fr = gr
                var fg = gg
                var fb = gb
                var fa = glowA

                // 2. Outer Curling Chromospheric Prominences (0.985 <= r <= 1.26)
                if (texLum != null && r >= 0.985f && r <= 1.26f) {
                    val sxP = (tHalf + dx * tDiscR).toInt()
                    val syP = (tHalf + dy * tDiscR).toInt()
                    if (sxP in 0 until texSize && syP in 0 until texSize) {
                        val tlum = texLum[syP * texSize + sxP]
                        val pfade = ((1.26f - r) / 0.275f).safeClamp(0f, 1f)
                        val pa = ((tlum - 0.045f) * (0.35f + 1.65f * uvCurve)).safeClamp(0f, 1f) * pfade * sqrt(pfade)
                        if (pa > 0.004f) {
                            val pr = 1.0f
                            val pg = min(1.0f, 0.54f + 0.36f * tlum + 0.12f * uvCurve)
                            val pb = min(1.0f, 0.12f + 0.28f * tlum + 0.16f * uvCurve)
                            val ca = fa + pa * (1f - fa)
                            fr = (pr * pa + fr * fa * (1f - pa)) / ca
                            fg = (pg * pa + fg * fa * (1f - pa)) / ca
                            fb = (pb * pa + fb * fa * (1f - pa)) / ca
                            fa = ca
                        }
                    }
                }

                // 3. True 3D Molten Solar Sphere + Subsurface Churning Liquid-Fire Heart (r <= 1.015)
                if (r <= 1.015f) {
                    val rc = min(1f, r)
                    val mu = sqrt(max(0f, 1f - rc * rc))
                    val coreFocus = mu * sqrt(mu) * sqrt(sqrt(mu)) // ~mu^1.75 concentrated in 3D center

                    var luma = 0.55f
                    var lumb = 0.50f
                    if (texLum != null && texSize > 0) {
                        val radialBoil = 1f - 0.045f * coreFocus * sin(ang + r * 5f)
                        val ax = (dx * cosA - dy * sinA) * radialBoil
                        val ay = (dx * sinA + dy * cosA) * radialBoil
                        val sxa = (tHalf + ax * tDiscR).toInt().coerceIn(0, texSize - 1)
                        val sya = (tHalf + ay * tDiscR).toInt().coerceIn(0, texSize - 1)
                        luma = texLum[sya * texSize + sxa]

                        val subZoom = 0.78f + 0.05f * cos(ang - r * 4.2f)
                        val bx = (-dx * cosB - dy * sinB) * subZoom
                        val by = (dx * sinB - dy * cosB) * subZoom
                        val sxb = (tHalf + bx * tDiscR).toInt().coerceIn(0, texSize - 1)
                        val syb = (tHalf + by * tDiscR).toInt().coerceIn(0, texSize - 1)
                        lumb = texLum[syb * texSize + sxb]
                    }

                    val deepMagma = 0.62f * luma + 0.38f * lumb
                    val moltenFissure = ((luma * lumb * 1.65f - 0.18f) / 0.62f).safeClamp(0f, 1f) *
                        (0.35f + 0.65f * coreFocus)

                    val fluidWave = (
                        0.5f +
                            0.28f * sin(dx * 7.5f + sin(dy * 6.0f + ang)) +
                            0.22f * cos(dy * 8.2f - cos(dx * 5.5f - ang))
                        ).safeClamp(0f, 1f)
                    val moltenVein = (fluidWave * fluidWave) * coreFocus * (0.32f + 0.45f * uvCurve)

                    val heat = (deepMagma * (0.82f + 0.28f * uvCurve) + 0.34f * moltenFissure + 0.22f * moltenVein)
                        .safeClamp(0f, 1.35f)
                    val limbTemp = (0.58f + 0.42f * mu.pow(0.72f - 0.18f * uvCurve)) * (0.84f + 0.22f * uvCurve)
                    val tVal = (heat * limbTemp).safeClamp(0f, 1.25f)

                    val (baseR, baseG, baseB) = mapMoltenHeatToRgb(tVal, uvCurve)
                    var sr = baseR
                    var sg = baseG
                    var sb = baseB

                    val rHeart = r / 0.46f
                    val heartGlow = exp(-(rHeart * rHeart)) * (0.10f + 0.26f * uvCurve) * (0.90f + 0.10f * pulse)
                    sr = min(1f, sr + heartGlow)
                    sg = min(1f, sg + heartGlow * 0.88f)
                    sb = min(1f, sb + heartGlow * (0.32f + 0.36f * uvCurve))

                    val drRim = (r - 0.974f) / 0.026f
                    val rim = exp(-(drRim * drRim)) * (0.16f + 0.46f * uvCurve)
                    sr = min(1f, sr + rim)
                    sg = min(1f, sg + rim * 0.86f)
                    sb = min(1f, sb + rim * (0.30f + 0.28f * uvCurve))

                    val da = ((1.014f - r) / 0.028f).safeClamp(0f, 1f)
                    val ca = fa * (1f - da) + da
                    if (ca > 1e-4f) {
                        fr = (sr * da + fr * fa * (1f - da)) / ca
                        fg = (sg * da + fg * fa * (1f - da)) / ca
                        fb = (sb * da + fb * fa * (1f - da)) / ca
                        fa = ca
                    }
                }

                if (fa > 0.002f) {
                    val aInt = (fa.safeClamp(0f, 1f) * 255f).roundToInt()
                    val rInt = (fr.safeClamp(0f, 1f) * 255f).roundToInt()
                    val gInt = (fg.safeClamp(0f, 1f) * 255f).roundToInt()
                    val bInt = (fb.safeClamp(0f, 1f) * 255f).roundToInt()
                    outPixels[pIdx] = Color.argb(aInt, rInt, gInt, bInt)
                }
                pIdx++
            }
        }

        val outBmp = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(outPixels, 0, canvasSize, 0, 0, canvasSize, canvasSize)
        sunBitmapCache.put(cacheKey, outBmp)
        return outBmp
    }
}
