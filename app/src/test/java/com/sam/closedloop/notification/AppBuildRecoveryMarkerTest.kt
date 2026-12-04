package com.sam.closedloop.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBuildRecoveryMarkerTest {
    @Test
    fun changedBuildIdDetectsSameVersionCodeReplacement() {
        assertTrue(
            AppBuildRecoveryMarker.isUpdatedInPlace(
                previousBuildId = "43-old-source",
                currentBuildId = "43-new-source",
                firstInstallTime = 1_000L,
                lastUpdateTime = 1_000L
            )
        )
    }

    @Test
    fun missingMarkerUsesPackageInstallTimesAsUpgradeFallback() {
        assertTrue(
            AppBuildRecoveryMarker.isUpdatedInPlace(
                previousBuildId = null,
                currentBuildId = "43-current",
                firstInstallTime = 1_000L,
                lastUpdateTime = 3_000L
            )
        )
    }

    @Test
    fun freshInstallAndSameBuildAreNotReplacements() {
        assertFalse(
            AppBuildRecoveryMarker.isUpdatedInPlace(
                previousBuildId = null,
                currentBuildId = "43-current",
                firstInstallTime = 1_000L,
                lastUpdateTime = 1_000L
            )
        )
        assertFalse(
            AppBuildRecoveryMarker.isUpdatedInPlace(
                previousBuildId = "43-current",
                currentBuildId = "43-current",
                firstInstallTime = 1_000L,
                lastUpdateTime = 3_000L
            )
        )
    }
}
