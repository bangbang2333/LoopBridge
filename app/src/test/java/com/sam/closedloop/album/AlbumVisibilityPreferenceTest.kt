package com.sam.closedloop.album

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumVisibilityPreferenceTest {
    @Test
    fun freshInstallDefaultsOn() {
        assertTrue(
            AlbumVisibilityPreference.resolveEnabled(
                hasUserChoice = false,
                storedEnabled = false
            )
        )
    }

    @Test
    fun updateWithoutAUserChoiceDefaultsOn() {
        assertTrue(
            AlbumVisibilityPreference.resolveEnabled(
                hasUserChoice = false,
                storedEnabled = true
            )
        )
    }

    @Test
    fun manualOffStaysOff() {
        assertFalse(
            AlbumVisibilityPreference.resolveEnabled(
                hasUserChoice = true,
                storedEnabled = false
            )
        )
    }

    @Test
    fun onlyManualOnIsEnabled() {
        assertTrue(
            AlbumVisibilityPreference.resolveEnabled(
                hasUserChoice = true,
                storedEnabled = true
            )
        )
    }
}
