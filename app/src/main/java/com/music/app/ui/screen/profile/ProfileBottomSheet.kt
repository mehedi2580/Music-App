package com.music.app.ui.screen.profile

import android.app.Dialog
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.music.app.R
import com.music.app.data.model.ContentType
import com.music.app.extensions.navigation.detailArgs
import com.music.app.extensions.navigation.findActivityNavController
import com.music.app.extensions.showToast
import com.music.app.ui.component.compose.BottomSheetDialogSurface
import com.music.app.ui.theme.MusicTheme
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class ProfileBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var editing by mutableStateOf(false)
    private var pendingPhotoUri by mutableStateOf<Uri?>(null)
    private var removePhoto by mutableStateOf(false)

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingPhotoUri = uri
            removePhoto = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            editing = savedInstanceState.getBoolean(KEY_EDITING, false)
            pendingPhotoUri = savedInstanceState.getString(KEY_PENDING_PHOTO_URI)?.toUri()
            removePhoto = savedInstanceState.getBoolean(KEY_REMOVE_PHOTO, false)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_EDITING, editing)
        outState.putString(KEY_PENDING_PHOTO_URI, pendingPhotoUri?.toString())
        outState.putBoolean(KEY_REMOVE_PHOTO, removePhoto)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        (dialog as? BottomSheetDialog)?.let {
            it.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            it.behavior.skipCollapsed = true
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val appContext = requireContext().applicationContext
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
            )
            setContent {
                MusicTheme {
                    val profile by ProfileStore.observe(appContext).collectAsStateWithLifecycle()
                    ProfileBottomSheetContent(
                        profile = profile,
                        editing = editing,
                        pendingPhotoUri = pendingPhotoUri,
                        removePhoto = removePhoto,
                        onEnterEdit = {
                            pendingPhotoUri = null
                            removePhoto = false
                            editing = true
                        },
                        onExitEdit = {
                            pendingPhotoUri = null
                            removePhoto = false
                            editing = false
                        },
                        onPickPhoto = {
                            pickMediaLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onRemovePhoto = {
                            pendingPhotoUri = null
                            removePhoto = true
                        },
                        onSaveProfile = { name ->
                            val ok = ProfileStore.saveProfile(
                                context = appContext,
                                name = name,
                                pendingPhotoUri = pendingPhotoUri,
                                removePhoto = removePhoto
                            )
                            if (ok) {
                                pendingPhotoUri = null
                                removePhoto = false
                                editing = false
                            } else {
                                appContext.showToast(R.string.profile_photo_save_error)
                            }
                        },
                        onOpenSettings = { navigateAndDismiss(R.id.nav_settings) },
                        onOpenHistory = {
                            navigateAndDismiss(R.id.nav_detail_list, detailArgs(ContentType.History))
                        },
                        onOpenEqualizer = { navigateAndDismiss(R.id.nav_equalizer) },
                        onOpenSleepTimer = { navigateAndDismiss(R.id.nav_sleep_timer) },
                        onOpenAbout = { navigateAndDismiss(R.id.nav_about) }
                    )
                }
            }
        }
    }

    private fun navigateAndDismiss(destinationId: Int, args: Bundle? = null) {
        val navController = runCatching {
            findActivityNavController(R.id.fragment_container)
        }.getOrNull()
        dismissAllowingStateLoss()
        if (navController != null && navController.currentDestination?.id != destinationId) {
            runCatching { navController.navigate(destinationId, args) }
        }
    }

    companion object {
        private const val TAG = "ProfileBottomSheet"
        private const val KEY_EDITING = "profile_editing"
        private const val KEY_PENDING_PHOTO_URI = "profile_pending_photo_uri"
        private const val KEY_REMOVE_PHOTO = "profile_remove_photo"

        fun show(fragmentManager: FragmentManager) {
            if (fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return
            ProfileBottomSheetDialogFragment().show(fragmentManager, TAG)
        }
    }
}

@Composable
private fun ProfileBottomSheetContent(
    profile: UserProfile,
    editing: Boolean,
    pendingPhotoUri: Uri?,
    removePhoto: Boolean,
    onEnterEdit: () -> Unit,
    onExitEdit: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSaveProfile: suspend (name: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenAbout: () -> Unit
) {
    BottomSheetDialogSurface {
        AnimatedContent(
            targetState = editing,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "profile_sheet_page"
        ) { isEditing ->
            if (!isEditing) {
                ProfileOverviewPage(
                    profile = profile,
                    onEditClick = onEnterEdit,
                    onOpenSettings = onOpenSettings,
                    onOpenHistory = onOpenHistory,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenAbout = onOpenAbout
                )
            } else {
                ProfileEditPage(
                    profile = profile,
                    pendingPhotoUri = pendingPhotoUri,
                    removePhoto = removePhoto,
                    onBack = onExitEdit,
                    onPickPhoto = onPickPhoto,
                    onRemovePhoto = onRemovePhoto,
                    onSave = onSaveProfile
                )
            }
        }
    }
}

@Composable
private fun ProfileOverviewPage(
    profile: UserProfile,
    onEditClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val displayName = profile.name.ifBlank { stringResource(R.string.profile_default_name) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
    ) {
        // Header: Avatar + Name + Edit button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            ProfileAvatar(
                avatarPath = profile.avatarPath,
                avatarVersion = profile.avatarVersion,
                pendingUri = null,
                initial = profile.initial,
                size = 56.dp,
                fontSize = 22.sp,
                modifier = Modifier.clickable(role = Role.Button, onClick = onEditClick)
            )

            Spacer(Modifier.width(16.dp))

            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            IconButton(onClick = onEditClick) {
                Icon(
                    painter = painterResource(R.drawable.ic_edit_24dp),
                    contentDescription = stringResource(R.string.profile_edit_action),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Stacked rounded action cards matching Shift's clean hierarchy
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileActionCard(
                iconRes = R.drawable.ic_settings_24dp,
                title = stringResource(R.string.settings_title),
                onClick = onOpenSettings
            )
            ProfileActionCard(
                iconRes = R.drawable.ic_history_24dp,
                title = stringResource(R.string.profile_listening_history),
                onClick = onOpenHistory
            )
            ProfileActionCard(
                iconRes = R.drawable.ic_equalizer_24dp,
                title = stringResource(R.string.equalizer_label),
                onClick = onOpenEqualizer
            )
            ProfileActionCard(
                iconRes = R.drawable.ic_timer_24dp,
                title = stringResource(R.string.action_sleep_timer),
                onClick = onOpenSleepTimer
            )
            ProfileActionCard(
                iconRes = R.drawable.ic_info_24dp,
                title = stringResource(R.string.profile_about_music),
                onClick = onOpenAbout
            )
        }
    }
}

@Composable
private fun ProfileEditPage(
    profile: UserProfile,
    pendingPhotoUri: Uri?,
    removePhoto: Boolean,
    onBack: () -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSave: suspend (name: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var nameInput by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
    var isSaving by remember { mutableStateOf(false) }

    val draftInitial = remember(nameInput) {
        val trimmed = nameInput.trim()
        if (trimmed.isEmpty()) null else trimmed[0].uppercase(Locale.getDefault())
    }
    val hasEffectivePhoto = pendingPhotoUri != null || (!removePhoto && profile.avatarPath != null)
    val hasChanges = nameInput.trim() != profile.name.trim() ||
        pendingPhotoUri != null ||
        (removePhoto && profile.avatarPath != null)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
    ) {
        // Edit header with back arrow
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(onClick = onBack, enabled = !isSaving) {
                Icon(
                    painter = painterResource(R.drawable.ic_back_24dp),
                    contentDescription = stringResource(R.string.back_action),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(Modifier.width(4.dp))

            Text(
                text = stringResource(R.string.profile_edit_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(16.dp))

        // Large centered circular avatar with overlapping camera badge
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clickable(enabled = !isSaving, role = Role.Button, onClick = onPickPhoto)
            ) {
                ProfileAvatar(
                    avatarPath = if (removePhoto) null else profile.avatarPath,
                    avatarVersion = profile.avatarVersion,
                    pendingUri = pendingPhotoUri,
                    initial = draftInitial,
                    size = 96.dp,
                    fontSize = 38.sp
                )

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .size(32.dp)
                        .align(Alignment.BottomEnd)
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = CircleShape
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_photo_camera_24dp),
                            contentDescription = stringResource(R.string.profile_choose_photo),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Choose photo card
        ProfileActionCard(
            iconRes = R.drawable.ic_photo_camera_24dp,
            title = stringResource(R.string.profile_choose_photo),
            enabled = !isSaving,
            onClick = onPickPhoto
        )

        if (hasEffectivePhoto) {
            Spacer(Modifier.height(8.dp))
            ProfileActionCard(
                iconRes = R.drawable.ic_delete_24dp,
                title = stringResource(R.string.profile_remove_photo),
                enabled = !isSaving,
                showChevron = false,
                onClick = onRemovePhoto
            )
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = stringResource(R.string.profile_your_name),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )

        OutlinedTextField(
            value = nameInput,
            onValueChange = { if (it.length <= 32) nameInput = it },
            placeholder = { Text(stringResource(R.string.profile_name_hint)) },
            singleLine = true,
            enabled = !isSaving,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                if (!isSaving && hasChanges) {
                    isSaving = true
                    scope.launch {
                        try {
                            onSave(nameInput)
                        } finally {
                            isSaving = false
                        }
                    }
                }
            },
            enabled = hasChanges && !isSaving,
            shape = RoundedCornerShape(28.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = stringResource(R.string.profile_save),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ProfileActionCard(
    iconRes: Int,
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    showChevron: Boolean = true
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )

            Spacer(Modifier.width(16.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (showChevron) {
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

@Composable
fun TopBarProfileActionsPill(
    profile: UserProfile,
    onSearchClick: () -> Unit,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
        ),
        modifier = modifier.height(44.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(start = 6.dp, end = 4.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onSearchClick)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search_24dp),
                    contentDescription = stringResource(R.string.search_label),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
            ProfileAvatarButton(
                profile = profile,
                onClick = onProfileClick,
                touchSize = 36.dp,
                avatarSize = 32.dp
            )
        }
    }
}

@Composable
fun ProfileAvatarButton(
    profile: UserProfile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    touchSize: Dp = 40.dp,
    avatarSize: Dp = 34.dp,
    fontSize: TextUnit = 14.sp
) {
    val profileLabel = stringResource(R.string.profile_title)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(touchSize)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) { contentDescription = profileLabel }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        ProfileAvatar(
            avatarPath = profile.avatarPath,
            avatarVersion = profile.avatarVersion,
            pendingUri = null,
            initial = profile.initial,
            size = avatarSize,
            fontSize = fontSize
        )
    }
}

@Composable
fun ProfileAvatar(
    avatarPath: String?,
    avatarVersion: Long,
    pendingUri: Uri?,
    initial: String?,
    size: Dp,
    fontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        if (initial != null) {
            Text(
                text = initial,
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_person_24dp),
                contentDescription = stringResource(R.string.profile_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.56f)
            )
        }

        val imageModel = remember(pendingUri, avatarPath, avatarVersion) {
            when {
                pendingUri != null -> ImageRequest.Builder(context)
                    .data(pendingUri)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
                avatarPath != null -> ImageRequest.Builder(context)
                    .data(File(avatarPath))
                    .memoryCacheKey("profile_avatar_${avatarPath}_$avatarVersion")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
                else -> null
            }
        }

        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = stringResource(R.string.profile_title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
