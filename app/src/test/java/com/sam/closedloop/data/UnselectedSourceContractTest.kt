package com.sam.closedloop.data

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wiring checks complement the saved-id and health policy behavioral tests. */
class UnselectedSourceContractTest {
    @Test
    fun freshInstallReadsDoNotPersistAnImplicitSource() {
        val store = source("data/GlucoseSourceStore.kt")
        assertTrue(store.contains(".getString(KEY_SELECTED_SOURCE, null)"))
        assertFalse(store.contains("?: supportedSources.first()"))
        val missing = store.substringAfter("BridgeStateStore.ReadResult.Missing -> {")
            .substringBefore("BridgeStateStore.ReadResult.Failure ->")
        assertTrue(missing.indexOf("?: return AuthoritativeSelection.Unselected") in
            0 until missing.indexOf("BridgeStateStore.compareAndSetString"))
        assertTrue(missing.contains("expectedValue = null"))
        val output = store.substringAfter("fun selectedPackageForOutput")
            .substringBefore("fun saveSelected")
        assertTrue(output.contains("AuthoritativeSelection.Unselected -> null"))
        assertTrue(output.contains("AuthoritativeSelection.Unavailable -> null"))
    }

    @Test
    fun uiDoesNotSubstituteSiliconQAndFirstChoiceStillRequiresConfirmation() {
        val ui = source("PrimarySurface.kt")
        val selection = ui.substringAfter("private fun selectedSource()")
            .substringBefore("private fun extractGlucoseNumber")
        assertFalse(selection.contains("sources.first"))
        assertTrue(selection.contains("Source(selected.id, selected.name)"))
        val confirmation = ui.substringAfter("private fun showSourceSwitchConfirmation")
            .substringBefore("private fun performSourceSwitch")
        assertTrue(confirmation.contains("确认选择"))
        assertTrue(confirmation.indexOf("sourceSwitchConfirmButton).setOnClickListener") <
            confirmation.indexOf("performSourceSwitch(targetSource)"))
    }

    @Test
    fun unselectedSourceCannotLaunchAnAppReadOldGlucoseOrStartCadenceRecovery() {
        assertTrue(source("ExternalPackageLauncher.kt").contains("if (packageName.isBlank()) return false"))
        assertTrue(source("notification/GlucoseNotificationStore.kt")
            .contains("if (sourcePackage.isBlank()) return null"))
        assertTrue(source("notification/BridgeCadenceRecoveryAlarm.kt")
            .substringAfter("private fun bootstrapAllowed")
            .contains("GlucoseSourceStore.selectedPackageForOutput(context) != null"))
        val alarm = source("notification/GlucoseDataLossAlertManager.kt")
        assertTrue(alarm.indexOf("if (!health.sourceSelected) return") in
            0 until alarm.indexOf("GlucoseDataLossAlertPolicy.evaluate"))
    }

    @Test
    fun settingsSnapshotUsesExplicitMarkerAcceptedByExistingNonEmptySchema() {
        assertTrue(source("sync/SettingsSnapshotCollector.kt")
            .contains("if (id == GlucoseSourceStore.UNSELECTED_ID) id else packageName"))
    }

    @Test
    fun firstChoiceArmsRecoveryAndRequestsAnImmediateScanWithoutWaitingForReconnect() {
        val receiver = source("notification/SourceEventCore.kt")
        val selected = receiver.substringAfter("if (reason == REASON_SOURCE_CHANGED) {")
            .substringBefore("val refreshed")
        assertTrue(selected.contains("GlucoseAlertManager.resetForSourceChange(context)"))
        assertTrue(selected.contains("GlucoseDataLossAlertManager.resetForSourceChange(context)"))
        assertTrue(selected.contains("BridgeCadenceRecoveryAlarm.restoreAfterListenerConnected(context)"))
        assertTrue(receiver.contains("NotificationPipelineService.requestSelectedSourceRefresh(reason)"))
    }

    @Test
    fun confirmedSwitchRequestsRulesForTheCommittedSourceBeforeAnyNotificationIsNeeded() {
        val switch = source("PrimarySurface.kt").substringAfter("private fun performSourceSwitch")
            .substringBefore("private fun showSourceGuide")
        val save = switch.indexOf("GlucoseSourceStore.saveSelected")
        val failedSaveReturn = switch.indexOf("return", switch.indexOf("if (savedSource == null)"))
        val refresh = switch.indexOf("RuntimeReadRepository.refreshRulesAfterSelection")
        assertTrue(save >= 0 && failedSaveReturn > save && refresh > failedSaveReturn)
        val rules = source("notification/VendorRuleProfileRepository.kt")
            .substringAfter("fun selectedRulePackage").substringBefore("fun provisioningReport")
        assertTrue(rules.contains("GlucoseSourceStore.selectedPackageForOutput(context)"))
        val request = source("sync/RuntimeReadRepository.kt")
        assertTrue(request.contains("val selectedPackage = VendorRuleProfileRepository.selectedRulePackage(appContext)"))
        assertTrue(request.contains("sourcePackage = selectedPackage"))
    }

    @Test
    fun foregroundRecoveryUsesTheServiceIntentAndChecksForMissingRules() {
        val surface = source("PrimarySurface.kt")
        assertFalse(surface.contains("NotificationPipelineService.requestSelectedSourceRefresh("))
        val action = surface.substringAfter("private fun performBridgeRecoveryAction")
            .substringBefore("private fun formatRelativeTime")
        assertTrue(action.contains("RuntimeService.requestForegroundRefresh"))
        assertTrue(action.contains("refreshRulesAfterSelection(this, missingOnly = true)"))
        val runtime = source("notification/RuntimeService.kt")
        assertTrue(runtime.substringAfter("fun requestForegroundRefresh")
            .substringBefore("fun requestSourceRecoveryCheck").contains("foregroundRefresh = true"))
        assertTrue(runtime.contains("NotificationPipelineService.requestSelectedSourceRefresh(reason)"))
    }

    private fun source(relative: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/$relative"),
        File("src/main/java/com/sam/closedloop/$relative")
    ).first(File::isFile).readText()
}
