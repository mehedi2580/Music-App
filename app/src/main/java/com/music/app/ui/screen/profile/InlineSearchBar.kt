package com.music.app.ui.screen.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.music.app.R

/**
 * Implemented by top-level tab fragments (Home and Library tabs) that host an
 * in-place Shift-style inline search bar controlled by the top-right pill.
 */
interface InlineSearchable {
    fun setInlineSearchActive(active: Boolean)
    fun isInlineSearchActive(): Boolean
}

private val SearchBarExpandSpring = spring<IntSize>(
    dampingRatio = 0.86f,
    stiffness = 460f
)

private val SearchBarCollapseSpring = spring<IntSize>(
    dampingRatio = 1f,
    stiffness = 540f
)

/**
 * Shift-style rounded inline search bar that expands smoothly right beneath
 * the screen title with leading search icon, live query input, Play/Shuffle
 * triggers for matching songs, and a clear/close action.
 */
@Composable
fun InlineSearchBar(
    visible: Boolean,
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    showPlayShuffle: Boolean = false,
    canPlayFiltered: Boolean = false,
    onPlayFiltered: (() -> Unit)? = null,
    onShuffleFiltered: (() -> Unit)? = null
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    BackHandler(enabled = visible) {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
        onClose()
    }

    LaunchedEffect(visible) {
        if (visible) {
            // Let the bar enter composition and begin expanding before focusing
            // so the IME animation stays smooth with zero initial frame drop.
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        } else {
            keyboardController?.hide()
            focusManager.clearFocus(force = true)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = SearchBarExpandSpring,
            expandFrom = Alignment.Top
        ) + fadeIn(tween(durationMillis = 150)),
        exit = shrinkVertically(
            animationSpec = SearchBarCollapseSpring,
            shrinkTowards = Alignment.Top
        ) + fadeOut(tween(durationMillis = 110)),
        modifier = modifier.fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 10.dp)
                .height(48.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search_24dp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )

                Spacer(Modifier.width(10.dp))

                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.weight(1f)
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }

                if (showPlayShuffle && onPlayFiltered != null && onShuffleFiltered != null) {
                    Spacer(Modifier.width(4.dp))
                    InlineSearchActionIcon(
                        iconRes = R.drawable.ic_play_24dp,
                        contentDescription = stringResource(R.string.action_play_all),
                        enabled = canPlayFiltered,
                        onClick = {
                            keyboardController?.hide()
                            onPlayFiltered()
                        }
                    )
                    InlineSearchActionIcon(
                        iconRes = R.drawable.ic_shuffle_24dp,
                        contentDescription = stringResource(R.string.shuffle_all_label),
                        enabled = canPlayFiltered,
                        onClick = {
                            keyboardController?.hide()
                            onShuffleFiltered()
                        }
                    )
                }

                InlineSearchActionIcon(
                    iconRes = R.drawable.ic_close_24dp,
                    contentDescription = stringResource(
                        if (query.isNotEmpty()) R.string.clear_search else R.string.close_search
                    ),
                    enabled = true,
                    onClick = {
                        if (query.isNotEmpty()) {
                            onQueryChange("")
                        } else {
                            keyboardController?.hide()
                            focusManager.clearFocus(force = true)
                            onClose()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun InlineSearchActionIcon(
    @androidx.annotation.DrawableRes iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
