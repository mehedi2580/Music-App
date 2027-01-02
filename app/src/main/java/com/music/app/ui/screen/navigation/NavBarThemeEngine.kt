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

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.app.data.model.Song
import com.music.app.util.NavBarStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Immutable
data class NavBarCoverColors(
    val barStartColor: Int,
    val barEndColor: Int,
    val barBorderColor: Int,
    val activePillColor: Int,
    val activeContentColor: Int,
    val inactiveContentColor: Int,
    val miniTitleColor: Int,
    val miniSubtitleColor: Int,
    val miniControlColor: Int,
    val miniRingIndicatorColor: Int,
    val miniRingTrackColor: Int
)

@Immutable
data class NavBarAppearanceState(
    val style: String = NavBarStyle.BLUR,
    val coverColors: NavBarCoverColors? = null
) {
    val isCoverArtMode: Boolean
        get() = style == NavBarStyle.COVER_ART
}

private fun withAlpha(color: Int, alpha: Int): Int {
    val clamped = alpha.coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (clamped shl 24)
}

private fun blendArgb(color1: Int, color2: Int, ratio: Float): Int {
    val t = ratio.coerceIn(0f, 1f)
    val inv = 1f - t
    val a = (((color1 ushr 24) and 0xFF) * inv + ((color2 ushr 24) and 0xFF) * t).roundToInt().coerceIn(0, 255)
    val r = (((color1 ushr 16) and 0xFF) * inv + ((color2 ushr 16) and 0xFF) * t).roundToInt().coerceIn(0, 255)
    val g = (((color1 ushr 8) and 0xFF) * inv + ((color2 ushr 8) and 0xFF) * t).roundToInt().coerceIn(0, 255)
    val b = ((color1 and 0xFF) * inv + (color2 and 0xFF) * t).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Computes harmonious Shift-style floating navigation bar & mini-player colors
 * from a song cover's primary & secondary seed colors.
 */
internal fun computeNavBarCoverColors(
    seedColor: Int,
    secondarySeedColor: Int?,
    isDark: Boolean
): NavBarCoverColors {
    val primarySeed = withAlpha(seedColor, 255)
    val accentSeed = withAlpha(secondarySeedColor ?: seedColor, 255)
    val white = 0xFFFFFFFF.toInt()
    val black = 0xFF000000.toInt()

    return if (isDark) {
        val barStartBase = blendArgb(0xFF141418.toInt(), primarySeed, 0.38f)
        val barEndBase = blendArgb(0xFF0E0E12.toInt(), accentSeed, 0.28f)
        val barStart = withAlpha(barStartBase, 240)
        val barEnd = withAlpha(barEndBase, 240)
        val border = withAlpha(blendArgb(white, primarySeed, 0.45f), 64)
        // Shift-style bright creamy-tinted active pill on dark tinted bar
        val activePill = blendArgb(0xFFF6F4EE.toInt(), primarySeed, 0.22f)
        val activeContent = blendArgb(0xFF151519.toInt(), primarySeed, 0.28f)
        val inactiveContent = withAlpha(0xFFF5F5F7.toInt(), 204)
        val miniTitle = white
        val miniSubtitle = withAlpha(0xFFF2F0EA.toInt(), 184)
        val miniControl = blendArgb(white, primarySeed, 0.12f)
        val ringIndicator = blendArgb(0xFFF6F4EE.toInt(), primarySeed, 0.35f)
        val ringTrack = withAlpha(ringIndicator, 68)

        NavBarCoverColors(
            barStartColor = barStart,
            barEndColor = barEnd,
            barBorderColor = border,
            activePillColor = activePill,
            activeContentColor = activeContent,
            inactiveContentColor = inactiveContent,
            miniTitleColor = miniTitle,
            miniSubtitleColor = miniSubtitle,
            miniControlColor = miniControl,
            miniRingIndicatorColor = ringIndicator,
            miniRingTrackColor = ringTrack
        )
    } else {
        val barStartBase = blendArgb(0xFFF7F7FB.toInt(), primarySeed, 0.24f)
        val barEndBase = blendArgb(0xFFEEEEF6.toInt(), accentSeed, 0.18f)
        val barStart = withAlpha(barStartBase, 244)
        val barEnd = withAlpha(barEndBase, 244)
        val border = withAlpha(blendArgb(black, primarySeed, 0.55f), 44)
        val activePill = blendArgb(0xFF1E1F26.toInt(), primarySeed, 0.52f)
        val activeContent = white
        val inactiveContent = withAlpha(blendArgb(0xFF1B1B20.toInt(), primarySeed, 0.25f), 196)
        val miniTitle = blendArgb(0xFF141418.toInt(), primarySeed, 0.22f)
        val miniSubtitle = withAlpha(miniTitle, 176)
        val miniControl = blendArgb(0xFF1B1B22.toInt(), primarySeed, 0.30f)
        val ringIndicator = activePill
        val ringTrack = withAlpha(activePill, 56)

        NavBarCoverColors(
            barStartColor = barStart,
            barEndColor = barEnd,
            barBorderColor = border,
            activePillColor = activePill,
            activeContentColor = activeContent,
            inactiveContentColor = inactiveContent,
            miniTitleColor = miniTitle,
            miniSubtitleColor = miniSubtitle,
            miniControlColor = miniControl,
            miniRingIndicatorColor = ringIndicator,
            miniRingTrackColor = ringTrack
        )
    }
}

/**
 * Shared reactive appearance store keeping the floating Bottom Navigation Bar
 * and floating Mini Player 100% synchronized across Blur / Cover Art switches
 * and song transitions.
 */
object NavBarAppearanceStore {

    private val _state = MutableStateFlow(NavBarAppearanceState(style = NavBarStyle.BLUR))
    val state: StateFlow<NavBarAppearanceState> = _state.asStateFlow()

    fun updateStyle(style: String) {
        val normalized = if (style == NavBarStyle.COVER_ART) NavBarStyle.COVER_ART else NavBarStyle.BLUR
        if (_state.value.style != normalized) {
            _state.value = _state.value.copy(style = normalized)
        }
    }

    fun updateCoverColors(colors: NavBarCoverColors?) {
        if (_state.value.coverColors != colors) {
            _state.value = _state.value.copy(coverColors = colors)
        }
    }

    suspend fun extractCoverColors(
        context: Context,
        song: Song,
        isDark: Boolean
    ): NavBarCoverColors? {
        if (song == Song.emptySong || song.id == -1L) return null
        return withContext(Dispatchers.Default) {
            val request = ImageRequest.Builder(context)
                .data(song)
                .size(96, 96)
                .allowHardware(false)
                .build()
            val result = runCatching {
                SingletonImageLoader.get(context).execute(request)
            }.getOrNull() as? SuccessResult ?: return@withContext null

            val bitmap: Bitmap = runCatching { result.image.toBitmap() }.getOrNull()
                ?: return@withContext null

            val palette = Palette.from(bitmap).maximumColorCount(12).generate()
            val primary = palette.vibrantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
                ?: return@withContext null
            val secondary = palette.darkVibrantSwatch?.rgb
                ?: palette.darkMutedSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
            computeNavBarCoverColors(
                seedColor = primary,
                secondarySeedColor = secondary,
                isDark = isDark
            )
        }
    }
}
