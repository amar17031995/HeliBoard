// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws dynamic Per-Key RGB lighting effects (Per-Key Glow, Aurora Wave, Starlight Sparkle,
 * Laser Crosshair, Breathing Pulse, Fire & Plasma) and Touch Reactive Ripples for
 * [MainKeyboardView] (and provides reusable helpers for the settings live preview).
 *
 * Driven directly by [Choreographer.FrameCallback] with delta-time calculation via
 * [SystemClock.uptimeMillis] for native 60/90/120/144Hz synchronization, zero per-frame
 * allocations, and clean automatic pausing when hidden, detached, or idle.
 */
class RgbKeyEffectsRenderer(private val hostView: View? = null) {
    private class RippleState {
        var active = false
        var startTimeMs = 0L
        var centerX = 0f
        var centerY = 0f
        val keyRect = RectF()
        var maxRadius = 0f
        var color = 0
    }

    private class LaserState {
        var active = false
        var startTimeMs = 0L
        var centerX = 0f
        var centerY = 0f
        val keyRect = RectF()
        var color = 0
    }

    private class StarState {
        var active = false
        var startTimeMs = 0L
        var durationMs = 1100f
        val keyRect = RectF()
        var color = 0
        var twinklePhase = 0f
    }

    private val ripples = Array(MAX_RIPPLES) { RippleState() }
    private var nextRippleIndex = 0

    private val lasers = Array(MAX_LASERS) { LaserState() }
    private var nextLaserIndex = 0

    private val stars = Array(MAX_STARS) { StarState() }
    private var nextStarIndex = 0
    private var starSpawnAccumulatorMs = 0f
    private var lastStarUpdateMs = 0L
    private val random = Random(0x57A2197L)

    private val keyGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val keyRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rippleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val rippleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val laserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val laserCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    private val tempRect = RectF()
    private val shaderMatrix = Matrix()
    private var perKeyShader: LinearGradient? = null
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedMode: RgbBorderMode? = null
    private var cachedPalette: RgbColorPalette? = null
    private var cachedPrimaryColor = 0
    private var cachedSecondaryColor = 0
    private var cachedActiveColors: IntArray = RgbBorderConfig.RAINBOW_COLORS

    private var keyGlowBlurFilter: BlurMaskFilter? = null
    private var cachedKeyBlurRadius = -1f
    private var rippleBlurFilter: BlurMaskFilter? = null
    private var cachedRippleBlurRadius = -1f

    private var config: RgbBorderConfig = RgbBorderConfig()
    private var isFrameScheduled = false
    private var isAttached = false
    private var isWindowVisible = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            isFrameScheduled = false
            val view = hostView ?: return
            if (!shouldAnimate()) {
                return
            }
            RgbFrameClock.tick(SystemClock.uptimeMillis(), config.speed)
            view.invalidate()
            scheduleNextFrame()
        }
    }

    fun getConfig(): RgbBorderConfig = config

    fun isPerKeyGlowActive(): Boolean =
        config.enabled && config.mode.hasKeyUnderlayEffect

    fun hasActiveRipples(): Boolean {
        for (ripple in ripples) {
            if (ripple.active) return true
        }
        return false
    }

    fun hasActiveLasers(): Boolean {
        for (laser in lasers) {
            if (laser.active) return true
        }
        return false
    }

    fun updateConfig(newConfig: RgbBorderConfig) {
        val shaderInvalidated = config.mode != newConfig.mode ||
            config.palette != newConfig.palette ||
            config.primaryColor != newConfig.primaryColor ||
            config.secondaryColor != newConfig.secondaryColor
        config = newConfig
        if (shaderInvalidated) {
            perKeyShader = null
            cachedMode = null
            cachedPalette = null
            cachedActiveColors = RgbBorderConfig.gradientColors(
                config.mode,
                config.primaryColor,
                config.secondaryColor,
                config.palette,
            )
            if (config.mode != RgbBorderMode.STARLIGHT_SPARKLE) {
                clearStars()
            }
            if (config.mode != RgbBorderMode.LASER_CROSSHAIR) {
                clearLasers()
            }
        }
        if (!config.enabled || !config.touchRippleEnabled) {
            clearRipples()
        }
        if (!config.enabled) {
            clearStars()
            clearLasers()
        }
        updateAnimationState()
        hostView?.invalidate()
    }

    fun onAttachedToWindow() {
        isAttached = true
        isWindowVisible = hostView?.windowVisibility == View.VISIBLE
        updateAnimationState()
    }

    fun onDetachedFromWindow() {
        isAttached = false
        clearRipples()
        clearLasers()
        clearStars()
        stopAnimation()
        RgbFrameClock.pause()
    }

    fun onWindowVisibilityChanged(visibility: Int) {
        isWindowVisible = visibility == View.VISIBLE
        if (!isWindowVisible) {
            clearRipples()
            clearLasers()
            clearStars()
            RgbFrameClock.pause()
        }
        updateAnimationState()
    }

    fun onVisibilityChanged() {
        if (hostView?.isShown != true) {
            RgbFrameClock.pause()
        }
        updateAnimationState()
    }

    fun clearRipples() {
        for (ripple in ripples) {
            ripple.active = false
        }
    }

    fun clearLasers() {
        for (laser in lasers) {
            laser.active = false
        }
    }

    fun clearStars() {
        for (star in stars) {
            star.active = false
        }
        starSpawnAccumulatorMs = 0f
        lastStarUpdateMs = 0L
    }

    /** Triggers a reactive color pulse (and laser crosshair beams in [RgbBorderMode.LASER_CROSSHAIR]) centered on [key]. */
    fun triggerRipple(key: Key, paddingLeft: Int, paddingTop: Int, keyboardWidth: Int) {
        if (!config.enabled || key.isSpacer) return
        val wantsLaser = config.mode == RgbBorderMode.LASER_CROSSHAIR
        val wantsRipple = config.touchRippleEnabled
        if (!wantsLaser && !wantsRipple) return

        val left = (key.drawX + paddingLeft).toFloat()
        val top = (key.y + paddingTop).toFloat()
        val width = key.drawWidth.toFloat()
        val height = key.height.toFloat()
        if (width <= 0f || height <= 0f) return

        val centerX = left + width * 0.5f
        val centerY = top + height * 0.5f
        val phase = RgbFrameClock.phase
        val xOffset = if (keyboardWidth > 0) centerX / keyboardWidth.toFloat() else 0f
        val color = RgbBorderConfig.sampleActiveColor(config, phase + xOffset * 0.55f)
        val nowMs = SystemClock.uptimeMillis()

        if (wantsLaser) {
            val laser = lasers[nextLaserIndex]
            nextLaserIndex = (nextLaserIndex + 1) % MAX_LASERS
            laser.active = true
            laser.startTimeMs = nowMs
            laser.centerX = centerX
            laser.centerY = centerY
            laser.keyRect.set(left, top, left + width, top + height)
            laser.color = color
        }

        if (wantsRipple) {
            val slot = ripples[nextRippleIndex]
            nextRippleIndex = (nextRippleIndex + 1) % MAX_RIPPLES
            slot.active = true
            slot.startTimeMs = nowMs
            slot.centerX = centerX
            slot.centerY = centerY
            slot.keyRect.set(left, top, left + width, top + height)
            slot.maxRadius = max(height * 2.4f, min(width, height) * 2.8f)
            slot.color = color
        }

        updateAnimationState()
        hostView?.invalidate()
    }

    /** Draws active per-key lighting effect, laser beam underglow, and reactive ripples beneath keycaps. */
    fun drawUnderlay(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
    ) {
        if (!config.enabled || viewWidth <= 0f || viewHeight <= 0f) return

        val density = hostView?.resources?.displayMetrics?.density ?: 1f
        val now = SystemClock.uptimeMillis()
        RgbFrameClock.tick(now, config.speed)
        val phase = RgbFrameClock.phase
        val elapsedSec = RgbFrameClock.elapsedSec
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
        val glowStrength = RgbBorderConfig.clampGlowIntensity(config.glowIntensity)
        val shouldDrawGlow = config.glowEnabled && glowStrength > 0.01f
        val inset = density * 0.75f

        if (shouldDrawGlow) {
            ensureKeyGlowFilter(density, glowStrength)
        }

        when (config.mode) {
            RgbBorderMode.PER_KEY_GLOW -> drawPerKeyGlow(
                canvas, keyboard, paddingLeft, paddingTop, viewWidth, viewHeight,
                hasKeyBorders, density, phase, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            RgbBorderMode.AURORA_WAVE -> drawAuroraWave(
                canvas, keyboard, paddingLeft, paddingTop, viewWidth, viewHeight,
                hasKeyBorders, density, phase, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            RgbBorderMode.STARLIGHT_SPARKLE -> drawStarlightSparkle(
                canvas, keyboard, paddingLeft, paddingTop,
                hasKeyBorders, density, now, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            RgbBorderMode.LASER_CROSSHAIR -> drawLaserAmbientAndUnderlay(
                canvas, keyboard, paddingLeft, paddingTop, viewWidth, viewHeight,
                hasKeyBorders, density, now, phase, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            RgbBorderMode.BREATHING_PULSE -> drawBreathingPulse(
                canvas, keyboard, paddingLeft, paddingTop, viewWidth, viewHeight,
                hasKeyBorders, density, phase, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            RgbBorderMode.FIRE_PLASMA -> drawFirePlasma(
                canvas, keyboard, paddingLeft, paddingTop, viewWidth, viewHeight,
                hasKeyBorders, density, phase, elapsedSec, inset, supportsBlur, shouldDrawGlow, glowStrength,
            )
            else -> Unit
        }

        if (config.touchRippleEnabled) {
            if (shouldDrawGlow) {
                ensureRippleBlurFilter(density, glowStrength)
            }
            for (ripple in ripples) {
                if (!ripple.active) continue
                val rawProgress = (now - ripple.startTimeMs).toFloat() / RIPPLE_DURATION_MS
                if (rawProgress >= 1f) {
                    ripple.active = false
                    continue
                }
                val progress = rawProgress.coerceIn(0f, 1f)
                val eased = 1f - (1f - progress).pow(3)
                val fade = (1f - progress).pow(1.6f)
                val radius = min(ripple.keyRect.width(), ripple.keyRect.height()) * 0.3f +
                    ripple.maxRadius * eased

                // Bright pressed-key edge flash underneath the keycap.
                if (progress < 0.7f) {
                    val flashFade = (1f - progress / 0.7f).pow(1.5f)
                    val flashAlpha = (config.opacity * flashFade * 0.72f * (0.5f + 0.5f * glowStrength) * 255f)
                        .roundToInt().coerceIn(0, 255)
                    keyGlowPaint.shader = null
                    keyGlowPaint.color = ripple.color
                    keyGlowPaint.alpha = flashAlpha
                    keyGlowPaint.strokeWidth = density * 3.2f
                    keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) rippleBlurFilter else null
                    val cornerRadius = min(ripple.keyRect.height() * 0.18f, 8f * density)
                    canvas.drawRoundRect(ripple.keyRect, cornerRadius, cornerRadius, keyGlowPaint)
                    keyGlowPaint.maskFilter = null
                }

                // Expanding smooth glowing wave radiating into neighboring key gaps.
                val waveScale = (0.45f + 0.55f * glowStrength).coerceIn(0.15f, 1.6f)
                val waveAlpha = (config.opacity * fade * 0.42f * waveScale * 255f).roundToInt().coerceIn(0, 255)
                val ringAlpha = (config.opacity * fade * 0.62f * waveScale * 255f).roundToInt().coerceIn(0, 255)
                val ringRadius = radius.coerceAtLeast(1f)
                rippleStrokePaint.color = ripple.color
                rippleStrokePaint.alpha = ringAlpha
                rippleStrokePaint.strokeWidth = (density * (4.5f - 2.5f * eased)).coerceAtLeast(1.2f)
                rippleStrokePaint.maskFilter = if (supportsBlur && shouldDrawGlow) rippleBlurFilter else null
                canvas.drawCircle(ripple.centerX, ripple.centerY, ringRadius, rippleStrokePaint)
                rippleStrokePaint.maskFilter = null

                rippleFillPaint.shader = null
                rippleFillPaint.color = ripple.color
                rippleFillPaint.alpha = waveAlpha
                canvas.drawCircle(ripple.centerX, ripple.centerY, (ringRadius * 0.65f).coerceAtLeast(1f), rippleFillPaint)
            }
        }
    }

    private fun drawPerKeyGlow(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
        density: Float,
        phase: Float,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        ensurePerKeyShader(viewWidth, viewHeight, config)
        updatePerKeyShaderMatrix(viewWidth, phase)

        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        val baseAlpha = (config.opacity * 255f).roundToInt().coerceIn(0, 255)
        val fillScale = (0.4f + 0.6f * glowStrength).coerceIn(0.2f, 1.8f)
        val fillAlpha = (baseAlpha * (if (hasKeyBorders) 0.14f else 0.08f) * fillScale).roundToInt().coerceIn(0, 255)
        val haloAlpha = (baseAlpha * (if (hasKeyBorders) 0.42f else 0.30f) * glowStrength).roundToInt().coerceIn(0, 255)
        val rimAlpha = (baseAlpha * if (hasKeyBorders) 0.56f else 0.42f).roundToInt().coerceIn(0, 255)

        if (isSolid) {
            keyFillPaint.shader = null
            keyFillPaint.color = config.primaryColor
            keyGlowPaint.shader = null
            keyGlowPaint.color = config.primaryColor
            keyRimPaint.shader = null
            keyRimPaint.color = config.primaryColor
        } else {
            keyFillPaint.shader = perKeyShader
            keyGlowPaint.shader = perKeyShader
            keyRimPaint.shader = perKeyShader
        }

        keyFillPaint.alpha = fillAlpha
        keyGlowPaint.alpha = haloAlpha
        keyGlowPaint.strokeWidth = density * if (hasKeyBorders) 3.4f else 2.8f
        keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyGlowBlurFilter else null
        keyRimPaint.alpha = rimAlpha
        keyRimPaint.strokeWidth = density * if (hasKeyBorders) 1.25f else 1.0f

        for (key in keyboard.sortedKeys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val radius = min(tempRect.height() * 0.18f, 8f * density)

            canvas.drawRoundRect(tempRect, radius, radius, keyFillPaint)
            if (shouldDrawGlow) {
                canvas.drawRoundRect(tempRect, radius, radius, keyGlowPaint)
            }
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }
        keyGlowPaint.maskFilter = null
    }

    private fun drawAuroraWave(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
        density: Float,
        phase: Float,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        val colors = ensureActiveColors()
        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        val glowScale = glowStrength.coerceIn(0f, 2f)

        keyFillPaint.shader = null
        keyGlowPaint.shader = null
        keyRimPaint.shader = null
        keyGlowPaint.strokeWidth = density * if (hasKeyBorders) 3.8f else 3.0f
        keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyGlowBlurFilter else null
        keyRimPaint.strokeWidth = density * if (hasKeyBorders) 1.25f else 1.0f

        val baseFill = if (hasKeyBorders) 0.24f else 0.15f
        val baseHalo = if (hasKeyBorders) 0.48f else 0.34f
        val baseRim = if (hasKeyBorders) 0.62f else 0.46f

        for (key in keyboard.sortedKeys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val nx = tempRect.centerX() / viewWidth
            val ny = tempRect.centerY() / viewHeight
            val wave = auroraWaveIntensity(nx, ny, phase)
            val color = if (isSolid) {
                config.primaryColor
            } else {
                sampleAuroraColor(colors, nx, ny, phase)
            }
            val radius = min(tempRect.height() * 0.18f, 8f * density)

            val alphaFactor = config.opacity * wave
            keyFillPaint.color = color
            keyFillPaint.alpha = (alphaFactor * baseFill * (0.4f + 0.6f * glowScale) * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRect, radius, radius, keyFillPaint)

            if (shouldDrawGlow) {
                keyGlowPaint.color = color
                keyGlowPaint.alpha = (alphaFactor * baseHalo * glowScale * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRoundRect(tempRect, radius, radius, keyGlowPaint)
            }

            keyRimPaint.color = color
            keyRimPaint.alpha = (alphaFactor * baseRim * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }
        keyGlowPaint.maskFilter = null
    }

    private fun drawStarlightSparkle(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        hasKeyBorders: Boolean,
        density: Float,
        nowMs: Long,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        val keys = keyboard.sortedKeys
        if (keys.isEmpty()) return

        // Update spawn accumulator using clamped delta-time so stars never burst after wake-up.
        val rawDt = if (lastStarUpdateMs > 0L) nowMs - lastStarUpdateMs else 0L
        lastStarUpdateMs = nowMs
        val deltaMs = RgbBorderConfig.clampFrameDeltaMs(rawDt).toFloat()
        val spawnIntervalMs = (170f / RgbBorderConfig.clampSpeed(config.speed)).coerceIn(55f, 450f)
        starSpawnAccumulatorMs += deltaMs

        val colors = ensureActiveColors()
        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        var spawnsRemaining = 3
        while (starSpawnAccumulatorMs >= spawnIntervalMs && spawnsRemaining > 0) {
            starSpawnAccumulatorMs -= spawnIntervalMs
            spawnsRemaining--
            spawnStar(keys, paddingLeft, paddingTop, inset, nowMs, colors, isSolid)
        }
        // Keep accumulator bounded so it doesn't backlog.
        if (starSpawnAccumulatorMs > spawnIntervalMs * 2f) {
            starSpawnAccumulatorMs = spawnIntervalMs
        }

        // Faint ambient outline so the keyboard silhouette stays subtly lit between twinkles.
        val ambientColor = if (isSolid) config.primaryColor else colors[0]
        keyRimPaint.shader = null
        keyRimPaint.color = ambientColor
        keyRimPaint.alpha = (config.opacity * 0.14f * (0.4f + 0.6f * glowStrength) * 255f).roundToInt().coerceIn(0, 255)
        keyRimPaint.strokeWidth = density * 0.9f
        for (key in keys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val radius = min(tempRect.height() * 0.18f, 8f * density)
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }

        // Render active twinkling stars.
        keyFillPaint.shader = null
        keyGlowPaint.shader = null
        keyGlowPaint.strokeWidth = density * if (hasKeyBorders) 4.0f else 3.2f
        keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyGlowBlurFilter else null
        keyRimPaint.strokeWidth = density * 1.4f

        for (star in stars) {
            if (!star.active) continue
            val progress = (nowMs - star.startTimeMs).toFloat() / star.durationMs
            if (progress >= 1f) {
                star.active = false
                continue
            }
            val p = progress.coerceIn(0f, 1f)
            // Soft attack then long gentle fade out with subtle twinkle shimmer.
            val envelope = if (p < 0.22f) {
                (p / 0.22f).pow(1.4f)
            } else {
                ((1f - p) / 0.78f).pow(1.8f)
            }
            val twinkle = 0.78f + 0.22f * sin((p * 4f * PI.toFloat()) + star.twinklePhase)
            val brightness = (config.opacity * envelope * twinkle).coerceIn(0f, 1f)
            val radius = min(star.keyRect.height() * 0.18f, 8f * density)

            val tintColor = RgbBorderConfig.interpolateColor(star.color, Color.WHITE, 0.36f * envelope)
            keyFillPaint.color = tintColor
            keyFillPaint.alpha = (brightness * 0.38f * (0.4f + 0.6f * glowStrength) * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(star.keyRect, radius, radius, keyFillPaint)

            if (shouldDrawGlow) {
                keyGlowPaint.color = star.color
                keyGlowPaint.alpha = (brightness * 0.76f * glowStrength * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRoundRect(star.keyRect, radius, radius, keyGlowPaint)
            }

            keyRimPaint.color = tintColor
            keyRimPaint.alpha = (brightness * 0.90f * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(star.keyRect, radius, radius, keyRimPaint)
        }
        keyGlowPaint.maskFilter = null
    }

    private fun spawnStar(
        keys: List<Key>,
        paddingLeft: Int,
        paddingTop: Int,
        inset: Float,
        nowMs: Long,
        colors: IntArray,
        isSolid: Boolean,
    ) {
        val count = keys.size
        if (count == 0) return
        // Pick a non-spacer key in up to 6 tries to avoid allocating a filtered list.
        var chosen: Key? = null
        for (attempt in 0 until 6) {
            val candidate = keys[random.nextInt(count)]
            if (!candidate.isSpacer && candidate.drawWidth > 0 && candidate.height > 0) {
                chosen = candidate
                break
            }
        }
        val key = chosen ?: return
        val left = (key.drawX + paddingLeft).toFloat() + inset
        val top = (key.y + paddingTop).toFloat() + inset
        val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
        val bottom = (key.y + paddingTop + key.height).toFloat() - inset
        if (right <= left || bottom <= top) return

        val slot = stars[nextStarIndex]
        nextStarIndex = (nextStarIndex + 1) % MAX_STARS
        slot.active = true
        slot.startTimeMs = nowMs
        slot.durationMs = (750f + random.nextFloat() * 950f) / RgbBorderConfig.clampSpeed(config.speed).coerceAtLeast(0.5f)
        slot.keyRect.set(left, top, right, bottom)
        slot.color = if (isSolid) {
            config.primaryColor
        } else {
            RgbBorderConfig.sampleColor(colors, random.nextFloat())
        }
        slot.twinklePhase = random.nextFloat() * 2f * PI.toFloat()
    }

    private fun drawLaserAmbientAndUnderlay(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
        density: Float,
        nowMs: Long,
        phase: Float,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        // Subtle calm key outline grid so the keyboard feels primed for laser strikes.
        ensurePerKeyShader(viewWidth, viewHeight, config)
        updatePerKeyShaderMatrix(viewWidth, phase)
        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        if (isSolid) {
            keyRimPaint.shader = null
            keyRimPaint.color = config.primaryColor
        } else {
            keyRimPaint.shader = perKeyShader
        }
        keyRimPaint.alpha = (config.opacity * 0.20f * 255f).roundToInt().coerceIn(0, 255)
        keyRimPaint.strokeWidth = density * 0.9f

        for (key in keyboard.sortedKeys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val radius = min(tempRect.height() * 0.18f, 8f * density)
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }
        keyRimPaint.shader = null

        // Glowing laser beams underneath keys.
        if (shouldDrawGlow) {
            ensureRippleBlurFilter(density, glowStrength)
        }
        for (laser in lasers) {
            if (!laser.active) continue
            val rawProgress = (nowMs - laser.startTimeMs).toFloat() / LASER_DURATION_MS
            if (rawProgress >= 1f) {
                laser.active = false
                continue
            }
            drawLaserCrosshairBeams(
                canvas = canvas,
                laser = laser,
                width = viewWidth,
                height = viewHeight,
                progress = rawProgress.coerceIn(0f, 1f),
                opacity = config.opacity,
                glowStrength = glowStrength,
                density = density,
                supportsBlur = supportsBlur,
                shouldDrawGlow = shouldDrawGlow,
                isOverlay = false,
                hasKeyBorders = hasKeyBorders,
            )
        }
    }

    private fun drawBreathingPulse(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
        density: Float,
        phase: Float,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        val factor = RgbBorderConfig.calmBreathingFactor(phase)
        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        val color = if (isSolid) {
            val blend = (factor - 0.18f) / 0.82f
            RgbBorderConfig.interpolateColor(config.secondaryColor, config.primaryColor, blend)
        } else {
            val colors = ensureActiveColors()
            RgbBorderConfig.sampleColor(colors, phase * 0.5f)
        }

        val alphaBase = config.opacity * factor
        keyFillPaint.shader = null
        keyFillPaint.color = color
        keyFillPaint.alpha = (alphaBase * (if (hasKeyBorders) 0.22f else 0.14f) * (0.4f + 0.6f * glowStrength) * 255f)
            .roundToInt().coerceIn(0, 255)

        keyGlowPaint.shader = null
        keyGlowPaint.color = color
        keyGlowPaint.alpha = (alphaBase * (if (hasKeyBorders) 0.54f else 0.38f) * glowStrength * 255f)
            .roundToInt().coerceIn(0, 255)
        keyGlowPaint.strokeWidth = density * if (hasKeyBorders) 3.8f else 3.0f
        keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyGlowBlurFilter else null

        keyRimPaint.shader = null
        keyRimPaint.color = color
        keyRimPaint.alpha = (alphaBase * (if (hasKeyBorders) 0.66f else 0.48f) * 255f)
            .roundToInt().coerceIn(0, 255)
        keyRimPaint.strokeWidth = density * if (hasKeyBorders) 1.35f else 1.1f

        for (key in keyboard.sortedKeys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val radius = min(tempRect.height() * 0.18f, 8f * density)

            canvas.drawRoundRect(tempRect, radius, radius, keyFillPaint)
            if (shouldDrawGlow) {
                canvas.drawRoundRect(tempRect, radius, radius, keyGlowPaint)
            }
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }
        keyGlowPaint.maskFilter = null
    }

    private fun drawFirePlasma(
        canvas: Canvas,
        keyboard: Keyboard,
        paddingLeft: Int,
        paddingTop: Int,
        viewWidth: Float,
        viewHeight: Float,
        hasKeyBorders: Boolean,
        density: Float,
        phase: Float,
        elapsedSec: Float,
        inset: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        glowStrength: Float,
    ) {
        val colors = ensureActiveColors()
        val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
        val glowScale = glowStrength.coerceIn(0f, 2f)

        keyFillPaint.shader = null
        keyGlowPaint.shader = null
        keyRimPaint.shader = null
        keyGlowPaint.strokeWidth = density * if (hasKeyBorders) 3.8f else 3.0f
        keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) keyGlowBlurFilter else null
        keyRimPaint.strokeWidth = density * if (hasKeyBorders) 1.25f else 1.0f

        val baseFill = if (hasKeyBorders) 0.28f else 0.18f
        val baseHalo = if (hasKeyBorders) 0.56f else 0.40f
        val baseRim = if (hasKeyBorders) 0.68f else 0.52f

        for (key in keyboard.sortedKeys) {
            if (key.isSpacer) continue
            val left = (key.drawX + paddingLeft).toFloat() + inset
            val top = (key.y + paddingTop).toFloat() + inset
            val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
            val bottom = (key.y + paddingTop + key.height).toFloat() - inset
            if (right <= left || bottom <= top) continue
            tempRect.set(left, top, right, bottom)
            val nx = tempRect.centerX() / viewWidth
            val ny = tempRect.centerY() / viewHeight
            val heat = firePlasmaIntensity(nx, ny, elapsedSec)
            val color = if (isSolid) {
                config.primaryColor
            } else {
                sampleFirePlasmaColor(colors, nx, ny, phase, elapsedSec)
            }
            val radius = min(tempRect.height() * 0.18f, 8f * density)

            val alphaFactor = config.opacity * heat
            keyFillPaint.color = color
            keyFillPaint.alpha = (alphaFactor * baseFill * (0.4f + 0.6f * glowScale) * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRect, radius, radius, keyFillPaint)

            if (shouldDrawGlow) {
                keyGlowPaint.color = color
                keyGlowPaint.alpha = (alphaFactor * baseHalo * glowScale * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawRoundRect(tempRect, radius, radius, keyGlowPaint)
            }

            keyRimPaint.color = color
            keyRimPaint.alpha = (alphaFactor * baseRim * 255f).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
        }
        keyGlowPaint.maskFilter = null
    }

    /**
     * Draws translucent ripple pulse rings and crisp Laser Crosshair neon beams above keycaps
     * so touch effects remain clearly visible even on opaque zero-gap themes without obscuring labels.
     */
    fun drawOverlay(canvas: Canvas) {
        if (!config.enabled) return
        val wantsLaser = config.mode == RgbBorderMode.LASER_CROSSHAIR
        val wantsRipple = config.touchRippleEnabled
        if (!wantsLaser && !wantsRipple) return

        val density = hostView?.resources?.displayMetrics?.density ?: 1f
        val now = SystemClock.uptimeMillis()
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
        val glowStrength = RgbBorderConfig.clampGlowIntensity(config.glowIntensity)
        val shouldDrawGlow = config.glowEnabled && glowStrength > 0.01f
        if (shouldDrawGlow) {
            ensureRippleBlurFilter(density, glowStrength)
        }

        val viewW = hostView?.width?.toFloat() ?: canvas.width.toFloat()
        val viewH = hostView?.height?.toFloat() ?: canvas.height.toFloat()

        var anyActive = false
        if (wantsLaser) {
            for (laser in lasers) {
                if (!laser.active) continue
                val rawProgress = (now - laser.startTimeMs).toFloat() / LASER_DURATION_MS
                if (rawProgress >= 1f) {
                    laser.active = false
                    continue
                }
                anyActive = true
                drawLaserCrosshairBeams(
                    canvas = canvas,
                    laser = laser,
                    width = viewW,
                    height = viewH,
                    progress = rawProgress.coerceIn(0f, 1f),
                    opacity = config.opacity,
                    glowStrength = glowStrength,
                    density = density,
                    supportsBlur = supportsBlur,
                    shouldDrawGlow = shouldDrawGlow,
                    isOverlay = true,
                    hasKeyBorders = true,
                )
            }
        }

        if (wantsRipple) {
            for (ripple in ripples) {
                if (!ripple.active) continue
                val rawProgress = (now - ripple.startTimeMs).toFloat() / RIPPLE_DURATION_MS
                if (rawProgress >= 1f) {
                    ripple.active = false
                    continue
                }
                anyActive = true
                val progress = rawProgress.coerceIn(0f, 1f)
                val eased = 1f - (1f - progress).pow(3)
                val fade = (1f - progress).pow(1.8f)
                val ringRadius = (min(ripple.keyRect.width(), ripple.keyRect.height()) * 0.25f +
                    ripple.maxRadius * eased).coerceAtLeast(1f)

                val overlayAlpha = (config.opacity * fade * 0.22f * (0.5f + 0.5f * glowStrength) * 255f)
                    .roundToInt().coerceIn(0, 255)
                if (overlayAlpha > 0) {
                    rippleStrokePaint.color = ripple.color
                    rippleStrokePaint.alpha = overlayAlpha
                    rippleStrokePaint.strokeWidth = (density * (5f - 3f * eased)).coerceAtLeast(1.5f)
                    rippleStrokePaint.maskFilter = if (supportsBlur && shouldDrawGlow) rippleBlurFilter else null
                    canvas.drawCircle(ripple.centerX, ripple.centerY, ringRadius, rippleStrokePaint)
                    rippleStrokePaint.maskFilter = null
                }
            }
        }

        if (!anyActive && !isPerKeyGlowActive()) {
            stopAnimation()
        }
    }

    private fun drawLaserCrosshairBeams(
        canvas: Canvas,
        laser: LaserState,
        width: Float,
        height: Float,
        progress: Float,
        opacity: Float,
        glowStrength: Float,
        density: Float,
        supportsBlur: Boolean,
        shouldDrawGlow: Boolean,
        isOverlay: Boolean,
        hasKeyBorders: Boolean,
    ) {
        val eased = 1f - (1f - progress).pow(3)
        val fade = (1f - progress).pow(1.55f)
        val reachX = max(laser.centerX, width - laser.centerX) * eased
        val reachY = max(laser.centerY, height - laser.centerY) * eased
        val leftX = (laser.centerX - reachX).coerceAtLeast(0f)
        val rightX = (laser.centerX + reachX).coerceAtMost(width)
        val topY = (laser.centerY - reachY).coerceAtLeast(0f)
        val bottomY = (laser.centerY + reachY).coerceAtMost(height)

        val alphaMult = if (isOverlay) 0.42f else if (hasKeyBorders) 0.85f else 0.72f
        val beamAlpha = (opacity * fade * alphaMult * (0.45f + 0.55f * glowStrength) * 255f)
            .roundToInt().coerceIn(0, 255)
        if (beamAlpha <= 0) return

        // Wide glowing laser beam along row and column.
        laserPaint.color = laser.color
        laserPaint.alpha = beamAlpha
        laserPaint.strokeWidth = density * if (isOverlay) (3.8f - 1.8f * eased) else (6.5f - 2.5f * eased)
        laserPaint.maskFilter = if (supportsBlur && shouldDrawGlow) rippleBlurFilter else null
        canvas.drawLine(leftX, laser.centerY, rightX, laser.centerY, laserPaint)
        canvas.drawLine(laser.centerX, topY, laser.centerX, bottomY, laserPaint)
        laserPaint.maskFilter = null

        // Crisp neon white-hot inner filament along the beam center.
        val coreAlpha = (opacity * fade * (if (isOverlay) 0.36f else 0.65f) * 255f).roundToInt().coerceIn(0, 255)
        if (coreAlpha > 0) {
            laserCorePaint.alpha = coreAlpha
            laserCorePaint.strokeWidth = density * (1.35f - 0.5f * eased).coerceAtLeast(0.75f)
            canvas.drawLine(leftX, laser.centerY, rightX, laser.centerY, laserCorePaint)
            canvas.drawLine(laser.centerX, topY, laser.centerX, bottomY, laserCorePaint)
        }

        // Highlight the struck key frame on underlay pass.
        if (!isOverlay) {
            val radius = min(laser.keyRect.height() * 0.18f, 8f * density)
            keyGlowPaint.shader = null
            keyGlowPaint.color = laser.color
            keyGlowPaint.alpha = (opacity * fade * 0.9f * 255f).roundToInt().coerceIn(0, 255)
            keyGlowPaint.strokeWidth = density * 2.8f
            keyGlowPaint.maskFilter = if (supportsBlur && shouldDrawGlow) rippleBlurFilter else null
            canvas.drawRoundRect(laser.keyRect, radius, radius, keyGlowPaint)
            keyGlowPaint.maskFilter = null
        }
    }

    private fun shouldAnimate(): Boolean =
        hostView != null &&
            config.enabled &&
            (config.mode.hasKeyUnderlayEffect || hasActiveRipples() || hasActiveLasers()) &&
            isAttached &&
            isWindowVisible &&
            hostView.isShown

    private fun updateAnimationState() {
        if (shouldAnimate()) {
            startAnimation()
        } else {
            stopAnimation()
        }
    }

    private fun startAnimation() {
        if (isFrameScheduled) return
        RgbFrameClock.tick(SystemClock.uptimeMillis(), config.speed)
        scheduleNextFrame()
    }

    private fun scheduleNextFrame() {
        if (isFrameScheduled || !shouldAnimate()) return
        isFrameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopAnimation() {
        if (!isFrameScheduled) return
        isFrameScheduled = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun ensureActiveColors(): IntArray {
        if (cachedMode != config.mode ||
            cachedPalette != config.palette ||
            cachedPrimaryColor != config.primaryColor ||
            cachedSecondaryColor != config.secondaryColor
        ) {
            cachedActiveColors = RgbBorderConfig.gradientColors(
                config.mode,
                config.primaryColor,
                config.secondaryColor,
                config.palette,
            )
            cachedMode = config.mode
            cachedPalette = config.palette
            cachedPrimaryColor = config.primaryColor
            cachedSecondaryColor = config.secondaryColor
        }
        return cachedActiveColors
    }

    private fun ensureKeyGlowFilter(density: Float, glowStrength: Float) {
        val factor = 0.65f + 0.35f * glowStrength.coerceIn(0.2f, 2f)
        val radius = (5.5f * density * factor).coerceIn(3.5f, 28f)
        if (keyGlowBlurFilter == null || cachedKeyBlurRadius != radius) {
            keyGlowBlurFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            cachedKeyBlurRadius = radius
        }
    }

    private fun ensureRippleBlurFilter(density: Float, glowStrength: Float) {
        val factor = 0.65f + 0.35f * glowStrength.coerceIn(0.2f, 2f)
        val radius = (6.5f * density * factor).coerceIn(4f, 30f)
        if (rippleBlurFilter == null || cachedRippleBlurRadius != radius) {
            rippleBlurFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            cachedRippleBlurRadius = radius
        }
    }

    private fun ensurePerKeyShader(width: Float, height: Float, cfg: RgbBorderConfig) {
        if (perKeyShader != null &&
            cachedWidth == width &&
            cachedHeight == height &&
            cachedMode == cfg.mode &&
            cachedPalette == cfg.palette &&
            cachedPrimaryColor == cfg.primaryColor &&
            cachedSecondaryColor == cfg.secondaryColor
        ) {
            return
        }
        val colors = ensureActiveColors()
        perKeyShader = LinearGradient(
            0f,
            0f,
            width,
            height * 0.35f,
            colors,
            null,
            Shader.TileMode.REPEAT,
        )
        cachedWidth = width
        cachedHeight = height
    }

    private fun updatePerKeyShaderMatrix(width: Float, phase: Float) {
        val s = perKeyShader ?: return
        shaderMatrix.reset()
        shaderMatrix.setTranslate(phase * width, 0f)
        s.setLocalMatrix(shaderMatrix)
    }

    companion object {
        const val MAX_RIPPLES = 12
        const val MAX_LASERS = 8
        const val MAX_STARS = 18
        const val RIPPLE_DURATION_MS = 520f
        const val LASER_DURATION_MS = 480f

        /** Smooth diagonal silk wave brightness in [0.28f, 1.0f] for Aurora Wave mode. */
        fun auroraWaveIntensity(nx: Float, ny: Float, phase: Float): Float {
            val w1 = sin((nx * 1.15f + ny * 0.85f - phase) * 2f * PI.toFloat())
            val w2 = sin((nx * 1.85f + ny * 1.15f - phase * 2f) * 2f * PI.toFloat())
            return (0.64f + 0.24f * w1 + 0.12f * w2).coerceIn(0.28f, 1f)
        }

        /** Smoothly sampled diagonal silk color for Aurora Wave mode. */
        fun sampleAuroraColor(colors: IntArray, nx: Float, ny: Float, phase: Float): Int {
            val ripple = 0.14f * sin((nx * 0.65f - ny * 1.05f - phase * 1.5f) * 2f * PI.toFloat())
            val pos = nx * 0.55f + ny * 0.45f - phase + ripple
            return RgbBorderConfig.sampleColor(colors, pos)
        }

        /** Warm upward-flickering heat intensity in [0.34f, 1.0f] for Fire & Plasma mode. */
        fun firePlasmaIntensity(nx: Float, ny: Float, elapsedSec: Float): Float {
            val baseHeat = 0.46f + 0.54f * ny.coerceIn(0f, 1f)
            val flicker = 0.84f + 0.16f * sin(elapsedSec * 4.5f + nx * 7.1f + ny * 3.7f)
            return (baseHeat * flicker).coerceIn(0.34f, 1f)
        }

        /** Upward-flowing ember and plasma gradient color for Fire & Plasma mode. */
        fun sampleFirePlasmaColor(colors: IntArray, nx: Float, ny: Float, phase: Float, elapsedSec: Float): Int {
            val swirl = 0.12f * sin(nx * 3.1f * PI.toFloat() + elapsedSec * 1.4f) +
                0.07f * sin(nx * 5.3f * PI.toFloat() - elapsedSec * 2.1f)
            val pos = (1f - ny) * 0.78f - phase * 1.2f + swirl
            return RgbBorderConfig.sampleColor(colors, pos)
        }

        /**
         * Reusable soft radial ripple painter for the interactive settings preview card.
         */
        fun drawPreviewRipple(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            maxRadius: Float,
            progress: Float,
            color: Int,
            opacity: Float,
            density: Float,
            glowEnabled: Boolean,
            strokePaint: Paint,
            fillPaint: Paint,
            blurFilter: BlurMaskFilter?,
            glowIntensity: Float = 1f,
        ) {
            val t = progress.coerceIn(0f, 1f)
            val eased = 1f - (1f - t).pow(3)
            val fade = (1f - t).pow(1.6f)
            val radius = (maxRadius * 0.16f + maxRadius * 0.84f * eased).coerceAtLeast(1f)
            val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
            val glowScale = RgbBorderConfig.clampGlowIntensity(glowIntensity)
            val shouldDrawGlow = glowEnabled && glowScale > 0.01f

            val fillAlpha = (opacity * fade * 0.25f * (0.4f + 0.6f * glowScale) * 255f).roundToInt().coerceIn(0, 255)
            val ringAlpha = (opacity * fade * 0.72f * (0.4f + 0.6f * glowScale) * 255f).roundToInt().coerceIn(0, 255)

            fillPaint.shader = RadialGradient(
                centerX,
                centerY,
                radius,
                intArrayOf(
                    RgbBorderConfig.withAlpha(color, fillAlpha),
                    RgbBorderConfig.withAlpha(color, 0),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(centerX, centerY, radius, fillPaint)
            fillPaint.shader = null

            strokePaint.color = color
            strokePaint.alpha = ringAlpha
            strokePaint.strokeWidth = (density * (3.5f - 2f * eased)).coerceAtLeast(1f)
            strokePaint.maskFilter = if (supportsBlur && shouldDrawGlow) blurFilter else null
            canvas.drawCircle(centerX, centerY, radius, strokePaint)
            strokePaint.maskFilter = null
        }

        /**
         * Reusable horizontal + vertical neon laser beam painter for the interactive settings preview card.
         */
        fun drawPreviewLaserCrosshair(
            canvas: Canvas,
            centerX: Float,
            centerY: Float,
            width: Float,
            height: Float,
            progress: Float,
            color: Int,
            opacity: Float,
            density: Float,
            glowEnabled: Boolean,
            glowIntensity: Float,
            beamPaint: Paint,
            corePaint: Paint,
            blurFilter: BlurMaskFilter?,
        ) {
            val t = progress.coerceIn(0f, 1f)
            val eased = 1f - (1f - t).pow(3)
            val fade = (1f - t).pow(1.5f)
            val reachX = max(centerX, width - centerX) * eased
            val reachY = max(centerY, height - centerY) * eased
            val leftX = (centerX - reachX).coerceAtLeast(0f)
            val rightX = (centerX + reachX).coerceAtMost(width)
            val topY = (centerY - reachY).coerceAtLeast(0f)
            val bottomY = (centerY + reachY).coerceAtMost(height)

            val glowScale = RgbBorderConfig.clampGlowIntensity(glowIntensity)
            val shouldDrawGlow = glowEnabled && glowScale > 0.01f
            val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated

            beamPaint.color = color
            beamPaint.alpha = (opacity * fade * 0.85f * (0.45f + 0.55f * glowScale) * 255f)
                .roundToInt().coerceIn(0, 255)
            beamPaint.strokeWidth = density * (4.2f - 1.8f * eased)
            beamPaint.maskFilter = if (supportsBlur && shouldDrawGlow) blurFilter else null
            canvas.drawLine(leftX, centerY, rightX, centerY, beamPaint)
            canvas.drawLine(centerX, topY, centerX, bottomY, beamPaint)
            beamPaint.maskFilter = null

            corePaint.color = Color.WHITE
            corePaint.alpha = (opacity * fade * 0.72f * 255f).roundToInt().coerceIn(0, 255)
            corePaint.strokeWidth = density * (1.25f - 0.4f * eased).coerceAtLeast(0.75f)
            canvas.drawLine(leftX, centerY, rightX, centerY, corePaint)
            canvas.drawLine(centerX, topY, centerX, bottomY, corePaint)
        }
    }
}
