package com.music.app.ui.screen.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import com.music.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight circular profile avatar view for XML Toolbar action menus across
 * library screens (Songs, Albums, Artists, Playlists, Genres, Years, Folders).
 */
class ProfileAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val touchSizePx = dp(40f).toInt()
    private val avatarRadiusPx = dp(16f)
    private val strokeInsetPx = dp(1f)

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(14f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaderMatrix = Matrix()

    private var personDrawable: Drawable? = null
    private var currentProfile: UserProfile = UserProfile()
    private var loadedAvatarKey: String? = null
    private var loadedBitmap: Bitmap? = null
    private var bitmapShader: BitmapShader? = null
    private var loadJob: Job? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = context.getString(R.string.profile_title)

        val outValue = TypedValue()
        if (context.theme.resolveAttribute(
                androidx.appcompat.R.attr.selectableItemBackgroundBorderless,
                outValue,
                true
            )
        ) {
            setBackgroundResource(outValue.resourceId)
        }

        circlePaint.color = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurfaceContainerHighest,
            0xFF424242.toInt()
        )
        textPaint.color = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurface,
            0xFFFFFFFF.toInt()
        )
        personDrawable = ContextCompat.getDrawable(context, R.drawable.ic_person_24dp)?.mutate()?.apply {
            setTint(
                MaterialColors.getColor(
                    this@ProfileAvatarView,
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                    textPaint.color
                )
            )
        }
    }

    fun bind(profile: UserProfile, scope: CoroutineScope) {
        currentProfile = profile
        val path = profile.avatarPath
        if (path == null) {
            loadJob?.cancel()
            loadedAvatarKey = null
            loadedBitmap = null
            bitmapShader = null
            invalidate()
            return
        }

        val key = "${path}_${profile.avatarVersion}"
        if (key == loadedAvatarKey && bitmapShader != null) {
            invalidate()
            return
        }

        loadJob?.cancel()
        loadJob = scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                decodeSmallBitmap(path, (avatarRadiusPx * 2f).toInt().coerceAtLeast(64))
            }
            if (currentProfile.avatarPath == path && currentProfile.avatarVersion == profile.avatarVersion) {
                loadedAvatarKey = key
                loadedBitmap = decoded
                bitmapShader = decoded?.let {
                    BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
                invalidate()
            }
        }
    }

    override fun onDetachedFromWindow() {
        loadJob?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(touchSizePx, touchSizePx)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(avatarRadiusPx, min(cx, cy) - strokeInsetPx)

        canvas.drawCircle(cx, cy, radius, circlePaint)

        val shader = bitmapShader
        val bmp = loadedBitmap
        if (shader != null && bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val diameter = radius * 2f
            val scale = max(diameter / bmp.width, diameter / bmp.height)
            val dx = cx - (bmp.width * scale) / 2f
            val dy = cy - (bmp.height * scale) / 2f
            shaderMatrix.reset()
            shaderMatrix.setScale(scale, scale)
            shaderMatrix.postTranslate(dx, dy)
            shader.setLocalMatrix(shaderMatrix)
            bitmapPaint.shader = shader
            canvas.drawCircle(cx, cy, radius, bitmapPaint)
            return
        }

        val initial = currentProfile.initial
        if (initial != null) {
            val fm = textPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(initial, cx, baseline, textPaint)
        } else {
            personDrawable?.let { icon ->
                val iconHalf = (radius * 0.56f).toInt()
                icon.setBounds(
                    (cx - iconHalf).toInt(),
                    (cy - iconHalf).toInt(),
                    (cx + iconHalf).toInt(),
                    (cy + iconHalf).toInt()
                )
                icon.draw(canvas)
            }
        }
    }

    private fun decodeSmallBitmap(path: String, targetSizePx: Int): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sampleSize = 1
            val minSide = min(bounds.outWidth, bounds.outHeight)
            while (minSide > 0 && minSide / (sampleSize * 2) >= targetSizePx) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
