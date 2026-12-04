package com.sam.closedloop.notification

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sam.closedloop.data.BridgeStateStore
import java.util.UUID

/** Cross-process hand-off for a manual or automatic source-app recovery observation window. */
internal object SourceAppRecoveryRequestStore {
    private const val STATE_REQUEST = "notification.source_app_recovery.request"
    private const val MAX_COMMIT_ATTEMPTS = 3

    data class Request(
        val id: String,
        val trigger: String,
        val requestedAtMillis: Long
    )

    fun create(
        context: Context,
        trigger: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Request? {
        val appContext = context.applicationContext
        val request = Request(
            id = UUID.randomUUID().toString(),
            trigger = sanitizeTrigger(trigger),
            requestedAtMillis = nowMillis
        )
        val encoded = request.toJson()
        repeat(MAX_COMMIT_ATTEMPTS) {
            val current = BridgeStateStore.getString(appContext, STATE_REQUEST)
            when (BridgeStateStore.compareAndSetString(
                context = appContext,
                key = STATE_REQUEST,
                expectedValue = current,
                updatedValue = encoded
            )) {
                BridgeStateStore.CompareAndSetResult.UPDATED -> return request
                BridgeStateStore.CompareAndSetResult.MISMATCH -> Unit
                BridgeStateStore.CompareAndSetResult.FAILED -> return null
            }
        }
        return null
    }

    fun read(
        context: Context,
        expectedId: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Request? {
        val appContext = context.applicationContext
        val encoded = BridgeStateStore.getString(appContext, STATE_REQUEST) ?: return null
        val request = decode(encoded) ?: run {
            BridgeStateStore.compareAndSetString(
                appContext,
                STATE_REQUEST,
                encoded,
                null
            )
            return null
        }
        if (expectedId != null && expectedId != request.id) return null
        if (!NotificationContentRecoveryPolicy.requestStillUsable(
                request.requestedAtMillis,
                nowMillis
            )
        ) {
            clearEncoded(appContext, encoded)
            return null
        }
        return request
    }

    fun clear(context: Context, expectedId: String) {
        val appContext = context.applicationContext
        val encoded = BridgeStateStore.getString(appContext, STATE_REQUEST) ?: return
        val request = decode(encoded) ?: return
        if (request.id != expectedId) return
        clearEncoded(appContext, encoded)
    }

    private fun clearEncoded(context: Context, encoded: String) {
        BridgeStateStore.compareAndSetString(context, STATE_REQUEST, encoded, null)
    }

    private fun Request.toJson(): String = JsonObject().apply {
        addProperty("id", id)
        addProperty("trigger", trigger)
        addProperty("requestedAtMillis", requestedAtMillis)
    }.toString()

    private fun decode(encoded: String): Request? = runCatching {
        val json = JsonParser.parseString(encoded).asJsonObject
        Request(
            id = json.get("id")?.asString?.takeIf(String::isNotBlank)
                ?: error("missing request id"),
            trigger = sanitizeTrigger(json.get("trigger")?.asString.orEmpty()),
            requestedAtMillis = json.get("requestedAtMillis")?.asLong
                ?: error("missing request time")
        )
    }.getOrNull()

    private fun sanitizeTrigger(trigger: String): String = trigger
        .replace(Regex("[^A-Za-z0-9_.:-]"), "_")
        .take(80)
        .ifBlank { "source_app_opened" }
}
