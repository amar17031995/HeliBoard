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
        assertEquals(RgbBorderMode.RAINBOW, RgbBorderMode.fromPrefValue("unknown"))
        assertEquals(RgbBorderMode.RAINBOW, RgbBorderMode.fromPrefValue(null))

        assertTrue(RgbBorderMode.RAINBOW.isAnimated)
        assertTrue(RgbBorderMode.WAVE.isAnimated)
        assertTrue(RgbBorderMode.BREATHING.isAnimated)
        assertTrue(RgbBorderMode.CUSTOM_GRADIENT.isAnimated)
        assertFalse(RgbBorderMode.STATIC.isAnimated)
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

        assertEquals(4000L, RgbBorderConfig.cycleDurationMs(1f))
        assertEquals(2000L, RgbBorderConfig.cycleDurationMs(2f))
        assertEquals(16000L, RgbBorderConfig.cycleDurationMs(0.25f))
    }

    @Test
    fun breathingCurveAndColorInterpolation() {
        assertEquals(0.25f, RgbBorderConfig.breathingFactor(0f), 0.001f)
        assertEquals(1f, RgbBorderConfig.breathingFactor(0.5f), 0.001f)
        assertEquals(0.25f, RgbBorderConfig.breathingFactor(1f), 0.001f)
        assertEquals(1f, RgbBorderConfig.breathingFactor(1.5f), 0.001f)

        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        assertEquals(red, RgbBorderConfig.interpolateColor(red, blue, -1f))
        assertEquals(blue, RgbBorderConfig.interpolateColor(red, blue, 2f))
        assertEquals(0xFF800080.toInt(), RgbBorderConfig.interpolateColor(red, blue, 0.5f))
    }

    @Test
    fun gradientColorsFormClosedLoop() {
        val rainbow = RgbBorderConfig.gradientColors(RgbBorderMode.RAINBOW, 0, 0)
        assertEquals(rainbow.first(), rainbow.last())

        val primary = 0xFF00E5FF.toInt()
        val secondary = 0xFFD500F9.toInt()
        val custom = RgbBorderConfig.gradientColors(RgbBorderMode.CUSTOM_GRADIENT, primary, secondary)
        assertEquals(primary, custom.first())
        assertEquals(primary, custom.last())
        assertTrue(custom.contains(secondary))
    }

    @Test
    fun fromPreferencesReadsAndClampsValues() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        prefs.edit(commit = true) { clear() }

        val defaults = RgbBorderConfig.fromPreferences(prefs)
        assertEquals(Defaults.PREF_RGB_BORDER_ENABLED, defaults.enabled)
        assertEquals(RgbBorderMode.RAINBOW, defaults.mode)
        assertEquals(RgbBorderTarget.FULL_FRAME, defaults.target)

        prefs.edit(commit = true) {
            putBoolean(Settings.PREF_RGB_BORDER_ENABLED, true)
            putString(Settings.PREF_RGB_BORDER_MODE, "custom_gradient")
            putString(Settings.PREF_RGB_BORDER_TARGET, "keyboard_area")
            putInt(Settings.PREF_RGB_BORDER_COLOR, 0xFF112233.toInt())
            putInt(Settings.PREF_RGB_BORDER_COLOR_SECONDARY, 0xFF445566.toInt())
            putFloat(Settings.PREF_RGB_BORDER_THICKNESS, 99f)
            putFloat(Settings.PREF_RGB_BORDER_SPEED, 0.01f)
            putFloat(Settings.PREF_RGB_BORDER_OPACITY, 5f)
            putFloat(Settings.PREF_RGB_BORDER_CORNER_RADIUS, -3f)
            putBoolean(Settings.PREF_RGB_BORDER_GLOW, false)
        }

        val custom = RgbBorderConfig.fromPreferences(prefs)
        assertTrue(custom.enabled)
        assertEquals(RgbBorderMode.CUSTOM_GRADIENT, custom.mode)
        assertEquals(RgbBorderTarget.KEYBOARD_AREA, custom.target)
        assertEquals(0xFF112233.toInt(), custom.primaryColor)
        assertEquals(0xFF445566.toInt(), custom.secondaryColor)
        assertEquals(RgbBorderConfig.MAX_THICKNESS_DP, custom.thicknessDp)
        assertEquals(RgbBorderConfig.MIN_SPEED, custom.speed)
        assertEquals(RgbBorderConfig.MAX_OPACITY, custom.opacity)
        assertEquals(RgbBorderConfig.MIN_CORNER_RADIUS_DP, custom.cornerRadiusDp)
        assertFalse(custom.glowEnabled)
    }
}
