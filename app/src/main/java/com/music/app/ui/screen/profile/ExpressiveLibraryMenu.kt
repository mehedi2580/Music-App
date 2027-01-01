package com.music.app.ui.screen.profile

import android.content.Context
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.get
import androidx.core.view.size
import com.music.app.R
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

private val nextMenuSessionId = AtomicLong(1L)

/** Items already provided in the Profile sheet and excluded from the 3-line library menu. */
private val HIDDEN_LIBRARY_MENU_IDS = setOf(
    R.id.action_equalizer,
    R.id.action_settings
)

private val PRIMARY_GROUP_ORDER = mapOf(
    R.id.action_sort_order to 0,
    R.id.action_grid_size to 1,
    R.id.action_view_type to 2,
    R.id.action_album_artist to 3,
    R.id.action_hierarchy_view to 4
)

private val SECONDARY_GROUP_ORDER = mapOf(
    R.id.action_new_playlist to 0,
    R.id.action_import_playlist to 1,
    R.id.action_set_as_start_directory to 2,
    R.id.action_go_to_start_directory to 3,
    R.id.action_scan to 4
)

data class LibraryMenuOption(
    val id: Int,
    val groupId: Int,
    val title: String,
    val isEnabled: Boolean,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    @DrawableRes val iconRes: Int,
    val menuItem: MenuItem,
    val children: List<LibraryMenuOption> = emptyList()
) {
    val hasSubMenu: Boolean get() = children.isNotEmpty()

    val selectedChildLabel: String?
        get() {
            if (children.isEmpty()) return null
            val primaryChecked = children.firstOrNull { it.groupId == 0 && it.isChecked }
            return (primaryChecked ?: children.firstOrNull { it.isChecked })?.title
        }
}

data class LibraryMenuSession(
    val id: Long = nextMenuSessionId.getAndIncrement(),
    val primaryGroup: List<LibraryMenuOption>,
    val secondaryGroup: List<LibraryMenuOption>,
    val onSelect: (MenuItem) -> Unit
) {
    val isEmpty: Boolean get() = primaryGroup.isEmpty() && secondaryGroup.isEmpty()
}

fun buildLibraryMenuSession(
    menu: Menu,
    onSelect: (MenuItem) -> Unit
): LibraryMenuSession {
    val primary = mutableListOf<Pair<Int, LibraryMenuOption>>()
    val secondary = mutableListOf<Pair<Int, LibraryMenuOption>>()

    for (i in 0 until menu.size) {
        val item = menu[i]
        if (!item.isVisible || item.itemId in HIDDEN_LIBRARY_MENU_IDS) continue

        val subMenu = item.subMenu
        val children = if (subMenu != null && subMenu.size > 0) {
            buildList {
                for (j in 0 until subMenu.size) {
                    val child = subMenu[j]
                    if (!child.isVisible) continue
                    val title = child.title?.toString()?.takeIf { it.isNotBlank() } ?: continue
                    add(
                        LibraryMenuOption(
                            id = child.itemId,
                            groupId = child.groupId,
                            title = title,
                            isEnabled = child.isEnabled,
                            isCheckable = child.isCheckable,
                            isChecked = child.isChecked,
                            iconRes = iconForLibraryMenuItem(child.itemId),
                            menuItem = child
                        )
                    )
                }
            }
        } else {
            emptyList()
        }

        // Skip empty submenus (for example Sort by on tabs that don't register sort items).
        if (subMenu != null && children.isEmpty()) continue

        val title = item.title?.toString()?.takeIf { it.isNotBlank() } ?: continue
        val option = LibraryMenuOption(
            id = item.itemId,
            groupId = item.groupId,
            title = title,
            isEnabled = item.isEnabled,
            isCheckable = item.isCheckable,
            isChecked = item.isChecked,
            iconRes = iconForLibraryMenuItem(item.itemId),
            menuItem = item,
            children = children
        )

        val primaryOrder = PRIMARY_GROUP_ORDER[item.itemId]
        if (primaryOrder != null) {
            primary.add(primaryOrder to option)
        } else {
            val secondaryOrder = SECONDARY_GROUP_ORDER[item.itemId] ?: (100 + i)
            secondary.add(secondaryOrder to option)
        }
    }

    return LibraryMenuSession(
        primaryGroup = primary.sortedBy { it.first }.map { it.second },
        secondaryGroup = secondary.sortedBy { it.first }.map { it.second },
        onSelect = onSelect
    )
}

@DrawableRes
private fun iconForLibraryMenuItem(itemId: Int): Int = when (itemId) {
    R.id.action_sort_order -> R.drawable.ic_sort_24dp
    R.id.action_grid_size -> R.drawable.ic_grid_view_24dp
    R.id.action_view_type -> R.drawable.ic_view_carousel_24dp
    R.id.action_scan -> R.drawable.ic_refresh_24dp
    R.id.action_new_playlist -> R.drawable.ic_playlist_add_24dp
    R.id.action_import_playlist -> R.drawable.ic_file_open_24dp
    R.id.action_album_artist -> R.drawable.ic_artist_24dp
    R.id.action_hierarchy_view -> R.drawable.ic_folder_24dp
    R.id.action_set_as_start_directory -> R.drawable.ic_home_24dp
    R.id.action_go_to_start_directory -> R.drawable.ic_folder_filled_24dp
    else -> R.drawable.ic_tune_24dp
}

private val MenuPadding = 12.dp
private val GroupOuter = 24.dp
private val GroupInner = 6.dp
private val GroupGap = 3.dp
private val SectionGap = 10.dp
private val MenuPanelCorner = GroupOuter + MenuPadding
private val MenuMaxWidth = 420.dp
private val MenuGutter = 16.dp
private val WideWindow = 600.dp
private val NoAnchorSize = 48.dp
private const val MenuMaxHeightFraction = 0.62f
private const val MenuScrimAlpha = 0.45f
private const val FillReachPx = 10_000f
private const val MenuRowsInDelayMs = 20
private const val MenuRowsInMs = 120
private const val MenuRowsOutMs = 60

private val MenuGrowthSpec = spring(
    dampingRatio = 1f,
    stiffness = 460f,
    visibilityThreshold = 0.001f
)

private val MenuSpatialSpring = spring<Float>(
    dampingRatio = 0.82f,
    stiffness = 420f
)

/**
 * Shift-style container-transform morph geometry: starts from the top-right 3-line
 * button bounds and smoothly grows/glides down into the floating rounded bottom panel.
 */
private class ShiftMenuGrowth {
    var button: Rect = Rect.Zero
    var panel: Rect = Rect.Zero
    var panelCorner: Float = 0f

    fun box(progress: Float): Rect = lerp(button, panel, progress.coerceIn(0f, 1f))

    fun corner(progress: Float): Float {
        val currentBox = box(progress)
        return lerp(button.minDimension / 2f, panelCorner, progress.coerceIn(0f, 1f))
            .coerceIn(0f, (currentBox.minDimension / 2f).coerceAtLeast(0f))
    }

    fun rowsOffset(progress: Float): Offset {
        val currentBox = box(progress)
        return Offset(currentBox.center.x - panel.center.x, currentBox.bottom - panel.bottom)
    }

    fun shape(progress: Float): Shape {
        val outline = Outline.Rounded(
            RoundRect(
                rect = box(progress).translate(-panel.topLeft),
                cornerRadius = CornerRadius(corner(progress))
            )
        )
        return object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density
            ): Outline = outline
        }
    }
}

private fun menuBoxAlpha(progress: Float): Float = (progress / 0.12f).coerceIn(0f, 1f)

private fun areAnimatorsDisabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
}.getOrDefault(false)

/**
 * Full-screen Shift-style expressive bottom menu overlay that morphs out of the
 * top-right 3-line button, displays grouped rounded cards at the bottom of the screen,
 * supports inline submenu pages (Sort by, Grid size, View type), and morphs back into
 * the 3-line button on dismiss.
 */
@Composable
fun ExpressiveLibraryMenuPopover(
    session: LibraryMenuSession?,
    anchorInWindow: Rect?,
    onDismiss: () -> Unit,
    onDismissAnimationFinished: () -> Unit
) {
    var last by remember { mutableStateOf<Pair<LibraryMenuSession, Rect?>?>(null) }
    val requested = session?.let { it to anchorInWindow }
    if (requested != null && requested.first.id != last?.first?.id) {
        SideEffect { last = requested }
    }
    val shown = requested ?: last
    if (shown == null) {
        SideEffect { onDismissAnimationFinished() }
        return
    }
    val (menuSession, menuAnchor) = shown
    val open = session != null

    val context = LocalContext.current
    val still = remember(context) { areAnimatorsDisabled(context) }

    var activeSubmenu by remember(menuSession.id) { mutableStateOf<LibraryMenuOption?>(null) }

    val progress = remember { Animatable(0f).apply { updateBounds(lowerBound = 0f) } }
    val rowsAlpha = remember { Animatable(0f) }
    val growth = remember { ShiftMenuGrowth() }

    LaunchedEffect(open) {
        if (open) {
            if (progress.value == 0f) {
                withFrameNanos { }
                withFrameNanos { }
            }
            if (still) {
                rowsAlpha.snapTo(1f)
                progress.animateTo(1f, tween(120, easing = LinearEasing))
            } else {
                launch {
                    rowsAlpha.animateTo(
                        1f,
                        tween(MenuRowsInMs, MenuRowsInDelayMs, LinearEasing)
                    )
                }
                progress.animateTo(1f, MenuGrowthSpec)
            }
        } else {
            if (still) {
                progress.animateTo(0f, tween(100, easing = LinearEasing))
            } else {
                launch { rowsAlpha.animateTo(0f, tween(MenuRowsOutMs, easing = LinearEasing)) }
                progress.animateTo(0f, MenuGrowthSpec)
            }
            rowsAlpha.snapTo(0f)
            activeSubmenu = null
            last = null
            onDismissAnimationFinished()
        }
    }

    BackHandler(enabled = open) {
        if (activeSubmenu != null) {
            activeSubmenu = null
        } else {
            onDismiss()
        }
    }

    val insets = WindowInsets.safeDrawing
    var overlayOffset by remember { mutableStateOf(Offset.Zero) }
    val containerColor = MaterialTheme.colorScheme.surfaceContainer

    Layout(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOffset = it.positionInWindow() }
            .then(if (open) Modifier else Modifier.swallowAllTouches()),
        content = {
            // Backdrop dim scrim
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                    .background(Color.Black.copy(alpha = MenuScrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = open,
                        onClick = onDismiss
                    )
            )

            // Floating bottom menu slab
            Box(
                modifier = Modifier
                    .pointerInput(Unit) {}
                    .drawBehind {
                        drawRect(
                            color = containerColor,
                            topLeft = Offset(-FillReachPx, -FillReachPx),
                            size = Size(FillReachPx * 3f, FillReachPx * 3f)
                        )
                    },
                propagateMinConstraints = true
            ) {
                Column(
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = rowsAlpha.value
                            if (!still) {
                                val offset = growth.rowsOffset(progress.value)
                                translationX = offset.x
                                translationY = offset.y
                            }
                        }
                        .verticalScroll(rememberScrollState())
                        .animateContentSize(
                            animationSpec = if (still) {
                                snap()
                            } else {
                                spring(dampingRatio = 0.85f, stiffness = 420f)
                            }
                        )
                        .padding(MenuPadding)
                ) {
                    AnimatedContent(
                        targetState = activeSubmenu,
                        transitionSpec = {
                            if (still) {
                                fadeIn(tween(120)) togetherWith fadeOut(tween(100)) using
                                    SizeTransform(clip = false) { _, _ -> snap() }
                            } else {
                                val enteringSub = targetState != null
                                val enter = fadeIn(tween(200, 70)) + scaleIn(
                                    animationSpec = MenuSpatialSpring,
                                    initialScale = if (enteringSub) 0.94f else 1.04f,
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                )
                                val exit = fadeOut(tween(80)) + scaleOut(
                                    animationSpec = MenuSpatialSpring,
                                    targetScale = if (enteringSub) 1.03f else 0.94f,
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                )
                                enter togetherWith exit using SizeTransform(clip = false) { _, _ -> snap() }
                            }
                        },
                        label = "expressive_library_menu_page"
                    ) { submenu ->
                        if (submenu == null) {
                            LibraryRootMenuContent(
                                session = menuSession,
                                onOpenSubmenu = { activeSubmenu = it },
                                onSelectLeaf = { option ->
                                    onDismiss()
                                    menuSession.onSelect(option.menuItem)
                                }
                            )
                        } else {
                            LibrarySubmenuContent(
                                parent = submenu,
                                onBack = { activeSubmenu = null },
                                onClose = onDismiss,
                                onSelectOption = { option ->
                                    onDismiss()
                                    menuSession.onSelect(option.menuItem)
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val start = insets.getLeft(this, layoutDirection) + MenuGutter.roundToPx()
        val end = width - insets.getRight(this, layoutDirection) - MenuGutter.roundToPx()
        val top = insets.getTop(this) + 8.dp.roundToPx()
        val bottom = height - insets.getBottom(this) - 12.dp.roundToPx()

        val scrim = measurables[0].measure(Constraints.fixed(width, height))
        val panelWidth = (end - start).coerceIn(0, MenuMaxWidth.roundToPx())
        val panelMaxHeight = minOf(
            bottom - top,
            (height * MenuMaxHeightFraction).roundToInt()
        ).coerceAtLeast(0)
        val panel = measurables[1].measure(
            Constraints(
                minWidth = panelWidth,
                maxWidth = panelWidth,
                maxHeight = panelMaxHeight
            )
        )

        val anchorBounds = menuAnchor?.translate(-overlayOffset)
        val anchorCenterX = anchorBounds?.center?.x ?: (width / 2f)
        val lowest = (bottom - panel.height).coerceAtLeast(top)
        val panelX = (anchorCenterX - panel.width / 2f).roundToInt()
            .coerceIn(start, (end - panel.width).coerceAtLeast(start))
        val panelY = if (anchorBounds != null && width > WideWindow.roundToPx()) {
            anchorBounds.top.roundToInt().coerceIn(top, lowest)
        } else {
            lowest
        }

        growth.panel = Rect(
            Offset(panelX.toFloat(), panelY.toFloat()),
            Size(panel.width.toFloat(), panel.height.toFloat())
        )
        growth.panelCorner = MenuPanelCorner.toPx()
        growth.button = anchorBounds ?: Rect(
            center = Offset(
                growth.panel.center.x,
                growth.panel.bottom - NoAnchorSize.toPx() / 2f
            ),
            radius = NoAnchorSize.toPx() / 2f
        )

        layout(width, height) {
            scrim.place(0, 0)
            panel.placeWithLayer(panelX, panelY) {
                val p = progress.value
                clip = true
                shape = growth.shape(if (still) 1f else p)
                alpha = if (still) p.coerceIn(0f, 1f) else menuBoxAlpha(p)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

@Composable
private fun LibraryRootMenuContent(
    session: LibraryMenuSession,
    onOpenSubmenu: (LibraryMenuOption) -> Unit,
    onSelectLeaf: (LibraryMenuOption) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SectionGap)) {
        if (session.primaryGroup.isNotEmpty()) {
            ExpressiveMenuGroup {
                session.primaryGroup.forEach { option ->
                    ExpressiveMenuRow(
                        title = option.title,
                        iconRes = option.iconRes,
                        value = option.selectedChildLabel,
                        showChevron = option.hasSubMenu,
                        isChecked = !option.hasSubMenu && option.isCheckable && option.isChecked,
                        enabled = option.isEnabled,
                        onClick = {
                            if (option.hasSubMenu) {
                                onOpenSubmenu(option)
                            } else {
                                onSelectLeaf(option)
                            }
                        }
                    )
                }
            }
        }
        if (session.secondaryGroup.isNotEmpty()) {
            ExpressiveMenuGroup {
                session.secondaryGroup.forEach { option ->
                    ExpressiveMenuRow(
                        title = option.title,
                        iconRes = option.iconRes,
                        value = option.selectedChildLabel,
                        showChevron = option.hasSubMenu,
                        isChecked = !option.hasSubMenu && option.isCheckable && option.isChecked,
                        enabled = option.isEnabled,
                        onClick = {
                            if (option.hasSubMenu) {
                                onOpenSubmenu(option)
                            } else {
                                onSelectLeaf(option)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LibrarySubmenuContent(
    parent: LibraryMenuOption,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onSelectOption: (LibraryMenuOption) -> Unit
) {
    // Group children by Android Menu groupId so Sort keys and Descending toggle
    // render as cleanly separated Shift-style groups.
    val groupedChildren = remember(parent.children) {
        val groups = linkedMapOf<Int, MutableList<LibraryMenuOption>>()
        parent.children.forEach { child ->
            groups.getOrPut(child.groupId) { mutableListOf() }.add(child)
        }
        groups.values.toList()
    }

    Column(verticalArrangement = Arrangement.spacedBy(SectionGap)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            MenuCircleIconButton(
                iconRes = R.drawable.ic_back_24dp,
                contentDescription = stringResource(R.string.back_action),
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = parent.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            MenuCircleIconButton(
                iconRes = R.drawable.ic_close_24dp,
                contentDescription = stringResource(R.string.close_action),
                onClick = onClose
            )
        }

        groupedChildren.forEach { options ->
            ExpressiveMenuGroup {
                options.forEach { option ->
                    ExpressiveMenuRow(
                        title = option.title,
                        iconRes = null,
                        value = null,
                        showChevron = false,
                        isChecked = option.isChecked,
                        enabled = option.isEnabled,
                        onClick = { onSelectOption(option) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveMenuGroup(
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GroupOuter)),
        verticalArrangement = Arrangement.spacedBy(GroupGap)
    ) {
        content()
    }
}

@Composable
private fun ExpressiveMenuRow(
    title: String,
    @DrawableRes iconRes: Int?,
    value: String?,
    showChevron: Boolean,
    isChecked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val rowColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val titleColor = if (isChecked) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GroupInner))
            .background(rowColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f)
    ) {
        if (iconRes != null) {
            Box(
                modifier = Modifier.width(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = titleColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(16.dp))
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isChecked) {
            Spacer(Modifier.width(10.dp))
            Icon(
                painter = painterResource(R.drawable.ic_check_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        } else if (showChevron) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MenuCircleIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun Modifier.swallowAllTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
