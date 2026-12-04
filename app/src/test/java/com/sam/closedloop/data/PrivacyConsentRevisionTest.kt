package com.sam.closedloop.data

import com.sam.closedloop.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class PrivacyConsentRevisionTest {
    @Test
    fun unrelatedDocumentRevisionsRemainRejected() {
        assertTrue(PrivacyConsentPolicy.isAccepted(true, "current", "current"))
        assertFalse(PrivacyConsentPolicy.isAccepted(false, "current", "current"))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, null, "current"))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, "previous", "current"))
    }

    @Test
    fun onlyTheKnownAcceptedPreviousPolicyCarriesIntoTheLocalOnlyRevision() {
        assertTrue(PrivacyConsentPolicy.isAccepted(true,
            PrivacyConsentPolicy.PREVIOUS_UPLOAD_REVISION,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, "unknown-previous-revision",
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
    }

    @Test
    fun missingOrDeclinedConsentNeverUsesTheCompatibilityPair() {
        assertFalse(PrivacyConsentPolicy.isAccepted(false,
            PrivacyConsentPolicy.PREVIOUS_UPLOAD_REVISION,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(false,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, null,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, "",
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION))
    }

    @Test
    fun compatibilityIsOneWayAndDoesNotAuthorizeAnyFuturePolicy() {
        assertFalse(PrivacyConsentPolicy.isAccepted(true,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION,
            PrivacyConsentPolicy.PREVIOUS_UPLOAD_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(true,
            PrivacyConsentPolicy.PREVIOUS_UPLOAD_REVISION,
            computeRevision("\nfuture policy change")))
        assertFalse(PrivacyConsentPolicy.isAccepted(true,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION,
            computeRevision("\nfuture policy change")))
    }

    @Test
    fun compatibilityTargetIsPinnedToTheseExactDocuments() {
        assertEquals(computeRevision(), PrivacyConsentPolicy.OFFLINE_REVISION)
    }

    @Test
    fun generatedRevisionMatchesTheExactPolicyDocuments() {
        assertEquals(computeRevision(), BuildConfig.PRIVACY_CONSENT_REVISION)
    }

    @Test
    fun policyContentChangeProducesANewRevision() {
        val current = computeRevision()
        val changed = computeRevision("\npolicy changed")
        assertTrue(current != changed)
    }

    @Test
    fun knownLegacyConsentCarriesIntoOfflineEdition() {
        assertTrue(PrivacyConsentPolicy.isAccepted(true,
            PrivacyConsentPolicy.LOCAL_DIAGNOSTICS_REVISION, PrivacyConsentPolicy.OFFLINE_REVISION))
        assertFalse(PrivacyConsentPolicy.isAccepted(true, "unknown", PrivacyConsentPolicy.OFFLINE_REVISION))
    }

    private fun computeRevision(extraPrivacyContent: String = ""): String {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(
            File("src/main/res/raw/user_agreement.txt"),
            File("src/main/res/raw/privacy_policy.txt")
        ).forEach { policyFile ->
            digest.update(policyFile.name.toByteArray())
            digest.update(byteArrayOf(0))
            val bytes = if (policyFile.name == "privacy_policy.txt" && extraPrivacyContent.isNotEmpty()) {
                policyFile.readBytes() + extraPrivacyContent.toByteArray()
            } else {
                policyFile.readBytes()
            }
            digest.update(bytes)
            digest.update(byteArrayOf(0))
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
