package com.music.app.ui.screen.library.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.app.R
import com.music.app.data.local.room.PlaylistWithSongs
import com.music.app.data.model.Album
import com.music.app.data.model.Artist
import com.music.app.data.model.Genre
import com.music.app.data.model.Song
import com.music.app.ui.component.compose.EmptyView
import com.music.app.ui.component.compose.MediaImage

private data class HomeSearchSection(
    val title: String,
    val items: List<Any>
)

private val SectionCardOuterRadius = 20.dp
private val SectionRowInnerRadius = 6.dp
private val SectionRowGap = 2.dp

/**
 * Displays live global library search results inline on the Home screen in
 * Shift-style grouped rounded sections, with a one-tap shortcut to the full
 * Search screen (voice search & category filters).
 */
@Composable
fun HomeInlineSearchResults(
    query: String,
    results: List<Any>,
    isSearching: Boolean,
    currentSongId: Long,
    currentSongData: String,
    songTitleColor: Int?,
    bottomContentPadding: Dp,
    onSongClick: (List<Song>, Int) -> Unit,
    onAlbumClick: (Album) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onPlaylistClick: (PlaylistWithSongs) -> Unit,
    onGenreClick: (Genre) -> Unit,
    onOpenFullSearch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = remember(results) { groupSearchSections(results) }
    val allMatchedSongs = remember(results) { results.filterIsInstance<Song>() }

    when {
        isSearching && sections.isEmpty() -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        sections.isEmpty() -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    EmptyView(
                        icon = painterResource(R.drawable.ic_search_24dp),
                        title = stringResource(R.string.no_results),
                        subtitle = query.trim()
                    )
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(onClick = { onOpenFullSearch(query.trim()) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search_24dp),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = stringResource(R.string.search_all_library))
                    }
                }
            }
        }

        else -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 4.dp,
                    end = 16.dp,
                    bottom = bottomContentPadding
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                sections.forEach { section ->
                    item(key = "section_${section.title}", contentType = "search_section") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(SectionCardOuterRadius)),
                                verticalArrangement = Arrangement.spacedBy(SectionRowGap)
                            ) {
                                section.items.forEach { item ->
                                    when (item) {
                                        is Song -> {
                                            val isCurrent = item.id == currentSongId &&
                                                (currentSongData.isEmpty() || item.data == currentSongData)
                                            val titleColor = if (isCurrent && songTitleColor != null) {
                                                Color(songTitleColor)
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                            val subtitle = listOf(item.artistName, item.albumName)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" • ")
                                            InlineSearchResultRow(
                                                title = item.title,
                                                subtitle = subtitle,
                                                titleColor = titleColor,
                                                onClick = {
                                                    val index = allMatchedSongs.indexOfFirst {
                                                        it.id == item.id && it.data == item.data
                                                    }.coerceAtLeast(0)
                                                    onSongClick(allMatchedSongs, index)
                                                },
                                                leading = {
                                                    MediaImage(
                                                        model = item,
                                                        placeholderIcon = R.drawable.ic_music_note_24dp,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                    )
                                                }
                                            )
                                        }

                                        is Album -> {
                                            InlineSearchResultRow(
                                                title = item.name,
                                                subtitle = item.artistName,
                                                onClick = { onAlbumClick(item) },
                                                leading = {
                                                    MediaImage(
                                                        model = item,
                                                        placeholderIcon = R.drawable.ic_album_24dp,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                    )
                                                }
                                            )
                                        }

                                        is Artist -> {
                                            InlineSearchResultRow(
                                                title = item.name,
                                                subtitle = pluralStringResource(
                                                    R.plurals.x_songs,
                                                    item.songCount,
                                                    item.songCount
                                                ),
                                                onClick = { onArtistClick(item) },
                                                leading = {
                                                    MediaImage(
                                                        model = item,
                                                        placeholderIcon = R.drawable.ic_artist_24dp,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(CircleShape)
                                                    )
                                                }
                                            )
                                        }

                                        is PlaylistWithSongs -> {
                                            InlineSearchResultRow(
                                                title = item.playlistEntity.playlistName,
                                                subtitle = pluralStringResource(
                                                    R.plurals.x_songs,
                                                    item.songCount,
                                                    item.songCount
                                                ),
                                                onClick = { onPlaylistClick(item) },
                                                leading = {
                                                    MediaImage(
                                                        model = item,
                                                        placeholderIcon = R.drawable.ic_queue_music_24dp,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                    )
                                                }
                                            )
                                        }

                                        is Genre -> {
                                            InlineSearchResultRow(
                                                title = item.name,
                                                subtitle = pluralStringResource(
                                                    R.plurals.x_songs,
                                                    item.songCount,
                                                    item.songCount
                                                ),
                                                onClick = { onGenreClick(item) },
                                                leading = {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(MaterialTheme.colorScheme.secondaryContainer)
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(R.drawable.ic_music_note_24dp),
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.size(22.dp)
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "home_search_all_footer", contentType = "search_footer") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp)
                    ) {
                        FilledTonalButton(onClick = { onOpenFullSearch(query.trim()) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search_24dp),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = stringResource(R.string.search_all_library))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineSearchResultRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    titleColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SectionRowInnerRadius))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable {
                keyboardController?.hide()
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun groupSearchSections(results: List<Any>): List<HomeSearchSection> {
    if (results.isEmpty()) return emptyList()
    val sections = mutableListOf<HomeSearchSection>()
    var currentTitle: String? = null
    var currentItems = mutableListOf<Any>()

    for (entry in results) {
        if (entry is String) {
            if (currentTitle != null && currentItems.isNotEmpty()) {
                sections.add(HomeSearchSection(currentTitle, currentItems))
            }
            currentTitle = entry
            currentItems = mutableListOf()
        } else {
            currentItems.add(entry)
        }
    }
    if (currentTitle != null && currentItems.isNotEmpty()) {
        sections.add(HomeSearchSection(currentTitle, currentItems))
    }
    return sections
}
