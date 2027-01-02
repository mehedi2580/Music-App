/*
 * Copyright (c) 2024 Christians Martínez Alvarado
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

package com.music.app.ui.component.preferences

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.music.app.R
import com.music.app.ui.component.compose.SegmentedPillControl
import com.music.app.ui.component.compose.SegmentedPillOption
import com.music.app.ui.theme.MusicTheme
import com.music.app.util.GeneralTheme
import com.music.app.util.Preferences

/**
 * @author Christians M. A. (mardous)
 */
class ThemePreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.preferenceStyle
) : Preference(context, attrs, defStyleAttr) {

    var customCallback: Callback? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingThemeDispatch: Runnable? = null
    private var selectedTheme by mutableStateOf(normalizeTheme(Preferences.generalTheme))
    private var selectorEnabled by mutableStateOf(Preferences.generalTheme != GeneralTheme.BLACK)

    init {
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)

        val generalTheme = Preferences.generalTheme
        selectedTheme = normalizeTheme(generalTheme)
        selectorEnabled = (generalTheme != GeneralTheme.BLACK)

        val composeView = holder.findViewById(R.id.segmented_pill_compose) as? ComposeView ?: return
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        val options = listOf(
            SegmentedPillOption(GeneralTheme.AUTO, context.getString(R.string.auto_theme_name)),
            SegmentedPillOption(GeneralTheme.LIGHT, context.getString(R.string.light_theme_name)),
            SegmentedPillOption(GeneralTheme.DARK, context.getString(R.string.dark_theme_name))
        )
        composeView.setContent {
            MusicTheme {
                SegmentedPillControl(
                    options = options,
                    selectedValue = selectedTheme,
                    enabled = selectorEnabled,
                    onSelect = { themeName ->
                        selectedTheme = themeName
                        pendingThemeDispatch?.let(mainHandler::removeCallbacks)
                        val dispatch = Runnable {
                            customCallback?.onThemeSelected(themeName)
                        }
                        pendingThemeDispatch = dispatch
                        // Let the sliding pill spring animation visibly glide before recreating.
                        mainHandler.postDelayed(dispatch, 180L)
                    }
                )
            }
        }
    }

    override fun onPrepareForRemoval() {
        super.onPrepareForRemoval()
        pendingThemeDispatch?.let(mainHandler::removeCallbacks)
        pendingThemeDispatch = null
        customCallback = null
    }

    private fun normalizeTheme(theme: String): String {
        return when (theme) {
            GeneralTheme.LIGHT, GeneralTheme.DARK, GeneralTheme.AUTO -> theme
            else -> GeneralTheme.DARK
        }
    }

    interface Callback {
        fun onThemeSelected(themeName: String)
    }
}
