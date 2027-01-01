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

package com.music.app.ui.screen.library.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.music.app.MainActivity
import com.music.app.R
import com.music.app.core.model.shuffle.OpenShuffleMode
import com.music.app.core.sort.SongSortMode
import com.music.app.data.model.Album
import com.music.app.data.model.Artist
import com.music.app.data.model.ContentType
import com.music.app.data.model.Song
import com.music.app.data.model.search.SearchQuery
import com.music.app.data.repository.Repository
import com.music.app.extensions.hideSoftKeyboard
import com.music.app.extensions.navigation.albumDetailArgs
import com.music.app.extensions.navigation.artistDetailArgs
import com.music.app.extensions.navigation.detailArgs
import com.music.app.extensions.navigation.genreDetailArgs
import com.music.app.extensions.navigation.playlistDetailArgs
import com.music.app.extensions.navigation.searchArgs
import com.music.app.extensions.requestView
import com.music.app.extensions.topLevelTransition
import com.music.app.ui.IScrollHelper
import com.music.app.ui.component.base.AbsMainActivityFragment
import com.music.app.ui.screen.profile.InlineSearchable
import com.music.app.ui.theme.MusicTheme
import com.music.app.util.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class HomeFragment : AbsMainActivityFragment(), IScrollHelper, InlineSearchable {

    private val repository: Repository by inject()

    private var scrollToTopTrigger by mutableStateOf(false)
    private var inlineSearchActive by mutableStateOf(false)
    private var inlineSearchQuery by mutableStateOf("")
    private var inlineSearchResults by mutableStateOf<List<Any>>(emptyList())
    private var isInlineSearching by mutableStateOf(false)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    LaunchedEffect(inlineSearchActive, inlineSearchQuery) {
                        val trimmed = inlineSearchQuery.trim()
                        if (!inlineSearchActive || trimmed.isEmpty()) {
                            inlineSearchResults = emptyList()
                            isInlineSearching = false
                        } else {
                            isInlineSearching = true
                            delay(160)
                            val results = withContext(Dispatchers.IO) {
                                repository.search(SearchQuery(searched = trimmed), null)
                            }
                            inlineSearchResults = results
                            isInlineSearching = false
                        }
                    }

                    HomeScreen(
                        onActionClick = { type ->
                            findNavController().navigate(R.id.nav_detail_list, detailArgs(type))
                        },
                        onShuffleClick = {
                            libraryViewModel.allSongs().observe(viewLifecycleOwner) {
                                playerViewModel.openAndShuffleQueue(it)
                            }
                        },
                        onSongItemClick = { songs, index ->
                            playerViewModel.openQueue(songs, index, shuffleMode = OpenShuffleMode.Off)
                        },
                        onItemClick = { item ->
                            when (item) {
                                is Album -> {
                                    findNavController().navigate(
                                        R.id.nav_album_detail,
                                        albumDetailArgs(item.id),
                                        null
                                    )
                                }
                                is Artist -> {
                                    findNavController().navigate(
                                        R.id.nav_artist_detail,
                                        artistDetailArgs(item),
                                        null
                                    )
                                }
                                is Song -> {
                                    playerViewModel.openSongs(0, listOf(item), Preferences.songClickAction)
                                }
                            }
                        },
                        onPlayAlbumClick = { album ->
                            lifecycleScope.launch {
                                val albumSongs = withContext(Dispatchers.IO) {
                                    with(SongSortMode.AlbumSongs) {
                                        libraryViewModel.albumById(album.id).songs.sorted()
                                    }
                                }
                                playerViewModel.openQueue(albumSongs, shuffleMode = OpenShuffleMode.Off)
                            }
                        },
                        onOpenSuggestion = { suggestion ->
                            when (suggestion.type) {
                                ContentType.Favorites -> {
                                    libraryViewModel.favoritePlaylist().observe(viewLifecycleOwner) {
                                        findNavController().navigate(R.id.nav_playlist_detail, playlistDetailArgs(it.playListId))
                                    }
                                }

                                else -> {
                                    findNavController().navigate(R.id.nav_detail_list, detailArgs(suggestion.type))
                                }
                            }
                        },
                        scrollToTopTrigger = scrollToTopTrigger,
                        onScrollToTopDone = { scrollToTopTrigger = false },
                        inlineSearchActive = inlineSearchActive,
                        inlineSearchQuery = inlineSearchQuery,
                        inlineSearchResults = inlineSearchResults,
                        isInlineSearching = isInlineSearching,
                        onInlineSearchQueryChange = { newQuery ->
                            inlineSearchQuery = newQuery
                        },
                        onInlineSearchClose = {
                            setInlineSearchActive(false)
                        },
                        onPlayFilteredSongs = { songs ->
                            if (songs.isNotEmpty()) {
                                playerViewModel.openQueue(songs, 0, shuffleMode = OpenShuffleMode.Off)
                            }
                        },
                        onShuffleFilteredSongs = { songs ->
                            if (songs.isNotEmpty()) {
                                playerViewModel.openAndShuffleQueue(songs)
                            }
                        },
                        onOpenPlaylist = { playlist ->
                            findNavController().navigate(
                                R.id.nav_playlist_detail,
                                playlistDetailArgs(playlist.playlistEntity.playListId)
                            )
                        },
                        onOpenGenre = { genre ->
                            findNavController().navigate(
                                R.id.nav_genre_detail,
                                genreDetailArgs(genre)
                            )
                        },
                        onOpenFullSearch = { query ->
                            setInlineSearchActive(false)
                            runCatching {
                                findNavController().navigate(R.id.nav_search, searchArgs(query = query))
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        topLevelTransition(view)
        checkForMargins(view)
    }

    override fun onResume() {
        super.onResume()
        requestView { checkForMargins(it) }
        (activity as? MainActivity)?.onInlineSearchStateChanged(inlineSearchActive)
    }

    override fun onDestroyView() {
        if (inlineSearchActive) {
            inlineSearchActive = false
            inlineSearchQuery = ""
            inlineSearchResults = emptyList()
            isInlineSearching = false
            (activity as? MainActivity)?.onInlineSearchStateChanged(false)
        }
        super.onDestroyView()
    }

    override fun setInlineSearchActive(active: Boolean) {
        if (inlineSearchActive == active) return
        inlineSearchActive = active
        (activity as? MainActivity)?.onInlineSearchStateChanged(active)
        if (!active) {
            activity?.hideSoftKeyboard()
            inlineSearchQuery = ""
            inlineSearchResults = emptyList()
            isInlineSearching = false
        }
    }

    override fun isInlineSearchActive(): Boolean = inlineSearchActive

    override fun scrollToTop() {
        scrollToTopTrigger = true
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {}

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false
}
