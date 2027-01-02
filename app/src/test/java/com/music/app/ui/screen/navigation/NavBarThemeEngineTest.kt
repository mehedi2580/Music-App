package com.music.app.ui.screen.navigation

import com.music.app.core.model.CategoryInfo
import com.music.app.core.model.CategoryInfo.Category
import com.music.app.util.NavBarStyle
import com.music.app.util.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarThemeEngineTest {

    private fun alphaOf(argb: Int): Int = (argb ushr 24) and 0xFF
    private fun redOf(argb: Int): Int = (argb ushr 16) and 0xFF
    private fun greenOf(argb: Int): Int = (argb ushr 8) and 0xFF
    private fun blueOf(argb: Int): Int = argb and 0xFF

    private fun perceivedLuma(argb: Int): Double {
        return 0.299 * redOf(argb) + 0.587 * greenOf(argb) + 0.114 * blueOf(argb)
    }

    @Test
    fun `computeNavBarCoverColors produces distinct dark theme pill with light active pill`() {
        val warmSeed = 0xFFD97736.toInt()
        val deepSecondary = 0xFF4A2511.toInt()
        val colors = computeNavBarCoverColors(warmSeed, deepSecondary, isDark = true)

        assertTrue(alphaOf(colors.barStartColor) >= 230)
        assertTrue(alphaOf(colors.barEndColor) >= 230)
        assertTrue(alphaOf(colors.barBorderColor) in 32..96)
        assertNotEquals(colors.barStartColor, colors.barEndColor)
        assertTrue(perceivedLuma(colors.barStartColor) < 120.0)
        assertTrue(perceivedLuma(colors.activePillColor) > 190.0)
        assertTrue(perceivedLuma(colors.activeContentColor) < 100.0)
        assertTrue(perceivedLuma(colors.miniTitleColor) > 220.0)
    }

    @Test
    fun `computeNavBarCoverColors produces light theme pill with dark active pill`() {
        val blueSeed = 0xFF2E6CE6.toInt()
        val colors = computeNavBarCoverColors(blueSeed, null, isDark = false)

        assertTrue(alphaOf(colors.barStartColor) >= 230)
        assertTrue(perceivedLuma(colors.barStartColor) > 170.0)
        assertTrue(perceivedLuma(colors.activePillColor) < 130.0)
        assertTrue(perceivedLuma(colors.activeContentColor) > 230.0)
        assertTrue(perceivedLuma(colors.miniTitleColor) < 100.0)
    }

    @Test
    fun `NavBarAppearanceStore normalizes style updates`() {
        NavBarAppearanceStore.updateStyle(NavBarStyle.COVER_ART)
        assertTrue(NavBarAppearanceStore.state.value.isCoverArtMode)
        assertEquals(NavBarStyle.COVER_ART, NavBarAppearanceStore.state.value.style)

        NavBarAppearanceStore.updateStyle("unknown_value")
        assertFalse(NavBarAppearanceStore.state.value.isCoverArtMode)
        assertEquals(NavBarStyle.BLUR, NavBarAppearanceStore.state.value.style)
    }

    @Test
    fun `migrateLibraryCategoriesIfNeeded upgrades legacy category list to default 4-tab layout`() {
        val legacy = listOf(
            CategoryInfo(Category.Home, true),
            CategoryInfo(Category.Songs, true),
            CategoryInfo(Category.Albums, true),
            CategoryInfo(Category.Artists, true),
            CategoryInfo(Category.Playlists, true),
            CategoryInfo(Category.Genres, false),
            CategoryInfo(Category.Years, false),
            CategoryInfo(Category.Folders, false)
        )
        val migrated = Preferences.migrateLibraryCategoriesIfNeeded(legacy)
        val visibleCategories = migrated.filter { it.visible }.map { it.category }
        assertEquals(
            listOf(Category.Home, Category.Songs, Category.Library, Category.Playlists),
            visibleCategories
        )
    }

    @Test
    fun `migrateLibraryCategoriesIfNeeded preserves customized list that already includes Library`() {
        val custom = listOf(
            CategoryInfo(Category.Home, true),
            CategoryInfo(Category.Library, true),
            CategoryInfo(Category.Albums, true),
            CategoryInfo(Category.Songs, false),
            CategoryInfo(Category.Artists, false),
            CategoryInfo(Category.Playlists, false),
            CategoryInfo(Category.Genres, false),
            CategoryInfo(Category.Years, false),
            CategoryInfo(Category.Folders, false)
        )
        val result = Preferences.migrateLibraryCategoriesIfNeeded(custom)
        assertSame(custom, result)
    }
}
