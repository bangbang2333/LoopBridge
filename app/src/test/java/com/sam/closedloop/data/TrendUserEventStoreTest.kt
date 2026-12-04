package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TrendUserEventStoreTest {
    @Test
    fun correctionLabel_usesOnlyEffectiveSetting() {
        assertEquals("已关闭", TrendUserEventStore.correctionLabel(false, 0.8))
        assertEquals("已关闭", TrendUserEventStore.correctionLabel(true, 0.0))
        assertEquals("+0.1 mmol/L", TrendUserEventStore.correctionLabel(true, 0.14))
        assertEquals("-0.2 mmol/L", TrendUserEventStore.correctionLabel(true, -0.16))
    }
}
