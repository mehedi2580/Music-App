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

package com.music.app.ui.screen.navigation

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.material.navigation.NavigationBarView
import kotlin.math.roundToInt

@Immutable
data class FloatingNavTab(
    val id: Int,
    val label: String,
    @param:DrawableRes val outlineIconRes: Int,
    @param:DrawableRes val filledIconRes: Int
)

private val NavPillSpring = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 430f
)

/**
 * ReChord-style floating pill bottom navigation bar with spring-sliding active
 * oval pill, horizontal drag scrubbing, and seamless theme morphing between
 * frosted [NavBarStyle.BLUR] and Shift-style [NavBarStyle.COVER_ART] tint.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FloatingGlassNavBar(
    tabs: List<FloatingNavTab>,
    selectedTabId: Int,
    appearance: NavBarAppearanceState,
    labelVisibilityMode: Int,
    onTabSelected: (Int) -> Unit,
    onTabReselected: (Int) -> Unit,
    onTabLongPress: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (tabs.isEmpty()) return

    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val selectedIndex = tabs.indexOfFirst { it.id == selectedTabId }.coerceAtLeast(0)
    val latestTabs by rememberUpdatedState(tabs)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestOnTabSelected by rememberUpdatedState(onTabSelected)

    var isDragging by remember { mutableStateOf(false) }
    var dragIndexFloat by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(selectedIndex) }

    val targetIndex = if (isDragging) dragIndexFloat else selectedIndex.toFloat()
    val animatedIndex by animateFloatAsState(
        targetValue = targetIndex,
        animationSpec = if (isDragging) snap() else NavPillSpring,
        label = "floating_nav_pill_index"
    )

    val cover = if (appearance.isCoverArtMode) appearance.coverColors else null
    val activePillColor by animateColorAsState(
        targetValue = when {
            cover != null -> Color(cover.activePillColor)
            appearance.isCoverArtMode -> scheme.primaryContainer
            isDark -> Color.White.copy(alpha = 0.16f)
            else -> Color.Black.copy(alpha = 0.08f)
        },
        animationSpec = tween(durationMillis = 320),
        label = "nav_active_pill_color"
    )
    val activeContentColor by animateColorAsState(
        targetValue = when {
            cover != null -> Color(cover.activeContentColor)
            appearance.isCoverArtMode -> scheme.onPrimaryContainer
            isDark -> Color.White
            else -> scheme.onSurface
        },
        animationSpec = tween(durationMillis = 320),
        label = "nav_active_content_color"
    )
    val inactiveContentColor by animateColorAsState(
        targetValue = when {
            cover != null -> Color(cover.inactiveContentColor)
            isDark -> Color.White.copy(alpha = 0.68f)
            else -> scheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 320),
        label = "nav_inactive_content_color"
    )

    val showLabels = labelVisibilityMode != NavigationBarView.LABEL_VISIBILITY_UNLABELED
    val activePillShape = RoundedCornerShape(50)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .padding(4.dp)
    ) {
        val slotWidth = maxWidth / tabs.size
        val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(tabs.size, slotWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val clamped = ((offset.x / slotWidthPx) - 0.5f)
                                .coerceIn(0f, (latestTabs.size - 1).toFloat())
                            dragIndexFloat = clamped
                            lastHapticIndex = clamped.roundToInt()
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                        onDragEnd = {
                            isDragging = false
                            val target = dragIndexFloat
                                .roundToInt()
                                .coerceIn(0, latestTabs.lastIndex)
                            if (target != latestSelectedIndex) {
                                latestOnTabSelected(latestTabs[target].id)
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val maxIdx = (latestTabs.size - 1).toFloat()
                            val next = (dragIndexFloat + dragAmount / slotWidthPx).coerceIn(0f, maxIdx)
                            dragIndexFloat = next
                            val rounded = next.roundToInt()
                            if (rounded != lastHapticIndex) {
                                lastHapticIndex = rounded
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .width(slotWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = animatedIndex * slotWidthPx
                        val scale = if (isDragging) 1.03f else 1f
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(activePillShape)
                    .background(activePillColor, activePillShape)
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = if (isDragging) {
                        dragIndexFloat.roundToInt() == index
                    } else {
                        index == selectedIndex
                    }
                    val itemColor by animateColorAsState(
                        targetValue = if (isSelected) activeContentColor else inactiveContentColor,
                        animationSpec = tween(durationMillis = 160),
                        label = "nav_tab_tint_$index"
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(activePillShape)
                            .semantics { selected = isSelected }
                            .combinedClickable(
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    if (index == selectedIndex) {
                                        onTabReselected(tab.id)
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onTabSelected(tab.id)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onTabLongPress(tab.id)
                                }
                            )
                            .padding(horizontal = 4.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                painter = painterResource(
                                    if (isSelected) tab.filledIconRes else tab.outlineIconRes
                                ),
                                contentDescription = tab.label,
                                tint = itemColor,
                                modifier = Modifier.size(22.dp)
                            )
                            if (showLabels) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 10.5.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = itemColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
