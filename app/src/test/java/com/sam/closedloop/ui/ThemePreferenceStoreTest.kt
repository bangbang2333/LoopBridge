package com.sam.closedloop.ui

import androidx.appcompat.app.AppCompatDelegate
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemePreferenceStoreTest {
    @Test
    fun `first install and upgrade without an existing choice follow the system`() {
        assertEquals(true, ThemePreferenceStore.resolveStoredChoice(storedChoice = null))
    }

    @Test
    fun `an explicit disabled choice remains disabled after later app updates`() {
        assertEquals(false, ThemePreferenceStore.resolveStoredChoice(storedChoice = false))
    }

    @Test
    fun `an explicit enabled choice remains enabled after later app updates`() {
        assertEquals(true, ThemePreferenceStore.resolveStoredChoice(storedChoice = true))
    }

    @Test
    fun `disabled preference preserves the existing light appearance`() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_NO,
            ThemePreferenceStore.resolveNightMode(followsSystem = false)
        )
    }

    @Test
    fun `enabled preference delegates day and night choice to the system`() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            ThemePreferenceStore.resolveNightMode(followsSystem = true)
        )
    }
}
