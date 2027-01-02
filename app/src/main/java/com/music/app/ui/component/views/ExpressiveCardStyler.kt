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
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.LayoutRes
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.music.app.R
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Applies Material 3 Expressive segmented rounded cards (Shift-style) to RecyclerView
 * list items and Preference rows using cached XML ripple drawables for 60/120 FPS scrolling.
 */
object ExpressiveCardStyler {

    private class AppliedCard(
        val cacheKey: Int,
        val backgroundRef: WeakReference<Drawable>
    ) {
        fun matches(key: Int, currentBackground: Drawable?): Boolean {
            return cacheKey == key && currentBackground != null && backgroundRef.get() === currentBackground
        }
    }

    enum class CardSlot(@param:DrawableRes val backgroundRes: Int) {
        SINGLE(R.drawable.bg_expressive_card_single),
        TOP(R.drawable.bg_expressive_card_top),
        MIDDLE(R.drawable.bg_expressive_card_middle),
        BOTTOM(R.drawable.bg_expressive_card_bottom)
    }

    fun isListCardLayout(@LayoutRes layoutRes: Int): Boolean {
        return layoutRes == R.layout.item_list ||
            layoutRes == R.layout.item_song ||
            layoutRes == R.layout.item_song_detailed
    }

    fun slotFor(position: Int, itemCount: Int): CardSlot {
        return when {
            itemCount <= 1 -> CardSlot.SINGLE
            position <= 0 -> CardSlot.TOP
            position >= itemCount - 1 -> CardSlot.BOTTOM
            else -> CardSlot.MIDDLE
        }
    }

    fun slotForNeighbors(hasPreviousInGroup: Boolean, hasNextInGroup: Boolean): CardSlot {
        return when {
            !hasPreviousInGroup && !hasNextInGroup -> CardSlot.SINGLE
            !hasPreviousInGroup -> CardSlot.TOP
            !hasNextInGroup -> CardSlot.BOTTOM
            else -> CardSlot.MIDDLE
        }
    }

    fun isMultiColumn(recyclerView: RecyclerView?): Boolean {
        val glm = recyclerView?.layoutManager as? GridLayoutManager ?: return false
        return glm.spanCount > 1
    }

    /**
     * Styles a RecyclerView list row as a segmented rounded card.
     * In multi-column landscape list mode (`spanCount > 1`), falls back to uniform
     * rounded cards with compact horizontal spacing so both columns stay visually balanced.
     */
    fun applyToListItem(
        view: View,
        position: Int,
        itemCount: Int,
        multiColumn: Boolean = false
    ) {
        if (multiColumn) {
            applyCardStyle(
                view = view,
                slot = CardSlot.SINGLE,
                horizontalMarginDp = 6f,
                topMarginDp = 2f,
                bottomMarginDp = 2f
            )
            return
        }
        val slot = slotFor(position, itemCount)
        applyCardStyle(
            view = view,
            slot = slot,
            horizontalMarginDp = 12f,
            topMarginDp = if (slot == CardSlot.TOP || slot == CardSlot.SINGLE) 4f else 1.5f,
            bottomMarginDp = if (slot == CardSlot.BOTTOM || slot == CardSlot.SINGLE) 6f else 1.5f
        )
    }

    /**
     * Styles a grouped list row (e.g. Search sections or Settings categories) based on
     * whether its adjacent neighbors belong to the same card group.
     */
    fun applyToGroupedItem(
        view: View,
        hasPreviousInGroup: Boolean,
        hasNextInGroup: Boolean,
        horizontalMarginDp: Float = 12f,
        groupTopDp: Float = 4f,
        groupBottomDp: Float = 8f
    ) {
        val slot = slotForNeighbors(hasPreviousInGroup, hasNextInGroup)
        applyCardStyle(
            view = view,
            slot = slot,
            horizontalMarginDp = horizontalMarginDp,
            topMarginDp = if (!hasPreviousInGroup) groupTopDp else 1.5f,
            bottomMarginDp = if (!hasNextInGroup) groupBottomDp else 1.5f
        )
    }

    /**
     * Applies only the segmented rounded card background without modifying layout margins
     * (used alongside [RecyclerView.ItemDecoration] so measure/layout passes never thrash).
     * Verifies the actual background Drawable identity so AndroidX Preference rebinds that
     * reset `itemView.background` back to `selectableItemBackground` on scroll or toggle
     * are immediately detected and restored.
     */
    fun applyBackgroundOnly(view: View, slot: CardSlot) {
        val cacheKey = slot.ordinal + 1
        val applied = view.getTag(R.id.tag_expressive_card_key) as? AppliedCard
        if (applied == null || !applied.matches(cacheKey, view.background)) {
            val padStart = view.paddingStart
            val padTop = view.paddingTop
            val padEnd = view.paddingEnd
            val padBottom = view.paddingBottom
            view.setBackgroundResource(slot.backgroundRes)
            view.setPaddingRelative(padStart, padTop, padEnd, padBottom)
            view.setTag(
                R.id.tag_expressive_card_key,
                AppliedCard(cacheKey, WeakReference(view.background))
            )
        }
    }

    /**
     * Resets background and card margins for non-card views (such as category headers or notes)
     * when a ViewHolder is recycled.
     */
    fun clearCardStyle(view: View) {
        val currentTag = view.getTag(R.id.tag_expressive_card_key)
        if (currentTag == null) return
        view.setTag(R.id.tag_expressive_card_key, null)
        val padStart = view.paddingStart
        val padTop = view.paddingTop
        val padEnd = view.paddingEnd
        val padBottom = view.paddingBottom
        view.background = null
        view.setPaddingRelative(padStart, padTop, padEnd, padBottom)
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (lp.marginStart != 0 || lp.marginEnd != 0 || lp.topMargin != 0 || lp.bottomMargin != 0) {
            lp.marginStart = 0
            lp.marginEnd = 0
            lp.topMargin = 0
            lp.bottomMargin = 0
            view.layoutParams = lp
        }
    }

    private fun applyCardStyle(
        view: View,
        slot: CardSlot,
        horizontalMarginDp: Float,
        topMarginDp: Float,
        bottomMarginDp: Float
    ) {
        val hPx = view.context.dpToPx(horizontalMarginDp)
        val tPx = view.context.dpToPx(topMarginDp)
        val bPx = view.context.dpToPx(bottomMarginDp)
        val cacheKey = (slot.ordinal shl 24) xor (hPx shl 16) xor (tPx shl 8) xor bPx

        val applied = view.getTag(R.id.tag_expressive_card_key) as? AppliedCard
        if (applied == null || !applied.matches(cacheKey, view.background)) {
            // Preserve padding across setBackgroundResource on all Android versions.
            val padStart = view.paddingStart
            val padTop = view.paddingTop
            val padEnd = view.paddingEnd
            val padBottom = view.paddingBottom
            view.setBackgroundResource(slot.backgroundRes)
            view.setPaddingRelative(padStart, padTop, padEnd, padBottom)
            view.setTag(
                R.id.tag_expressive_card_key,
                AppliedCard(cacheKey, WeakReference(view.background))
            )
        }

        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (lp.marginStart != hPx || lp.marginEnd != hPx || lp.topMargin != tPx || lp.bottomMargin != bPx) {
            lp.marginStart = hPx
            lp.marginEnd = hPx
            lp.topMargin = tPx
            lp.bottomMargin = bPx
            view.layoutParams = lp
        }
    }

    internal fun Context.dpToPx(dp: Float): Int {
        return (dp * resources.displayMetrics.density).roundToInt()
    }
}

/**
 * Public-API [RecyclerView.ItemDecoration] that styles AndroidX Preference screens
 * into Shift-style Material 3 Expressive segmented rounded card groups without
 * extending restricted PreferenceGroupAdapter internals.
 */
class ExpressivePreferenceCardDecoration(
    private val preferenceScreen: PreferenceScreen
) : RecyclerView.ItemDecoration() {

    private var visiblePreferences: List<Preference> = emptyList()
    private var observedAdapter: RecyclerView.Adapter<*>? = null
    private var attachedRecyclerView: RecyclerView? = null

    private val observer = object : RecyclerView.AdapterDataObserver() {
        override fun onChanged() = refresh()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = refresh()
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = refresh()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = refresh()
        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = refresh()
    }

    fun attach(recyclerView: RecyclerView) {
        attachedRecyclerView = recyclerView
        rebuildVisibleList()
        recyclerView.addItemDecoration(this)
        ensureObservedAdapter(recyclerView)
    }

    fun detach() {
        observedAdapter?.let { adapter ->
            runCatching { adapter.unregisterAdapterDataObserver(observer) }
        }
        observedAdapter = null
        attachedRecyclerView?.removeItemDecoration(this)
        attachedRecyclerView = null
    }

    private fun ensureObservedAdapter(recyclerView: RecyclerView) {
        val currentAdapter = recyclerView.adapter
        if (currentAdapter === observedAdapter) return
        observedAdapter?.let { prev ->
            runCatching { prev.unregisterAdapterDataObserver(observer) }
        }
        observedAdapter = currentAdapter
        currentAdapter?.registerAdapterDataObserver(observer)
    }

    private fun refresh() {
        rebuildVisibleList()
        attachedRecyclerView?.invalidateItemDecorations()
    }

    private fun rebuildVisibleList() {
        val list = ArrayList<Preference>()
        flattenVisible(preferenceScreen, list)
        visiblePreferences = list
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        ensureObservedAdapter(parent)
        val expectedCount = parent.adapter?.itemCount ?: 0
        if (visiblePreferences.size != expectedCount) {
            rebuildVisibleList()
        }
        // AndroidX Preference.onBindViewHolder resets itemView.background to its cached
        // mBackground whenever a ViewHolder is recycled on scroll or rebound in-place
        // (e.g. toggling a switch). Enforcing here right before RecyclerView draws
        // children guarantees zero missing cards and zero flicker with O(1) pointer checks.
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION) continue
            val slot = slotForPosition(position)
            if (slot != null) {
                ExpressiveCardStyler.applyBackgroundOnly(child, slot)
            } else {
                ExpressiveCardStyler.clearCardStyle(child)
            }
        }
    }

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State
    ) {
        ensureObservedAdapter(parent)
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) {
            outRect.setEmpty()
            return
        }
        val expectedCount = parent.adapter?.itemCount ?: 0
        if (visiblePreferences.size != expectedCount) {
            rebuildVisibleList()
        }
        val pref = visiblePreferences.getOrNull(position)
        if (pref == null || !isCardPreference(pref)) {
            ExpressiveCardStyler.clearCardStyle(view)
            outRect.setEmpty()
            return
        }

        val hasPrev = visiblePreferences.getOrNull(position - 1)?.let(::isCardPreference) == true
        val hasNext = visiblePreferences.getOrNull(position + 1)?.let(::isCardPreference) == true
        val slot = ExpressiveCardStyler.slotForNeighbors(hasPrev, hasNext)
        ExpressiveCardStyler.applyBackgroundOnly(view, slot)

        val ctx = view.context
        val horizontalPx = with(ExpressiveCardStyler) { ctx.dpToPx(16f) }
        val innerGapPx = with(ExpressiveCardStyler) { ctx.dpToPx(1.5f) }
        val topGroupPx = with(ExpressiveCardStyler) { ctx.dpToPx(6f) }
        val bottomGroupPx = with(ExpressiveCardStyler) { ctx.dpToPx(8f) }

        outRect.left = horizontalPx
        outRect.right = horizontalPx
        outRect.top = if (hasPrev) innerGapPx else topGroupPx
        outRect.bottom = if (hasNext) innerGapPx else bottomGroupPx
    }

    private fun slotForPosition(position: Int): ExpressiveCardStyler.CardSlot? {
        val pref = visiblePreferences.getOrNull(position) ?: return null
        if (!isCardPreference(pref)) return null
        val hasPrev = visiblePreferences.getOrNull(position - 1)?.let(::isCardPreference) == true
        val hasNext = visiblePreferences.getOrNull(position + 1)?.let(::isCardPreference) == true
        return ExpressiveCardStyler.slotForNeighbors(hasPrev, hasNext)
    }

    private fun isCardPreference(pref: Preference): Boolean {
        if (pref is PreferenceCategory) return false
        // Leave non-selectable footer captions (no title and no icon) outside card groups.
        if (!pref.isSelectable && pref.title.isNullOrEmpty() && pref.icon == null) return false
        return true
    }

    private fun flattenVisible(group: PreferenceGroup, out: MutableList<Preference>) {
        for (i in 0 until group.preferenceCount) {
            val child = group.getPreference(i)
            if (!child.isVisible) continue
            out += child
            if (child is PreferenceGroup) {
                flattenVisible(child, out)
            }
        }
    }
}
