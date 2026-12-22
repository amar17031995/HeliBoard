// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.RgbBorderConfig
import helium314.keyboard.keyboard.internal.RgbBorderMode
import helium314.keyboard.keyboard.internal.RgbBorderTarget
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
import kotlin.math.roundToInt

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
    val showPrimaryColor = config.mode == RgbBorderMode.STATIC ||
        config.mode == RgbBorderMode.BREATHING ||
        config.mode == RgbBorderMode.CUSTOM_GRADIENT
    val showSecondaryColor = config.mode == RgbBorderMode.BREATHING ||
        config.mode == RgbBorderMode.CUSTOM_GRADIENT

    val items = listOfNotNull(
        Settings.PREF_RGB_BORDER_ENABLED,
        Settings.PREF_RGB_BORDER_MODE,
        Settings.PREF_RGB_BORDER_TARGET,
        if (showPrimaryColor) Settings.PREF_RGB_BORDER_COLOR else null,
        if (showSecondaryColor) Settings.PREF_RGB_BORDER_COLOR_SECONDARY else null,
        Settings.PREF_RGB_BORDER_THICKNESS,
        if (config.mode.isAnimated) Settings.PREF_RGB_BORDER_SPEED else null,
        Settings.PREF_RGB_BORDER_OPACITY,
        Settings.PREF_RGB_BORDER_CORNER_RADIUS,
        Settings.PREF_RGB_BORDER_GLOW,
    )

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
                            remove(Settings.PREF_RGB_BORDER_TARGET)
                            remove(Settings.PREF_RGB_BORDER_COLOR)
                            remove(Settings.PREF_RGB_BORDER_COLOR_SECONDARY)
                            remove(Settings.PREF_RGB_BORDER_THICKNESS)
                            remove(Settings.PREF_RGB_BORDER_SPEED)
                            remove(Settings.PREF_RGB_BORDER_OPACITY)
                            remove(Settings.PREF_RGB_BORDER_CORNER_RADIUS)
                            remove(Settings.PREF_RGB_BORDER_GLOW)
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
    val phase = if (config.enabled && config.mode.isAnimated) {
        val transition = rememberInfiniteTransition(label = "rgb_border_preview")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = RgbBorderConfig.cycleDurationMs(config.speed).toInt(),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "rgb_border_phase",
        )
        animated
    } else {
        0f
    }

    val borderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val glowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val shaderMatrix = remember { Matrix() }
    val drawRect = remember { RectF() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .height(140.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1A1C20))
    ) {
        // Mock toolbar + key grid to illustrate FULL_FRAME vs KEYBOARD_AREA targeting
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
                    .background(Color(0xFF282B31))
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(3) { rowIndex ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val keyCount = if (rowIndex == 2) 5 else 8
                        repeat(keyCount) {
                            Box(
                                modifier = Modifier
                                    .weight(if (rowIndex == 2 && it == 2) 3f else 1f)
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFF32363E))
                            )
                        }
                    }
                }
            }
        }

        if (config.enabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topOffset = if (config.target == RgbBorderTarget.KEYBOARD_AREA) {
                    (8f + 22f + 6f) * density
                } else {
                    0f
                }
                val thicknessPx = (config.thicknessDp * density).coerceAtLeast(1f)
                val halfStroke = thicknessPx * 0.5f
                val cornerRadiusPx = (config.cornerRadiusDp * density).coerceAtLeast(0f)
                val targetRect = RectF(0f, topOffset, size.width, size.height)
                drawRect.set(
                    targetRect.left + halfStroke,
                    targetRect.top + halfStroke,
                    targetRect.right - halfStroke,
                    targetRect.bottom - halfStroke,
                )
                val effectiveAlpha = when (config.mode) {
                    RgbBorderMode.BREATHING -> config.opacity * RgbBorderConfig.breathingFactor(phase)
                    else -> config.opacity
                }
                val mainAlpha = (effectiveAlpha * 255f).roundToInt().coerceIn(0, 255)
                val canvas = drawContext.canvas.nativeCanvas

                if (config.mode == RgbBorderMode.STATIC || config.mode == RgbBorderMode.BREATHING) {
                    val activeColor = if (config.mode == RgbBorderMode.BREATHING) {
                        val blend = (RgbBorderConfig.breathingFactor(phase) - 0.25f) / 0.75f
                        RgbBorderConfig.interpolateColor(config.secondaryColor, config.primaryColor, blend)
                    } else {
                        config.primaryColor
                    }
                    borderPaint.shader = null
                    borderPaint.color = activeColor
                    borderPaint.alpha = mainAlpha
                    glowPaint.shader = null
                    glowPaint.color = activeColor
                } else {
                    val colors = RgbBorderConfig.gradientColors(
                        config.mode,
                        config.primaryColor,
                        config.secondaryColor,
                    )
                    val shader: Shader = if (config.mode == RgbBorderMode.WAVE) {
                        LinearGradient(
                            targetRect.left,
                            targetRect.top,
                            targetRect.right,
                            targetRect.top,
                            colors,
                            null,
                            Shader.TileMode.REPEAT,
                        )
                    } else {
                        SweepGradient(targetRect.centerX(), targetRect.centerY(), colors, null)
                    }
                    shaderMatrix.reset()
                    if (config.mode == RgbBorderMode.WAVE) {
                        shaderMatrix.setTranslate(phase * targetRect.width(), 0f)
                    } else {
                        shaderMatrix.setRotate(phase * 360f, targetRect.centerX(), targetRect.centerY())
                    }
                    shader.setLocalMatrix(shaderMatrix)
                    borderPaint.shader = shader
                    borderPaint.alpha = mainAlpha
                    glowPaint.shader = shader
                }

                if (config.glowEnabled) {
                    glowPaint.strokeWidth = thicknessPx * 2.6f
                    glowPaint.alpha = (mainAlpha * 0.18f).roundToInt()
                    canvas.drawRoundRect(drawRect, cornerRadiusPx, cornerRadiusPx, glowPaint)

                    glowPaint.strokeWidth = thicknessPx * 1.6f
                    glowPaint.alpha = (mainAlpha * 0.35f).roundToInt()
                    canvas.drawRoundRect(drawRect, cornerRadiusPx, cornerRadiusPx, glowPaint)
                }

                borderPaint.strokeWidth = thicknessPx
                canvas.drawRoundRect(drawRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
            }
        }
    }
}

@Composable
private fun rgbBorderModeDisplayName(mode: RgbBorderMode): String = when (mode) {
    RgbBorderMode.RAINBOW -> stringResource(R.string.rgb_border_mode_rainbow)
    RgbBorderMode.WAVE -> stringResource(R.string.rgb_border_mode_wave)
    RgbBorderMode.BREATHING -> stringResource(R.string.rgb_border_mode_breathing)
    RgbBorderMode.CUSTOM_GRADIENT -> stringResource(R.string.rgb_border_mode_custom_gradient)
    RgbBorderMode.STATIC -> stringResource(R.string.rgb_border_mode_static)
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
    Setting(context, Settings.PREF_RGB_BORDER_MODE, R.string.rgb_border_mode) { setting ->
        val items = RgbBorderMode.entries.map { rgbBorderModeDisplayName(it) to it.prefValue }
        ListPreference(setting, items, Defaults.PREF_RGB_BORDER_MODE) {
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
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
    Setting(context, Settings.PREF_RGB_BORDER_GLOW, R.string.rgb_border_glow) {
        SwitchPreference(it, Defaults.PREF_RGB_BORDER_GLOW) {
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
