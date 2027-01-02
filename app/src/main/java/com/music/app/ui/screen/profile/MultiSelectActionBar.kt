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

package com.music.app.ui.screen.profile

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.music.app.R

@Immutable
data class MultiSelectBarAction(
    val id: Int,
    val title: String,
    @param:DrawableRes val iconRes: Int,
    val isDestructive: Boolean = false
)

@Immutable
data class MultiSelectBarSession(
    val selectedCount: Int,
    val primaryActions: List<MultiSelectBarAction>,
    val overflowActions: List<MultiSelectBarAction>,
    val onActionClick: (Int) -> Unit,
    val onClose: () -> Unit
)

@Immutable
data class PartitionedMultiSelectActions(
    val primary: List<MultiSelectBarAction>,
    val overflow: List<MultiSelectBarAction>
)

internal fun isDestructiveMultiSelectAction(actionId: Int): Boolean {
    return actionId == R.id.action_delete_from_device ||
        actionId == R.id.action_remove_from_playlist ||
        actionId == R.id.action_delete_playlist
}

@DrawableRes
internal fun resolveMultiSelectActionIcon(actionId: Int): Int {
    return when (actionId) {
        R.id.action_add_to_playlist -> R.drawable.ic_playlist_add_24dp
        R.id.action_add_to_playing_queue -> R.drawable.ic_queue_music_24dp
        R.id.action_play_next -> R.drawable.ic_queue_play_next_24dp
        R.id.action_share -> R.drawable.ic_share_24dp
        R.id.action_export_playlist -> R.drawable.ic_save_24dp
        R.id.action_multi_select_adapter_check_all -> R.drawable.ic_select_all_24dp
        R.id.action_remove_from_playlist,
        R.id.action_delete_from_device,
        R.id.action_delete_playlist -> R.drawable.ic_delete_24dp
        else -> R.drawable.ic_more_vert_24dp
    }
}

/**
 * Splits multi-select menu actions into the two Shift-style primary bar pills
 * (`Add to playlist`, `Add to queue`) and the remaining overflow actions
 * (non-destructive actions first, destructive actions last).
 */
internal fun partitionMultiSelectActions(
    actions: List<MultiSelectBarAction>,
    primaryIds: List<Int> = listOf(
        R.id.action_add_to_playlist,
        R.id.action_add_to_playing_queue
    )
): PartitionedMultiSelectActions {
    val byId = actions.associateBy { it.id }
    val primary = primaryIds.mapNotNull { byId[it] }
    val primaryIdSet = primary.mapTo(HashSet()) { it.id }
    val remaining = actions.filter { it.id !in primaryIdSet }
    val nonDestructive = remaining.filter { !it.isDestructive }
    val destructive = remaining.filter { it.isDestructive }
    return PartitionedMultiSelectActions(
        primary = primary,
        overflow = nonDestructive + destructive
    )
}

private val SelectionBarSlideSpring = spring<IntOffset>(
    dampingRatio = 0.84f,
    stiffness = 460f
)

private val SelectionBarScaleSpring = spring<Float>(
    dampingRatio = 0.86f,
    stiffness = 520f
)

/**
 * Shift-style floating rounded selection action bar displayed below the top bar
 * whenever multi-select is active:
 * `[ ✓ ]   [ ≡+ Add to playlist ]   [ ≡♪ Add to queue ]   [ ⋮ ]`
 */
@Composable
fun FloatingMultiSelectActionBar(
    session: MultiSelectBarSession?,
    topOffset: Dp,
    modifier: Modifier = Modifier
) {
    var displayedSession by remember { mutableStateOf(session) }
    if (session != null) {
        displayedSession = session
    }
    var overflowExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(session == null) {
        if (session == null) {
            overflowExpanded = false
        }
    }

    AnimatedVisibility(
        visible = session != null,
        enter = fadeIn(tween(durationMillis = 150)) +
            slideInVertically(animationSpec = SelectionBarSlideSpring) { -it / 3 } +
            scaleIn(
                animationSpec = SelectionBarScaleSpring,
                initialScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f)
            ),
        exit = fadeOut(tween(durationMillis = 110)) +
            slideOutVertically(animationSpec = SelectionBarSlideSpring) { -it / 3 } +
            scaleOut(
                animationSpec = SelectionBarScaleSpring,
                targetScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f)
            ),
        modifier = modifier.fillMaxWidth()
    ) {
        val activeSession = displayedSession ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(start = 12.dp, top = topOffset, end = 12.dp, bottom = 6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    overflowExpanded = false
                                    activeSession.onClose()
                                }
                            )
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check_24dp),
                            contentDescription = stringResource(R.string.x_selected, activeSession.selectedCount),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier.weight(1f)
                    ) {
                        activeSession.primaryActions.forEach { action ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            overflowExpanded = false
                                            activeSession.onActionClick(action.id)
                                        }
                                    )
                                    .padding(horizontal = 10.dp)
                            ) {
                                Icon(
                                    painter = painterResource(action.iconRes),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = action.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (activeSession.overflowActions.isNotEmpty()) {
                        Box {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = { overflowExpanded = true }
                                    )
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vert_24dp),
                                    contentDescription = stringResource(R.string.action_more),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(21.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shadowElevation = 6.dp
                            ) {
                                Text(
                                    text = stringResource(R.string.x_selected, activeSession.selectedCount),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                )
                                activeSession.overflowActions.forEach { action ->
                                    val tint = if (action.isDestructive) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(action.iconRes),
                                                contentDescription = null,
                                                tint = tint,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = action.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tint
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            activeSession.onActionClick(action.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
