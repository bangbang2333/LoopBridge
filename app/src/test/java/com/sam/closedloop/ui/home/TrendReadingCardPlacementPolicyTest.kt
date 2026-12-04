package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class TrendReadingCardPlacementPolicyTest {
    @Test
    fun `reading card stays in the same top band for different card heights`() {
        assertEquals(
            18f,
            TrendReadingCardPlacementPolicy.top(
                plotTop = 10f,
                plotBottom = 146f,
                cardHeight = 60f,
                margin = 8f
            ),
            0.001f
        )
        assertEquals(
            18f,
            TrendReadingCardPlacementPolicy.top(
                plotTop = 10f,
                plotBottom = 146f,
                cardHeight = 74f,
                margin = 8f
            ),
            0.001f
        )
    }

    @Test
    fun `reading card remains inside a short plot`() {
        assertEquals(
            10f,
            TrendReadingCardPlacementPolicy.top(
                plotTop = 10f,
                plotBottom = 70f,
                cardHeight = 60f,
                margin = 8f
            ),
            0.001f
        )
    }
}
