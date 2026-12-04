package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeStateWriteRetryPolicyTest {
    @Test
    fun retriesOnlyAndroidLockAndBusyFailures() {
        assertTrue(
            BridgeStateWriteRetryPolicy.isRetryableClassName(
                "android.database.sqlite.SQLiteDatabaseLockedException"
            )
        )
        assertTrue(
            BridgeStateWriteRetryPolicy.isRetryableClassName(
                "android.database.sqlite.SQLiteBusyException"
            )
        )
        assertFalse(
            BridgeStateWriteRetryPolicy.isRetryableClassName(
                "android.database.sqlite.SQLiteDiskIOException"
            )
        )
    }

    @Test
    fun retryIsStrictlyBoundedToOneShortDelay() {
        assertEquals(2, BridgeStateWriteRetryPolicy.MAX_ATTEMPTS)
        assertEquals(50L, BridgeStateWriteRetryPolicy.RETRY_DELAY_MILLIS)
    }
}
