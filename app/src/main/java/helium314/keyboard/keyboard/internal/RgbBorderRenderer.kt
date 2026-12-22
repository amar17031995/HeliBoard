// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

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
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a customizable RGB border lighting effect with a smooth BlurMaskFilter neon glow
 * around a target rect inside [hostView], synchronized directly to display VSYNC via
 * [Choreographer.FrameCallback] with delta-time calculation via [SystemClock.uptimeMillis],
 * zero per-frame allocations, and automatic lifecycle pausing when hidden or detached.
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

    fun isEnabled(): Boolean = config.enabled && config.showOuterBorder

    fun updateConfig(newConfig: RgbBorderConfig) {
        val shaderInvalidated = config.mode != newConfig.mode ||
            config.palette != newConfig.palette ||
            config.primaryColor != newConfig.primaryColor ||
            config.secondaryColor != newConfig.secondaryColor
        config = newConfig
        if (shaderInvalidated) {
            shader = null
            cachedMode = null
            cachedPalette = null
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
        RgbFrameClock.pause()
    }

    fun onWindowVisibilityChanged(visibility: Int) {
        isWindowVisible = visibility == View.VISIBLE
        if (!isWindowVisible) {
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

    private fun shouldAnimate(): Boolean =
        hostView != null &&
            config.enabled &&
            config.showOuterBorder &&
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

    /** Draws the RGB border along [targetRect] (in [hostView] coordinates). */
    fun draw(canvas: Canvas, targetRect: RectF) {
        val density = hostView?.resources?.displayMetrics?.density ?: 1f
        val phase = if (config.mode.isAnimated) RgbFrameClock.phase else 0f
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

        val glowStrength = RgbBorderConfig.clampGlowIntensity(borderConfig.glowIntensity)
        val shouldDrawGlow = borderConfig.glowEnabled && glowStrength > 0.01f
        val thicknessPx = (borderConfig.thicknessDp * density).coerceAtLeast(1f)
        val halfStroke = thicknessPx * 0.5f
        val cornerRadiusPx = (borderConfig.cornerRadiusDp * density).coerceAtLeast(0f)
        // Slight breathing inset when soft neon glow is enabled so the inner halo feathers smoothly.
        val insetMargin = halfStroke + if (shouldDrawGlow) density * 1.25f else 0f

        drawRect.set(
            targetRect.left + insetMargin,
            targetRect.top + insetMargin,
            targetRect.right - insetMargin,
            targetRect.bottom - insetMargin,
        )
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) return

        val modeAlphaScale = when (borderConfig.mode) {
            RgbBorderMode.PER_KEY_GLOW -> 0.72f
            RgbBorderMode.LASER_CROSSHAIR -> 0.58f
            RgbBorderMode.STARLIGHT_SPARKLE -> {
                val shimmer = 0.78f + 0.22f * sin(phase * 2f * PI.toFloat() * 3f)
                0.76f * shimmer
            }
            RgbBorderMode.FIRE_PLASMA -> {
                val flicker = 0.90f + 0.10f * sin(phase * 2f * PI.toFloat() * 5f)
                0.96f * flicker
            }
            else -> 1f
        }
        val effectiveAlpha = when (borderConfig.mode) {
            RgbBorderMode.BREATHING -> borderConfig.opacity * RgbBorderConfig.breathingFactor(phase)
            RgbBorderMode.BREATHING_PULSE -> borderConfig.opacity * RgbBorderConfig.calmBreathingFactor(phase)
            else -> borderConfig.opacity * modeAlphaScale
        }
        val mainAlpha = (effectiveAlpha * 255f).roundToInt().coerceIn(0, 255)
        if (mainAlpha <= 0) return

        val isSolid = RgbBorderConfig.usesSolidColor(borderConfig.mode, borderConfig.palette)
        if (isSolid) {
            val activeColor = when (borderConfig.mode) {
                RgbBorderMode.BREATHING -> {
                    val blend = (RgbBorderConfig.breathingFactor(phase) - 0.25f) / 0.75f
                    RgbBorderConfig.interpolateColor(borderConfig.secondaryColor, borderConfig.primaryColor, blend)
                }
                RgbBorderMode.BREATHING_PULSE -> {
                    val blend = (RgbBorderConfig.calmBreathingFactor(phase) - 0.18f) / 0.82f
                    RgbBorderConfig.interpolateColor(borderConfig.secondaryColor, borderConfig.primaryColor, blend)
                }
                else -> borderConfig.primaryColor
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

        if (shouldDrawGlow) {
            val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P || !canvas.isHardwareAccelerated
            val outerScale = (0.44f * glowStrength).coerceIn(0f, 0.92f)
            val innerScale = (0.65f * glowStrength).coerceIn(0f, 1.0f)
            if (supportsBlur) {
                ensureBlurFilters(thicknessPx, glowStrength)

                // Wide diffused outer neon bloom.
                glowPaint.maskFilter = outerGlowFilter
                glowPaint.strokeWidth = thicknessPx * (1.8f + 0.4f * glowStrength)
                glowPaint.alpha = (mainAlpha * outerScale).roundToInt().coerceIn(0, 255)
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                // Tighter saturated mid glow.
                glowPaint.maskFilter = innerGlowFilter
                glowPaint.strokeWidth = thicknessPx * (1.15f + 0.2f * glowStrength)
                glowPaint.alpha = (mainAlpha * innerScale).roundToInt().coerceIn(0, 255)
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.maskFilter = null
            } else {
                // Multi-layered translucent fallback for hardware canvases on API < 28.
                glowPaint.maskFilter = null
                glowPaint.strokeWidth = thicknessPx * (2.6f + 0.8f * glowStrength)
                glowPaint.alpha = (mainAlpha * (0.14f * glowStrength).coerceAtMost(0.4f)).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.strokeWidth = thicknessPx * (1.8f + 0.4f * glowStrength)
                glowPaint.alpha = (mainAlpha * (0.24f * glowStrength).coerceAtMost(0.6f)).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)

                glowPaint.strokeWidth = thicknessPx * 1.4f
                glowPaint.alpha = (mainAlpha * (0.38f * glowStrength).coerceAtMost(0.8f)).roundToInt()
                drawBorderShape(canvas, drawRect, cornerRadiusPx, glowPaint)
            }
        }

        // Crisp luminous core line.
        borderPaint.maskFilter = null
        borderPaint.strokeWidth = if (shouldDrawGlow) (thicknessPx * 0.85f).coerceAtLeast(1f) else thicknessPx
        drawBorderShape(canvas, drawRect, cornerRadiusPx, borderPaint)

        // Subtle bright specular filament along the neon core for a smooth LED diffuser look.
        if (shouldDrawGlow && thicknessPx >= 2f) {
            highlightPaint.strokeWidth = (thicknessPx * 0.28f).coerceAtLeast(0.75f)
            highlightPaint.alpha = (mainAlpha * (0.30f * glowStrength).coerceAtMost(0.55f)).roundToInt().coerceIn(0, 255)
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

    private fun ensureBlurFilters(thicknessPx: Float, glowStrength: Float) {
        val radiusFactor = 0.65f + 0.35f * glowStrength.coerceIn(0.2f, 2f)
        val outerRadius = (thicknessPx * 3.2f * radiusFactor).coerceIn(5f, 44f)
        val innerRadius = (thicknessPx * 1.35f * radiusFactor).coerceIn(2.5f, 22f)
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
            RgbBorderMode.WAVE,
            RgbBorderMode.PER_KEY_GLOW,
            RgbBorderMode.LASER_CROSSHAIR,
            RgbBorderMode.STATIC -> LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.top,
                colors,
                null,
                Shader.TileMode.REPEAT,
            )
            RgbBorderMode.AURORA_WAVE -> LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                colors,
                null,
                Shader.TileMode.REPEAT,
            )
            RgbBorderMode.FIRE_PLASMA -> LinearGradient(
                rect.left,
                rect.bottom,
                rect.left,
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
            RgbBorderMode.WAVE,
            RgbBorderMode.PER_KEY_GLOW,
            RgbBorderMode.LASER_CROSSHAIR ->
                shaderMatrix.setTranslate(phase * rect.width(), 0f)
            RgbBorderMode.AURORA_WAVE ->
                shaderMatrix.setTranslate(phase * rect.width(), phase * rect.height())
            RgbBorderMode.FIRE_PLASMA ->
                shaderMatrix.setTranslate(0f, -phase * rect.height())
            RgbBorderMode.STATIC -> Unit
            else -> shaderMatrix.setRotate(phase * 360f, rect.centerX(), rect.centerY())
        }
        s.setLocalMatrix(shaderMatrix)
    }
}
