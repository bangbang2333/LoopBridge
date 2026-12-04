package com.sam.closedloop.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseWidgetChartScaleTest {
    @Test
    fun `normal readings use the target range instead of a fixed glucose ceiling`() {
        val range = GlucoseWidgetChartScale.verticalRange(
            values = listOf(4.5, 4.7, 5.0),
            targetLow = 4.4,
            targetHigh = 10.0
        )

        assertEquals(4.05, range.minimum, 0.001)
        assertEquals(10.35, range.maximum, 0.001)
        assertTrue(range.maximum < 15.0)
    }

    @Test
    fun `out of target readings remain inside the visible range`() {
        val range = GlucoseWidgetChartScale.verticalRange(
            values = listOf(2.8, 14.2),
            targetLow = 4.4,
            targetHigh = 10.0
        )

        assertTrue(range.minimum < 2.8)
        assertTrue(range.maximum > 14.2)
    }

    @Test
    fun `target line labels omit meaningless decimal zero`() {
        assertEquals("4.4", GlucoseWidgetChartRenderer.formatTargetValue(4.4))
        assertEquals("10", GlucoseWidgetChartRenderer.formatTargetValue(10.0))
    }

    @Test
    fun `time axis shows only real whole hours within the three hour window`() {
        val hour = 60 * 60_000L
        val twoMinutes = 2 * 60_000L

        assertEquals(
            listOf(18 * hour, 19 * hour, 20 * hour),
            GlucoseWidgetChartRenderer.axisTimestamps(
                17 * hour + twoMinutes,
                20 * hour + twoMinutes
            )
        )
    }

    @Test
    fun `time axis includes exact whole hour endpoints`() {
        val hour = 60 * 60_000L

        assertEquals(
            listOf(17 * hour, 18 * hour, 19 * hour, 20 * hour),
            GlucoseWidgetChartRenderer.axisTimestamps(17 * hour, 20 * hour)
        )
    }
}
