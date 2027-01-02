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
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.music.app.R
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure helper determining whether a list divider should be drawn below [position]
 * for a given [itemCount] and [spanCount].
 */
internal fun shouldDrawListDivider(
    position: Int,
    itemCount: Int,
    spanCount: Int = 1
): Boolean {
    if (position < 0 || itemCount <= 1) return false
    val safeSpan = spanCount.coerceAtLeast(1)
    return position + safeSpan < itemCount
}

/**
 * Draws a thin, theme-aware horizontal hairline divider between music list items
 * (ReChord / Apple Music style), aligned at its start edge with the song title
 * (past the artwork) and inset at the trailing edge.
 *
 * Zero extra child views per row and zero per-frame allocations during scrolling.
 */
class MusicListDividerDecoration(
    private val isListLayout: () -> Boolean = { true },
    private val shouldDrawAfter: ((position: Int, itemCount: Int, spanCount: Int) -> Boolean)? = null
) : RecyclerView.ItemDecoration() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var configuredContextHash: Int = 0
    private var baseAlpha: Int = 128
    private var fallbackStartInsetPx: Float = 0f
    private var endInsetPx: Float = 0f

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (!isListLayout()) return
        val adapter = parent.adapter ?: return
        val itemCount = adapter.itemCount
        if (itemCount <= 1) return

        ensurePaintConfigured(parent.context)
        val spanCount = (parent.layoutManager as? GridLayoutManager)?.spanCount?.coerceAtLeast(1) ?: 1
        val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val halfStroke = paint.strokeWidth / 2f

        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION) continue

            val draw = shouldDrawAfter?.invoke(position, itemCount, spanCount)
                ?: shouldDrawListDivider(position, itemCount, spanCount)
            if (!draw) continue

            val childAlpha = child.alpha
            if (childAlpha <= 0.01f) continue
            paint.alpha = (baseAlpha * childAlpha).roundToInt().coerceIn(0, 255)

            val y = child.bottom + child.translationY - halfStroke
            val titleView = child.findViewById<View>(R.id.title_container)
                ?: child.findViewById<View>(R.id.title)

            val startX: Float
            val endX: Float
            if (isRtl) {
                startX = child.left + endInsetPx
                endX = if (titleView != null && titleView.visibility != View.GONE) {
                    child.left + relativeRight(titleView, child).toFloat()
                } else {
                    child.right - fallbackStartInsetPx
                }
            } else {
                startX = if (titleView != null && titleView.visibility != View.GONE) {
                    child.left + relativeLeft(titleView, child).toFloat()
                } else {
                    child.left + fallbackStartInsetPx
                }
                endX = child.right - endInsetPx
            }

            if (endX > startX) {
                c.drawLine(startX, y, endX, y, paint)
            }
        }
    }

    private fun ensurePaintConfigured(context: Context) {
        val contextHash = System.identityHashCode(context.theme)
        if (contextHash == configuredContextHash) return
        configuredContextHash = contextHash

        val density = context.resources.displayMetrics.density
        paint.strokeWidth = max(1f, 0.75f * density)
        fallbackStartInsetPx = 16f * density
        endInsetPx = 16f * density

        val fallback = MaterialColors.getColor(context, MaterialR.attr.colorOnSurface, 0xFF808080.toInt())
        val resolved = MaterialColors.getColor(context, MaterialR.attr.colorOutlineVariant, fallback)
        val dividerColor = ColorUtils.setAlphaComponent(resolved, 128)
        paint.color = dividerColor
        baseAlpha = Color.alpha(dividerColor)
    }

    private fun relativeLeft(view: View, ancestor: View): Int {
        var left = view.left
        var current = view.parent
        while (current is View && current !== ancestor) {
            left += current.left
            current = current.parent
        }
        return left
    }

    private fun relativeRight(view: View, ancestor: View): Int {
        return relativeLeft(view, ancestor) + view.width
    }
}
