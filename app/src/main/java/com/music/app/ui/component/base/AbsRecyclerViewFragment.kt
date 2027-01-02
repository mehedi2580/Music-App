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

import android.content.SharedPreferences
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.music.app.MainActivity
import com.music.app.R
import com.music.app.core.model.MediaEvent
import com.music.app.core.model.shuffle.OpenShuffleMode
import com.music.app.data.model.Song
import com.music.app.databinding.FragmentMainRecyclerBinding
import com.music.app.extensions.createMusicBalloon
import com.music.app.extensions.dp
import com.music.app.extensions.hideSoftKeyboard
import com.music.app.extensions.isLandscape
import com.music.app.extensions.launchAndRepeatWithViewLifecycle
import com.music.app.extensions.navigation.searchArgs
import com.music.app.extensions.resources.createFastScroller
import com.music.app.extensions.setSupportActionBar
import com.music.app.extensions.topLevelTransition
import com.music.app.extensions.whichFragment
import com.music.app.ui.IScrollHelper
import com.music.app.ui.dialogs.playlists.ImportPlaylistDialog
import com.music.app.ui.screen.other.ShuffleModeFragment
import com.music.app.ui.screen.profile.InlineSearchBar
import com.music.app.ui.screen.profile.InlineSearchable
import com.music.app.ui.screen.profile.LibraryMenuSession
import com.music.app.ui.screen.profile.buildLibraryMenuSession
import com.music.app.ui.theme.MusicTheme
import com.music.app.util.Preferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.fastscroll.FastScroller
import org.koin.android.ext.android.inject

abstract class AbsRecyclerViewFragment<A : RecyclerView.Adapter<*>, LM : RecyclerView.LayoutManager> :
    AbsMainActivityFragment(R.layout.fragment_main_recycler), IScrollHelper, InlineSearchable {

    private var _binding: FragmentMainRecyclerBinding? = null
    private val binding get() = _binding!!

    protected var adapter: A? = null
    protected var layoutManager: LM? = null

    val toolbar: Toolbar get() = binding.appBarLayout.toolbar
    val shuffleButton: FloatingActionButton get() = binding.shuffleButton

    abstract val isShuffleVisible: Boolean
    abstract val titleRes: Int

    override val usesToolbarMenu: Boolean = false

    // Screens keep their shuffle button unless they opt into a setting that can hide it.
    protected open val isShuffleButtonEnabled: Boolean
        get() = isShuffleVisible

    private var shuffleButtonHiddenBySetting = false
    private var isInlineSearchOpen by mutableStateOf(false)
    protected var inlineSearchQuery by mutableStateOf("")
    private var inlinePlayableAvailable by mutableStateOf(false)

    protected open val showInlinePlayShuffle: Boolean = false

    // Dismiss soft keyboard cleanly when the user starts scrolling filtered results.
    private val inlineSearchScrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (isInlineSearchOpen && newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                activity?.hideSoftKeyboard()
            }
        }
    }

    // Installed in onStart and removed in onStop, so returning from Settings
    // to a still-created view always restores scroll hide/show behaviour.
    private val shuffleScrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            val binding = _binding ?: return
            if (dy > 0) {
                binding.shuffleButton.hide()
            } else if (dy < 0 && isShuffleButtonEnabled) {
                binding.shuffleButton.show()
            }
        }
    }

    protected val sharedPreferences: SharedPreferences by inject()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsetsFromView(view)

        _binding = FragmentMainRecyclerBinding.bind(view)

        topLevelTransition(view)
        setSupportActionBar(toolbar)

        initLayoutManager()
        initAdapter()
        checkForMargins()
        setUpRecyclerView()
        setupToolbar()
        setupInlineSearchBar()

        // Add listeners when shuffle is visible
        if (isShuffleVisible) {
            binding.shuffleButton.apply {
                setOnClickListener {
                    if (isShuffleButtonEnabled) {
                        onShuffleClicked()
                    }
                }
                setOnLongClickListener {
                    isShuffleButtonEnabled && onShuffleLongClick()
                }
            }
        }
        applyShuffleButtonVisibility()

        libraryViewModel.getMiniPlayerMargin().observe(viewLifecycleOwner) {
            val bottomPad = if (!isLandscape() && mainActivity.isFloatingNavMode) {
                it.getWithSpace()
            } else {
                it.totalMargin
            }
            binding.recyclerView.updatePadding(bottom = bottomPad)
        }
        libraryViewModel.getFabMargin().observe(viewLifecycleOwner) {
            val fabBottom = if (!isLandscape() && mainActivity.isFloatingNavMode) {
                it.getWithSpace()
            } else {
                it.totalMargin
            }
            binding.shuffleButton.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = fabBottom
            }
        }
        viewLifecycleOwner.launchAndRepeatWithViewLifecycle {
            mediaEventBus.eventFlow.collect {
                if (it == MediaEvent.PlaybackStarted) {
                    whichFragment<DialogFragment>("SHUFFLE_MODE")
                        ?.dismissAllowingStateLoss()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        _binding?.recyclerView?.apply {
            removeOnScrollListener(inlineSearchScrollListener)
            addOnScrollListener(inlineSearchScrollListener)
        }
        if (isShuffleVisible) {
            _binding?.recyclerView?.apply {
                removeOnScrollListener(shuffleScrollListener)
                addOnScrollListener(shuffleScrollListener)
            }
        }
        _binding?.shuffleButton?.doOnLayout {
            viewLifecycleOwner.lifecycleScope.launch {
                delay(1000)
                val balloon = createMusicBalloon("shuffle_button_tip") {
                    setDismissWhenClicked(true)
                    setText(getString(R.string.shuffle_button_tip))
                }
                _binding?.shuffleButton?.let {
                    if (isShuffleButtonEnabled && it.isVisible && balloon?.isShowing == false) {
                        balloon.showAlignTop(it, yOff = (-8).dp(resources))
                    }
                }
            }
        }
    }

    override fun onStop() {
        _binding?.recyclerView?.removeOnScrollListener(inlineSearchScrollListener)
        _binding?.recyclerView?.removeOnScrollListener(shuffleScrollListener)
        super.onStop()
    }

    open fun onShuffleClicked() {}

    open fun onShuffleLongClick(): Boolean {
        var shuffleModeFragment = whichFragment<ShuffleModeFragment>("SHUFFLE_MODE")
        if (shuffleModeFragment == null) {
            shuffleModeFragment = ShuffleModeFragment()
            shuffleModeFragment.show(childFragmentManager, "SHUFFLE_MODE")
            return true
        }
        return false
    }

    private fun setupToolbar() {
        val materialToolbar = binding.appBarLayout.toolbar
        val currentDestId = runCatching { findNavController().currentDestination?.id }.getOrNull()
        val isBottomTab = currentDestId != null &&
            Preferences.libraryCategories.any { it.visible && it.category.id == currentDestId }
        if (isBottomTab) {
            materialToolbar.navigationIcon = null
            materialToolbar.setNavigationOnClickListener(null)
        } else {
            materialToolbar.setNavigationIcon(R.drawable.ic_back_24dp)
            materialToolbar.setNavigationOnClickListener {
                findNavController().navigateUp()
            }
        }
        materialToolbar.isTitleCentered = false
        // Reserve space for the persistent floating 3-icon Shift-style pill at top-end.
        materialToolbar.setPaddingRelative(
            materialToolbar.paddingStart,
            materialToolbar.paddingTop,
            144.dp(resources),
            materialToolbar.paddingBottom
        )
        val appName = resources.getString(titleRes)
        binding.appBarLayout.title = appName
    }

    private fun setupInlineSearchBar() {
        val appBarLayout = binding.appBarLayout
        if (appBarLayout.findViewWithTag<View>(INLINE_SEARCH_BAR_TAG) == null) {
            val searchBarView = ComposeView(requireContext()).apply {
                tag = INLINE_SEARCH_BAR_TAG
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    MusicTheme {
                        InlineSearchBar(
                            visible = isInlineSearchOpen,
                            query = inlineSearchQuery,
                            placeholder = stringResource(R.string.search_this_list),
                            onQueryChange = { newQuery ->
                                inlineSearchQuery = newQuery
                                onInlineSearchQueryChanged(newQuery)
                                refreshInlinePlayableState()
                                checkIsEmpty()
                            },
                            onClose = {
                                setInlineSearchActive(false)
                            },
                            showPlayShuffle = showInlinePlayShuffle,
                            canPlayFiltered = inlinePlayableAvailable,
                            onPlayFiltered = {
                                val songs = getInlineSearchPlayableSongs()
                                if (songs.isNotEmpty()) {
                                    playerViewModel.openQueue(songs, 0, shuffleMode = OpenShuffleMode.Off)
                                }
                            },
                            onShuffleFiltered = {
                                val songs = getInlineSearchPlayableSongs()
                                if (songs.isNotEmpty()) {
                                    playerViewModel.openAndShuffleQueue(songs)
                                }
                            }
                        )
                    }
                }
            }
            appBarLayout.addView(
                searchBarView,
                AppBarLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    scrollFlags = 0
                }
            )
        }
        binding.searchAllLibraryButton.setOnClickListener {
            val currentQuery = inlineSearchQuery.trim()
            setInlineSearchActive(false)
            runCatching {
                findNavController().navigate(R.id.nav_search, searchArgs(query = currentQuery))
            }
        }
    }

    override fun setInlineSearchActive(active: Boolean) {
        if (isInlineSearchOpen == active) return
        isInlineSearchOpen = active
        (activity as? MainActivity)?.onInlineSearchStateChanged(active)
        _binding?.appBarLayout?.setPinnedForInlineSearch(active)
        if (active) {
            _binding?.appBarLayout?.setExpanded(true, true)
            refreshInlinePlayableState()
        } else {
            activity?.hideSoftKeyboard()
            if (inlineSearchQuery.isNotEmpty()) {
                inlineSearchQuery = ""
                onInlineSearchQueryChanged("")
            }
            refreshInlinePlayableState()
            checkIsEmpty()
        }
    }

    override fun isInlineSearchActive(): Boolean = isInlineSearchOpen

    protected open fun onInlineSearchQueryChanged(query: String) {}

    protected open fun getInlineSearchPlayableSongs(): List<Song> = emptyList()

    protected fun refreshInlinePlayableState() {
        inlinePlayableAvailable = showInlinePlayShuffle && getInlineSearchPlayableSongs().isNotEmpty()
    }

    fun createLibraryMenuSession(): LibraryMenuSession? {
        val currentContext = context ?: return null
        val anchor = _binding?.root ?: return null
        if (!isAdded) return null
        val popup = PopupMenu(currentContext, anchor)
        onCreateMenu(popup.menu, popup.menuInflater)
        onPrepareMenu(popup.menu)
        val session = buildLibraryMenuSession(popup.menu) { item ->
            if (isAdded && _binding != null) {
                onMenuItemSelected(item)
            }
        }
        return session.takeUnless { it.isEmpty }
    }

    private fun setUpRecyclerView() {
        binding.recyclerView.apply {
            layoutManager = this@AbsRecyclerViewFragment.layoutManager
            adapter = this@AbsRecyclerViewFragment.adapter
            createFastScroller(this)
        }
    }

    protected open fun createFastScroller(recyclerView: RecyclerView): FastScroller {
        return recyclerView.createFastScroller()
    }

    private fun initAdapter() {
        adapter = createAdapter()
        adapter?.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() {
                super.onChanged()
                checkIsEmpty()
            }
        })
    }

    protected open val emptyMessageRes: Int
        @StringRes get() = R.string.empty_label

    private fun checkIsEmpty() {
        val binding = _binding ?: return
        val isEmpty = (adapter?.itemCount ?: 0) == 0
        val isSearchEmpty = isEmpty && isInlineSearchOpen && inlineSearchQuery.isNotBlank()
        binding.emptyText.setText(if (isSearchEmpty) R.string.no_results else emptyMessageRes)
        binding.searchAllLibraryButton.isVisible = isSearchEmpty
        binding.empty.isVisible = isEmpty
    }

    private fun checkForMargins() {
        checkForMargins(binding.recyclerView)
    }

    private fun initLayoutManager() {
        layoutManager = createLayoutManager()
    }

    protected abstract fun createLayoutManager(): LM

    protected abstract fun createAdapter(): A

    protected fun invalidateLayoutManager() {
        initLayoutManager()
        binding.recyclerView.layoutManager = layoutManager
    }

    protected fun invalidateAdapter() {
        initAdapter()
        checkIsEmpty()
        binding.recyclerView.adapter = adapter
    }

    val recyclerView get() = binding.recyclerView

    val container get() = binding.root

    override fun scrollToTop() {
        recyclerView.scrollToPosition(0)
        binding.appBarLayout.setExpanded(true, true)
    }

    override fun onPrepareMenu(menu: Menu) {
    }

    override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_library, menu)
    }

    override fun onMenuItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_settings -> findNavController().navigate(R.id.nav_settings)
            R.id.action_scan -> mainActivity.scanAllPaths()
            R.id.action_equalizer -> findNavController().navigate(R.id.nav_equalizer)
            R.id.action_import_playlist -> ImportPlaylistDialog().show(childFragmentManager, "IMPORT_PLAYLIST")
        }
        return false
    }

    override fun onResume() {
        super.onResume()
        checkForMargins()
        applyShuffleButtonVisibility()
        (activity as? MainActivity)?.onInlineSearchStateChanged(isInlineSearchOpen)
    }

    private fun applyShuffleButtonVisibility() {
        val binding = _binding ?: return
        when {
            !isShuffleVisible -> binding.shuffleButton.isVisible = false
            !isShuffleButtonEnabled -> {
                binding.shuffleButton.isVisible = false
                shuffleButtonHiddenBySetting = true
            }
            shuffleButtonHiddenBySetting -> {
                shuffleButtonHiddenBySetting = false
                binding.shuffleButton.show()
            }
        }
    }

    override fun onDestroyView() {
        if (isInlineSearchOpen) {
            isInlineSearchOpen = false
            inlineSearchQuery = ""
            (activity as? MainActivity)?.onInlineSearchStateChanged(false)
        }
        _binding?.recyclerView?.layoutManager = null
        _binding?.recyclerView?.adapter = null
        _binding = null
        shuffleButtonHiddenBySetting = false
        super.onDestroyView()
        layoutManager = null
        adapter = null
    }

    override fun onPause() {
        super.onPause()
        (adapter as? AbsMultiSelectAdapter<*, *>)?.actionMode?.finish()
    }

    companion object {
        private const val INLINE_SEARCH_BAR_TAG = "inline_search_bar_host"
    }
}