package com.crowinnovations.skypulseweather.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.crowinnovations.skypulseweather.data.local.UserPreferencesRepository
import com.crowinnovations.skypulseweather.domain.BackingTone
import com.crowinnovations.skypulseweather.domain.DailyForecastItem
import com.crowinnovations.skypulseweather.domain.DisplayFontStyle
import com.crowinnovations.skypulseweather.domain.DisplayTextColor
import com.crowinnovations.skypulseweather.domain.HourlyForecastItem
import com.crowinnovations.skypulseweather.domain.LunarPhaseCalculator
import com.crowinnovations.skypulseweather.domain.MoonPhaseInfo
import com.crowinnovations.skypulseweather.domain.TempUnit
import com.crowinnovations.skypulseweather.domain.WeatherAlert
import com.crowinnovations.skypulseweather.domain.WeatherSnapshot
import com.crowinnovations.skypulseweather.domain.WindUnit
import com.crowinnovations.skypulseweather.domain.safeClamp
import com.crowinnovations.skypulseweather.ui.theme.SkyPalette

@Composable
fun GlassCard(
    palette: SkyPalette,
    modifier: Modifier = Modifier,
    surfaceColorOverride: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    val baseModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(surfaceColorOverride ?: palette.cardSurface)
    val cardModifier = if (palette.cardBorder.alpha >= 0.005f) {
        baseModifier.border(width = 1.dp, color = palette.cardBorder, shape = shape)
    } else {
        baseModifier
    }
    Box(
        modifier = cardModifier.padding(contentPadding)
    ) {
        content()
    }
}

internal fun resolveForecastOutlineScale(transparencyPct: Int): Float {
    val defPct = UserPreferencesRepository.DEFAULT_FORECAST_TRANSPARENCY_PCT
    val safePct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    return if (safePct <= defPct) {
        1f
    } else {
        ((100 - safePct).toFloat() / (100 - defPct).coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
    }
}

internal fun resolveForecastCardSurfaceColor(
    palette: SkyPalette,
    transparencyPct: Int,
    backingTone: BackingTone = BackingTone.DEFAULT
): Color {
    val baseSurface = when (backingTone) {
        BackingTone.DEFAULT -> palette.cardSurface
        BackingTone.DARKEN -> Color(0xFF040914).copy(
            alpha = (palette.cardSurface.alpha + 0.14f).safeClamp(0.24f, 0.96f)
        )
        BackingTone.LIGHTEN -> Color(0xFFEFF6FF).copy(
            alpha = (palette.cardSurface.alpha * 0.72f).safeClamp(0.20f, 0.88f)
        )
    }
    val defPct = UserPreferencesRepository.DEFAULT_FORECAST_TRANSPARENCY_PCT
    val safePct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    if (safePct == defPct) return baseSurface
    val adjustedAlpha = if (safePct < defPct) {
        val t = (safePct.toFloat() / defPct.coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
        (1.0f + (baseSurface.alpha - 1.0f) * t).safeClamp(0f, 1f)
    } else {
        val t = ((safePct - defPct).toFloat() / (100 - defPct).coerceAtLeast(1).toFloat()).safeClamp(0f, 1f)
        (baseSurface.alpha * (1.0f - t)).safeClamp(0f, 1f)
    }
    return baseSurface.copy(alpha = adjustedAlpha)
}

internal fun resolveEffectiveForecastPalette(
    palette: SkyPalette,
    transparencyPct: Int,
    backingTone: BackingTone
): SkyPalette {
    val surface = resolveForecastCardSurfaceColor(palette, transparencyPct, backingTone)
    val outlineScale = resolveForecastOutlineScale(transparencyPct)
    return when {
        backingTone == BackingTone.LIGHTEN && surface.alpha >= 0.45f -> palette.copy(
            cardSurface = surface,
            cardBorder = Color(0xB3FFFFFF).copy(alpha = (0xB3 / 255f) * outlineScale),
            primaryText = Color(0xFF0B1324),
            secondaryText = Color(0xFF334155),
            accent = Color(0xFF0284C7)
        )
        backingTone == BackingTone.DARKEN -> palette.copy(
            cardSurface = surface,
            cardBorder = Color(0x45FFFFFF).copy(alpha = (0x45 / 255f) * outlineScale),
            primaryText = Color(0xFFF8FAFC),
            secondaryText = Color(0xFFDCE7F5),
            accent = Color(0xFF38BDF8)
        )
        palette.cardSurface.red > 0.80f && surface.alpha < 0.35f -> palette.copy(
            cardSurface = surface,
            cardBorder = palette.cardBorder.copy(alpha = palette.cardBorder.alpha * outlineScale),
            primaryText = Color(0xFFF8FAFC),
            secondaryText = Color(0xFFDCE7F5),
            accent = Color(0xFF7DD3FC)
        )
        else -> palette.copy(
            cardSurface = surface,
            cardBorder = palette.cardBorder.copy(alpha = palette.cardBorder.alpha * outlineScale)
        )
    }
}

@Composable
fun HeroWeatherSection(
    snapshot: WeatherSnapshot,
    tempUnit: TempUnit,
    windUnit: WindUnit = WindUnit.MPH,
    solarEventLine: String = "",
    moonPhaseOverride: MoonPhaseInfo? = null,
    tempFontSizeSp: Float = UserPreferencesRepository.DEFAULT_FULL_SCREEN_TEMP_FONT_SP,
    tempFontStyle: DisplayFontStyle = DisplayFontStyle.DEFAULT,
    tempTextColorArgb: Int = DisplayTextColor.WHITE.argb,
    palette: SkyPalette,
    reserveRightCelestialStage: Boolean = true,
    modifier: Modifier = Modifier
) {
    val currentFormatted = tempUnit.format(snapshot.currentTempCelsius)
    val feelsFormatted = tempUnit.format(snapshot.feelsLikeCelsius)
    val highFormatted = tempUnit.format(snapshot.highCelsius)
    val lowFormatted = tempUnit.format(snapshot.lowCelsius)
    val safeHumidity = snapshot.humidityPercent.safeClamp(0, 100)
    val moonPhase = moonPhaseOverride ?: remember(snapshot.fetchedAtMillis) {
        LunarPhaseCalculator.calculate()
    }
    val heroShadow = Shadow(
        color = Color(0xC8030813),
        offset = Offset(0f, 3f),
        blurRadius = 14f
    )
    val safeTempPrefSp = tempFontSizeSp.safeClamp(
        UserPreferencesRepository.MIN_FULL_SCREEN_TEMP_FONT_SP,
        UserPreferencesRepository.MAX_FULL_SCREEN_TEMP_FONT_SP
    )
    val heroMaxSp = (safeTempPrefSp * 2.35f).safeClamp(44f, 176f).sp
    val heroMinSp = (safeTempPrefSp * 0.90f).safeClamp(18f, 64f).sp
    val heroFontFamily = when (tempFontStyle) {
        DisplayFontStyle.SERIF -> FontFamily.Serif
        DisplayFontStyle.MONO -> FontFamily.Monospace
        DisplayFontStyle.DEFAULT, DisplayFontStyle.ITALIC -> FontFamily.SansSerif
    }
    val heroFontStyle = if (tempFontStyle == DisplayFontStyle.ITALIC) {
        FontStyle.Italic
    } else {
        FontStyle.Normal
    }
    val heroTempColor = Color(tempTextColorArgb or 0xFF000000.toInt())

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        val hasUpperRightCelestial = !snapshot.isDay ||
            snapshot.condition == com.crowinnovations.skypulseweather.domain.WeatherCondition.CLEAR_DAY ||
            snapshot.condition == com.crowinnovations.skypulseweather.domain.WeatherCondition.PARTLY_CLOUDY_DAY
        val rightStageWidth = if (reserveRightCelestialStage && hasUpperRightCelestial) {
            (maxWidth * 0.34f).coerceAtLeast(96.dp)
        } else {
            8.dp
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    AutoFitSingleLineText(
                        text = currentFormatted,
                        color = heroTempColor,
                        maxFontSize = heroMaxSp,
                        minFontSize = heroMinSp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontFamily = heroFontFamily,
                            fontStyle = heroFontStyle,
                            shadow = heroShadow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    // Outside Humidity displayed directly below the temperature degrees
                    AutoFitSingleLineText(
                        text = "Humidity $safeHumidity%",
                        color = Color(0xFFBAE6FD),
                        maxFontSize = 19.sp,
                        minFontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium.copy(shadow = heroShadow),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.width(rightStageWidth))
            }

            Spacer(modifier = Modifier.height(4.dp))

            AutoFitSingleLineText(
                text = "${snapshot.conditionLabel}  ·  Feels like $feelsFormatted  ·  H: $highFormatted / L: $lowFormatted",
                color = Color(0xFFF8FAFC),
                maxFontSize = 15.sp,
                minFontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleSmall.copy(shadow = heroShadow),
                modifier = Modifier.fillMaxWidth()
            )

            val windAndUvLine = snapshot.formatWindAndUvLine(windUnit = windUnit, compact = false)
            if (windAndUvLine.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                AutoFitSingleLineText(
                    text = windAndUvLine,
                    color = Color(0xFFE2E8F0),
                    maxFontSize = 13.5.sp,
                    minFontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge.copy(shadow = heroShadow),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!snapshot.isDay) {
                Spacer(modifier = Modifier.height(2.dp))
                AutoFitSingleLineText(
                    text = "${moonPhase.phaseName} · ${moonPhase.illuminationPercent}% illuminated",
                    color = Color(0xFFBAE6FD),
                    maxFontSize = 13.sp,
                    minFontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium.copy(shadow = heroShadow),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (solarEventLine.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                AutoFitSingleLineText(
                    text = solarEventLine,
                    color = Color(0xFFE2E8F0),
                    maxFontSize = 12.5.sp,
                    minFontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium.copy(shadow = heroShadow),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SevereAlertsBanner(
    alerts: List<WeatherAlert>,
    modifier: Modifier = Modifier
) {
    if (alerts.isEmpty()) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    val primaryAlert = alerts.first()
    val extraCount = alerts.size - 1
    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xD9451A03))
            .border(1.dp, Color(0x99F59E0B), shape)
            .clickable { expanded = !expanded }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = "Weather Alert",
                tint = Color(0xFFFBBF24),
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            SingleLineText(
                text = if (extraCount > 0) {
                    "${primaryAlert.event} (+$extraCount more)"
                } else {
                    "${primaryAlert.event} · ${primaryAlert.severity}"
                },
                color = Color(0xFFFEF3C7),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse alert" else "Expand alert",
                tint = Color(0xFFFDE68A)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                alerts.forEachIndexed { idx, alert ->
                    if (idx > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = Color(0x44FDE68A)
                        )
                    }
                    Text(
                        text = alert.headline,
                        color = Color(0xFFFDE68A),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (alert.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = alert.description.trim(),
                            color = Color(0xFFFEF3C7),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (alert.instruction.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Action: ${alert.instruction.trim()}",
                            color = Color(0xFFFCD34D),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HourlyForecastCard(
    hourly: List<HourlyForecastItem>,
    tempUnit: TempUnit,
    palette: SkyPalette,
    transparencyPct: Int = UserPreferencesRepository.DEFAULT_FORECAST_TRANSPARENCY_PCT,
    backingTone: BackingTone = BackingTone.DEFAULT,
    fontSizeSp: Float = UserPreferencesRepository.DEFAULT_FORECAST_FONT_SP,
    modifier: Modifier = Modifier
) {
    if (hourly.isEmpty()) return

    val safeFontSp = fontSizeSp.safeClamp(
        UserPreferencesRepository.MIN_FORECAST_FONT_SP,
        UserPreferencesRepository.MAX_FORECAST_FONT_SP
    )
    // Fixed 12sp typography baseline so changing DEFAULT_FORECAST_FONT_SP never shifts rendered sp sizes
    val deltaSp = safeFontSp - 12.0f
    val defPct = UserPreferencesRepository.DEFAULT_FORECAST_TRANSPARENCY_PCT
    val safeTrPct = transparencyPct.safeClamp(
        UserPreferencesRepository.MIN_TRANSPARENCY_PCT,
        UserPreferencesRepository.MAX_TRANSPARENCY_PCT
    )
    val outlineScale = resolveForecastOutlineScale(safeTrPct)
    val effPalette = resolveEffectiveForecastPalette(palette, safeTrPct, backingTone)
    val pillBaseColor = Color(effPalette.cardBorder.red, effPalette.cardBorder.green, effPalette.cardBorder.blue, 1f)
    val pillAlpha = if (safeTrPct < defPct) {
        (0.14f + 0.08f * ((defPct - safeTrPct).toFloat() / defPct.coerceAtLeast(1).toFloat())).safeClamp(0f, 0.30f)
    } else {
        (0.14f * outlineScale).safeClamp(0f, 0.14f)
    }
    val headerStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = (12f + deltaSp.safeClamp(-4f, 4f) * 0.45f).coerceAtLeast(9f).sp
    )
    val subHeaderStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = (11f + deltaSp.safeClamp(-3f, 3f) * 0.35f).coerceAtLeast(8.5f).sp
    )
    val hourTextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = (11f + deltaSp).coerceAtLeast(6.5f).sp
    )
    val precipTextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = (11f + deltaSp * 0.85f).coerceAtLeast(6.5f).sp
    )
    val tempTextStyle = MaterialTheme.typography.titleSmall.copy(
        fontSize = (14f + deltaSp).coerceAtLeast(8.5f).sp
    )
    val pillMinWidthDp = (60f + deltaSp * 4.5f).coerceAtLeast(44f).dp
    val pillMinHeightDp = (78f + deltaSp * 5.5f).coerceAtLeast(56f).dp
    val iconSizeDp = (27f + deltaSp * 0.9f).coerceAtLeast(18f).dp

    GlassCard(
        palette = effPalette,
        surfaceColorOverride = effPalette.cardSurface,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = effPalette.secondaryText,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                SingleLineText(
                    text = "HOURLY FORECAST",
                    color = effPalette.secondaryText,
                    style = headerStyle,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                SingleLineText(
                    text = "Next 24h",
                    color = effPalette.secondaryText,
                    style = subHeaderStyle
                )
            }

            Spacer(modifier = Modifier.height(5.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(hourly, key = { it.isoTime }) { item ->
                    Column(
                        modifier = Modifier
                            .widthIn(min = pillMinWidthDp)
                            .heightIn(min = pillMinHeightDp)
                            .let { m ->
                                if (pillAlpha >= 0.004f) {
                                    m.clip(RoundedCornerShape(14.dp))
                                        .background(pillBaseColor.copy(alpha = pillAlpha))
                                } else {
                                    m
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        SingleLineText(
                            text = item.displayHour,
                            color = effPalette.primaryText,
                            style = hourTextStyle,
                            fontWeight = if (item.displayHour == "Now") FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )

                        WeatherIllustration(
                            condition = item.condition,
                            isDay = item.isDay,
                            size = iconSizeDp
                        )

                        SingleLineText(
                            text = if (item.precipProbability > 0) "${item.precipProbability}%" else " ",
                            color = effPalette.accent,
                            style = precipTextStyle,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )

                        SingleLineText(
                            text = tempUnit.format(item.tempCelsius),
                            color = effPalette.primaryText,
                            style = tempTextStyle,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FiveDayForecastCard(
    daily: List<DailyForecastItem>,
    tempUnit: TempUnit,
    palette: SkyPalette,
    transparencyPct: Int = UserPreferencesRepository.DEFAULT_FORECAST_TRANSPARENCY_PCT,
    backingTone: BackingTone = BackingTone.DEFAULT,
    fontSizeSp: Float = UserPreferencesRepository.DEFAULT_FORECAST_FONT_SP,
    modifier: Modifier = Modifier
) {
    val tenDays = daily.take(10)
    if (tenDays.isEmpty()) return

    val safeFontSp = fontSizeSp.safeClamp(
        UserPreferencesRepository.MIN_FORECAST_FONT_SP,
        UserPreferencesRepository.MAX_FORECAST_FONT_SP
    )
    // Fixed 12sp typography baseline so changing DEFAULT_FORECAST_FONT_SP never shifts rendered sp sizes
    val deltaSp = safeFontSp - 12.0f
    val outlineScale = resolveForecastOutlineScale(transparencyPct)
    val effPalette = resolveEffectiveForecastPalette(palette, transparencyPct, backingTone)
    val dividerBaseColor = Color(effPalette.cardBorder.red, effPalette.cardBorder.green, effPalette.cardBorder.blue, 1f)
    val dividerAlpha = (0.30f * outlineScale).safeClamp(0f, 0.30f)
    val overallMin = tenDays.minOf { it.lowCelsius }
    val overallMax = tenDays.maxOf { it.highCelsius }
    val safeSpan = (overallMax - overallMin).coerceAtLeast(1.0)
    val fontScaleFactor = LocalDensity.current.fontScale.safeClamp(1f, 1.35f)
    val hasAnyHighPrecipDay = tenDays.any { it.showRainPercentBesideCloud }
    val headerLabel = if (tenDays.size > 5) "${tenDays.size}-DAY FORECAST" else "5-DAY FORECAST"
    val headerStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = (12f + deltaSp.safeClamp(-4f, 4f) * 0.4f).coerceAtLeast(9f).sp
    )
    val subHeaderStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = (11f + deltaSp.safeClamp(-3f, 2f) * 0.35f).coerceAtLeast(8.5f).sp
    )
    val hiLoMaxFloat = (14f + deltaSp).coerceAtLeast(8.5f)
    val precipMaxFloat = (11f + deltaSp * 0.85f).coerceAtLeast(6.5f)
    val dateMaxFloat = (11.8f + deltaSp).coerceAtLeast(7.0f)
    val hiLoMaxSp = hiLoMaxFloat.sp
    val hiLoMinSp = minOf(10f, hiLoMaxFloat).sp
    val precipMaxSp = precipMaxFloat.sp
    val precipMinSp = minOf(8.5f, precipMaxFloat).sp
    val dateMaxSp = dateMaxFloat.sp
    val dateMinSp = minOf(8.5f, dateMaxFloat).sp
    val rowMinHeightDp = (34f + deltaSp * 2.8f).coerceAtLeast(22f).dp
    val trackHeightDp = (5f + deltaSp * 0.4f).coerceAtLeast(3.5f).dp

    GlassCard(
        palette = effPalette,
        surfaceColorOverride = effPalette.cardSurface,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val rowWidthDp = maxWidth.value.coerceAtLeast(220f)
            val rawDateW = (68f + deltaSp * 4.5f).coerceAtLeast(46f) * fontScaleFactor
            val rawIconW = if (hasAnyHighPrecipDay) {
                (58f + deltaSp * 3.1f).coerceAtLeast(40f) * fontScaleFactor
            } else {
                (28f + deltaSp * 0.9f).coerceAtLeast(20f)
            }
            val rawRightW = (86f + deltaSp * 4.5f).coerceAtLeast(56f) * fontScaleFactor
            val minBarAndGaps = if (rowWidthDp >= 310f) 34f else 22f
            val maxCombinedCols = (rowWidthDp - minBarAndGaps).coerceAtLeast(180f)
            val rawSum = (rawDateW + rawIconW + rawRightW).coerceAtLeast(1f)
            val colScale = (maxCombinedCols / rawSum).safeClamp(0.45f, 1f)
            val dateColWidth = (rawDateW * colScale).dp
            val iconColWidth = (rawIconW * colScale).dp
            val rightColWidth = (rawRightW * colScale).dp
            val iconSizeDp = ((24f + deltaSp * 0.8f).coerceAtLeast(16f) * colScale.safeClamp(0.75f, 1f)).dp

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = effPalette.secondaryText,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    SingleLineText(
                        text = headerLabel,
                        color = effPalette.secondaryText,
                        style = headerStyle,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    SingleLineText(
                        text = "Open-Meteo · NWS",
                        color = effPalette.secondaryText.copy(alpha = 0.72f),
                        style = subHeaderStyle
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                tenDays.forEachIndexed { idx, day ->
                    if (idx > 0) {
                        if (dividerAlpha >= 0.004f) {
                            HorizontalDivider(
                                color = dividerBaseColor.copy(alpha = dividerAlpha)
                            )
                        } else {
                            Spacer(modifier = Modifier.height(1.dp))
                        }
                    }

                    val startFraction = ((day.lowCelsius - overallMin) / safeSpan)
                        .toFloat()
                        .safeClamp(0f, 0.92f)
                    val endFraction = ((day.highCelsius - overallMin) / safeSpan)
                        .toFloat()
                        .safeClamp((startFraction + 0.08f).safeClamp(0f, 1f), 1f)

                    val hiVal = tempUnit.convert(day.highCelsius)
                    val loVal = tempUnit.convert(day.lowCelsius)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = rowMinHeightDp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AutoFitSingleLineText(
                            text = day.monthDayWeekLabel,
                            color = effPalette.primaryText,
                            maxFontSize = dateMaxSp,
                            minFontSize = dateMinSp,
                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(dateColWidth)
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        Row(
                            modifier = Modifier.width(iconColWidth),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WeatherIllustration(
                                condition = day.condition,
                                size = iconSizeDp
                            )
                            if (day.showRainPercentBesideCloud) {
                                Spacer(modifier = Modifier.width(3.dp))
                                AutoFitSingleLineText(
                                    text = "${day.precipProbability.safeClamp(0, 100)}%",
                                    color = effPalette.accent,
                                    maxFontSize = precipMaxSp,
                                    minFontSize = precipMinSp,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(5.dp))

                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(trackHeightDp)
                        ) {
                            val trackW = size.width
                            val trackH = size.height
                            if (trackW > 0f && trackH > 0f) {
                                val r = CornerRadius(trackH / 2f, trackH / 2f)
                                drawRoundRect(
                                    color = effPalette.secondaryText.copy(alpha = 0.22f),
                                    size = Size(trackW, trackH),
                                    cornerRadius = r
                                )
                                val barLeft = (trackW * startFraction).safeClamp(0f, trackW)
                                val barRight = (trackW * endFraction).safeClamp(barLeft, trackW)
                                val barWidth = (barRight - barLeft).coerceAtLeast(trackH)
                                    .safeClamp(0f, (trackW - barLeft).coerceAtLeast(0f))
                                if (barWidth > 0f) {
                                    drawRoundRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color(0xFF38BDF8), Color(0xFFFBBF24)),
                                            startX = barLeft,
                                            endX = barLeft + barWidth
                                        ),
                                        topLeft = Offset(barLeft, 0f),
                                        size = Size(barWidth, trackH),
                                        cornerRadius = r
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(7.dp))

                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.width(rightColWidth)
                        ) {
                            AutoFitSingleLineText(
                                text = "${hiVal}° / ${loVal}°",
                                color = effPalette.primaryText,
                                maxFontSize = hiLoMaxSp,
                                minFontSize = hiLoMinSp,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.End,
                                contentAlignment = Alignment.CenterEnd,
                                modifier = Modifier.fillMaxWidth()
                            )
                            AutoFitSingleLineText(
                                text = "Precip:${day.precipProbability.safeClamp(0, 100)}%",
                                color = effPalette.accent,
                                maxFontSize = precipMaxSp,
                                minFontSize = precipMinSp,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.End,
                                contentAlignment = Alignment.CenterEnd,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}
