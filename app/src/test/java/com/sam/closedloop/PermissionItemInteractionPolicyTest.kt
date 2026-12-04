package com.sam.closedloop

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionItemInteractionPolicyTest {
    @Test
    fun manualGuidanceIsNotPresentedAsAnAutomaticallyDetectedFailure() {
        assertEquals("手动确认", PermissionItemInteractionPolicy.statusLabel(null, manual = true))
    }

    @Test
    fun optionalPermissionIsNotPresentedAsAFailure() {
        assertEquals("按需开启", PermissionItemInteractionPolicy.statusLabel(false, optional = true))
        assertEquals("已就绪", PermissionItemInteractionPolicy.statusLabel(true, optional = true))
    }

    @Test
    fun readyItemReportsActualPermissionState() {
        assertEquals("已就绪", PermissionItemInteractionPolicy.statusLabel(true))
    }

    @Test
    fun unresolvedCoreItemIsNotReportedAsReady() {
        assertEquals("未就绪", PermissionItemInteractionPolicy.statusLabel(false))
        assertEquals("未就绪", PermissionItemInteractionPolicy.statusLabel(null))
    }

    @Test
    fun unknownOptionalStateIsNotMisreportedAsGrantedOrAsACoreFailure() {
        assertEquals("按需开启", PermissionItemInteractionPolicy.statusLabel(null, optional = true))
    }
}
