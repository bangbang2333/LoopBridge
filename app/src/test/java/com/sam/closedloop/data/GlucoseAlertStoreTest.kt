package com.sam.closedloop.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseAlertStoreTest {
    @Test
    fun `data loss sound alert defaults to enabled after twenty minutes`() {
        val config = GlucoseAlertConfig()

        assertTrue(config.dataLossAlertEnabled)
        assertEquals(20, config.dataLossAlertDelayMinutes)
    }

    @Test
    fun `data loss delay accepts only twenty twenty five and thirty minutes`() {
        assertEquals(20, normalizeDataLossAlertDelay(5))
        assertEquals(20, normalizeDataLossAlertDelay(20))
        assertEquals(20, normalizeDataLossAlertDelay(22))
        assertEquals(25, normalizeDataLossAlertDelay(25))
        assertEquals(30, normalizeDataLossAlertDelay(30))
        assertEquals(20, normalizeDataLossAlertDelay(45))
    }

    @Test
    fun `saving enabled alert settings preserves runtime state`() {
        assertFalse(
            shouldClearRuntimeStateAfterConfigSave(
                GlucoseAlertConfig(enabled = true, repeatMinutes = 20)
            )
        )
    }

    @Test
    fun `disabling ordinary alerts clears runtime state`() {
        assertTrue(
            shouldClearRuntimeStateAfterConfigSave(
                GlucoseAlertConfig(enabled = false)
            )
        )
    }
}
