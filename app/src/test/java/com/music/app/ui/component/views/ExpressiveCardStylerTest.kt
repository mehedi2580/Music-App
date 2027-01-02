package com.music.app.ui.component.views

import com.music.app.ui.component.views.ExpressiveCardStyler.CardSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressiveCardStylerTest {

    @Test
    fun `slotFor returns SINGLE for single-item lists`() {
        assertEquals(CardSlot.SINGLE, ExpressiveCardStyler.slotFor(0, 1))
    }

    @Test
    fun `slotFor assigns TOP, MIDDLE, BOTTOM for multi-item lists`() {
        assertEquals(CardSlot.TOP, ExpressiveCardStyler.slotFor(0, 4))
        assertEquals(CardSlot.MIDDLE, ExpressiveCardStyler.slotFor(1, 4))
        assertEquals(CardSlot.MIDDLE, ExpressiveCardStyler.slotFor(2, 4))
        assertEquals(CardSlot.BOTTOM, ExpressiveCardStyler.slotFor(3, 4))
    }

    @Test
    fun `slotForNeighbors resolves all four group edge combinations`() {
        assertEquals(CardSlot.SINGLE, ExpressiveCardStyler.slotForNeighbors(false, false))
        assertEquals(CardSlot.TOP, ExpressiveCardStyler.slotForNeighbors(false, true))
        assertEquals(CardSlot.MIDDLE, ExpressiveCardStyler.slotForNeighbors(true, true))
        assertEquals(CardSlot.BOTTOM, ExpressiveCardStyler.slotForNeighbors(true, false))
    }

    @Test
    fun `shouldDrawListDivider omits trailing row and single-item lists`() {
        assertFalse(shouldDrawListDivider(position = 0, itemCount = 0))
        assertFalse(shouldDrawListDivider(position = 0, itemCount = 1))
        assertTrue(shouldDrawListDivider(position = 0, itemCount = 3))
        assertTrue(shouldDrawListDivider(position = 1, itemCount = 3))
        assertFalse(shouldDrawListDivider(position = 2, itemCount = 3))
    }

    @Test
    fun `shouldDrawListDivider respects multi-column span count`() {
        assertTrue(shouldDrawListDivider(position = 0, itemCount = 4, spanCount = 2))
        assertTrue(shouldDrawListDivider(position = 1, itemCount = 4, spanCount = 2))
        assertFalse(shouldDrawListDivider(position = 2, itemCount = 4, spanCount = 2))
        assertFalse(shouldDrawListDivider(position = 3, itemCount = 4, spanCount = 2))
    }
}
