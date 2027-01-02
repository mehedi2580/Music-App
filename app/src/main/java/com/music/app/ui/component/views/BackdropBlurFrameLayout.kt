/*
 * Copyright (c) 2026 Music App Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.music.app.ui.component.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.min

/**
 * Capsule/pill container supporting two cohesive floating-bar surface modes:
 * 1. [SurfaceMode.BLUR]: Real-time Android 12+ `RenderEffect` backdrop blur over
 *    a target source view (e.g. `fragment_container`) at 1/3 resolution with frosted
 *    tint and specular glass rim, gracefully falling back to frosted translucency on API 26-30.
 * 2. [SurfaceMode.COVER_ART]: Smooth cover-art dynamic gradient fill with matching rim.
 */
class BackdropBlurFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class SurfaceMode {
        BLUR,
        COVER_ART
    }

    private var surfaceMode: SurfaceMode = SurfaceMode.BLUR
    private var backdropSourceRef: WeakReference<View>? = null
    private var listenerAttachedTo: WeakReference<ViewTreeObserver>? = null
    private var cornerRadiusPxOverride: Float = -1f

    private var coverStartColor: Int = Color.TRANSPARENT
    private var coverEndColor: Int = Color.TRANSPARENT
    private var coverBorderColor: Int = Color.TRANSPARENT
    private var hasCoverColors: Boolean = false

    private val clipPath = Path()
    private val boundsRect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val myLocation = IntArray(2)
    private val sourceLocation = IntArray(2)

    private var lastGradientWidth = 0
    private var lastGradientHeight = 0
    private var lastGradientStart = 0
    private var lastGradientEnd = 0
    private var cachedGradient: LinearGradient? = null

    private val blurRenderer: BlurRenderer? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Api31BlurRenderer() else null

    private val sourceDrawListener = ViewTreeObserver.OnDrawListener {
        if (!isRecordingBackdrop &&
            surfaceMode == SurfaceMode.BLUR &&
            isShown &&
            alpha > 0.01f &&
            width > 0 &&
            height > 0
        ) {
            postInvalidateOnAnimation()
        }
    }

    init {
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val w = view.width
                val h = view.height
                if (w <= 0 || h <= 0) return
                outline.setRoundRect(0, 0, w, h, resolveCornerRadius(w, h))
            }
        }
    }

    fun setSurfaceMode(mode: SurfaceMode) {
        if (surfaceMode == mode) return
        surfaceMode = mode
        if (mode == SurfaceMode.BLUR) {
            registerSourceListenerIfNeeded()
        } else {
            unregisterSourceListener()
        }
        invalidate()
    }

    fun setBackdropSource(source: View?) {
        val current = backdropSourceRef?.get()
        if (current === source) return
        unregisterSourceListener()
        backdropSourceRef = source?.let(::WeakReference)
        if (isAttachedToWindow && surfaceMode == SurfaceMode.BLUR) {
            registerSourceListenerIfNeeded()
        }
        invalidate()
    }

    fun setCoverGradient(startColor: Int, endColor: Int, borderColor: Int) {
        if (hasCoverColors &&
            coverStartColor == startColor &&
            coverEndColor == endColor &&
            coverBorderColor == borderColor
        ) {
            return
        }
        hasCoverColors = true
        coverStartColor = startColor
        coverEndColor = endColor
        coverBorderColor = borderColor
        cachedGradient = null
        if (surfaceMode == SurfaceMode.COVER_ART) {
            invalidate()
        }
    }

    fun clearCoverGradient() {
        if (!hasCoverColors) return
        hasCoverColors = false
        cachedGradient = null
        if (surfaceMode == SurfaceMode.COVER_ART) {
            invalidate()
        }
    }

    fun setCornerRadiusDp(dp: Float) {
        cornerRadiusPxOverride = if (dp < 0f) -1f else dp * resources.displayMetrics.density
        updateGeometry(width, height)
        invalidateOutline()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (surfaceMode == SurfaceMode.BLUR) {
            registerSourceListenerIfNeeded()
        }
    }

    override fun onDetachedFromWindow() {
        unregisterSourceListener()
        blurRenderer?.discard()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGeometry(w, h)
        cachedGradient = null
        invalidateOutline()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w > 0 && h > 0) {
            val saveCount = canvas.save()
            canvas.clipPath(clipPath)
            drawSurfaceBackground(canvas, w, h)
            canvas.restoreToCount(saveCount)
        }
        super.dispatchDraw(canvas)
        if (w > 0 && h > 0) {
            drawSurfaceBorder(canvas, w, h)
        }
    }

    private fun drawSurfaceBackground(canvas: Canvas, w: Int, h: Int) {
        val isDark = isDarkTheme()
        when (surfaceMode) {
            SurfaceMode.BLUR -> {
                val source = backdropSourceRef?.get()
                val drewLiveBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    blurRenderer != null &&
                    source != null &&
                    source.isShown &&
                    canvas.isHardwareAccelerated &&
                    !isRecordingBackdrop &&
                    drawLiveBackdropBlur(canvas, source, w, h)

                fillPaint.shader = null
                fillPaint.color = if (drewLiveBlur) {
                    if (isDark) {
                        Color.argb(148, 20, 21, 26)
                    } else {
                        Color.argb(176, 250, 250, 255)
                    }
                } else {
                    val surface = MaterialColors.getColor(
                        context,
                        MaterialR.attr.colorSurfaceContainerHigh,
                        if (isDark) 0xFF1D1E24.toInt() else 0xFFF3F3F8.toInt()
                    )
                    ColorUtils.setAlphaComponent(surface, if (isDark) 232 else 242)
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            }

            SurfaceMode.COVER_ART -> {
                if (hasCoverColors) {
                    if (cachedGradient == null ||
                        lastGradientWidth != w ||
                        lastGradientHeight != h ||
                        lastGradientStart != coverStartColor ||
                        lastGradientEnd != coverEndColor
                    ) {
                        lastGradientWidth = w
                        lastGradientHeight = h
                        lastGradientStart = coverStartColor
                        lastGradientEnd = coverEndColor
                        cachedGradient = LinearGradient(
                            0f,
                            0f,
                            w.toFloat(),
                            h.toFloat(),
                            coverStartColor,
                            coverEndColor,
                            Shader.TileMode.CLAMP
                        )
                    }
                    fillPaint.shader = cachedGradient
                    fillPaint.color = Color.WHITE
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                } else {
                    fillPaint.shader = null
                    val surface = MaterialColors.getColor(
                        context,
                        MaterialR.attr.colorSurfaceContainerHigh,
                        if (isDark) 0xFF1D1E24.toInt() else 0xFFF3F3F8.toInt()
                    )
                    fillPaint.color = ColorUtils.setAlphaComponent(surface, 242)
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                }
            }
        }
    }

    private fun drawSurfaceBorder(canvas: Canvas, w: Int, h: Int) {
        val density = resources.displayMetrics.density
        val strokeWidth = 0.85f * density
        val inset = strokeWidth / 2f
        val radius = (resolveCornerRadius(w, h) - inset).coerceAtLeast(0f)
        borderPaint.strokeWidth = strokeWidth
        borderPaint.color = if (surfaceMode == SurfaceMode.COVER_ART && hasCoverColors) {
            coverBorderColor
        } else if (isDarkTheme()) {
            Color.argb(46, 255, 255, 255)
        } else {
            Color.argb(26, 0, 0, 0)
        }
        canvas.drawRoundRect(
            inset,
            inset,
            w - inset,
            h - inset,
            radius,
            radius,
            borderPaint
        )
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun drawLiveBackdropBlur(
        canvas: Canvas,
        source: View,
        w: Int,
        h: Int
    ): Boolean {
        val renderer = blurRenderer ?: return false
        getLocationOnScreen(myLocation)
        source.getLocationOnScreen(sourceLocation)
        val dx = (myLocation[0] - sourceLocation[0]).toFloat()
        val dy = (myLocation[1] - sourceLocation[1]).toFloat()
        val density = resources.displayMetrics.density

        isRecordingBackdrop = true
        return try {
            renderer.render(
                canvas = canvas,
                source = source,
                width = w,
                height = h,
                offsetX = dx,
                offsetY = dy,
                blurRadiusPx = 18f * density
            )
        } catch (_: Throwable) {
            false
        } finally {
            isRecordingBackdrop = false
        }
    }

    private fun updateGeometry(w: Int, h: Int) {
        clipPath.reset()
        if (w <= 0 || h <= 0) return
        val radius = resolveCornerRadius(w, h)
        boundsRect.set(0f, 0f, w.toFloat(), h.toFloat())
        clipPath.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)
    }

    private fun resolveCornerRadius(w: Int, h: Int): Float {
        return if (cornerRadiusPxOverride >= 0f) {
            cornerRadiusPxOverride
        } else {
            min(w, h) / 2f
        }
    }

    private fun isDarkTheme(): Boolean {
        val surface = MaterialColors.getColor(context, MaterialR.attr.colorSurface, Color.BLACK)
        return ColorUtils.calculateLuminance(surface) < 0.5
    }

    private fun registerSourceListenerIfNeeded() {
        val source = backdropSourceRef?.get() ?: return
        val vto = source.viewTreeObserver
        if (!vto.isAlive) return
        if (listenerAttachedTo?.get() === vto) return
        unregisterSourceListener()
        vto.addOnDrawListener(sourceDrawListener)
        listenerAttachedTo = WeakReference(vto)
    }

    private fun unregisterSourceListener() {
        val vto = listenerAttachedTo?.get()
        if (vto != null && vto.isAlive) {
            runCatching { vto.removeOnDrawListener(sourceDrawListener) }
        }
        listenerAttachedTo = null
    }

    private interface BlurRenderer {
        fun render(
            canvas: Canvas,
            source: View,
            width: Int,
            height: Int,
            offsetX: Float,
            offsetY: Float,
            blurRadiusPx: Float
        ): Boolean

        fun discard()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class Api31BlurRenderer : BlurRenderer {
        private val renderNode = RenderNode("backdrop_blur_pill")
        private var lastBlurPx = -1f

        override fun render(
            canvas: Canvas,
            source: View,
            width: Int,
            height: Int,
            offsetX: Float,
            offsetY: Float,
            blurRadiusPx: Float
        ): Boolean {
            val scale = BLUR_DOWNSCALE
            val scaledW = ceil(width * scale).toInt().coerceAtLeast(1)
            val scaledH = ceil(height * scale).toInt().coerceAtLeast(1)
            val scaledBlur = (blurRadiusPx * scale).coerceAtLeast(1f)

            renderNode.setPosition(0, 0, scaledW, scaledH)
            if (scaledBlur != lastBlurPx) {
                lastBlurPx = scaledBlur
                renderNode.setRenderEffect(
                    RenderEffect.createBlurEffect(scaledBlur, scaledBlur, Shader.TileMode.CLAMP)
                )
            }

            val recordingCanvas = renderNode.beginRecording(scaledW, scaledH)
            try {
                recordingCanvas.scale(scale, scale)
                recordingCanvas.translate(-offsetX, -offsetY)
                source.draw(recordingCanvas)
            } finally {
                renderNode.endRecording()
            }

            val saveCount = canvas.save()
            canvas.scale(1f / scale, 1f / scale)
            canvas.drawRenderNode(renderNode)
            canvas.restoreToCount(saveCount)
            return true
        }

        override fun discard() {
            renderNode.discardDisplayList()
        }
    }

    companion object {
        private const val BLUR_DOWNSCALE = 0.33f
        private var isRecordingBackdrop = false
    }
}
