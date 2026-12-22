// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class RgbBorderConfigTest {

    @Test
    fun modeParsingAndAnimationFlag() {
        assertEquals(RgbBorderMode.RAINBOW, RgbBorderMode.fromPrefValue("rainbow"))
        assertEquals(RgbBorderMode.WAVE, RgbBorderMode.fromPrefValue("wave"))
        assertEquals(RgbBorderMode.BREATHING, RgbBorderMode.fromPrefValue("breathing"))
        assertEquals(RgbBorderMode.CUSTOM_GRADIENT, RgbBorderMode.fromPrefValue("custom_gradient"))
        assertEquals(RgbBorderMode.STATIC, RgbBorderMode.fromPrefValue("static"))
        assertEquals(RgbBorderMode.PER_KEY_GLOW, RgbBorderMode.fromPrefValue("per_key_glow"))
        assertEquals(RgbBorderMode.AURORA_WAVE, RgbBorderMode.fromPrefValue("aurora_wave"))
        assertEquals(RgbBorderMode.STARLIGHT_SPARKLE, RgbBorderMode.fromPrefValue("starlight_sparkle"))
        assertEquals(RgbBorderMode.LASER_CROSSHAIR, RgbBorderMode.fromPrefValue("laser_crosshair"))
        assertEquals(RgbBorderMode.BREATHING_PULSE, RgbBorderMode.fromPrefValue("breathing_pulse"))
        assertEquals(RgbBorderMode.FIRE_PLASMA, RgbBorderMode.fromPrefValue("fire_plasma"))
        assertEquals(RgbBorderMode.RAINBOW, RgbBorderMode.fromPrefValue("unknown"))
        assertEquals(RgbBorderMode.RAINBOW, RgbBorderMode.fromPrefValue(null))

        assertTrue(RgbBorderMode.RAINBOW.isAnimated)
        assertTrue(RgbBorderMode.WAVE.isAnimated)
        assertTrue(RgbBorderMode.BREATHING.isAnimated)
        assertTrue(RgbBorderMode.CUSTOM_GRADIENT.isAnimated)
        assertTrue(RgbBorderMode.PER_KEY_GLOW.isAnimated)
        assertTrue(RgbBorderMode.AURORA_WAVE.isAnimated)
        assertTrue(RgbBorderMode.STARLIGHT_SPARKLE.isAnimated)
        assertTrue(RgbBorderMode.LASER_CROSSHAIR.isAnimated)
        assertTrue(RgbBorderMode.BREATHING_PULSE.isAnimated)
        assertTrue(RgbBorderMode.FIRE_PLASMA.isAnimated)
        assertFalse(RgbBorderMode.STATIC.isAnimated)

        assertTrue(RgbBorderMode.PER_KEY_GLOW.hasKeyUnderlayEffect)
        assertTrue(RgbBorderMode.AURORA_WAVE.hasKeyUnderlayEffect)
        assertTrue(RgbBorderMode.STARLIGHT_SPARKLE.hasKeyUnderlayEffect)
        assertTrue(RgbBorderMode.LASER_CROSSHAIR.hasKeyUnderlayEffect)
        assertTrue(RgbBorderMode.BREATHING_PULSE.hasKeyUnderlayEffect)
        assertTrue(RgbBorderMode.FIRE_PLASMA.hasKeyUnderlayEffect)
        assertFalse(RgbBorderMode.STATIC.hasKeyUnderlayEffect)
        assertFalse(RgbBorderMode.RAINBOW.hasKeyUnderlayEffect)
    }

    @Test
    fun paletteParsingAndClosedLoopColors() {
        assertEquals(RgbColorPalette.RAINBOW, RgbColorPalette.fromPrefValue("rainbow"))
        assertEquals(RgbColorPalette.CYBERPUNK, RgbColorPalette.fromPrefValue("cyberpunk"))
        assertEquals(RgbColorPalette.OCEAN_BLUE, RgbColorPalette.fromPrefValue("ocean_blue"))
        assertEquals(RgbColorPalette.EMERALD, RgbColorPalette.fromPrefValue("emerald"))
        assertEquals(RgbColorPalette.SUNSET, RgbColorPalette.fromPrefValue("sunset"))
        assertEquals(RgbColorPalette.CUSTOM_SINGLE, RgbColorPalette.fromPrefValue("custom_single"))
        assertEquals(RgbColorPalette.RAINBOW, RgbColorPalette.fromPrefValue("nonexistent"))
        assertEquals(RgbColorPalette.RAINBOW, RgbColorPalette.fromPrefValue(null))

        val custom = 0xFF12AB34.toInt()
        for (palette in RgbColorPalette.entries) {
            val colors = palette.resolveColors(custom)
            assertTrue(colors.size >= 2)
            assertEquals(colors.first(), colors.last())
            val swatch = palette.swatchColors(custom)
            assertTrue(swatch.size >= 2)
        }
        assertEquals(custom, RgbColorPalette.CUSTOM_SINGLE.resolveColors(custom).first())
        assertEquals(RgbBorderConfig.AURORA_COLORS.first(), RgbBorderConfig.AURORA_COLORS.last())
        assertEquals(RgbBorderConfig.FIRE_PLASMA_COLORS.first(), RgbBorderConfig.FIRE_PLASMA_COLORS.last())
    }

    @Test
    fun targetParsingFallsBackToFullFrame() {
        assertEquals(RgbBorderTarget.FULL_FRAME, RgbBorderTarget.fromPrefValue("full_frame"))
        assertEquals(RgbBorderTarget.KEYBOARD_AREA, RgbBorderTarget.fromPrefValue("keyboard_area"))
        assertEquals(RgbBorderTarget.FULL_FRAME, RgbBorderTarget.fromPrefValue("invalid"))
        assertEquals(RgbBorderTarget.FULL_FRAME, RgbBorderTarget.fromPrefValue(null))
    }

    @Test
    fun clampingAndCycleDuration() {
        assertEquals(RgbBorderConfig.MIN_THICKNESS_DP, RgbBorderConfig.clampThicknessDp(-1f))
        assertEquals(RgbBorderConfig.MAX_THICKNESS_DP, RgbBorderConfig.clampThicknessDp(20f))
        assertEquals(RgbBorderConfig.MIN_SPEED, RgbBorderConfig.clampSpeed(0f))
        assertEquals(RgbBorderConfig.MAX_SPEED, RgbBorderConfig.clampSpeed(10f))
        assertEquals(RgbBorderConfig.MIN_OPACITY, RgbBorderConfig.clampOpacity(-0.5f))
        assertEquals(RgbBorderConfig.MAX_OPACITY, RgbBorderConfig.clampOpacity(2f))
        assertEquals(RgbBorderConfig.MIN_CORNER_RADIUS_DP, RgbBorderConfig.clampCornerRadiusDp(-5f))
        assertEquals(RgbBorderConfig.MAX_CORNER_RADIUS_DP, RgbBorderConfig.clampCornerRadiusDp(100f))
        assertEquals(RgbBorderConfig.MIN_GLOW_INTENSITY, RgbBorderConfig.clampGlowIntensity(-1f))
        assertEquals(RgbBorderConfig.MAX_GLOW_INTENSITY, RgbBorderConfig.clampGlowIntensity(5f))

        assertEquals(4000L, RgbBorderConfig.cycleDurationMs(1f))
        assertEquals(2000L, RgbBorderConfig.cycleDurationMs(2f))
        assertEquals(16000L, RgbBorderConfig.cycleDurationMs(0.25f))

        assertEquals(0f, RgbBorderConfig.synchronizedPhase(1f, 0L), 0.001f)
        assertEquals(0.25f, RgbBorderConfig.synchronizedPhase(1f, 1000L), 0.001f)
        assertEquals(0.5f, RgbBorderConfig.synchronizedPhase(2f, 1000L), 0.001f)
    }

    @Test
    fun frameClockDeltaTimeSyncAndClamping() {
        assertEquals(0L, RgbBorderConfig.clampFrameDeltaMs(-5L))
        assertEquals(0L, RgbBorderConfig.clampFrameDeltaMs(0L))
        assertEquals(8L, RgbBorderConfig.clampFrameDeltaMs(8L))
        assertEquals(RgbBorderConfig.MAX_FRAME_DELTA_MS, RgbBorderConfig.clampFrameDeltaMs(200L))
        assertEquals(0L, RgbBorderConfig.clampFrameDeltaMs(1000L))

        // 120Hz ~8ms step at 1x speed (4000ms cycle -> 0.002 per frame)
        assertEquals(0.002f, RgbBorderConfig.advancePhase(0f, 8L, 1f), 0.0001f)
        // Wrap around past 1.0
        assertEquals(0.1f, RgbBorderConfig.advancePhase(0.85f, 1000L, 1f), 0.001f)
        assertEquals(0.5f, RgbBorderConfig.advanceAnimTimeSec(0f, 250L, 2f), 0.001f)

        RgbFrameClock.reset()
        assertEquals(0L, RgbFrameClock.tick(1000L, 1f))
        assertEquals(0f, RgbFrameClock.phase, 0.0001f)
        assertEquals(8L, RgbFrameClock.tick(1008L, 1f))
        assertEquals(0.002f, RgbFrameClock.phase, 0.0001f)
        // Same frame timestamp should not double-advance
        assertEquals(0L, RgbFrameClock.tick(1008L, 1f))
        assertEquals(0.002f, RgbFrameClock.phase, 0.0001f)
        // Long pause resets anchor without phase jump
        assertEquals(0L, RgbFrameClock.tick(5000L, 1f))
        assertEquals(0.002f, RgbFrameClock.phase, 0.0001f)
        // Pause clears anchor cleanly
        RgbFrameClock.pause()
        assertEquals(0L, RgbFrameClock.tick(5008L, 1f))
    }

    @Test
    fun breathingCurveAndColorInterpolation() {
        assertEquals(0.25f, RgbBorderConfig.breathingFactor(0f), 0.001f)
        assertEquals(1f, RgbBorderConfig.breathingFactor(0.5f), 0.001f)
        assertEquals(0.25f, RgbBorderConfig.breathingFactor(1f), 0.001f)
        assertEquals(1f, RgbBorderConfig.breathingFactor(1.5f), 0.001f)

        assertEquals(0.18f, RgbBorderConfig.calmBreathingFactor(0f), 0.001f)
        assertEquals(1f, RgbBorderConfig.calmBreathingFactor(0.5f), 0.001f)
        assertEquals(0.18f, RgbBorderConfig.calmBreathingFactor(1f), 0.001f)

        val aurora = RgbKeyEffectsRenderer.auroraWaveIntensity(0.4f, 0.6f, 0.25f)
        assertTrue(aurora in 0.28f..1f)
        val fire = RgbKeyEffectsRenderer.firePlasmaIntensity(0.5f, 0.9f, 1.2f)
        assertTrue(fire in 0.34f..1f)

        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        assertEquals(red, RgbBorderConfig.interpolateColor(red, blue, -1f))
        assertEquals(blue, RgbBorderConfig.interpolateColor(red, blue, 2f))
        assertEquals(0xFF800080.toInt(), RgbBorderConfig.interpolateColor(red, blue, 0.5f))
        assertEquals(0x40FF0000, RgbBorderConfig.withAlpha(red, 0x40))
    }

    @Test
    fun gradientColorsAndSamplingRespectPalettes() {
        val rainbow = RgbBorderConfig.gradientColors(RgbBorderMode.RAINBOW, 0, 0)
        assertEquals(rainbow.first(), rainbow.last())

        val auroraDefault = RgbBorderConfig.gradientColors(RgbBorderMode.AURORA_WAVE, 0, 0, RgbColorPalette.RAINBOW)
        assertEquals(RgbBorderConfig.AURORA_COLORS.first(), auroraDefault.first())
        val fireDefault = RgbBorderConfig.gradientColors(RgbBorderMode.FIRE_PLASMA, 0, 0, RgbColorPalette.RAINBOW)
        assertEquals(RgbBorderConfig.FIRE_PLASMA_COLORS.first(), fireDefault.first())
        val auroraCustomPalette = RgbBorderConfig.gradientColors(RgbBorderMode.AURORA_WAVE, 0, 0, RgbColorPalette.EMERALD)
        assertEquals(RgbBorderConfig.EMERALD_COLORS.first(), auroraCustomPalette.first())

        val cyberpunk = RgbBorderConfig.gradientColors(
            RgbBorderMode.PER_KEY_GLOW,
            0,
            0,
            RgbColorPalette.CYBERPUNK,
        )
        assertEquals(RgbBorderConfig.CYBERPUNK_COLORS.first(), cyberpunk.first())
        assertEquals(RgbBorderConfig.CYBERPUNK_COLORS.last(), cyberpunk.last())

        val primary = 0xFF00E5FF.toInt()
        val secondary = 0xFFD500F9.toInt()
        val custom = RgbBorderConfig.gradientColors(RgbBorderMode.CUSTOM_GRADIENT, primary, secondary)
        assertEquals(primary, custom.first())
        assertEquals(primary, custom.last())
        assertTrue(custom.contains(secondary))

        assertTrue(RgbBorderConfig.usesSolidColor(RgbBorderMode.PER_KEY_GLOW, RgbColorPalette.CUSTOM_SINGLE))
        assertFalse(RgbBorderConfig.usesSolidColor(RgbBorderMode.CUSTOM_GRADIENT, RgbColorPalette.CUSTOM_SINGLE))
        assertFalse(RgbBorderConfig.usesSolidColor(RgbBorderMode.RAINBOW, RgbColorPalette.CYBERPUNK))

        val sampled = RgbBorderConfig.sampleColor(intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0xFFFF0000.toInt()), 0.5f)
        assertEquals(0xFF0000FF.toInt(), sampled)
    }

    @Test
    fun fromPreferencesReadsAndClampsValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        prefs.edit(commit = true) { clear() }

        val defaults = RgbBorderConfig.fromPreferences(prefs)
        assertEquals(Defaults.PREF_RGB_BORDER_ENABLED, defaults.enabled)
        assertTrue(defaults.showOuterBorder)
        assertEquals(RgbBorderMode.RAINBOW, defaults.mode)
        assertEquals(RgbColorPalette.RAINBOW, defaults.palette)
        assertEquals(RgbBorderTarget.FULL_FRAME, defaults.target)
        assertEquals(Defaults.PREF_RGB_TOUCH_RIPPLE, defaults.touchRippleEnabled)
        assertEquals(Defaults.PREF_RGB_GLOW_INTENSITY, defaults.glowIntensity)

        prefs.edit(commit = true) {
            putBoolean(Settings.PREF_RGB_BORDER_ENABLED, true)
            putBoolean(Settings.PREF_RGB_BORDER_OUTER_ENABLED, false)
            putString(Settings.PREF_RGB_BORDER_MODE, "aurora_wave")
            putString(Settings.PREF_RGB_COLOR_PALETTE, "cyberpunk")
            putString(Settings.PREF_RGB_BORDER_TARGET, "keyboard_area")
            putInt(Settings.PREF_RGB_BORDER_COLOR, 0xFF112233.toInt())
            putInt(Settings.PREF_RGB_BORDER_COLOR_SECONDARY, 0xFF445566.toInt())
            putFloat(Settings.PREF_RGB_BORDER_THICKNESS, 99f)
            putFloat(Settings.PREF_RGB_BORDER_SPEED, 0.01f)
            putFloat(Settings.PREF_RGB_BORDER_OPACITY, 5f)
            putFloat(Settings.PREF_RGB_BORDER_CORNER_RADIUS, -3f)
            putFloat(Settings.PREF_RGB_GLOW_INTENSITY, 9f)
            putBoolean(Settings.PREF_RGB_BORDER_GLOW, false)
            putBoolean(Settings.PREF_RGB_TOUCH_RIPPLE, false)
        }

        val custom = RgbBorderConfig.fromPreferences(prefs)
        assertTrue(custom.enabled)
        assertFalse(custom.showOuterBorder)
        assertEquals(RgbBorderMode.AURORA_WAVE, custom.mode)
        assertEquals(RgbColorPalette.CYBERPUNK, custom.palette)
        assertEquals(RgbBorderTarget.KEYBOARD_AREA, custom.target)
        assertEquals(0xFF112233.toInt(), custom.primaryColor)
        assertEquals(0xFF445566.toInt(), custom.secondaryColor)
        assertEquals(RgbBorderConfig.MAX_THICKNESS_DP, custom.thicknessDp)
        assertEquals(RgbBorderConfig.MIN_SPEED, custom.speed)
        assertEquals(RgbBorderConfig.MAX_OPACITY, custom.opacity)
        assertEquals(RgbBorderConfig.MIN_CORNER_RADIUS_DP, custom.cornerRadiusDp)
        assertEquals(RgbBorderConfig.MAX_GLOW_INTENSITY, custom.glowIntensity)
        assertFalse(custom.glowEnabled)
        assertFalse(custom.touchRippleEnabled)
    }

    @Test
    fun disablingOuterBorderKeepsKeyLightingAndRipplesConfigured() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        prefs.edit(commit = true) {
            clear()
            putBoolean(Settings.PREF_RGB_BORDER_ENABLED, true)
            putBoolean(Settings.PREF_RGB_BORDER_OUTER_ENABLED, false)
            putBoolean(Settings.PREF_RGB_BORDER_GLOW, true)
            putBoolean(Settings.PREF_RGB_TOUCH_RIPPLE, true)
            putString(Settings.PREF_RGB_BORDER_MODE, RgbBorderMode.AURORA_WAVE.prefValue)
        }

        val config = RgbBorderConfig.fromPreferences(prefs)

        assertTrue(config.enabled)
        assertFalse(config.showOuterBorder)
        assertTrue(config.mode.hasKeyUnderlayEffect)
        assertTrue(config.glowEnabled)
        assertTrue(config.touchRippleEnabled)
    }
}
