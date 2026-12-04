package com.sam.closedloop.notification

/** Pure guard against a queued notification crossing a user source-selection change. */
internal object NotificationSourceSelectionPolicy {
    fun remainsSelected(
        notificationSourcePackage: String,
        selectedSourcePackageAtEnqueue: String,
        currentlySelectedSourcePackage: String?
    ): Boolean = notificationSourcePackage == selectedSourcePackageAtEnqueue &&
        currentlySelectedSourcePackage != null &&
        selectedSourcePackageAtEnqueue == currentlySelectedSourcePackage
}
