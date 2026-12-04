package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class TrendUserEventClusterPolicyTest {
    @Test
    fun closeEventsBecomeOneVisualClusterWithoutLosingIndices() {
        val clusters = TrendUserEventClusterPolicy.cluster(
            listOf(
                TrendUserEventClusterPolicy.PositionedEvent(0, 12f),
                TrendUserEventClusterPolicy.PositionedEvent(1, 30f),
                TrendUserEventClusterPolicy.PositionedEvent(2, 49f),
                TrendUserEventClusterPolicy.PositionedEvent(3, 100f)
            ),
            maximumGap = 24f
        )

        assertEquals(listOf(listOf(0, 1, 2), listOf(3)), clusters)
    }

    @Test
    fun groupingUsesScreenDistanceAndRemainsStableForUnsortedInput() {
        val clusters = TrendUserEventClusterPolicy.cluster(
            listOf(
                TrendUserEventClusterPolicy.PositionedEvent(7, 70f),
                TrendUserEventClusterPolicy.PositionedEvent(2, 10f),
                TrendUserEventClusterPolicy.PositionedEvent(5, 34f)
            ),
            maximumGap = 24f
        )

        assertEquals(listOf(listOf(2, 5), listOf(7)), clusters)
    }
}
