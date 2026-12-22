// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.RgbBorderConfig
import helium314.keyboard.keyboard.internal.RgbBorderMode
import helium314.keyboard.keyboard.internal.RgbBorderRenderer
import helium314.keyboard.keyboard.internal.RgbBorderTarget
import helium314.keyboard.keyboard.internal.RgbColorPalette
import helium314.keyboard.keyboard.internal.RgbKeyEffectsRenderer
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.dialogs.ColorPickerDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.ListPreference
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.SliderPreference
import helium314.keyboard.settings.preferences.SwitchPreference
import kotlin.math.pow
import kotlin.math.roundToInt

private data class PreviewRipple(
    val center: Offset,
    val startTimeMs: Long,
    val color: Int,
)

@Composable
fun RgbBorderScreen(
    onClickBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")

    val config = RgbBorderConfig.fromPreferences(prefs)
    val showPalette = config.mode != RgbBorderMode.CUSTOM_GRADIENT
    val showPrimaryColor = config.mode == RgbBorderMode.CUSTOM_GRADIENT ||
        config.palette == RgbColorPalette.CUSTOM_SINGLE
    val showSecondaryColor = config.mode == RgbBorderMode.CUSTOM_GRADIENT ||
        (config.palette == RgbColorPalette.CUSTOM_SINGLE &&
            (config.mode == RgbBorderMode.BREATHING || config.mode == RgbBorderMode.BREATHING_PULSE))

    val items = listOfNotNull(
        Settings.PREF_RGB_BORDER_MODE,
        Settings.PREF_RGB_BORDER_GLOW,
        Settings.PREF_RGB_BORDER_OUTER_ENABLED,
        if (showPalette) Settings.PREF_RGB_COLOR_PALETTE else null,
        if (config.mode.isAnimated) Settings.PREF_RGB_BORDER_SPEED else null,
        Settings.PREF_RGB_GLOW_INTENSITY,
        Settings.PREF_RGB_BORDER_TARGET,
        if (showPrimaryColor) Settings.PREF_RGB_BORDER_COLOR else null,
        if (showSecondaryColor) Settings.PREF_RGB_BORDER_COLOR_SECONDARY else null,
        Settings.PREF_RGB_BORDER_THICKNESS,
        Settings.PREF_RGB_BORDER_OPACITY,
        Settings.PREF_RGB_BORDER_CORNER_RADIUS,
        Settings.PREF_RGB_TOUCH_RIPPLE,
    ).distinct()

    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.rgb_border_lighting),
        settings = items,
    ) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
            ) {
                RgbBorderPreviewCard(config = config)
                items.forEach { key ->
                    SettingsActivity.settingsContainer[key]?.Preference()
                }
                Preference(
                    name = stringResource(R.string.rgb_border_reset),
                    onClick = {
                        prefs.edit {
                            remove(Settings.PREF_RGB_BORDER_MODE)
                            remove(Settings.PREF_RGB_COLOR_PALETTE)
                            remove(Settings.PREF_RGB_BORDER_TARGET)
                            remove(Settings.PREF_RGB_BORDER_COLOR)
                            remove(Settings.PREF_RGB_BORDER_COLOR_SECONDARY)
                            remove(Settings.PREF_RGB_BORDER_THICKNESS)
                            remove(Settings.PREF_RGB_BORDER_SPEED)
                            remove(Settings.PREF_RGB_GLOW_INTENSITY)
                            remove(Settings.PREF_RGB_BORDER_OPACITY)
                            remove(Settings.PREF_RGB_BORDER_CORNER_RADIUS)
                            remove(Settings.PREF_RGB_BORDER_GLOW)
                            remove(Settings.PREF_RGB_TOUCH_RIPPLE)
                        }
                        KeyboardSwitcher.getInstance().setThemeNeedsReload()
                    }
                )
            }
        }
    }
}

@Composable
private fun RgbBorderPreviewCard(config: RgbBorderConfig) {
    val density = LocalDensity.current.density
    var phase by remember { mutableFloatStateOf(0f) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(config.enabled, config.mode, config.speed) {
        if (!config.enabled || !config.mode.isAnimated) {
            phase = 0f
            return@LaunchedEffect
        }
        var lastMs = SystemClock.uptimeMillis()
        while (true) {
            withFrameNanos {
                val nowMs = SystemClock.uptimeMillis()
                val dtMs = RgbBorderConfig.clampFrameDeltaMs(nowMs - lastMs)
                lastMs = nowMs
                if (dtMs > 0L) {
                    phase = RgbBorderConfig.advancePhase(phase, dtMs, config.speed)
                    elapsedSec = RgbBorderConfig.advanceAnimTimeSec(elapsedSec, dtMs, config.speed)
                }
            }
        }
    }

    val borderRenderer = remember { RgbBorderRenderer() }
    val previewRipples = remember { mutableStateListOf<PreviewRipple>() }
    var rippleFrameTimeMs by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }

    LaunchedEffect(previewRipples.size) {
        while (previewRipples.isNotEmpty()) {
            withFrameNanos {
                val now = SystemClock.uptimeMillis()
                rippleFrameTimeMs = now
                val maxDur = maxOf(
                    RgbKeyEffectsRenderer.RIPPLE_DURATION_MS,
                    RgbKeyEffectsRenderer.LASER_DURATION_MS,
                )
                previewRipples.removeAll { now - it.startTimeMs >= maxDur }
            }
        }
    }

    val keyGlowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val keyFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val rippleStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    }
    val rippleFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }
    val laserCorePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.WHITE
        }
    }
    val shaderMatrix = remember { Matrix() }
    val keyBlurFilter = remember(density) {
        BlurMaskFilter((4.5f * density).coerceIn(3f, 18f), BlurMaskFilter.Blur.NORMAL)
    }
    val rippleBlurFilter = remember(density) {
        BlurMaskFilter((5.5f * density).coerceIn(4f, 20f), BlurMaskFilter.Blur.NORMAL)
    }

    val keyRows = remember {
        listOf(
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I"),
            listOf("A", "S", "D", "F", "G", "H", "J", "K"),
            listOf("⇧", "Z", " ", "M", "⌫"),
        )
    }

    val hasUnderlay = config.enabled && config.mode.hasKeyUnderlayEffect
    val glowStrength = RgbBorderConfig.clampGlowIntensity(config.glowIntensity)
    val shouldDrawGlow = config.glowEnabled && glowStrength > 0.01f

    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(16.dp)
        .height(152.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(Color(0xFF14161A))
        .pointerInput(
            config.enabled,
            config.touchRippleEnabled,
            config.mode,
            config.palette,
            config.primaryColor,
            config.secondaryColor,
            config.speed,
        ) {
            detectTapGestures { offset ->
                if (!config.enabled) return@detectTapGestures
                if (!config.touchRippleEnabled && config.mode != RgbBorderMode.LASER_CROSSHAIR) return@detectTapGestures
                val xRatio = if (size.width > 0) offset.x / size.width.toFloat() else 0f
                val color = RgbBorderConfig.sampleActiveColor(config, phase + xRatio * 0.55f)
                previewRipples.add(PreviewRipple(offset, SystemClock.uptimeMillis(), color))
            }
        }

    Box(modifier = cardModifier) {
        // Under-key flowing RGB glow layer drawn strictly beneath keycaps & labels.
        if (hasUnderlay) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvas = drawContext.canvas.nativeCanvas
                val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
                val colors = RgbBorderConfig.gradientColors(
                    config.mode,
                    config.primaryColor,
                    config.secondaryColor,
                    config.palette,
                )
                val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)

                val pad = 8f * density
                val toolbarH = 22f * density
                val sectionGap = 6f * density
                val rowGap = 5f * density
                val colGap = 4f * density
                val keysTop = pad + toolbarH + sectionGap
                val keysH = size.height - keysTop - pad
                val rowH = (keysH - rowGap * 2f) / 3f
                val keyWArea = size.width - pad * 2f
                val keyRect = RectF()
                val radius = 5f * density
                val baseAlpha = (config.opacity * 255f).roundToInt().coerceIn(0, 255)
                val glowScale = glowStrength.coerceIn(0f, 2f)

                keyGlowPaint.shader = null
                keyFillPaint.shader = null
                keyGlowPaint.strokeWidth = 3f * density
                keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyBlurFilter else null

                if (config.mode == RgbBorderMode.PER_KEY_GLOW) {
                    if (isSolid) {
                        keyGlowPaint.color = config.primaryColor
                        keyFillPaint.color = config.primaryColor
                    } else {
                        val grad = LinearGradient(
                            0f,
                            0f,
                            size.width,
                            size.height * 0.35f,
                            colors,
                            null,
                            Shader.TileMode.REPEAT,
                        )
                        shaderMatrix.reset()
                        shaderMatrix.setTranslate(phase * size.width, 0f)
                        grad.setLocalMatrix(shaderMatrix)
                        keyGlowPaint.shader = grad
                        keyFillPaint.shader = grad
                    }
                    keyGlowPaint.alpha = (baseAlpha * 0.62f * glowScale).roundToInt().coerceIn(0, 255)
                    keyFillPaint.alpha = (baseAlpha * 0.25f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                }

                keyRows.forEachIndexed { rowIdx, row ->
                    val top = keysTop + rowIdx * (rowH + rowGap)
                    val totalWeight = row.indices.sumOf { if (rowIdx == 2 && it == 2) 3.0 else 1.0 }.toFloat()
                    val availW = keyWArea - colGap * (row.size - 1)
                    var curX = pad
                    row.indices.forEach { colIdx ->
                        val weight = if (rowIdx == 2 && colIdx == 2) 3f else 1f
                        val kw = availW * (weight / totalWeight)
                        keyRect.set(curX, top, curX + kw, top + rowH)
                        val nx = if (size.width > 0f) keyRect.centerX() / size.width else 0f
                        val ny = if (size.height > 0f) keyRect.centerY() / size.height else 0f

                        when (config.mode) {
                            RgbBorderMode.PER_KEY_GLOW -> {
                                canvas.drawRoundRect(keyRect, radius, radius, keyFillPaint)
                                if (shouldDrawGlow) {
                                    canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                }
                            }
                            RgbBorderMode.AURORA_WAVE -> {
                                val wave = RgbKeyEffectsRenderer.auroraWaveIntensity(nx, ny, phase)
                                val color = if (isSolid) config.primaryColor else RgbKeyEffectsRenderer.sampleAuroraColor(colors, nx, ny, phase)
                                keyFillPaint.color = color
                                keyFillPaint.alpha = (baseAlpha * wave * 0.34f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                                canvas.drawRoundRect(keyRect, radius, radius, keyFillPaint)
                                if (shouldDrawGlow) {
                                    keyGlowPaint.color = color
                                    keyGlowPaint.alpha = (baseAlpha * wave * 0.72f * glowScale).roundToInt().coerceIn(0, 255)
                                    canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                }
                            }
                            RgbBorderMode.STARLIGHT_SPARKLE -> {
                                val seed = (rowIdx * 11 + colIdx * 7) * 0.618f
                                val cycle = (elapsedSec * 0.9f + seed) % 1.4f
                                val twinkle = if (cycle < 0.7f) {
                                    val p = cycle / 0.7f
                                    if (p < 0.25f) (p / 0.25f) else ((1f - p) / 0.75f).pow(1.8f)
                                } else {
                                    0.08f
                                }
                                val color = if (isSolid) config.primaryColor else RgbBorderConfig.sampleColor(colors, seed + rowIdx * 0.17f)
                                val tint = RgbBorderConfig.interpolateColor(color, android.graphics.Color.WHITE, 0.35f * twinkle)
                                keyFillPaint.color = tint
                                keyFillPaint.alpha = (baseAlpha * twinkle * 0.42f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                                canvas.drawRoundRect(keyRect, radius, radius, keyFillPaint)
                                if (shouldDrawGlow && twinkle > 0.12f) {
                                    keyGlowPaint.color = color
                                    keyGlowPaint.alpha = (baseAlpha * twinkle * 0.85f * glowScale).roundToInt().coerceIn(0, 255)
                                    canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                }
                            }
                            RgbBorderMode.LASER_CROSSHAIR -> {
                                val color = if (isSolid) config.primaryColor else RgbBorderConfig.sampleColor(colors, phase + nx * 0.5f)
                                keyGlowPaint.color = color
                                keyGlowPaint.alpha = (baseAlpha * 0.22f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                                keyGlowPaint.strokeWidth = 1.2f * density
                                canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                keyGlowPaint.strokeWidth = 3f * density
                            }
                            RgbBorderMode.BREATHING_PULSE -> {
                                val factor = RgbBorderConfig.calmBreathingFactor(phase)
                                val color = if (isSolid) {
                                    val blend = (factor - 0.18f) / 0.82f
                                    RgbBorderConfig.interpolateColor(config.secondaryColor, config.primaryColor, blend)
                                } else {
                                    RgbBorderConfig.sampleColor(colors, phase * 0.5f)
                                }
                                keyFillPaint.color = color
                                keyFillPaint.alpha = (baseAlpha * factor * 0.32f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                                canvas.drawRoundRect(keyRect, radius, radius, keyFillPaint)
                                if (shouldDrawGlow) {
                                    keyGlowPaint.color = color
                                    keyGlowPaint.alpha = (baseAlpha * factor * 0.72f * glowScale).roundToInt().coerceIn(0, 255)
                                    canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                }
                            }
                            RgbBorderMode.FIRE_PLASMA -> {
                                val heat = RgbKeyEffectsRenderer.firePlasmaIntensity(nx, ny, elapsedSec)
                                val color = if (isSolid) config.primaryColor else RgbKeyEffectsRenderer.sampleFirePlasmaColor(colors, nx, ny, phase, elapsedSec)
                                keyFillPaint.color = color
                                keyFillPaint.alpha = (baseAlpha * heat * 0.38f * (0.4f + 0.6f * glowScale)).roundToInt().coerceIn(0, 255)
                                canvas.drawRoundRect(keyRect, radius, radius, keyFillPaint)
                                if (shouldDrawGlow) {
                                    keyGlowPaint.color = color
                                    keyGlowPaint.alpha = (baseAlpha * heat * 0.78f * glowScale).roundToInt().coerceIn(0, 255)
                                    canvas.drawRoundRect(keyRect, radius, radius, keyGlowPaint)
                                }
                            }
                            else -> Unit
                        }
                        curX += kw + colGap
                    }
                }
                keyGlowPaint.maskFilter = null
            }
        }

        // Mock toolbar + keycaps with crisp labels on top to verify readability.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF23262C)),
                contentAlignment = Alignment.Center,
            ) {
                if (config.enabled && (config.touchRippleEnabled || config.mode == RgbBorderMode.LASER_CROSSHAIR)) {
                    Text(
                        text = if (config.mode == RgbBorderMode.LASER_CROSSHAIR) {
                            stringResource(R.string.rgb_border_mode_laser_crosshair)
                        } else {
                            stringResource(R.string.rgb_touch_ripple)
                        },
                        color = Color(0x88FFFFFF),
                        fontSize = 9.sp,
                        maxLines = 1,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                keyRows.forEachIndexed { rowIndex, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        row.forEachIndexed { colIndex, label ->
                            Box(
                                modifier = Modifier
                                    .weight(if (rowIndex == 2 && colIndex == 2) 3f else 1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (hasUnderlay) Color(0xD8282C34) else Color(0xFF2D3139)
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = Color(0xFFE6EAF2),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Touch reactive ripples and Laser Crosshair beams rendered smoothly when tapping preview keys.
        if (config.enabled && previewRipples.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvas = drawContext.canvas.nativeCanvas
                val maxR = size.height * 0.62f
                previewRipples.forEach { ripple ->
                    if (config.mode == RgbBorderMode.LASER_CROSSHAIR) {
                        val laserProgress = ((rippleFrameTimeMs - ripple.startTimeMs).toFloat() /
                            RgbKeyEffectsRenderer.LASER_DURATION_MS).coerceIn(0f, 1f)
                        if (laserProgress < 1f) {
                            RgbKeyEffectsRenderer.drawPreviewLaserCrosshair(
                                canvas = canvas,
                                centerX = ripple.center.x,
                                centerY = ripple.center.y,
                                width = size.width,
                                height = size.height,
                                progress = laserProgress,
                                color = ripple.color,
                                opacity = config.opacity,
                                density = density,
                                glowEnabled = config.glowEnabled,
                                glowIntensity = config.glowIntensity,
                                beamPaint = rippleStrokePaint,
                                corePaint = laserCorePaint,
                                blurFilter = rippleBlurFilter,
                            )
                        }
                    }
                    if (config.touchRippleEnabled) {
                        val progress = ((rippleFrameTimeMs - ripple.startTimeMs).toFloat() /
                            RgbKeyEffectsRenderer.RIPPLE_DURATION_MS).coerceIn(0f, 1f)
                        if (progress < 1f) {
                            RgbKeyEffectsRenderer.drawPreviewRipple(
                                canvas = canvas,
                                centerX = ripple.center.x,
                                centerY = ripple.center.y,
                                maxRadius = maxR,
                                progress = progress,
                                color = ripple.color,
                                opacity = config.opacity,
                                density = density,
                                glowEnabled = config.glowEnabled,
                                strokePaint = rippleStrokePaint,
                                fillPaint = rippleFillPaint,
                                blurFilter = rippleBlurFilter,
                                glowIntensity = config.glowIntensity,
                            )
                        }
                    }
                }
            }
        }

        // Outer neon RGB border using the exact same BlurMaskFilter renderer as InputView.
        if (config.enabled && config.showOuterBorder) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topOffset = if (config.target == RgbBorderTarget.KEYBOARD_AREA) {
                    (8f + 22f + 6f) * density
                } else {
                    0f
                }
                val targetRect = RectF(0f, topOffset, size.width, size.height)
                borderRenderer.draw(
                    canvas = drawContext.canvas.nativeCanvas,
                    targetRect = targetRect,
                    borderConfig = config,
                    density = density,
                    phase = phase,
                )
            }
        }
    }
}

@Composable
private fun RgbColorPalettePreference(setting: Setting) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")

    val selected = RgbColorPalette.fromPrefValue(
        prefs.getString(setting.key, Defaults.PREF_RGB_COLOR_PALETTE)
    )
    val primaryColor = prefs.getInt(Settings.PREF_RGB_BORDER_COLOR, Defaults.PREF_RGB_BORDER_COLOR)

    Column(modifier = Modifier.fillMaxWidth()) {
        Preference(
            name = setting.title,
            description = rgbPaletteDisplayName(selected),
            onClick = {
                val entries = RgbColorPalette.entries
                val next = entries[(entries.indexOf(selected) + 1) % entries.size]
                prefs.edit { putString(setting.key, next.prefValue) }
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
            },
        ) {
            RgbPaletteSwatchBar(
                palette = selected,
                primaryColor = primaryColor,
                modifier = Modifier
                    .width(56.dp)
                    .height(14.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RgbColorPalette.entries.forEach { palette ->
                val isSelected = palette == selected
                val borderColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
                val bgColor = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(bgColor)
                        .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(50))
                        .clickable {
                            if (palette != selected) {
                                prefs.edit { putString(setting.key, palette.prefValue) }
                                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RgbPaletteSwatchBar(
                        palette = palette,
                        primaryColor = primaryColor,
                        modifier = Modifier
                            .width(22.dp)
                            .height(10.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = rgbPaletteDisplayName(palette),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun RgbPaletteSwatchBar(
    palette: RgbColorPalette,
    primaryColor: Int,
    modifier: Modifier = Modifier,
) {
    val swatch = palette.swatchColors(primaryColor).map { Color(it) }
    val brush = if (swatch.size >= 2) {
        Brush.horizontalGradient(swatch)
    } else {
        Brush.horizontalGradient(listOf(Color(primaryColor), Color(primaryColor)))
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(brush)
            .border(0.75.dp, Color.White.copy(alpha = 0.25f), CircleShape)
    )
}

@Composable
private fun rgbBorderModeDisplayName(mode: RgbBorderMode): String = when (mode) {
    RgbBorderMode.RAINBOW -> stringResource(R.string.rgb_border_mode_rainbow)
    RgbBorderMode.WAVE -> stringResource(R.string.rgb_border_mode_wave)
    RgbBorderMode.BREATHING -> stringResource(R.string.rgb_border_mode_breathing)
    RgbBorderMode.CUSTOM_GRADIENT -> stringResource(R.string.rgb_border_mode_custom_gradient)
    RgbBorderMode.STATIC -> stringResource(R.string.rgb_border_mode_static)
    RgbBorderMode.PER_KEY_GLOW -> stringResource(R.string.rgb_border_mode_per_key_glow)
    RgbBorderMode.AURORA_WAVE -> stringResource(R.string.rgb_border_mode_aurora_wave)
    RgbBorderMode.STARLIGHT_SPARKLE -> stringResource(R.string.rgb_border_mode_starlight_sparkle)
    RgbBorderMode.LASER_CROSSHAIR -> stringResource(R.string.rgb_border_mode_laser_crosshair)
    RgbBorderMode.BREATHING_PULSE -> stringResource(R.string.rgb_border_mode_breathing_pulse)
    RgbBorderMode.FIRE_PLASMA -> stringResource(R.string.rgb_border_mode_fire_plasma)
}

@Composable
private fun rgbPaletteDisplayName(palette: RgbColorPalette): String = when (palette) {
    RgbColorPalette.RAINBOW -> stringResource(R.string.rgb_palette_rainbow)
    RgbColorPalette.CYBERPUNK -> stringResource(R.string.rgb_palette_cyberpunk)
    RgbColorPalette.OCEAN_BLUE -> stringResource(R.string.rgb_palette_ocean_blue)
    RgbColorPalette.EMERALD -> stringResource(R.string.rgb_palette_emerald)
    RgbColorPalette.SUNSET -> stringResource(R.string.rgb_palette_sunset)
    RgbColorPalette.CUSTOM_SINGLE -> stringResource(R.string.rgb_palette_custom_single)
}

@Composable
private fun rgbBorderTargetDisplayName(target: RgbBorderTarget): String = when (target) {
    RgbBorderTarget.FULL_FRAME -> stringResource(R.string.rgb_border_target_full_frame)
    RgbBorderTarget.KEYBOARD_AREA -> stringResource(R.string.rgb_border_target_keyboard_area)
}

@Composable
private fun RgbColorPreference(setting: Setting, defaultColor: Int) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")

    var showDialog by rememberSaveable { mutableStateOf(false) }
    val currentColor = prefs.getInt(setting.key, defaultColor)
    Preference(
        name = setting.title,
        description = String.format("#%08X", currentColor),
        onClick = { showDialog = true },
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(currentColor))
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
    }
    if (showDialog) {
        ColorPickerDialog(
            onDismissRequest = { showDialog = false },
            initialColor = currentColor,
            title = setting.title,
            showDefault = true,
            onDefault = {
                prefs.edit { remove(setting.key) }
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
            },
            onConfirmed = { color ->
                prefs.edit { putInt(setting.key, color) }
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
            },
        )
    }
}

fun createRgbBorderSettings(context: android.content.Context) = listOf(
    Setting(context, Settings.PREF_RGB_BORDER_ENABLED, R.string.rgb_border_lighting) {
        SwitchPreference(it, Defaults.PREF_RGB_BORDER_ENABLED) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_RGB_BORDER_OUTER_ENABLED, R.string.rgb_border_outer_enabled, R.string.rgb_border_outer_enabled_summary) {
        SwitchPreference(it, Defaults.PREF_RGB_BORDER_OUTER_ENABLED) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_RGB_BORDER_MODE, R.string.rgb_border_mode) { setting ->
        val items = RgbBorderMode.entries.map { rgbBorderModeDisplayName(it) to it.prefValue }
        ListPreference(setting, items, Defaults.PREF_RGB_BORDER_MODE) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_RGB_COLOR_PALETTE, R.string.rgb_color_palette) {
        RgbColorPalettePreference(it)
    },
    Setting(context, Settings.PREF_RGB_BORDER_TARGET, R.string.rgb_border_target) { setting ->
        val items = RgbBorderTarget.entries.map { rgbBorderTargetDisplayName(it) to it.prefValue }
        ListPreference(setting, items, Defaults.PREF_RGB_BORDER_TARGET) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_RGB_BORDER_COLOR, R.string.rgb_border_color_primary) {
        RgbColorPreference(it, Defaults.PREF_RGB_BORDER_COLOR)
    },
    Setting(context, Settings.PREF_RGB_BORDER_COLOR_SECONDARY, R.string.rgb_border_color_secondary) {
        RgbColorPreference(it, Defaults.PREF_RGB_BORDER_COLOR_SECONDARY)
    },
    Setting(context, Settings.PREF_RGB_BORDER_THICKNESS, R.string.rgb_border_thickness) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_RGB_BORDER_THICKNESS,
            range = RgbBorderConfig.MIN_THICKNESS_DP..RgbBorderConfig.MAX_THICKNESS_DP,
            description = { String.format("%.1f dp", it) },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_RGB_BORDER_SPEED, R.string.rgb_border_speed) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_RGB_BORDER_SPEED,
            range = RgbBorderConfig.MIN_SPEED..RgbBorderConfig.MAX_SPEED,
            description = { String.format("%.2fx", it) },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_RGB_GLOW_INTENSITY, R.string.rgb_glow_intensity) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_RGB_GLOW_INTENSITY,
            range = RgbBorderConfig.MIN_GLOW_INTENSITY..RgbBorderConfig.MAX_GLOW_INTENSITY,
            description = { "${(it * 100f).roundToInt()}%" },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_RGB_BORDER_OPACITY, R.string.rgb_border_opacity) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_RGB_BORDER_OPACITY,
            range = RgbBorderConfig.MIN_OPACITY..RgbBorderConfig.MAX_OPACITY,
            description = { "${(it * 100f).roundToInt()}%" },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_RGB_BORDER_CORNER_RADIUS, R.string.rgb_border_corner_radius) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_RGB_BORDER_CORNER_RADIUS,
            range = RgbBorderConfig.MIN_CORNER_RADIUS_DP..RgbBorderConfig.MAX_CORNER_RADIUS_DP,
            description = { "${it.roundToInt()} dp" },
        ) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_RGB_BORDER_GLOW, R.string.rgb_border_glow, R.string.rgb_border_glow_summary) {
        SwitchPreference(it, Defaults.PREF_RGB_BORDER_GLOW) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
    Setting(context, Settings.PREF_RGB_TOUCH_RIPPLE, R.string.rgb_touch_ripple, R.string.rgb_touch_ripple_summary) {
        SwitchPreference(it, Defaults.PREF_RGB_TOUCH_RIPPLE) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
    },
)

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            RgbBorderScreen { }
        }
    }
}
