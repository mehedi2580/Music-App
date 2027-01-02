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

package com.music.app.ui.screen.library.hub

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.music.app.R
import com.music.app.data.model.Album
import com.music.app.data.model.ContentType
import com.music.app.data.repository.Repository
import com.music.app.extensions.navigation.albumDetailArgs
import com.music.app.extensions.navigation.detailArgs
import com.music.app.extensions.topLevelTransition
import com.music.app.ui.IScrollHelper
import com.music.app.ui.component.base.AbsMainActivityFragment
import com.music.app.ui.theme.MusicTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class LibraryHubFragment : AbsMainActivityFragment(), IScrollHelper {

    private val repository: Repository by inject()

    private var recentAlbums by mutableStateOf<List<Album>>(emptyList())
    private var scrollToTopTrigger by mutableStateOf(false)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicTheme {
                    LibraryHubScreen(
                        recentAlbums = recentAlbums,
                        scrollToTopTrigger = scrollToTopTrigger,
                        onScrollToTopDone = { scrollToTopTrigger = false },
                        onOpenDestination = { destId ->
                            runCatching { findNavController().navigate(destId) }
                        },
                        onOpenRecentAlbums = {
                            runCatching {
                                findNavController().navigate(
                                    R.id.nav_detail_list,
                                    detailArgs(ContentType.RecentAlbums)
                                )
                            }
                        },
                        onOpenAlbum = { album ->
                            runCatching {
                                findNavController().navigate(
                                    R.id.nav_album_detail,
                                    albumDetailArgs(album.id)
                                )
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
        loadRecentAlbums()
    }

    override fun onMediaContentChanged() {
        loadRecentAlbums()
    }

    private fun loadRecentAlbums() {
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { repository.recentAlbums().take(12) }.getOrDefault(emptyList())
            }
            recentAlbums = loaded
        }
    }

    override fun scrollToTop() {
        scrollToTopTrigger = true
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {}
    override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false
}
