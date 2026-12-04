package com.sam.closedloop.permission

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPickerAccessPolicyTest {
    @Test
    fun `full and partial access may open picker while denied access may not`() {
        assertTrue(
            AppPermissionState.canOpenMediaPicker(AppPermissionState.MediaAccess.FULL)
        )
        assertTrue(
            AppPermissionState.canOpenMediaPicker(AppPermissionState.MediaAccess.PARTIAL)
        )
        assertFalse(
            AppPermissionState.canOpenMediaPicker(AppPermissionState.MediaAccess.DENIED)
        )
    }
}
