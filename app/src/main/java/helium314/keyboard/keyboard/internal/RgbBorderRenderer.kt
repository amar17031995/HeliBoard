// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.animation.ValueAnimator
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.roundToInt

/**
 * Draws a customizable RGB border lighting effect with a smooth BlurMaskFilter neon glow
 * around a target rect inside [hostView], with zero per-frame allocations and automatic
 * lifecycle pausing when hidden or detached.
 */
class RgbBorderRenderer(private val hostView: View? = null) {
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val drawRect = RectF()
    private val shaderMatrix = Matrix()

    private var config: RgbBorderConfig = RgbBorderConfig()
    private var shader: Shader? = null
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedCenterX = 0f
    private var cachedCenterY = 0f
    private var cachedMode: RgbBorderMode? = null
    private var cachedPalette: RgbColorPalette? = null
    private var cachedPrimaryColor = 0
    private var cachedSecondaryColor = 0

    private var outerGlowFilter: BlurMaskFilter? = null
    private var innerGlowFilter: BlurMaskFilter? = null
    private var cachedOuterBlurRadius = -1f
    private var cachedInnerBlurRadius = -1f

    private var animator: ValueAnimator? = null
    private var isAttached = false
    private var isWindowVisible = false

    fun getConfig(): RgbBorderConfig = config

    fun isEnabled(): Boolean = config.enabled

    fun updateConfig(newConfig: RgbBorderConfig) {
        val shaderInvalidated = config.mode != newConfig.mode ||
            config.palette != newConfig.palette ||
            config.primaryColor != newConfig.primaryColor ||
            config.secondaryColor != newConfig.secondaryColor
        val speedChanged = config.speed != newConfig.speed
        config = newConfig
        if (shaderInvalidated) {
            shader = null
            cachedMode = null
            cachedPalette = null
        }
        if (speedChanged && animator != null) {
            animator?.duration = RgbBorderConfig.cycleDurationMs(config.speed)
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
        stopAnimation()
    }

    fun onWindowVisibilityChanged(visibility: Int) {
        isWindowVisible = visibility == View.VISIBLE
        updateAnimationState()
    }

    fun onVisibilityChanged() {
        updateAnimationState()
    }

    private fun shouldAnimate(): Boolean =
        hostView != null &&
            config.enabled &&
            config.mode.isAnimated &&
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
            existing.duration = RgbBorderConfig.cycleDurationMs(config.speed)
            if (!existing.isRunning) existing.start()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = RgbBorderConfig.cycleDurationMs(config.speed)
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            addUpdateListener {
                view.invalidate()
            }
            start()
        }
    }

    private fun stopAnimation() {
        animator?.cancel()
        animator = null
    }

    /** Draws the RGB border along [targetRect] (in [hostView] coordinates). */
    fun draw(canvas: Canvas, targetRect: RectF) {
        val density = hostView?.resources?.displayMetrics?.density ?: 1f
        val phase = if (config.mode.isAnimated) RgbBorderConfig.synchronizedPhase(config.speed) else 0f
        draw(canvas, targetRect, config, density, phase)
    }

    /** Draws the RGB border for an explicit [borderConfig], [density], and animation [phase] (used by live preview too). */
    fun draw(
        canvas: Canvas,
        targetRect: RectF,
        borderConfig: RgbBorderConfig,
        density: Float,
        phase: Float,
    ) {
        if (!borderConfig.enabled || targetRect.width() <= 0f || targetRect.height() <= 0f) return

        val thicknessPx = (borderConfig.thicknessDp * density).coerceAtLeast(1f)
        val halfStroke = thicknessPx * 0.5f
        val cornerRadiusPx = (borderConfig.cornerRadiusDp * density).coerceAtLeast(0f)
        // Slight breathing inset when soft neon glow is enabled so the inner halo feathers smoothly.
        val insetMargin = halfStroke + if (borderConfig.glowEnabled) density * 1.25f else 0f

        drawRect.set(
            targetRect.left + insetMargin,
            targetRect.top + insetMargin,
            targetRect.right - insetMargin,
            targetRect.bottom - insetMargin,
        )
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) return

        val modeAlphaScale = if (borderConfig.mode == RgbBorderMode.PER_KEY_GLOW) 0.72f else 1f
        val effectiveAlpha = when (borderConfig.mode) {
            RgbBorderMode.BREATHING -> borderConfig.opacity * RgbBorderConfig.breathingFactor(phase)
            else -> borderConfig.opacity * modeAlphaScale
        }
        val mainAlpha = (effectiveAlpha * 255f).roundToInt().coerceIn(0, 255)
        if (mainAlpha <= 0) return

        val isSolid = RgbBorderConfig.usesSolidColor(borderConfig.mode, borderConfig.palette)
        if (isSolid) {
            val activeColor = if (borderConfig.mode == RgbBorderMode.BREATHING) {
                val blend = (RgbBorderConfig.breathingFactor(phase) - 0.25f) / 0.75f
                RgbBorderConfig.interpolateColor(borderConfig.secondaryColor, borderConfig.primaryColor, blend)
            } else {
                borderConfig.primaryColor
            }
            borderPaint.shader = null
            borderPaint.color = activeColor
            borderPaint.alpha = mainAlpha
            glowPaint.shader = null
            glowPaint.color = activeColor
        } else {
            ensureShader(targetRect, borderConfig)
            updateShaderMatrix(targetRect, borderConfig, phase)
            borderPaint.shader = shader
            borderPaint.alpha = mainAlpha
            glowPaint.shader = shader
        }

        if (borderConfig.glowEnabled) {
            val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
            if (supportsBlur) {
                ensureBlurFilters(thicknessPx)

                // Wide diffused outer neon bloom.
                glowPaint.maskFilter = outerGlowFilter
                glowPaint.strokeWidth = thicknessPx * 2.2f
                glowPaint.alpha = (mainAlpha * 0.44f).roundToInt().coerceIn(0, 255)
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                // Tighter saturated mid glow.
                glowPaint.maskFilter = innerGlowFilter
                glowPaint.strokeWidth = thicknessPx * 1.35f
                glowPaint.alpha = (mainAlpha * 0.65f).roundToInt().coerceIn(0, 255)
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.maskFilter = null
            } else {
                // Multi-layered translucent fallback for hardware canvases on API < 28.
                glowPaint.maskFilter = null
                glowPaint.strokeWidth = thicknessPx * 3.4f
                glowPaint.alpha = (mainAlpha * 0.14f).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.strokeWidth = thicknessPx * 2.2f
                glowPaint.alpha = (mainAlpha * 0.24f).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.strokeWidth = thicknessPx * 1.4f
                glowPaint.alpha = (mainAlpha * 0.38f).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)
            }
        }

        // Crisp luminous core line.
        borderPaint.maskFilter = null
        borderPaint.strokeWidth = if (borderConfig.glowEnabled) (thicknessPx * 0.85f).coerceAtLeast(1f) else thicknessPx
        drawBorderShape(canvas, drawRect, cornerRadiusPx, borderPaint)

        // Subtle bright specular filament along the neon core for a smooth LED diffuser look.
        if (borderConfig.glowEnabled && thicknessPx >= 2f) {
            highlightPaint.strokeWidth = (thicknessPx * 0.28f).coerceAtLeast(0.75f)
            highlightPaint.alpha = (mainAlpha * 0.30f).roundToInt().coerceIn(0, 255)
            drawBorderShape(canvas, drawRect, cornerRadiusPx, highlightPaint)
        }
    }

    private fun drawBorderShape(canvas: Canvas, rect: RectF, radius: Float, paint: Paint) {
        if (radius > 0f) {
            canvas.drawRoundRect(rect, radius, radius, paint)
        } else {
            canvas.drawRect(rect, paint)
        }
    }

    private fun ensureBlurFilters(thicknessPx: Float) {
        val outerRadius = (thicknessPx * 3.2f).coerceIn(6f, 36f)
        val innerRadius = (thicknessPx * 1.35f).coerceIn(3f, 18f)
        if (outerGlowFilter == null || cachedOuterBlurRadius != outerRadius) {
            outerGlowFilter = BlurMaskFilter(outerRadius, BlurMaskFilter.Blur.NORMAL)
            cachedOuterBlurRadius = outerRadius
        }
        if (innerGlowFilter == null || cachedInnerBlurRadius != innerRadius) {
            innerGlowFilter = BlurMaskFilter(innerRadius, BlurMaskFilter.Blur.NORMAL)
            cachedInnerBlurRadius = innerRadius
        }
    }

    private fun ensureShader(rect: RectF, borderConfig: RgbBorderConfig) {
        val w = rect.width()
        val h = rect.height()
        val cx = rect.centerX()
        val cy = rect.centerY()
        if (shader != null &&
            cachedWidth == w &&
            cachedHeight == h &&
            cachedCenterX == cx &&
            cachedCenterY == cy &&
            cachedMode == borderConfig.mode &&
            cachedPalette == borderConfig.palette &&
            cachedPrimaryColor == borderConfig.primaryColor &&
            cachedSecondaryColor == borderConfig.secondaryColor
        ) {
            return
        }
        val colors = RgbBorderConfig.gradientColors(
            borderConfig.mode,
            borderConfig.primaryColor,
            borderConfig.secondaryColor,
            borderConfig.palette,
        )
        shader = when (borderConfig.mode) {
            RgbBorderMode.WAVE, RgbBorderMode.PER_KEY_GLOW, RgbBorderMode.STATIC -> LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.top,
                colors,
                null,
                Shader.TileMode.REPEAT,
            )
            else -> SweepGradient(cx, cy, colors, null)
        }
        cachedWidth = w
        cachedHeight = h
        cachedCenterX = cx
        cachedCenterY = cy
        cachedMode = borderConfig.mode
        cachedPalette = borderConfig.palette
        cachedPrimaryColor = borderConfig.primaryColor
        cachedSecondaryColor = borderConfig.secondaryColor
    }

    private fun updateShaderMatrix(rect: RectF, borderConfig: RgbBorderConfig, phase: Float) {
        val s = shader ?: return
        shaderMatrix.reset()
        when (borderConfig.mode) {
            RgbBorderMode.WAVE, RgbBorderMode.PER_KEY_GLOW ->
                shaderMatrix.setTranslate(phase * rect.width(), 0f)
            RgbBorderMode.STATIC -> Unit
            else -> shaderMatrix.setRotate(phase * 360f, rect.centerX(), rect.centerY())
        }
        s.setLocalMatrix(shaderMatrix)
    }
}
