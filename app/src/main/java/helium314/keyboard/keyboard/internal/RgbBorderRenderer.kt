// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.roundToInt

/**
 * Draws a customizable RGB border lighting effect around a target rect inside [hostView]
 * with zero per-frame allocations and automatic lifecycle pausing when hidden or detached.
 */
class RgbBorderRenderer(private val hostView: View) {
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
    private val drawRect = RectF()
    private val shaderMatrix = Matrix()

    private var config: RgbBorderConfig = RgbBorderConfig()
    private var shader: Shader? = null
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedCenterX = 0f
    private var cachedCenterY = 0f
    private var cachedMode: RgbBorderMode? = null
    private var cachedPrimaryColor = 0
    private var cachedSecondaryColor = 0

    private var phase = 0f
    private var animator: ValueAnimator? = null
    private var isAttached = false
    private var isWindowVisible = false

    fun getConfig(): RgbBorderConfig = config

    fun isEnabled(): Boolean = config.enabled

    fun updateConfig(newConfig: RgbBorderConfig) {
        val shaderInvalidated = config.mode != newConfig.mode ||
            config.primaryColor != newConfig.primaryColor ||
            config.secondaryColor != newConfig.secondaryColor
        val speedChanged = config.speed != newConfig.speed
        config = newConfig
        if (shaderInvalidated) {
            shader = null
            cachedMode = null
        }
        if (speedChanged && animator != null) {
            animator?.duration = RgbBorderConfig.cycleDurationMs(config.speed)
        }
        updateAnimationState()
        hostView.invalidate()
    }

    fun onAttachedToWindow() {
        isAttached = true
        isWindowVisible = hostView.windowVisibility == View.VISIBLE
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
            addUpdateListener { anim ->
                phase = anim.animatedValue as Float
                hostView.invalidate()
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
        if (!config.enabled || targetRect.width() <= 0f || targetRect.height() <= 0f) return

        val density = hostView.resources.displayMetrics.density
        val thicknessPx = (config.thicknessDp * density).coerceAtLeast(1f)
        val halfStroke = thicknessPx * 0.5f
        val cornerRadiusPx = (config.cornerRadiusDp * density).coerceAtLeast(0f)

        drawRect.set(
            targetRect.left + halfStroke,
            targetRect.top + halfStroke,
            targetRect.right - halfStroke,
            targetRect.bottom - halfStroke,
        )
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) return

        val effectiveAlpha = when (config.mode) {
            RgbBorderMode.BREATHING -> config.opacity * RgbBorderConfig.breathingFactor(phase)
            else -> config.opacity
        }
        val mainAlpha = (effectiveAlpha * 255f).roundToInt().coerceIn(0, 255)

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
            ensureShader(targetRect)
            updateShaderMatrix(targetRect)
            borderPaint.shader = shader
            borderPaint.alpha = mainAlpha
            glowPaint.shader = shader
        }

        if (config.glowEnabled) {
            // Layered translucent strokes avoid BlurMaskFilter compatibility issues under hardware acceleration.
            glowPaint.strokeWidth = thicknessPx * 2.6f
            glowPaint.alpha = (mainAlpha * 0.18f).roundToInt()
            drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

            glowPaint.strokeWidth = thicknessPx * 1.6f
            glowPaint.alpha = (mainAlpha * 0.35f).roundToInt()
            drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)
        }

        borderPaint.strokeWidth = thicknessPx
        drawBorderShape(canvas, drawRect, cornerRadiusPx, borderPaint)
    }

    private fun drawBorderShape(canvas: Canvas, rect: RectF, radius: Float, paint: Paint) {
        if (radius > 0f) {
            canvas.drawRoundRect(rect, radius, radius, paint)
        } else {
            canvas.drawRect(rect, paint)
        }
    }

    private fun ensureShader(rect: RectF) {
        val w = rect.width()
        val h = rect.height()
        val cx = rect.centerX()
        val cy = rect.centerY()
        if (shader != null &&
            cachedWidth == w &&
            cachedHeight == h &&
            cachedCenterX == cx &&
            cachedCenterY == cy &&
            cachedMode == config.mode &&
            cachedPrimaryColor == config.primaryColor &&
            cachedSecondaryColor == config.secondaryColor
        ) {
            return
        }
        val colors = RgbBorderConfig.gradientColors(config.mode, config.primaryColor, config.secondaryColor)
        shader = when (config.mode) {
            RgbBorderMode.WAVE -> LinearGradient(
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
        cachedMode = config.mode
        cachedPrimaryColor = config.primaryColor
        cachedSecondaryColor = config.secondaryColor
    }

    private fun updateShaderMatrix(rect: RectF) {
        val s = shader ?: return
        shaderMatrix.reset()
        if (config.mode == RgbBorderMode.WAVE) {
            shaderMatrix.setTranslate(phase * rect.width(), 0f)
        } else {
            shaderMatrix.setRotate(phase * 360f, rect.centerX(), rect.centerY())
        }
        s.setLocalMatrix(shaderMatrix)
    }
}
