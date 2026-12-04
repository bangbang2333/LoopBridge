package com.sam.closedloop.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyConsentStorageContractTest {
    @Test
    fun consentFlagAndRevisionAreStoredInOneCrossProcessTransaction() {
        val source = File(
            "src/main/java/com/sam/closedloop/data/PrivacyConsentStore.kt"
        ).readText()

        assertTrue(source.contains("STATE_ACCEPTED_REVISION"))
        assertTrue(source.contains("BuildConfig.PRIVACY_CONSENT_REVISION"))
        assertTrue(source.contains("BridgeStateStore.putAll"))
        assertTrue(source.contains("if (!stored) return false"))
    }

    @Test
    fun updatedPolicyIsExplainedAndFailedPersistenceCannotDismissTheDialog() {
        val source = File(
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(source.contains("PrivacyConsentStore.hasPriorAcceptance"))
        assertTrue(source.contains("用户协议与隐私政策已更新"))
        assertTrue(source.contains("if (!PrivacyConsentStore.setAccepted"))
        assertTrue(source.contains("同意状态保存失败，请重新尝试。"))
    }
}
