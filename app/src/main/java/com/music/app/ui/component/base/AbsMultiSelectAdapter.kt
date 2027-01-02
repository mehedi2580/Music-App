/*
 * Copyright (c) 2024 Christians Martínez Alvarado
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

package com.music.app.ui.component.base

import android.view.ActionMode
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.annotation.MenuRes
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import com.music.app.MainActivity
import com.music.app.R
import com.music.app.ui.screen.profile.MultiSelectBarAction
import com.music.app.ui.screen.profile.MultiSelectBarSession
import com.music.app.ui.screen.profile.isDestructiveMultiSelectAction
import com.music.app.ui.screen.profile.partitionMultiSelectActions
import com.music.app.ui.screen.profile.resolveMultiSelectActionIcon

abstract class AbsMultiSelectAdapter<VH : RecyclerView.ViewHolder, I>(
    private val activity: FragmentActivity, @MenuRes protected var menuRes: Int
) : RecyclerView.Adapter<VH>(), ActionMode.Callback {

    var actionMode: ActionMode? = null
        private set
    private var expressiveActionMode: ExpressiveSelectionActionMode? = null
    val isInQuickSelectMode: Boolean
        get() = actionMode != null
    private val checked: MutableList<I> = ArrayList()

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        val inflater = mode.menuInflater
        inflater?.inflate(menuRes, menu)
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        return false
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId == R.id.action_multi_select_adapter_check_all) {
            checkAll()
        } else {
            onMultipleItemAction(item, ArrayList(checked))
            actionMode?.finish()
            clearChecked()
        }
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        clearChecked()
        actionMode = null
        expressiveActionMode = null
        onBackPressedCallback.remove()
        (activity as? MainActivity)?.clearMultiSelectBar(this)
    }

    private fun checkAll() {
        if (actionMode != null) {
            checked.clear()
            for (i in 0 until itemCount) {
                val identifier = getIdentifier(i)
                if (identifier != null) {
                    checked.add(identifier)
                }
            }
            notifyDataSetChanged()
            updateCab()
        }
    }

    protected abstract fun getIdentifier(position: Int): I?

    protected open fun getName(item: I): String? {
        return item.toString()
    }

    protected fun isChecked(identifier: I): Boolean {
        return checked.contains(identifier)
    }

    protected abstract fun onMultipleItemAction(menuItem: MenuItem, selection: List<I>)

    protected fun toggleChecked(position: Int): Boolean {
        val identifier = getIdentifier(position) ?: return false
        if (!checked.remove(identifier)) {
            checked.add(identifier)
        }
        notifyItemChanged(position)
        updateCab()
        return true
    }

    private fun clearChecked() {
        if (checked.isNotEmpty()) {
            checked.clear()
            notifyDataSetChanged()
        }
    }

    private fun updateCab() {
        val mainActivity = activity as? MainActivity
        if (actionMode == null) {
            actionMode = if (mainActivity != null) {
                ExpressiveSelectionActionMode(mainActivity).also { mode ->
                    expressiveActionMode = mode
                    onCreateActionMode(mode, mode.menu)
                    onPrepareActionMode(mode, mode.menu)
                }
            } else {
                expressiveActionMode = null
                activity.startActionMode(this)
            }
            activity.onBackPressedDispatcher.addCallback(onBackPressedCallback)
        }
        val size = checked.size
        when {
            size <= 0 -> actionMode?.finish()
            size == 1 -> {
                actionMode?.title = getName(checked.single())
                publishFloatingBarIfNeeded(mainActivity, size)
            }
            else -> {
                actionMode?.title = activity.getString(R.string.x_selected, size)
                publishFloatingBarIfNeeded(mainActivity, size)
            }
        }
    }

    private fun publishFloatingBarIfNeeded(mainActivity: MainActivity?, selectedCount: Int) {
        val mode = expressiveActionMode ?: return
        val host = mainActivity ?: return
        val menu = mode.menu
        val actions = ArrayList<MultiSelectBarAction>(menu.size())
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            if (!item.isVisible || !item.isEnabled) continue
            val label = item.title?.toString()?.takeIf { it.isNotBlank() } ?: continue
            actions += MultiSelectBarAction(
                id = item.itemId,
                title = label,
                iconRes = resolveMultiSelectActionIcon(item.itemId),
                isDestructive = isDestructiveMultiSelectAction(item.itemId)
            )
        }
        val partitioned = partitionMultiSelectActions(actions)
        host.showMultiSelectBar(
            owner = this,
            session = MultiSelectBarSession(
                selectedCount = selectedCount,
                primaryActions = partitioned.primary,
                overflowActions = partitioned.overflow,
                onActionClick = { actionId ->
                    val item = mode.menu.findItem(actionId)
                    if (item != null) {
                        onActionItemClicked(mode, item)
                    }
                },
                onClose = {
                    actionMode?.finish()
                }
            )
        )
    }

    private inner class ExpressiveSelectionActionMode(
        private val hostActivity: MainActivity
    ) : ActionMode() {
        private val popupMenu = PopupMenu(hostActivity, hostActivity.window.decorView)
        private var modeTitle: CharSequence? = null
        private var modeSubtitle: CharSequence? = null
        private var customView: View? = null
        private var finished = false

        override fun setTitle(title: CharSequence?) {
            modeTitle = title
        }

        override fun setTitle(resId: Int) {
            modeTitle = hostActivity.getString(resId)
        }

        override fun setSubtitle(subtitle: CharSequence?) {
            modeSubtitle = subtitle
        }

        override fun setSubtitle(resId: Int) {
            modeSubtitle = hostActivity.getString(resId)
        }

        override fun setCustomView(view: View?) {
            customView = view
        }

        override fun invalidate() {
            onPrepareActionMode(this, popupMenu.menu)
            if (!finished && checked.isNotEmpty()) {
                publishFloatingBarIfNeeded(hostActivity, checked.size)
            }
        }

        override fun finish() {
            if (finished) return
            finished = true
            onDestroyActionMode(this)
        }

        override fun getMenu(): Menu = popupMenu.menu

        override fun getTitle(): CharSequence? = modeTitle

        override fun getSubtitle(): CharSequence? = modeSubtitle

        override fun getCustomView(): View? = customView

        override fun getMenuInflater(): MenuInflater = popupMenu.menuInflater
    }

    private val onBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (actionMode != null) {
                actionMode?.finish()
                remove()
            }
        }
    }
}