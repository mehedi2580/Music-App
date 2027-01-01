package com.music.app.ui.screen.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.music.app.R

private val PillSpatialSpring = spring<IntSize>(
    dampingRatio = 0.78f,
    stiffness = 420f
)
private val PillScaleSpring = spring<Float>(
    dampingRatio = 0.85f,
    stiffness = 550f
)

/**
 * Persistent Shift-style floating top-right pill hosted above the tab container.
 * Keeps the circular Profile avatar anchored to the trailing edge while smoothly
 * expanding leftward to reveal the 3-line options trigger on Library tabs and
 * collapsing smoothly back to Search + Profile on Home.
 */
@Composable
fun FloatingTopBarActionsPill(
    visible: Boolean,
    showLibraryMenu: Boolean,
    isSearchActive: Boolean,
    profile: UserProfile,
    topBarOffset: Dp,
    onSearchClick: () -> Unit,
    onMenuClick: () -> Unit,
    onMenuBoundsChanged: (Rect) -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(durationMillis = 150)) + scaleIn(
            animationSpec = PillScaleSpring,
            initialScale = 0.88f,
            transformOrigin = TransformOrigin(1f, 0.5f)
        ),
        exit = fadeOut(tween(durationMillis = 110)) + scaleOut(
            animationSpec = PillScaleSpring,
            targetScale = 0.88f,
            transformOrigin = TransformOrigin(1f, 0.5f)
        ),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End))
                .padding(start = 6.dp, top = topBarOffset, end = 12.dp, bottom = 6.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 2.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
                ),
                modifier = Modifier.height(44.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp, end = 4.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onSearchClick)
                    ) {
                        AnimatedContent(
                            targetState = isSearchActive,
                            transitionSpec = {
                                (fadeIn(tween(130)) + scaleIn(
                                    animationSpec = PillScaleSpring,
                                    initialScale = 0.72f
                                )) togetherWith (fadeOut(tween(90)) + scaleOut(
                                    animationSpec = PillScaleSpring,
                                    targetScale = 0.72f
                                ))
                            },
                            label = "pill_search_icon"
                        ) { active ->
                            Icon(
                                painter = painterResource(
                                    if (active) R.drawable.ic_close_24dp else R.drawable.ic_search_24dp
                                ),
                                contentDescription = stringResource(
                                    if (active) R.string.close_search else R.string.search_label
                                ),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showLibraryMenu,
                        enter = expandHorizontally(
                            animationSpec = PillSpatialSpring,
                            expandFrom = Alignment.End
                        ) + fadeIn(tween(durationMillis = 140)),
                        exit = shrinkHorizontally(
                            animationSpec = PillSpatialSpring,
                            shrinkTowards = Alignment.End
                        ) + fadeOut(tween(durationMillis = 110))
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(2.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .onGloballyPositioned { coords ->
                                        onMenuBoundsChanged(coords.boundsInWindow())
                                    }
                                    .clickable(role = Role.Button, onClick = onMenuClick)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sort_24dp),
                                    contentDescription = stringResource(R.string.action_more),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(2.dp))

                    ProfileAvatarButton(
                        profile = profile,
                        onClick = onProfileClick,
                        touchSize = 36.dp,
                        avatarSize = 32.dp
                    )
                }
            }
        }
    }
}
