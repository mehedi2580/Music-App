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

package com.music.app.ui.component.preferences

import android.content.Context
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
import com.music.app.ui.screen.navigation.NavBarAppearanceStore
import com.music.app.ui.theme.MusicTheme
import com.music.app.util.NavBarStyle
import com.music.app.util.Preferences

/**
 * Appearance preference switching the floating navigation bar & mini player
 * between frosted Blur and dynamic Cover Art tint using a ReChord-style sliding pill.
 */
class NavBarStylePreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.preference.R.attr.preferenceStyle
) : Preference(context, attrs, defStyleAttr) {

    private var selectedStyle by mutableStateOf(Preferences.navBarStyle)

    init {
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        selectedStyle = Preferences.navBarStyle
        val composeView = holder.findViewById(R.id.segmented_pill_compose) as? ComposeView ?: return
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        val options = listOf(
            SegmentedPillOption(NavBarStyle.BLUR, context.getString(R.string.nav_bar_style_blur)),
            SegmentedPillOption(NavBarStyle.COVER_ART, context.getString(R.string.nav_bar_style_cover_art))
        )
        composeView.setContent {
            MusicTheme {
                SegmentedPillControl(
                    options = options,
                    selectedValue = selectedStyle,
                    onSelect = { style ->
                        selectedStyle = style
                        Preferences.navBarStyle = style
                        NavBarAppearanceStore.updateStyle(style)
                    }
                )
            }
        }
    }
}
