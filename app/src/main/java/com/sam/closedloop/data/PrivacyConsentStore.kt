package com.sam.closedloop.data

import android.content.Context
import androidx.core.content.edit
import com.sam.closedloop.BuildConfig

internal object PrivacyConsentPolicy {
    // Carry known prior revisions forward for the offline edition and restored system calendar.
    // Calendar writes still require the existing user setting and Android permissions.
    internal const val PREVIOUS_UPLOAD_REVISION = "196249bd2bc02e0f209f1a586b58f17de6b25b79fc83926623075954273681c4"
    internal const val LOCAL_DIAGNOSTICS_REVISION = "9c455951383809bced15acb07beb78371a73169ae65b719807074f6298f6550a"

    internal const val PREVIOUS_RELEASE_REVISION = "196249bd2bc02e0f209f1a586b58f17de6b25b79fc83926623075954273681c4"
    internal const val LOCAL_CALENDAR_ONLY_REVISION = "18fed72c407cf77d1f49facea31296929530e994d98ec5b81384feff88419683"

    internal const val OFFLINE_REVISION = "30cd92c36dd6854912f7a856eb6e659e15b6149b73a3a13816a492fc52b34300"

    fun isAccepted(
        accepted: Boolean,
        acceptedRevision: String?,
        requiredRevision: String
    ): Boolean {
        if (!accepted || acceptedRevision.isNullOrBlank()) return false
        return acceptedRevision == requiredRevision ||
            (acceptedRevision == PREVIOUS_UPLOAD_REVISION && requiredRevision == LOCAL_DIAGNOSTICS_REVISION) ||
            (requiredRevision == OFFLINE_REVISION && acceptedRevision in setOf(
                PREVIOUS_UPLOAD_REVISION, LOCAL_DIAGNOSTICS_REVISION, PREVIOUS_RELEASE_REVISION,
                LOCAL_CALENDAR_ONLY_REVISION
            ))
    }
}

/** Cross-process privacy consent shared by the UI, workers, and notification bridge. */
object PrivacyConsentStore {
    private const val PREFS = "ui_preferences"
    private const val KEY_ACCEPTED = "privacy_accepted_v2"
    private const val KEY_ACCEPTED_REVISION = "privacy_accepted_revision"
    private const val STATE_ACCEPTED = "privacy.accepted_v2"
    private const val STATE_ACCEPTED_REVISION = "privacy.accepted_revision"

    fun isAccepted(context: Context): Boolean = PrivacyConsentPolicy.isAccepted(
        accepted = acceptedFlag(context),
        acceptedRevision = BridgeStateStore.getStringWithLegacy(
            context,
            STATE_ACCEPTED_REVISION,
            PREFS,
            KEY_ACCEPTED_REVISION
        ),
        requiredRevision = BuildConfig.PRIVACY_CONSENT_REVISION
    )

    /** Distinguishes an updated-policy confirmation from a first-run confirmation. */
    fun hasPriorAcceptance(context: Context): Boolean = acceptedFlag(context)

    fun setAccepted(context: Context, accepted: Boolean): Boolean {
        val revision = BuildConfig.PRIVACY_CONSENT_REVISION.takeIf { accepted }
        val stored = BridgeStateStore.putAll(
            context,
            mapOf(
                STATE_ACCEPTED to if (accepted) "1" else "0",
                STATE_ACCEPTED_REVISION to revision
            )
        )
        if (!stored) return false

        // Preserve a same-process fallback after the authoritative cross-process transaction.
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putBoolean(KEY_ACCEPTED, accepted)
            if (revision == null) remove(KEY_ACCEPTED_REVISION)
            else putString(KEY_ACCEPTED_REVISION, revision)
        }
        return true
    }

    private fun acceptedFlag(context: Context): Boolean = BridgeStateStore.getBooleanWithLegacy(
        context,
        STATE_ACCEPTED,
        PREFS,
        KEY_ACCEPTED,
        false
    )
}
