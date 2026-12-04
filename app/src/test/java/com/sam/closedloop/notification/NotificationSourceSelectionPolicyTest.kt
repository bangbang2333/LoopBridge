package com.sam.closedloop.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSourceSelectionPolicyTest {
    @Test
    fun `queued notification remains valid only while the captured source stays selected`() {
        assertTrue(
            NotificationSourceSelectionPolicy.remainsSelected(
                notificationSourcePackage = "source.a",
                selectedSourcePackageAtEnqueue = "source.a",
                currentlySelectedSourcePackage = "source.a"
            )
        )
        assertFalse(
            NotificationSourceSelectionPolicy.remainsSelected(
                notificationSourcePackage = "source.a",
                selectedSourcePackageAtEnqueue = "source.a",
                currentlySelectedSourcePackage = "source.b"
            )
        )
    }

    @Test
    fun `wrong source notification cannot borrow the selected-source token`() {
        assertFalse(
            NotificationSourceSelectionPolicy.remainsSelected(
                notificationSourcePackage = "source.b",
                selectedSourcePackageAtEnqueue = "source.a",
                currentlySelectedSourcePackage = "source.a"
            )
        )
    }

    @Test
    fun `unreadable authoritative selection fails closed`() {
        assertFalse(
            NotificationSourceSelectionPolicy.remainsSelected(
                notificationSourcePackage = "source.a",
                selectedSourcePackageAtEnqueue = "source.a",
                currentlySelectedSourcePackage = null
            )
        )
    }
}
