// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.content.SharedPreferences
import android.os.SystemClock
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class RgbBorderMode(val prefValue: String) {
    RAINBOW("rainbow"),
    WAVE("wave"),
    BREATHING("breathing"),
    CUSTOM_GRADIENT("custom_gradient"),
    STATIC("static"),
    PER_KEY_GLOW("per_key_glow"),
    AURORA_WAVE("aurora_wave"),
    STARLIGHT_SPARKLE("starlight_sparkle"),
    LASER_CROSSHAIR("laser_crosshair"),
    BREATHING_PULSE("breathing_pulse"),
    FIRE_PLASMA("fire_plasma");

    val isAnimated: Boolean
        get() = this != STATIC

    val hasKeyUnderlayEffect: Boolean
        get() = when (this) {
            PER_KEY_GLOW,
            AURORA_WAVE,
            STARLIGHT_SPARKLE,
            LASER_CROSSHAIR,
            BREATHING_PULSE,
            FIRE_PLASMA -> true
            else -> false
        }

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): RgbBorderMode =
            entries.firstOrNull { it.prefValue == value } ?: RAINBOW
    }
}

enum class RgbColorPalette(val prefValue: String) {
    RAINBOW("rainbow"),
    CYBERPUNK("cyberpunk"),
    OCEAN_BLUE("ocean_blue"),
    EMERALD("emerald"),
    SUNSET("sunset"),
    CUSTOM_SINGLE("custom_single");

    /** Closed-loop color stops for this preset palette. */
    fun resolveColors(primaryColor: Int): IntArray = when (this) {
        RAINBOW -> RgbBorderConfig.RAINBOW_COLORS.copyOf()
        CYBERPUNK -> RgbBorderConfig.CYBERPUNK_COLORS.copyOf()
        OCEAN_BLUE -> RgbBorderConfig.OCEAN_BLUE_COLORS.copyOf()
        EMERALD -> RgbBorderConfig.EMERALD_COLORS.copyOf()
        SUNSET -> RgbBorderConfig.SUNSET_COLORS.copyOf()
        CUSTOM_SINGLE -> intArrayOf(primaryColor, primaryColor)
    }

    /** Non-repeating swatch stops suitable for displaying the palette in UI. */
    fun swatchColors(primaryColor: Int): IntArray = when (this) {
        CUSTOM_SINGLE -> intArrayOf(primaryColor, primaryColor)
        else -> {
            val full = resolveColors(primaryColor)
            if (full.size > 1) full.copyOf(full.size - 1) else full
        }
    }

    companion object {
        @JvmStatic
        fun fromPrefValue(value: String?): RgbColorPalette =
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

/**
 * Shared delta-time animation clock driven by [android.view.Choreographer.FrameCallback]
 * so border and per-key effects remain strictly phase-locked at 60/90/120/144Hz without
 * phase jumps when animation speed changes or after waking from a hidden state.
 */
object RgbFrameClock {
    private var lastUptimeMs: Long = 0L
    @Volatile
    var phase: Float = 0f
        private set
    @Volatile
    var elapsedSec: Float = 0f
        private set

    @JvmStatic
    @Synchronized
    fun tick(uptimeMs: Long, speed: Float): Long {
        if (lastUptimeMs == 0L) {
            lastUptimeMs = uptimeMs
            return 0L
        }
        val rawDelta = uptimeMs - lastUptimeMs
        if (rawDelta <= 0L) return 0L
        lastUptimeMs = uptimeMs
        val deltaMs = RgbBorderConfig.clampFrameDeltaMs(rawDelta)
        if (deltaMs > 0L) {
            phase = RgbBorderConfig.advancePhase(phase, deltaMs, speed)
            elapsedSec = RgbBorderConfig.advanceAnimTimeSec(elapsedSec, deltaMs, speed)
        }
        return deltaMs
    }

    @JvmStatic
    @Synchronized
    fun pause() {
        lastUptimeMs = 0L
    }

    @JvmStatic
    @Synchronized
    fun reset() {
        lastUptimeMs = 0L
        phase = 0f
        elapsedSec = 0f
    }
}

data class RgbBorderConfig(
    val enabled: Boolean = Defaults.PREF_RGB_BORDER_ENABLED,
    val showOuterBorder: Boolean = Defaults.PREF_RGB_BORDER_OUTER_ENABLED,
    val mode: RgbBorderMode = RgbBorderMode.fromPrefValue(Defaults.PREF_RGB_BORDER_MODE),
    val palette: RgbColorPalette = RgbColorPalette.fromPrefValue(Defaults.PREF_RGB_COLOR_PALETTE),
    val target: RgbBorderTarget = RgbBorderTarget.fromPrefValue(Defaults.PREF_RGB_BORDER_TARGET),
    val primaryColor: Int = Defaults.PREF_RGB_BORDER_COLOR,
    val secondaryColor: Int = Defaults.PREF_RGB_BORDER_COLOR_SECONDARY,
    val thicknessDp: Float = Defaults.PREF_RGB_BORDER_THICKNESS,
    val speed: Float = Defaults.PREF_RGB_BORDER_SPEED,
    val opacity: Float = Defaults.PREF_RGB_BORDER_OPACITY,
    val cornerRadiusDp: Float = Defaults.PREF_RGB_BORDER_CORNER_RADIUS,
    val glowEnabled: Boolean = Defaults.PREF_RGB_BORDER_GLOW,
    val touchRippleEnabled: Boolean = Defaults.PREF_RGB_TOUCH_RIPPLE,
    val glowIntensity: Float = Defaults.PREF_RGB_GLOW_INTENSITY,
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
        const val MIN_GLOW_INTENSITY = 0.0f
        const val MAX_GLOW_INTENSITY = 2.0f
        const val BASE_CYCLE_DURATION_MS = 4000f
        const val MAX_FRAME_DELTA_MS = 100L
        const val IDLE_GAP_RESET_MS = 500L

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

        val CYBERPUNK_COLORS: IntArray = intArrayOf(
            0xFFFF00A0.toInt(),
            0xFFFF2A85.toInt(),
            0xFF8A2BE2.toInt(),
            0xFF00B8FF.toInt(),
            0xFF00F5FF.toInt(),
            0xFF7B2FF7.toInt(),
            0xFFFF00A0.toInt(),
        )

        val OCEAN_BLUE_COLORS: IntArray = intArrayOf(
            0xFF0047FF.toInt(),
            0xFF0088FF.toInt(),
            0xFF00D4FF.toInt(),
            0xFF00FFC8.toInt(),
            0xFF00A6E6.toInt(),
            0xFF0047FF.toInt(),
        )

        val EMERALD_COLORS: IntArray = intArrayOf(
            0xFF00A152.toInt(),
            0xFF00E676.toInt(),
            0xFF69F0AE.toInt(),
            0xFF00E5B0.toInt(),
            0xFF00C853.toInt(),
            0xFF00A152.toInt(),
        )

        val SUNSET_COLORS: IntArray = intArrayOf(
            0xFFFF1744.toInt(),
            0xFFFF6D00.toInt(),
            0xFFFFC400.toInt(),
            0xFFFF4081.toInt(),
            0xFFD50055.toInt(),
            0xFFFF1744.toInt(),
        )

        val AURORA_COLORS: IntArray = intArrayOf(
            0xFF00F5A0.toInt(),
            0xFF00D9F5.toInt(),
            0xFF4FACFE.toInt(),
            0xFF7B61FF.toInt(),
            0xFFB84DFF.toInt(),
            0xFF2CE6C5.toInt(),
            0xFF00F5A0.toInt(),
        )

        val FIRE_PLASMA_COLORS: IntArray = intArrayOf(
            0xFF8E0000.toInt(),
            0xFFFF1744.toInt(),
            0xFFFF5722.toInt(),
            0xFFFF9800.toInt(),
            0xFFFFEA00.toInt(),
            0xFFFF6D00.toInt(),
            0xFFD500F9.toInt(),
            0xFF8E0000.toInt(),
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
        fun clampGlowIntensity(value: Float): Float =
            value.coerceIn(MIN_GLOW_INTENSITY, MAX_GLOW_INTENSITY)

        /** Clamps frame delta-time so brief hitches never overshoot and long pauses resume smoothly. */
        @JvmStatic
        fun clampFrameDeltaMs(rawDeltaMs: Long): Long = when {
            rawDeltaMs <= 0L -> 0L
            rawDeltaMs >= IDLE_GAP_RESET_MS -> 0L
            else -> rawDeltaMs.coerceAtMost(MAX_FRAME_DELTA_MS)
        }

        /** Advances normalized animation phase in [0, 1) using delta-time and speed. */
        @JvmStatic
        fun advancePhase(currentPhase: Float, deltaMs: Long, speed: Float): Float {
            if (deltaMs <= 0L) return currentPhase - floor(currentPhase)
            val cycleMs = cycleDurationMs(speed).toFloat()
            val next = currentPhase + deltaMs.toFloat() / cycleMs
            return next - floor(next)
        }

        /** Advances continuous animation time in seconds scaled by speed. */
        @JvmStatic
        fun advanceAnimTimeSec(currentTimeSec: Float, deltaMs: Long, speed: Float): Float {
            if (deltaMs <= 0L) return currentTimeSec
            val next = currentTimeSec + (deltaMs.toFloat() * 0.001f) * clampSpeed(speed)
            // Wrap after 10,000 seconds to preserve float precision indefinitely.
            return if (next >= 10_000f) next - 10_000f else next
        }

        @JvmStatic
        fun cycleDurationMs(speed: Float): Long =
            (BASE_CYCLE_DURATION_MS / clampSpeed(speed)).roundToInt().toLong().coerceAtLeast(500L)

        /** Shared clock-based animation phase in [0, 1) so border, per-key glow, and ripples stay in sync. */
        @JvmStatic
        @JvmOverloads
        fun synchronizedPhase(speed: Float, uptimeMs: Long = SystemClock.uptimeMillis()): Float {
            val cycle = cycleDurationMs(speed)
            val mod = ((uptimeMs % cycle) + cycle) % cycle
            return mod.toFloat() / cycle.toFloat()
        }

        /** Smooth cosine wave in [0.25f, 1.0f] for breathing opacity modulation. */
        @JvmStatic
        fun breathingFactor(phase: Float): Float {
            val normalized = phase - floor(phase)
            val wave = (1.0 - cos(normalized * 2.0 * PI)) * 0.5
            return (0.25f + 0.75f * wave.toFloat()).coerceIn(0.25f, 1f)
        }

        /**
         * Calm organic inhale/exhale breathing curve in [0.18f, 1.0f] for [RgbBorderMode.BREATHING_PULSE].
         * Lingers gently at the trough and swells smoothly to a luminous peak.
         */
        @JvmStatic
        fun calmBreathingFactor(phase: Float): Float {
            val normalized = phase - floor(phase)
            val s = sin(normalized * PI).toFloat().coerceIn(0f, 1f)
            val shaped = s.pow(2.2f)
            return (0.18f + 0.82f * shaped).coerceIn(0.18f, 1f)
        }

        /** Closed-loop color array suitable for seamless sweep or repeating linear gradients. */
        @JvmStatic
        @JvmOverloads
        fun gradientColors(
            mode: RgbBorderMode,
            primaryColor: Int,
            secondaryColor: Int,
            palette: RgbColorPalette = RgbColorPalette.RAINBOW,
        ): IntArray = when (mode) {
            RgbBorderMode.CUSTOM_GRADIENT -> intArrayOf(
                primaryColor,
                interpolateColor(primaryColor, secondaryColor, 0.5f),
                secondaryColor,
                interpolateColor(secondaryColor, primaryColor, 0.5f),
                primaryColor,
            )
            RgbBorderMode.AURORA_WAVE -> if (palette == RgbColorPalette.RAINBOW) {
                AURORA_COLORS.copyOf()
            } else {
                palette.resolveColors(primaryColor)
            }
            RgbBorderMode.FIRE_PLASMA -> if (palette == RgbColorPalette.RAINBOW) {
                FIRE_PLASMA_COLORS.copyOf()
            } else {
                palette.resolveColors(primaryColor)
            }
            RgbBorderMode.RAINBOW,
            RgbBorderMode.WAVE,
            RgbBorderMode.PER_KEY_GLOW,
            RgbBorderMode.STARLIGHT_SPARKLE,
            RgbBorderMode.LASER_CROSSHAIR,
            RgbBorderMode.BREATHING_PULSE,
            RgbBorderMode.BREATHING,
            RgbBorderMode.STATIC -> palette.resolveColors(primaryColor)
        }

        /** Returns true when this config should render a single uniform color rather than a gradient shader. */
        @JvmStatic
        fun usesSolidColor(mode: RgbBorderMode, palette: RgbColorPalette): Boolean =
            mode != RgbBorderMode.CUSTOM_GRADIENT && palette == RgbColorPalette.CUSTOM_SINGLE

        /** Samples a color smoothly along a closed-loop color array at normalized [position] in any real range. */
        @JvmStatic
        fun sampleColor(colors: IntArray, position: Float): Int {
            if (colors.isEmpty()) return Defaults.PREF_RGB_BORDER_COLOR
            if (colors.size == 1) return colors[0]
            val t = position - floor(position)
            val scaled = t * (colors.size - 1)
            val index = scaled.toInt().coerceIn(0, colors.size - 2)
            val localT = scaled - index
            return interpolateColor(colors[index], colors[index + 1], localT)
        }

        @JvmStatic
        fun sampleActiveColor(config: RgbBorderConfig, position: Float): Int {
            val colors = gradientColors(config.mode, config.primaryColor, config.secondaryColor, config.palette)
            return if ((config.mode == RgbBorderMode.BREATHING || config.mode == RgbBorderMode.BREATHING_PULSE) &&
                usesSolidColor(config.mode, config.palette)
            ) {
                val factor = if (config.mode == RgbBorderMode.BREATHING_PULSE) {
                    (calmBreathingFactor(position) - 0.18f) / 0.82f
                } else {
                    (breathingFactor(position) - 0.25f) / 0.75f
                }
                interpolateColor(config.secondaryColor, config.primaryColor, factor)
            } else {
                sampleColor(colors, position)
            }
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

        /** Replaces the alpha channel of [color] with [alpha] in [0, 255]. */
        @JvmStatic
        fun withAlpha(color: Int, alpha: Int): Int =
            (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences): RgbBorderConfig = RgbBorderConfig(
            enabled = prefs.getBoolean(Settings.PREF_RGB_BORDER_ENABLED, Defaults.PREF_RGB_BORDER_ENABLED),
            showOuterBorder = prefs.getBoolean(Settings.PREF_RGB_BORDER_OUTER_ENABLED, Defaults.PREF_RGB_BORDER_OUTER_ENABLED),
            mode = RgbBorderMode.fromPrefValue(prefs.getString(Settings.PREF_RGB_BORDER_MODE, Defaults.PREF_RGB_BORDER_MODE)),
            palette = RgbColorPalette.fromPrefValue(prefs.getString(Settings.PREF_RGB_COLOR_PALETTE, Defaults.PREF_RGB_COLOR_PALETTE)),
            target = RgbBorderTarget.fromPrefValue(prefs.getString(Settings.PREF_RGB_BORDER_TARGET, Defaults.PREF_RGB_BORDER_TARGET)),
            primaryColor = prefs.getInt(Settings.PREF_RGB_BORDER_COLOR, Defaults.PREF_RGB_BORDER_COLOR),
            secondaryColor = prefs.getInt(Settings.PREF_RGB_BORDER_COLOR_SECONDARY, Defaults.PREF_RGB_BORDER_COLOR_SECONDARY),
            thicknessDp = clampThicknessDp(prefs.getFloat(Settings.PREF_RGB_BORDER_THICKNESS, Defaults.PREF_RGB_BORDER_THICKNESS)),
            speed = clampSpeed(prefs.getFloat(Settings.PREF_RGB_BORDER_SPEED, Defaults.PREF_RGB_BORDER_SPEED)),
            opacity = clampOpacity(prefs.getFloat(Settings.PREF_RGB_BORDER_OPACITY, Defaults.PREF_RGB_BORDER_OPACITY)),
            cornerRadiusDp = clampCornerRadiusDp(prefs.getFloat(Settings.PREF_RGB_BORDER_CORNER_RADIUS, Defaults.PREF_RGB_BORDER_CORNER_RADIUS)),
            glowEnabled = prefs.getBoolean(Settings.PREF_RGB_BORDER_GLOW, Defaults.PREF_RGB_BORDER_GLOW),
            touchRippleEnabled = prefs.getBoolean(Settings.PREF_RGB_TOUCH_RIPPLE, Defaults.PREF_RGB_TOUCH_RIPPLE),
            glowIntensity = clampGlowIntensity(prefs.getFloat(Settings.PREF_RGB_GLOW_INTENSITY, Defaults.PREF_RGB_GLOW_INTENSITY)),
        )
    }
}
