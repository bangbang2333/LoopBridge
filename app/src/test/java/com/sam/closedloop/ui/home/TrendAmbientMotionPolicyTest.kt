package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendAmbientMotionPolicyTest {
    @Test
    fun `cruise advances only left to right and restarts after each pass`() {
        assertTrue(TrendAmbientMotionPolicy.cruisePhase(0.05f) < TrendAmbientMotionPolicy.cruisePhase(0.15f))
        assertEquals(0f, TrendAmbientMotionPolicy.cruisePhase(0.2f), 0.001f)
        assertTrue(TrendAmbientMotionPolicy.cruisePhase(0.21f) > 0f)
    }

    @Test
    fun `cruise brightens only stars near its current position`() {
        val start = 1_000L
        val end = 11_000L
        val near = TrendAmbientMotionPolicy.starBoost(6_000L, start, end, 0.5f)
        val far = TrendAmbientMotionPolicy.starBoost(2_000L, start, end, 0.5f)

        assertEquals(1f, near, 0.001f)
        assertEquals(0f, far, 0.001f)
    }

    @Test
    fun `randomized ambient visitors appear one at a time every few seconds`() {
        val appearances = TrendAmbientMotionPolicy.CelestialVisitor.values().associateWith { 0 }.toMutableMap()
        var quietSamples = 0
        (0..49).forEach { cycle ->
            val kindsThisCycle = mutableSetOf<TrendAmbientMotionPolicy.CelestialVisitor>()
            repeat(201) { step ->
                val visitors = TrendAmbientMotionPolicy.ambientVisitors(step / 200f, cycle)
                assertTrue(visitors.size <= 1)
                if (visitors.isEmpty()) quietSamples += 1
                kindsThisCycle += visitors.map { it.kind }
            }
            assertEquals(4, kindsThisCycle.size)
            kindsThisCycle.forEach { kind -> appearances[kind] = appearances.getValue(kind) + 1 }
        }

        assertTrue(quietSamples > 4_000)
        appearances.values.forEach { count -> assertTrue("appearance count $count", count >= 12) }
    }
}
