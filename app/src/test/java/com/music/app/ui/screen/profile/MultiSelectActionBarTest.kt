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

package com.music.app.ui.screen.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiSelectActionBarTest {

    @Test
    fun partitionMultiSelectActions_promotesPrimaryInOrderAndPlacesDestructiveLast() {
        val actions = listOf(
            MultiSelectBarAction(id = 10, title = "Queue next", iconRes = 1),
            MultiSelectBarAction(id = 20, title = "Delete", iconRes = 2, isDestructive = true),
            MultiSelectBarAction(id = 30, title = "Add to queue", iconRes = 3),
            MultiSelectBarAction(id = 40, title = "Share", iconRes = 4),
            MultiSelectBarAction(id = 50, title = "Add to playlist", iconRes = 5),
            MultiSelectBarAction(id = 60, title = "Select all", iconRes = 6)
        )

        val partitioned = partitionMultiSelectActions(
            actions = actions,
            primaryIds = listOf(50, 30)
        )

        assertEquals(listOf(50, 30), partitioned.primary.map { it.id })
        assertEquals(listOf(10, 40, 60, 20), partitioned.overflow.map { it.id })
    }

    @Test
    fun partitionMultiSelectActions_handlesMissingPrimaryGracefully() {
        val actions = listOf(
            MultiSelectBarAction(id = 1, title = "Share", iconRes = 1),
            MultiSelectBarAction(id = 2, title = "Remove", iconRes = 2, isDestructive = true)
        )

        val partitioned = partitionMultiSelectActions(
            actions = actions,
            primaryIds = listOf(99, 100)
        )

        assertEquals(emptyList<Int>(), partitioned.primary.map { it.id })
        assertEquals(listOf(1, 2), partitioned.overflow.map { it.id })
    }
}
