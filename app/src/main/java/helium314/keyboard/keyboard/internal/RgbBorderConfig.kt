// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.content.SharedPreferences
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

enum class RgbBorderMode(val prefValue: String) {
    RAINBOW("rainbow"),
    WAVE("wave"),
    BREATHING("breathing"),
    CUSTOM_GRADIENT("custom_gradient"),
    STATIC("static");

    val isAnimated: Boolean
        get() = this != STATIC

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): RgbBorderMode =
            entries.firstOrNull { it.prefValue == value } ?: RAINBOW
    }
}

enum class RgbBorderTarget(val prefValue: String) {
    FULL_FRAME("full_frame"),
    KEYBOARD_AREA("keyboard_area");

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): RgbBorderTarget =
            entries.firstOrNull { it.prefValue == value } ?: FULL_FRAME
    }
}

data class RgbBorderConfig(
    val enabled: Boolean = Defaults.PREF_RGB_BORDER_ENABLED,
    val mode: RgbBorderMode = RgbBorderMode.fromPrefValue(Defaults.PREF_RGB_BORDER_MODE),
    val target: RgbBorderTarget = RgbBorderTarget.fromPrefValue(Defaults.PREF_RGB_BORDER_TARGET),
    val primaryColor: Int = Defaults.PREF_RGB_BORDER_COLOR,
    val secondaryColor: Int = Defaults.PREF_RGB_BORDER_COLOR_SECONDARY,
    val thicknessDp: Float = Defaults.PREF_RGB_BORDER_THICKNESS,
    val speed: Float = Defaults.PREF_RGB_BORDER_SPEED,
    val opacity: Float = Defaults.PREF_RGB_BORDER_OPACITY,
    val cornerRadiusDp: Float = Defaults.PREF_RGB_BORDER_CORNER_RADIUS,
    val glowEnabled: Boolean = Defaults.PREF_RGB_BORDER_GLOW,
) {
    companion object {
        const val MIN_THICKNESS_DP = 1f
        const val MAX_THICKNESS_DP = 8f
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 3f
        const val MIN_OPACITY = 0.1f
        const val MAX_OPACITY = 1f
        const val MIN_CORNER_RADIUS_DP = 0f
        const val MAX_CORNER_RADIUS_DP = 24f
        const val BASE_CYCLE_DURATION_MS = 4000f

        val RAINBOW_COLORS: IntArray = intArrayOf(
            0xFFFF0040.toInt(),
            0xFFFF8C00.toInt(),
            0xFFFFFF00.toInt(),
            0xFF00E676.toInt(),
            0xFF00E5FF.toInt(),
            0xFF2979FF.toInt(),
            0xFFD500F9.toInt(),
            0xFFFF0040.toInt(),
        )

        @JvmStatic
        fun clampThicknessDp(value: Float): Float =
            value.coerceIn(MIN_THICKNESS_DP, MAX_THICKNESS_DP)

        @JvmStatic
        fun clampSpeed(value: Float): Float =
            value.coerceIn(MIN_SPEED, MAX_SPEED)

        @JvmStatic
        fun clampOpacity(value: Float): Float =
            value.coerceIn(MIN_OPACITY, MAX_OPACITY)

        @JvmStatic
        fun clampCornerRadiusDp(value: Float): Float =
            value.coerceIn(MIN_CORNER_RADIUS_DP, MAX_CORNER_RADIUS_DP)

        @JvmStatic
        fun cycleDurationMs(speed: Float): Long =
            (BASE_CYCLE_DURATION_MS / clampSpeed(speed)).roundToInt().toLong().coerceAtLeast(500L)

        /** Smooth cosine wave in [0.25f, 1.0f] for breathing opacity modulation. */
        @JvmStatic
        fun breathingFactor(phase: Float): Float {
            val normalized = phase - kotlin.math.floor(phase)
            val wave = (1.0 - cos(normalized * 2.0 * PI)) * 0.5
            return (0.25f + 0.75f * wave.toFloat()).coerceIn(0.25f, 1f)
        }

        /** Closed-loop color array suitable for seamless sweep or repeating linear gradients. */
        @JvmStatic
        fun gradientColors(mode: RgbBorderMode, primaryColor: Int, secondaryColor: Int): IntArray =
            when (mode) {
                RgbBorderMode.RAINBOW, RgbBorderMode.WAVE -> RAINBOW_COLORS.copyOf()
                RgbBorderMode.CUSTOM_GRADIENT -> intArrayOf(
                    primaryColor,
                    interpolateColor(primaryColor, secondaryColor, 0.5f),
                    secondaryColor,
                    interpolateColor(secondaryColor, primaryColor, 0.5f),
                    primaryColor,
                )
                RgbBorderMode.BREATHING, RgbBorderMode.STATIC -> intArrayOf(primaryColor, primaryColor)
            }

        @JvmStatic
        fun interpolateColor(startColor: Int, endColor: Int, fraction: Float): Int {
            val t = fraction.coerceIn(0f, 1f)
            val a1 = (startColor ushr 24) and 0xFF
            val r1 = (startColor ushr 16) and 0xFF
            val g1 = (startColor ushr 8) and 0xFF
            val b1 = startColor and 0xFF
            val a2 = (endColor ushr 24) and 0xFF
            val r2 = (endColor ushr 16) and 0xFF
            val g2 = (endColor ushr 8) and 0xFF
            val b2 = endColor and 0xFF
            val a = (a1 + (a2 - a1) * t).roundToInt().coerceIn(0, 255)
            val r = (r1 + (r2 - r1) * t).roundToInt().coerceIn(0, 255)
            val g = (g1 + (g2 - g1) * t).roundToInt().coerceIn(0, 255)
            val b = (b1 + (b2 - b1) * t).roundToInt().coerceIn(0, 255)
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences): RgbBorderConfig = RgbBorderConfig(
            enabled = prefs.getBoolean(Settings.PREF_RGB_BORDER_ENABLED, Defaults.PREF_RGB_BORDER_ENABLED),
            mode = RgbBorderMode.fromPrefValue(prefs.getString(Settings.PREF_RGB_BORDER_MODE, Defaults.PREF_RGB_BORDER_MODE)),
            target = RgbBorderTarget.fromPrefValue(prefs.getString(Settings.PREF_RGB_BORDER_TARGET, Defaults.PREF_RGB_BORDER_TARGET)),
            primaryColor = prefs.getInt(Settings.PREF_RGB_BORDER_COLOR, Defaults.PREF_RGB_BORDER_COLOR),
            secondaryColor = prefs.getInt(Settings.PREF_RGB_BORDER_COLOR_SECONDARY, Defaults.PREF_RGB_BORDER_COLOR_SECONDARY),
            thicknessDp = clampThicknessDp(prefs.getFloat(Settings.PREF_RGB_BORDER_THICKNESS, Defaults.PREF_RGB_BORDER_THICKNESS)),
            speed = clampSpeed(prefs.getFloat(Settings.PREF_RGB_BORDER_SPEED, Defaults.PREF_RGB_BORDER_SPEED)),
            opacity = clampOpacity(prefs.getFloat(Settings.PREF_RGB_BORDER_OPACITY, Defaults.PREF_RGB_BORDER_OPACITY)),
            cornerRadiusDp = clampCornerRadiusDp(prefs.getFloat(Settings.PREF_RGB_BORDER_CORNER_RADIUS, Defaults.PREF_RGB_BORDER_CORNER_RADIUS)),
            glowEnabled = prefs.getBoolean(Settings.PREF_RGB_BORDER_GLOW, Defaults.PREF_RGB_BORDER_GLOW),
        )
    }
}
