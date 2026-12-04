package com.sam.closedloop.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayPositionPolicyTest {
    @Test
    fun `release near either edge requests matching hidden side`() {
        assertEquals(
            FloatingOverlayPositionPolicy.Edge.LEFT,
            FloatingOverlayPositionPolicy.edgeForRelease(x = 18, maxX = 900, snapDistance = 24)
        )
        assertEquals(
            FloatingOverlayPositionPolicy.Edge.RIGHT,
            FloatingOverlayPositionPolicy.edgeForRelease(x = 882, maxX = 900, snapDistance = 24)
        )
    }

    @Test
    fun `release away from edges stays freely positioned`() {
        assertNull(
            FloatingOverlayPositionPolicy.edgeForRelease(x = 440, maxX = 900, snapDistance = 24)
        )
    }

    @Test
    fun `drag position remains inside screen bounds`() {
        assertEquals(0, FloatingOverlayPositionPolicy.clamp(-40, 900))
        assertEquals(425, FloatingOverlayPositionPolicy.clamp(425, 900))
        assertEquals(900, FloatingOverlayPositionPolicy.clamp(940, 900))
    }

    @Test
    fun `drag follow closes most of the gap without jumping past target`() {
        assertEquals(82, FloatingOverlayMotionPolicy.follow(0, 100))
        assertEquals(18, FloatingOverlayMotionPolicy.follow(100, 0))
        assertEquals(100, FloatingOverlayMotionPolicy.follow(99, 100))
    }

    @Test
    fun `edge motion arrives rebounds inward and returns before collapse`() {
        assertEquals(0f, FloatingOverlayMotionPolicy.edgeSnapProgress(0f), 0.001f)
        assertEquals(1f, FloatingOverlayMotionPolicy.edgeSnapProgress(0.48f), 0.001f)
        assertEquals(2f, FloatingOverlayMotionPolicy.edgeSnapProgress(0.64f), 0.001f)
        assertTrue(FloatingOverlayMotionPolicy.edgeSnapProgress(0.70f) > 1f)
        assertEquals(1f, FloatingOverlayMotionPolicy.edgeSnapProgress(0.76f), 0.001f)
        assertEquals(1f, FloatingOverlayMotionPolicy.edgeSnapProgress(1f), 0.001f)
        assertEquals(0f, FloatingOverlayMotionPolicy.collapseProgress(0.70f), 0.001f)
        assertEquals(1f, FloatingOverlayMotionPolicy.collapseProgress(1f), 0.001f)
    }
}
