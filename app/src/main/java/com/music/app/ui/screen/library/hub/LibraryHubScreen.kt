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

import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.app.R
import com.music.app.core.model.LibraryMargin
import com.music.app.data.model.Album
import com.music.app.extensions.media.displayArtistName
import com.music.app.ui.component.compose.MediaImage
import com.music.app.ui.screen.library.LibraryViewModel
import org.koin.compose.viewmodel.koinActivityViewModel

@Immutable
private data class LibraryCategoryRow(
    @param:IdRes val destinationId: Int,
    @param:StringRes val titleRes: Int,
    @param:DrawableRes val iconRes: Int
)

private val LIBRARY_HUB_ROWS = listOf(
    LibraryCategoryRow(R.id.nav_albums, R.string.albums_label, R.drawable.ic_album_24dp),
    LibraryCategoryRow(R.id.nav_artists, R.string.artists_label, R.drawable.ic_artist_24dp),
    LibraryCategoryRow(R.id.nav_folders, R.string.folders_label, R.drawable.ic_folder_24dp),
    LibraryCategoryRow(R.id.nav_genres, R.string.genres_label, R.drawable.ic_radio_24dp),
    LibraryCategoryRow(R.id.nav_years, R.string.release_years_label, R.drawable.ic_event_24dp)
)

/**
 * Shift-style Library hub tab hosting Albums, Artists, Folders, Genres, and Years
 * inside a segmented rounded card stack above a 2-column Recently Added grid.
 */
@Composable
fun LibraryHubScreen(
    recentAlbums: List<Album>,
    scrollToTopTrigger: Boolean,
    onScrollToTopDone: () -> Unit,
    onOpenDestination: (Int) -> Unit,
    onOpenRecentAlbums: () -> Unit,
    onOpenAlbum: (Album) -> Unit,
    libraryViewModel: LibraryViewModel = koinActivityViewModel()
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val miniPlayerMargin by libraryViewModel.getMiniPlayerMargin().observeAsState(LibraryMargin(0))
    val bottomPadding = with(density) { miniPlayerMargin.getWithSpace().toDp() } + 20.dp

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger) {
            listState.animateScrollToItem(0)
            onScrollToTopDone()
        }
    }

    val recentPairs = recentAlbums.chunked(2)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = bottomPadding
            ),
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        ) {
            item(key = "library_header") {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 14.dp, end = 104.dp)
                ) {
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            item(key = "library_categories_card_group") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LIBRARY_HUB_ROWS.forEachIndexed { index, row ->
                        val topCorner = if (index == 0) 20.dp else 4.dp
                        val bottomCorner = if (index == LIBRARY_HUB_ROWS.lastIndex) 20.dp else 4.dp
                        val shape = RoundedCornerShape(
                            topStart = topCorner,
                            topEnd = topCorner,
                            bottomStart = bottomCorner,
                            bottomEnd = bottomCorner
                        )
                        Surface(
                            shape = shape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .clickable(role = Role.Button) {
                                    onOpenDestination(row.destinationId)
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 16.dp)
                            ) {
                                Icon(
                                    painter = painterResource(row.iconRes),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(16.dp))
                                Text(
                                    text = stringResource(row.titleRes),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_right_24dp),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (recentPairs.isNotEmpty()) {
                item(key = "recently_added_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp, bottom = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.shuffle_mode_recently_added),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.show_all_action),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button, onClick = onOpenRecentAlbums)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                items(
                    count = recentPairs.size,
                    key = { rowIndex -> "recent_row_$rowIndex" }
                ) { rowIndex ->
                    val pair = recentPairs[rowIndex]
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                    ) {
                        pair.forEach { album ->
                            RecentAlbumGridTile(
                                album = album,
                                onClick = { onOpenAlbum(album) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentAlbumGridTile(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coverShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        MediaImage(
            model = album,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(coverShape)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = album.displayArtistName(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
