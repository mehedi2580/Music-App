/*
 * Copyright (c) 2026 Christians Martínez Alvarado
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

package com.music.app

import android.app.SearchManager
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.provider.MediaStore
import android.util.TypedValue
import android.view.ActionMode
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.view.forEach
import androidx.core.view.get
import androidx.core.view.isVisible
import androidx.core.view.size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.music.app.core.MediaEventBus
import com.music.app.core.model.CategoryInfo
import com.music.app.core.model.MediaEvent
import com.music.app.core.model.shuffle.OpenShuffleMode
import com.music.app.data.model.ContentType
import com.music.app.data.model.network.NetworkFeature
import com.music.app.data.model.search.SearchQuery
import com.music.app.extensions.currentFragment
import com.music.app.extensions.dp
import com.music.app.extensions.isNightMode
import com.music.app.extensions.launchAndRepeatWithViewLifecycle
import com.music.app.extensions.navigation.detailArgs
import com.music.app.extensions.navigation.isValidCategory
import com.music.app.extensions.showToast
import com.music.app.extensions.utilities.toEnum
import com.music.app.extensions.whichFragment
import com.music.app.playback.Playback
import com.music.app.playback.library.MediaIDs
import com.music.app.playback.library.SearchQueryProvider
import com.music.app.ui.IScrollHelper
import com.music.app.ui.component.base.AbsRecyclerViewFragment
import com.music.app.ui.component.base.AbsSlidingMusicPanelActivity
import com.music.app.ui.component.views.BackdropBlurFrameLayout
import com.music.app.ui.screen.library.home.HomeViewModel
import com.music.app.ui.screen.library.search.SearchFragment
import com.music.app.ui.screen.navigation.FloatingGlassNavBar
import com.music.app.ui.screen.navigation.NavBarAppearanceState
import com.music.app.ui.screen.navigation.NavBarAppearanceStore
import com.music.app.ui.screen.profile.ExpressiveLibraryMenuPopover
import com.music.app.ui.screen.profile.FloatingMultiSelectActionBar
import com.music.app.ui.screen.profile.FloatingTopBarActionsPill
import com.music.app.ui.screen.profile.InlineSearchable
import com.music.app.ui.screen.profile.LibraryMenuSession
import com.music.app.ui.screen.profile.MultiSelectBarSession
import com.music.app.ui.screen.profile.ProfileBottomSheetDialogFragment
import com.music.app.ui.screen.profile.ProfileStore
import com.music.app.ui.screen.update.UpdateDialog
import com.music.app.ui.screen.update.UpdateSearchResult
import com.music.app.ui.screen.update.UpdateViewModel
import com.music.app.ui.theme.MusicTheme
import com.music.app.util.Preferences
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * @author Christians M. A. (mardous)
 */
class MainActivity : AbsSlidingMusicPanelActivity(), MediaController.Listener {

    private val updateViewModel: UpdateViewModel by viewModel()
    private val homeViewModel: HomeViewModel by viewModel()
    private val mediaEventBus: MediaEventBus by inject()

    private var selectedNavTabId by mutableIntStateOf(R.id.nav_home)
    private var isTopLevelTab by mutableStateOf(false)
    private var showLibraryMenuInPill by mutableStateOf(false)
    private var isInlineSearchActive by mutableStateOf(false)
    private var isActionModeActive by mutableStateOf(false)
    private var activeLibraryMenu by mutableStateOf<LibraryMenuSession?>(null)
    private var activeMultiSelectSession by mutableStateOf<MultiSelectBarSession?>(null)
    private var activeMultiSelectOwner: Any? = null
    private var libraryMenuAnchor by mutableStateOf<Rect?>(null)
    private var expressiveMenuHost: FrameLayout? = null
    private var previousDestinationId: Int? = null

    fun onInlineSearchStateChanged(active: Boolean) {
        isInlineSearchActive = active
    }

    fun showMultiSelectBar(owner: Any, session: MultiSelectBarSession) {
        if (activeMultiSelectOwner != null && activeMultiSelectOwner !== owner) {
            activeMultiSelectSession?.onClose?.invoke()
        }
        activeLibraryMenu = null
        activeMultiSelectOwner = owner
        activeMultiSelectSession = session
    }

    fun clearMultiSelectBar(owner: Any) {
        if (activeMultiSelectOwner === owner) {
            activeMultiSelectOwner = null
            activeMultiSelectSession = null
        }
    }

    fun dismissActiveMultiSelect() {
        activeMultiSelectSession?.onClose?.invoke()
    }

    private fun closeActiveInlineSearch() {
        val searchable = currentFragment(R.id.fragment_container) as? InlineSearchable
        if (searchable?.isInlineSearchActive() == true) {
            searchable.setInlineSearchActive(false)
        }
        isInlineSearchActive = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = null

        updateTabs()
        setupFloatingNavBar()
        setupTopActionsPill()
        setupMultiSelectBar()
        setupExpressiveMenuOverlay()
        setupNavigationController()
        observeNavBarCoverAppearance()

        val shortcutManager = getSystemService<ShortcutManager>()
        shortcutManager?.removeDynamicShortcuts(OLD_SHORTCUT_IDS)

        prepareUpdateViewModel()
    }

    override fun onDestroy() {
        if (::binding.isInitialized) {
            binding.floatingNavBarHost?.setBackdropSource(null)
        }
        super.onDestroy()
    }

    override fun onActionModeStarted(mode: ActionMode?) {
        super.onActionModeStarted(mode)
        isActionModeActive = true
        activeLibraryMenu = null
        dismissActiveMultiSelect()
    }

    override fun onActionModeFinished(mode: ActionMode?) {
        super.onActionModeFinished(mode)
        isActionModeActive = false
    }

    override fun onConnected(controller: MediaController) {
        super.onConnected(controller)
        intent?.let { handlePlaybackIntent(it, true) }
    }

    @OptIn(UnstableApi::class)
    override fun onCustomCommand(
        controller: MediaController,
        command: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        val sessionResult = when (command.customAction) {
            Playback.EVENT_MEDIA_CONTENT_CHANGED -> {
                mediaEventBus.postEvent(MediaEvent.MediaContentChanged)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_FAVORITE_CONTENT_CHANGED -> {
                mediaEventBus.postEvent(MediaEvent.FavoriteContentChanged)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_PLAYBACK_STARTED -> {
                mediaEventBus.postEvent(MediaEvent.PlaybackStarted)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.EVENT_PLAYBACK_RESTORED -> {
                mediaEventBus.postEvent(MediaEvent.PlaybackRestored)
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
        }
        return Futures.immediateFuture(sessionResult)
    }

    fun scanAllPaths() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.scan_media)
            .setMessage(R.string.scan_media_message)
            .setPositiveButton(R.string.scan_media_positive) { _, _ ->
                libraryViewModel.scanAllPaths(this).observe(this) {
                    libraryViewModel.invalidateAll()
                    homeViewModel.loadSuggestions()
                    // TODO show detailed info about scanned songs
                    showToast(R.string.scan_finished)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setupFloatingNavBar() {
        val navHost = binding.floatingNavBarHost ?: return
        navHost.removeAllViews()
        navHost.setBackdropSource(binding.fragmentContainer)
        applyFloatingNavHostSurface(navHost, NavBarAppearanceStore.state.value)

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    val appearance by NavBarAppearanceStore.state.collectAsStateWithLifecycle()
                    FloatingGlassNavBar(
                        tabs = floatingNavTabs,
                        selectedTabId = selectedNavTabId,
                        appearance = appearance,
                        labelVisibilityMode = bottomTitlesModeState,
                        onTabSelected = { tabId ->
                            navigateToTopLevelTab(tabId)
                        },
                        onTabReselected = {
                            scrollCurrentFragmentToTop()
                        },
                        onTabLongPress = { tabId ->
                            openSearchForTabLongPress(tabId)
                        }
                    )
                }
            }
        }
        navHost.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        launchAndRepeatWithViewLifecycle {
            NavBarAppearanceStore.state.collect { state ->
                applyFloatingNavHostSurface(navHost, state)
            }
        }
    }

    private fun applyFloatingNavHostSurface(
        navHost: BackdropBlurFrameLayout,
        state: NavBarAppearanceState
    ) {
        if (state.isCoverArtMode) {
            navHost.setSurfaceMode(BackdropBlurFrameLayout.SurfaceMode.COVER_ART)
            val cover = state.coverColors
            if (cover != null) {
                navHost.setCoverGradient(
                    startColor = cover.barStartColor,
                    endColor = cover.barEndColor,
                    borderColor = cover.barBorderColor
                )
            } else {
                navHost.clearCoverGradient()
            }
        } else {
            navHost.setSurfaceMode(BackdropBlurFrameLayout.SurfaceMode.BLUR)
            navHost.clearCoverGradient()
        }
    }

    private fun observeNavBarCoverAppearance() {
        NavBarAppearanceStore.updateStyle(Preferences.navBarStyle)
        launchAndRepeatWithViewLifecycle {
            combine(
                playerViewModel.currentSongFlow,
                NavBarAppearanceStore.state.map { it.isCoverArtMode }.distinctUntilChanged(),
                mediaEventBus.coverArtChange
            ) { song, isCoverArtMode, _ -> song to isCoverArtMode }
                .collectLatest { (song, isCoverArtMode) ->
                    if (!isCoverArtMode || song.id == -1L) {
                        NavBarAppearanceStore.updateCoverColors(null)
                    } else {
                        val colors = NavBarAppearanceStore.extractCoverColors(
                            context = this@MainActivity,
                            song = song,
                            isDark = isNightMode
                        )
                        NavBarAppearanceStore.updateCoverColors(colors)
                    }
                }
        }
    }

    private fun scrollCurrentFragmentToTop() {
        currentFragment(R.id.fragment_container).apply {
            if (this is IScrollHelper) {
                scrollToTop()
            }
        }
    }

    private fun openSearchForTabLongPress(tabId: Int) {
        if (!Preferences.holdTabToSearch) return
        val category = Preferences.libraryCategories
            .firstOrNull { it.category.id == tabId }?.category ?: return
        val filterMode = SearchQuery.FilterMode.entries.firstOrNull {
            it.name == category.name
        }
        val navController = whichFragment<NavHostFragment>(R.id.fragment_container).navController
        runCatching {
            navController.navigate(
                R.id.nav_search,
                Bundle().apply { putSerializable(SearchFragment.MODE, filterMode) }
            )
        }
    }

    private fun setupTopActionsPill() {
        val pillHost = findViewById<FrameLayout>(R.id.top_actions_pill_host) ?: return
        pillHost.removeAllViews()

        val topBarOffset = resolveTopBarOffsetDp()
        val appContext = applicationContext

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    val profile by ProfileStore.observe(appContext).collectAsStateWithLifecycle()
                    FloatingTopBarActionsPill(
                        visible = isTopLevelTab && !isActionModeActive,
                        showLibraryMenu = showLibraryMenuInPill,
                        isSearchActive = isInlineSearchActive,
                        profile = profile,
                        topBarOffset = topBarOffset,
                        onSearchClick = {
                            activeLibraryMenu = null
                            dismissActiveMultiSelect()
                            val searchable = currentFragment(R.id.fragment_container) as? InlineSearchable
                            if (searchable != null) {
                                val nextActive = !searchable.isInlineSearchActive()
                                searchable.setInlineSearchActive(nextActive)
                                isInlineSearchActive = nextActive
                            } else {
                                val navController = whichFragment<NavHostFragment>(R.id.fragment_container).navController
                                if (navController.currentDestination?.id != R.id.nav_search) {
                                    runCatching { navController.navigate(R.id.nav_search) }
                                }
                            }
                        },
                        onMenuClick = {
                            dismissActiveMultiSelect()
                            val libraryFragment =
                                currentFragment(R.id.fragment_container) as? AbsRecyclerViewFragment<*, *>
                            val session = libraryFragment?.createLibraryMenuSession()
                            if (session != null) {
                                expressiveMenuHost?.isVisible = true
                                activeLibraryMenu = session
                            }
                        },
                        onMenuBoundsChanged = { rect ->
                            libraryMenuAnchor = rect
                        },
                        onProfileClick = {
                            activeLibraryMenu = null
                            dismissActiveMultiSelect()
                            closeActiveInlineSearch()
                            ProfileBottomSheetDialogFragment.show(supportFragmentManager)
                        }
                    )
                }
            }
        }
        pillHost.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun setupMultiSelectBar() {
        val barHost = findViewById<FrameLayout>(R.id.multi_select_bar_host) ?: return
        barHost.removeAllViews()

        val actionBarHeightDp = resolveActionBarHeightDp()

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    val topOffset = if (isInlineSearchActive) {
                        actionBarHeightDp + 58.dp
                    } else {
                        actionBarHeightDp + 4.dp
                    }
                    FloatingMultiSelectActionBar(
                        session = activeMultiSelectSession,
                        topOffset = topOffset
                    )
                }
            }
        }
        barHost.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun setupExpressiveMenuOverlay() {
        val menuHost = findViewById<FrameLayout>(R.id.expressive_menu_host) ?: return
        expressiveMenuHost = menuHost
        menuHost.removeAllViews()

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    ExpressiveLibraryMenuPopover(
                        session = activeLibraryMenu,
                        anchorInWindow = libraryMenuAnchor,
                        onDismiss = {
                            activeLibraryMenu = null
                        },
                        onDismissAnimationFinished = {
                            if (activeLibraryMenu == null) {
                                expressiveMenuHost?.isVisible = false
                            }
                        }
                    )
                }
            }
        }
        menuHost.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun resolveActionBarHeightDp(): Dp {
        val typedValue = TypedValue()
        val actionBarPx = if (theme.resolveAttribute(android.R.attr.actionBarSize, typedValue, true)) {
            TypedValue.complexToDimensionPixelSize(typedValue.data, resources.displayMetrics)
        } else {
            64.dp(resources)
        }
        return (actionBarPx / resources.displayMetrics.density).dp
    }

    private fun resolveTopBarOffsetDp(): Dp {
        val actionBarDp = resolveActionBarHeightDp().value
        return ((actionBarDp - 44f) / 2f).coerceAtLeast(4f).dp
    }

    private fun setupNavigationController() {
        val navController = whichFragment<NavHostFragment>(R.id.fragment_container).navController
        val navInflater = navController.navInflater
        val navGraph = navInflater.inflate(R.navigation.graph_main)

        val categoryInfo: CategoryInfo = Preferences.libraryCategories.first { it.visible }
        if (categoryInfo.visible) {
            val lastPage = Preferences.lastPage
            if (!navGraph.isValidCategory(lastPage)) {
                Preferences.lastPage = categoryInfo.category.id
                navGraph.setStartDestination(categoryInfo.category.id)
            } else {
                navGraph.setStartDestination(
                    if (Preferences.isRememberLastPage) {
                        lastPage.let {
                            if (it == 0) {
                                categoryInfo.category.id
                            } else {
                                it
                            }
                        }
                    } else categoryInfo.category.id
                )
            }
        }

        selectedNavTabId = navGraph.startDestinationId
        navController.graph = navGraph
        setupDirectionalTabNavigation(navController)
        // Scroll Fragment to top
        navigationView.setOnItemReselectedListener {
            scrollCurrentFragmentToTop()
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id == navGraph.startDestinationId) {
                currentFragment(R.id.fragment_container)?.enterTransition = null
            }
            if (destination.navigatorName == "dialog") {
                return@addOnDestinationChangedListener
            }
            activeLibraryMenu = null
            dismissActiveMultiSelect()
            isInlineSearchActive = false
            if (previousDestinationId == R.id.nav_settings && destination.id != R.id.nav_settings) {
                libraryViewModel.invalidateAll()
                homeViewModel.loadSuggestions()
            }
            previousDestinationId = destination.id

            val isVisibleBottomTab = Preferences.libraryCategories.any {
                it.visible && it.category.id == destination.id
            }
            if (isVisibleBottomTab) {
                selectedNavTabId = destination.id
            }
            navigationView.menu.forEach { menuItem ->
                if (destination.hierarchy.any { it.id == menuItem.itemId }) {
                    menuItem.isChecked = true
                }
            }
            when (destination.id) {
                R.id.nav_home,
                R.id.nav_library,
                R.id.nav_songs,
                R.id.nav_albums,
                R.id.nav_artists,
                R.id.nav_folders,
                R.id.nav_playlists,
                R.id.nav_genres,
                R.id.nav_years -> {
                    isTopLevelTab = true
                    showLibraryMenuInPill = destination.id != R.id.nav_home &&
                        destination.id != R.id.nav_library
                    // Save the last tab
                    if (isVisibleBottomTab && Preferences.isRememberLastPage) {
                        saveTab(destination.id)
                    }
                    // Show Bottom Navigation Bar only for visible bottom tabs
                    setBottomNavVisibility(visible = isVisibleBottomTab, animate = true)
                }

                R.id.nav_queue,
                R.id.nav_lyrics_editor,
                R.id.nav_play_info,
                R.id.nav_about -> {
                    isTopLevelTab = false
                    setBottomNavVisibility(visible = false, hideBottomSheet = true)
                }

                else -> {
                    isTopLevelTab = false
                    setBottomNavVisibility(visible = false, animate = true) // Hide Bottom Navigation Bar
                }
            }
        }
    }

    private fun setupDirectionalTabNavigation(navController: NavController) {
        navigationView.setOnItemSelectedListener { item ->
            navigateToTopLevelTab(item.itemId, navController)
        }
    }

    private fun navigateToTopLevelTab(
        tabId: Int,
        navController: NavController = whichFragment<NavHostFragment>(R.id.fragment_container).navController
    ): Boolean {
        val currentId = navController.currentDestination?.id
        if (currentId == tabId) return true

        val currentIndex = tabIndexOf(currentId)
        val targetIndex = tabIndexOf(tabId)
        val startId = navController.graph.findStartDestination().id
        val startIndex = tabIndexOf(startId)

        val forward = currentIndex == -1 || targetIndex >= currentIndex
        val popToLeft = startIndex == -1 || startIndex <= targetIndex

        val navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setRestoreState(true)
            .setPopUpTo(startId, inclusive = false, saveState = true)
            .setEnterAnim(
                if (forward) R.anim.shift_tab_enter_forward else R.anim.shift_tab_enter_backward
            )
            .setExitAnim(
                if (forward) R.anim.shift_tab_exit_forward else R.anim.shift_tab_exit_backward
            )
            .setPopEnterAnim(
                if (popToLeft) R.anim.shift_tab_enter_backward else R.anim.shift_tab_enter_forward
            )
            .setPopExitAnim(
                if (popToLeft) R.anim.shift_tab_exit_backward else R.anim.shift_tab_exit_forward
            )
            .build()

        runCatching { navController.navigate(tabId, null, navOptions) }
        return navController.currentDestination?.hierarchy?.any { it.id == tabId } == true
    }

    private fun tabIndexOf(itemId: Int?): Int {
        if (itemId == null) return -1
        if (isFloatingNavMode && floatingNavTabs.isNotEmpty()) {
            return floatingNavTabs.indexOfFirst { it.id == itemId }
        }
        val menu = navigationView.menu
        for (i in 0 until menu.size) {
            if (menu[i].itemId == itemId) return i
        }
        return -1
    }

    private fun saveTab(id: Int) {
        if (Preferences.libraryCategories.firstOrNull { it.category.id == id }?.visible == true) {
            Preferences.lastPage = id
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePlaybackIntent(intent, false)
    }

    @Suppress("DEPRECATION")
    private fun handlePlaybackIntent(intent: Intent, canRestorePlayback: Boolean) {
        when (intent.action) {
            ACTION_SHOW_CONTENT -> {
                intent.getStringExtra(EXTRA_CONTENT_TYPE)?.toEnum<ContentType>()?.let { type ->
                    whichFragment<NavHostFragment>(R.id.fragment_container).navController
                        .navigate(R.id.nav_detail_list, detailArgs(type))
                }
                setIntent(Intent())
            }

            APP_SHORTCUT_LAST_ADDED -> {
                playerViewModel.playMediaId(MediaIDs.LAST_ADDED)
                ShortcutManagerCompat.reportShortcutUsed(this, "last_added")
                setIntent(Intent())
            }
            APP_SHORTCUT_TOP_TRACKS -> {
                playerViewModel.playMediaId(MediaIDs.TOP_TRACKS)
                ShortcutManagerCompat.reportShortcutUsed(this, "top_tracks")
                setIntent(Intent())
            }
            APP_SHORTCUT_SHUFFLE -> {
                playerViewModel.playMediaId(MediaIDs.SONGS, true)
                ShortcutManagerCompat.reportShortcutUsed(this, "shuffle_all")
                setIntent(Intent())
            }
            APP_SHORTCUT_FAVORITES -> {
                playerViewModel.playMediaId(MediaIDs.FAVORITES, true)
                ShortcutManagerCompat.reportShortcutUsed(this, "favorites")
                setIntent(Intent())
            }

            Intent.ACTION_SEARCH -> {
                val query = intent.getStringExtra(SearchManager.QUERY)
                whichFragment<NavHostFragment>(R.id.fragment_container).navController
                    .navigate(
                        R.id.nav_search,
                        Bundle().apply { putString(SearchFragment.QUERY, query) }
                    )
                setIntent(Intent())
            }

            MediaStore.INTENT_ACTION_MEDIA_SEARCH,
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                SearchQueryProvider.handleSearchIntent(intent) { mainQuery, subQueries ->
                    if (mainQuery == null) {
                        showToast(R.string.invalid_search_params)
                    } else {
                        if (intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
                            playerViewModel.playMediaItem(
                                MediaItem.Builder()
                                    .setRequestMetadata(
                                        MediaItem.RequestMetadata.Builder()
                                            .setSearchQuery(mainQuery)
                                            .setExtras(subQueries)
                                            .build()
                                    )
                                    .build()
                            )
                        } else {
                            whichFragment<NavHostFragment>(R.id.fragment_container).navController
                                .navigate(
                                    R.id.nav_search,
                                    Bundle().apply { putString(SearchFragment.QUERY, mainQuery) }
                                )
                        }
                    }
                }
            }

            else -> {
                libraryViewModel.handleIntent(intent).observe(this) { result ->
                    if (result.handled) {
                        if (result.songs.isNotEmpty()) {
                            playerViewModel.openQueue(
                                queue = result.songs,
                                position = result.position,
                                shuffleMode = OpenShuffleMode.Off
                            )
                        }
                        setIntent(Intent())
                    } else if (canRestorePlayback) {
                        playerViewModel.restorePlayback()
                    }
                    if (result.failed) {
                        showToast(R.string.unplayable_file)
                    }
                }
            }
        }
    }

    private fun prepareUpdateViewModel() {
        updateViewModel.run {
            updateEventObservable.observe(this@MainActivity) { event ->
                event.getContentIfNotConsumed()?.let { result ->
                    when (result.state) {
                        UpdateSearchResult.State.Completed -> {
                            val release = result.data ?: return@let
                            if (result.wasFromUser || release.isDownloadable(this@MainActivity)) {
                                val existingDialog = supportFragmentManager.findFragmentByTag("UPDATE_FOUND")
                                if (existingDialog == null) {
                                    UpdateDialog().show(supportFragmentManager, "UPDATE_FOUND")
                                }
                            }
                        }
                        UpdateSearchResult.State.Failed -> {
                            if (result.wasFromUser) {
                                showToast(R.string.could_not_check_for_updates)
                            }
                        }
                        else -> {}
                    }
                }
            }
            updateEvent?.peekContent().let { updateState ->
                if (updateState == null || updateState.state == UpdateSearchResult.State.Idle) {
                    if (NetworkFeature.Updater.isAvailable) {
                        searchForUpdate(false)
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SHOW_CONTENT = "com.music.app.action.SHOW_CONTENT"
        const val EXTRA_CONTENT_TYPE = "com.music.app.extra.CONTENT_TYPE"

        private const val APP_SHORTCUT_LAST_ADDED = "com.music.app.shortcut.LAST_ADDED"
        private const val APP_SHORTCUT_TOP_TRACKS = "com.music.app.shortcut.TOP_TRACKS"
        private const val APP_SHORTCUT_SHUFFLE = "com.music.app.shortcut.SHUFFLE"
        private const val APP_SHORTCUT_FAVORITES = "com.music.app.shortcut.FAVORITES"

        private val OLD_SHORTCUT_IDS = listOf(
            "com.music.app.appshortcuts.id.last_added",
            "com.music.app.appshortcuts.id.top_tracks",
            "com.music.app.appshortcuts.id.shuffle_all",
        )
    }
}