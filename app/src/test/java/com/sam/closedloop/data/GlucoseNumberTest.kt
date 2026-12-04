package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseNumberTest {

    @Test
    fun removesFloatPersistenceNoiseAtTheConfiguredStep() {
        assertEquals(4.4, 4.400000095367432.roundedToGlucoseTenth(), 0.0)
        assertEquals(-0.3, (-0.30000000000000004).roundedToGlucoseTenth(), 0.0)
        assertEquals(10.0, 10.0.roundedToGlucoseTenth(), 0.0)
    }
}
