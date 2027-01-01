package com.music.app.ui.screen.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.min

data class UserProfile(
    val name: String = "",
    val avatarPath: String? = null,
    val avatarVersion: Long = 0L
) {
    val initial: String?
        get() {
            val trimmed = name.trim()
            return if (trimmed.isEmpty()) {
                null
            } else {
                trimmed[0].uppercase(Locale.getDefault())
            }
        }
}

/**
 * Isolated local storage for the user's profile name and circular avatar photo.
 * Uses its own SharedPreferences file and internal app storage so existing app
 * preferences, Room database, and playback state remain completely untouched.
 */
object ProfileStore {
    private const val TAG = "ProfileStore"
    private const val PREFS_NAME = "music_user_profile"
    private const val KEY_NAME = "profile_name"
    private const val KEY_AVATAR_VERSION = "profile_avatar_version"
    private const val AVATAR_FILE_NAME = "profile_avatar.jpg"
    private const val MAX_AVATAR_PX = 512

    private val lock = Any()

    @Volatile
    private var initialized = false

    private val _profile = MutableStateFlow(UserProfile())

    fun observe(context: Context): StateFlow<UserProfile> {
        ensureLoaded(context.applicationContext)
        return _profile.asStateFlow()
    }

    fun current(context: Context): UserProfile {
        ensureLoaded(context.applicationContext)
        return _profile.value
    }

    private fun ensureLoaded(appContext: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val name = prefs.getString(KEY_NAME, "").orEmpty()
            val version = prefs.getLong(KEY_AVATAR_VERSION, 0L)
            val avatarFile = File(appContext.filesDir, AVATAR_FILE_NAME)
            val avatarPath = if (avatarFile.isFile && avatarFile.length() > 0L) {
                avatarFile.absolutePath
            } else {
                null
            }
            _profile.value = UserProfile(
                name = name,
                avatarPath = avatarPath,
                avatarVersion = version
            )
            initialized = true
        }
    }

    /**
     * Persists the updated profile name and optional photo change.
     * - [pendingPhotoUri] non-null: decodes, center-crops, downscales and saves the new avatar.
     * - [removePhoto] true (when [pendingPhotoUri] is null): deletes the existing avatar file.
     */
    suspend fun saveProfile(
        context: Context,
        name: String,
        pendingPhotoUri: Uri?,
        removePhoto: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        ensureLoaded(appContext)

        val trimmedName = name.trim().take(32)
        val avatarFile = File(appContext.filesDir, AVATAR_FILE_NAME)
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        var newAvatarPath = _profile.value.avatarPath
        var newVersion = _profile.value.avatarVersion
        var success = true

        if (pendingPhotoUri != null) {
            val saved = writeAvatarFromUri(appContext, pendingPhotoUri, avatarFile)
            if (saved) {
                newAvatarPath = avatarFile.absolutePath
                newVersion = System.currentTimeMillis()
            } else {
                success = false
            }
        } else if (removePhoto) {
            if (avatarFile.exists()) {
                avatarFile.delete()
            }
            newAvatarPath = null
            newVersion = System.currentTimeMillis()
        }

        prefs.edit {
            putString(KEY_NAME, trimmedName)
            putLong(KEY_AVATAR_VERSION, newVersion)
        }

        _profile.value = UserProfile(
            name = trimmedName,
            avatarPath = newAvatarPath,
            avatarVersion = newVersion
        )
        success
    }

    private fun writeAvatarFromUri(context: Context, uri: Uri, destFile: File): Boolean {
        return try {
            val decoded = decodeScaledBitmap(context, uri) ?: return false
            val cropped = centerCropSquare(decoded)
            if (cropped !== decoded) {
                decoded.recycle()
            }
            val finalBitmap = if (cropped.width > MAX_AVATAR_PX) {
                Bitmap.createScaledBitmap(cropped, MAX_AVATAR_PX, MAX_AVATAR_PX, true).also {
                    if (it !== cropped) cropped.recycle()
                }
            } else {
                cropped
            }

            val tempFile = File(destFile.parentFile, "${destFile.name}.tmp")
            try {
                FileOutputStream(tempFile).use { out ->
                    if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                        return false
                    }
                }
                if (destFile.exists()) {
                    destFile.delete()
                }
                tempFile.renameTo(destFile)
            } finally {
                finalBitmap.recycle()
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to save profile avatar from uri", t)
            false
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val minSide = min(info.size.width, info.size.height)
                if (minSide > MAX_AVATAR_PX) {
                    val scale = MAX_AVATAR_PX.toFloat() / minSide.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val minSide = min(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (minSide > 0 && minSide / (sampleSize * 2) >= MAX_AVATAR_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }
    }

    private fun centerCropSquare(bitmap: Bitmap): Bitmap {
        val size = min(bitmap.width, bitmap.height)
        if (size <= 0 || bitmap.width == bitmap.height) return bitmap
        val x = (bitmap.width - size) / 2
        val y = (bitmap.height - size) / 2
        return Bitmap.createBitmap(bitmap, x, y, size, size)
    }
}
