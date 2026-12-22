// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.animation.ValueAnimator
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Draws Per-Key RGB Glow underglow and Touch Reactive Ripples for [MainKeyboardView]
 * (and provides reusable helpers for the settings live preview), with zero per-frame
 * allocations and automatic animation pausing when idle, hidden, or detached.
 */
class RgbKeyEffectsRenderer(private val hostView: View? = null) {
    private class RippleState {
        var active = false
        var startTimeMs = 0L
        var centerX = 0f
        var centerY = 0f
        var keyRect = RectF()
        var maxRadius = 0f
        var color = 0
    }

    private val ripples = Array(MAX_RIPPLES) { RippleState() }
    private var nextRippleIndex = 0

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

    private val tempRect = RectF()
    private val shaderMatrix = Matrix()
    private var perKeyShader: LinearGradient? = null
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedMode: RgbBorderMode? = null
    private var cachedPalette: RgbColorPalette? = null
    private var cachedPrimaryColor = 0
    private var cachedSecondaryColor = 0

    private var keyGlowBlurFilter: BlurMaskFilter? = null
    private var cachedKeyBlurRadius = -1f
    private var rippleBlurFilter: BlurMaskFilter? = null
    private var cachedRippleBlurRadius = -1f

    private var config: RgbBorderConfig = RgbBorderConfig()
    private var animator: ValueAnimator? = null
    private var isAttached = false
    private var isWindowVisible = false

    fun getConfig(): RgbBorderConfig = config

    fun isPerKeyGlowActive(): Boolean =
        config.enabled && config.mode == RgbBorderMode.PER_KEY_GLOW

    fun hasActiveRipples(): Boolean {
        for (ripple in ripples) {
            if (ripple.active) return true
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
        }
        if (!config.enabled || !config.touchRippleEnabled) {
            clearRipples()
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
        stopAnimation()
    }

    fun onWindowVisibilityChanged(visibility: Int) {
        isWindowVisible = visibility == View.VISIBLE
        if (!isWindowVisible) {
            clearRipples()
        }
        updateAnimationState()
    }

    fun onVisibilityChanged() {
        updateAnimationState()
    }

    fun clearRipples() {
        for (ripple in ripples) {
            ripple.active = false
        }
    }

    /** Triggers a reactive color pulse centered on [key]. */
    fun triggerRipple(key: Key, paddingLeft: Int, paddingTop: Int, keyboardWidth: Int) {
        if (!config.enabled || !config.touchRippleEnabled || key.isSpacer) return
        val left = (key.drawX + paddingLeft).toFloat()
        val top = (key.y + paddingTop).toFloat()
        val width = key.drawWidth.toFloat()
        val height = key.height.toFloat()
        if (width <= 0f || height <= 0f) return

        val centerX = left + width * 0.5f
        val centerY = top + height * 0.5f
        val phase = RgbBorderConfig.synchronizedPhase(config.speed)
        val xOffset = if (keyboardWidth > 0) centerX / keyboardWidth.toFloat() else 0f
        val color = RgbBorderConfig.sampleActiveColor(config, phase + xOffset * 0.55f)

        val slot = ripples[nextRippleIndex]
        nextRippleIndex = (nextRippleIndex + 1) % MAX_RIPPLES
        slot.active = true
        slot.startTimeMs = SystemClock.uptimeMillis()
        slot.centerX = centerX
        slot.centerY = centerY
        slot.keyRect.set(left, top, left + width, top + height)
        slot.maxRadius = max(height * 2.4f, min(width, height) * 2.8f)
        slot.color = color

        updateAnimationState()
        hostView?.invalidate()
    }

    /** Draws per-key glow and reactive ripple underlay beneath key backgrounds and labels. */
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
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated

        if (config.mode == RgbBorderMode.PER_KEY_GLOW) {
            val phase = RgbBorderConfig.synchronizedPhase(config.speed, now)
            ensurePerKeyShader(viewWidth, viewHeight, config)
            updatePerKeyShaderMatrix(viewWidth, phase)
            ensureKeyGlowFilter(density)

            val isSolid = RgbBorderConfig.usesSolidColor(config.mode, config.palette)
            val baseAlpha = (config.opacity * 255f).roundToInt().coerceIn(0, 255)
            val fillAlpha = (baseAlpha * if (hasKeyBorders) 0.14f else 0.08f).roundToInt().coerceIn(0, 255)
            val haloAlpha = (baseAlpha * if (hasKeyBorders) 0.42f else 0.30f).roundToInt().coerceIn(0, 255)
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
            keyGlowPaint.maskFilter = if (supportsBlur) keyGlowBlurFilter else null
            keyRimPaint.alpha = rimAlpha
            keyRimPaint.strokeWidth = density * if (hasKeyBorders) 1.25f else 1.0f

            val inset = density * 0.75f
            for (key in keyboard.sortedKeys) {
                if (key.isSpacer) continue
                val left = (key.drawX + paddingLeft).toFloat() + inset
                val top = (key.y + paddingTop).toFloat() + inset
                val right = (key.drawX + paddingLeft + key.drawWidth).toFloat() - inset
                val bottom = (key.y + paddingTop + key.height).toFloat() - inset
                if (right <= left || bottom <= top) continue
                tempRect.set(left, top, right, bottom)
                val radius = min(tempRect.height() * 0.18f, 8f * density)

                // Subtle translucent base glow behind key.
                canvas.drawRoundRect(tempRect, radius, radius, keyFillPaint)
                // Soft diffused neon halo around individual keycap edge.
                if (config.glowEnabled) {
                    canvas.drawRoundRect(tempRect, radius, radius, keyGlowPaint)
                }
                // Crisp subtle neon rim outline so keys look cleanly backlit.
                canvas.drawRoundRect(tempRect, radius, radius, keyRimPaint)
            }
            keyGlowPaint.maskFilter = null
        }

        if (config.touchRippleEnabled) {
            ensureRippleBlurFilter(density)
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
                    val flashAlpha = (config.opacity * flashFade * 0.72f * 255f).roundToInt().coerceIn(0, 255)
                    keyGlowPaint.shader = null
                    keyGlowPaint.color = ripple.color
                    keyGlowPaint.alpha = flashAlpha
                    keyGlowPaint.strokeWidth = density * 3.2f
                    keyGlowPaint.maskFilter = if (supportsBlur && config.glowEnabled) rippleBlurFilter else null
                    val cornerRadius = min(ripple.keyRect.height() * 0.18f, 8f * density)
                    canvas.drawRoundRect(ripple.keyRect, cornerRadius, cornerRadius, keyGlowPaint)
                    keyGlowPaint.maskFilter = null
                }

                // Expanding smooth glowing wave radiating into neighboring key gaps.
                val waveAlpha = (config.opacity * fade * 0.42f * 255f).roundToInt().coerceIn(0, 255)
                val ringAlpha = (config.opacity * fade * 0.62f * 255f).roundToInt().coerceIn(0, 255)
                val ringRadius = radius.coerceAtLeast(1f)
                rippleStrokePaint.color = ripple.color
                rippleStrokePaint.alpha = ringAlpha
                rippleStrokePaint.strokeWidth = (density * (4.5f - 2.5f * eased)).coerceAtLeast(1.2f)
                rippleStrokePaint.maskFilter = if (supportsBlur && config.glowEnabled) rippleBlurFilter else null
                canvas.drawCircle(ripple.centerX, ripple.centerY, ringRadius, rippleStrokePaint)
                rippleStrokePaint.maskFilter = null

                rippleFillPaint.shader = null
                rippleFillPaint.color = ripple.color
                rippleFillPaint.alpha = waveAlpha
                canvas.drawCircle(ripple.centerX, ripple.centerY, (ringRadius * 0.65f).coerceAtLeast(1f), rippleFillPaint)
            }
        }
    }

    /**
     * Draws an ultra-subtle translucent ripple pulse ring above keycaps so touch reactive ripples
     * remain visible even on opaque zero-gap themes without obscuring key labels.
     */
    fun drawOverlay(canvas: Canvas) {
        if (!config.enabled || !config.touchRippleEnabled) return
        val density = hostView?.resources?.displayMetrics?.density ?: 1f
        val now = SystemClock.uptimeMillis()
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
        ensureRippleBlurFilter(density)

        var anyActive = false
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

            // Kept deliberately translucent so key labels remain sharp and readable.
            val overlayAlpha = (config.opacity * fade * 0.22f * 255f).roundToInt().coerceIn(0, 255)
            if (overlayAlpha > 0) {
                rippleStrokePaint.color = ripple.color
                rippleStrokePaint.alpha = overlayAlpha
                rippleStrokePaint.strokeWidth = (density * (5f - 3f * eased)).coerceAtLeast(1.5f)
                rippleStrokePaint.maskFilter = if (supportsBlur && config.glowEnabled) rippleBlurFilter else null
                canvas.drawCircle(ripple.centerX, ripple.centerY, ringRadius, rippleStrokePaint)
                rippleStrokePaint.maskFilter = null
            }
        }

        if (!anyActive && !isPerKeyGlowActive()) {
            stopAnimation()
        }
    }

    private fun shouldAnimate(): Boolean =
        hostView != null &&
            config.enabled &&
            (config.mode == RgbBorderMode.PER_KEY_GLOW || hasActiveRipples()) &&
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
        val view = hostView ?: return
        val existing = animator
        if (existing != null) {
            if (!existing.isRunning) existing.start()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            addUpdateListener {
                if (!shouldAnimate()) {
                    stopAnimation()
                    return@addUpdateListener
                }
                view.invalidate()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    private fun ensureKeyGlowFilter(density: Float) {
        val radius = (5.5f * density).coerceIn(4f, 22f)
        if (keyGlowBlurFilter == null || cachedKeyBlurRadius != radius) {
            keyGlowBlurFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            cachedKeyBlurRadius = radius
        }
    }

    private fun ensureRippleBlurFilter(density: Float) {
        val radius = (6.5f * density).coerceIn(5f, 24f)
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
        val colors = RgbBorderConfig.gradientColors(cfg.mode, cfg.primaryColor, cfg.secondaryColor, cfg.palette)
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
        cachedMode = cfg.mode
        cachedPalette = cfg.palette
        cachedPrimaryColor = cfg.primaryColor
        cachedSecondaryColor = cfg.secondaryColor
    }

    private fun updatePerKeyShaderMatrix(width: Float, phase: Float) {
        val s = perKeyShader ?: return
        shaderMatrix.reset()
        shaderMatrix.setTranslate(phase * width, 0f)
        s.setLocalMatrix(shaderMatrix)
    }

    companion object {
        const val MAX_RIPPLES = 12
        const val RIPPLE_DURATION_MS = 520f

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
        ) {
            val t = progress.coerceIn(0f, 1f)
            val eased = 1f - (1f - t).pow(3)
            val fade = (1f - t).pow(1.6f)
            val radius = (maxRadius * 0.16f + maxRadius * 0.84f * eased).coerceAtLeast(1f)
            val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated

            val fillAlpha = (opacity * fade * 0.25f * 255f).roundToInt().coerceIn(0, 255)
            val ringAlpha = (opacity * fade * 0.72f * 255f).roundToInt().coerceIn(0, 255)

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
            strokePaint.maskFilter = if (supportsBlur && glowEnabled) blurFilter else null
            canvas.drawCircle(centerX, centerY, radius, strokePaint)
            strokePaint.maskFilter = null
        }
    }
}
