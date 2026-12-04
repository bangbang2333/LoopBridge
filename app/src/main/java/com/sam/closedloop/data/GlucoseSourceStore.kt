package com.sam.closedloop.data

import android.content.Context

/** Cross-process source selection shared by the UI and the notification bridge. */
object GlucoseSourceStore {
    const val UNSELECTED_ID = "unselected"
    const val SILICON_Q_ID = "guiji-q"
    const val SILICON_Q_PACKAGE = "com.sisensing.eco"
    const val SILICON_Q_NAME = "硅基轻享"

    const val SILICON_DYNAMIC_ID = "guiji-d"
    const val SILICON_DYNAMIC_PACKAGE = "com.sisensing.sisensingcgm"
    const val SILICON_DYNAMIC_NAME = "硅基动感"

    const val SILICON_HEALTH_ID = "guiji-health"
    const val SILICON_HEALTH_PACKAGE = "com.sibionics.gstoc"
    const val SILICON_HEALTH_NAME = "硅基动感健康"

    const val OMRON_DYNAMIC_ID = "omron-dynamic"
    const val OMRON_DYNAMIC_PACKAGE = "com.sisensing.omlgs1"
    const val OMRON_DYNAMIC_NAME = "欧姆龙动态"

    const val OUTAI_ID = "outai"
    const val OUTAI_PACKAGE = "com.ottai.tag"
    const val OUTAI_NAME = "欧态健康"

    const val YUWELL_ID = "yuwell"
    const val YUWELL_PACKAGE = "com.yuwell.cgm"
    const val YUWELL_NAME = "鱼跃安耐糖"

    const val MICROTECH_ID = "weita"
    const val MICROTECH_PACKAGE = "com.microtech.aidexx"
    const val MICROTECH_NAME = "微泰动态"

    const val MICROTECH_DONGTAI_ID = "weita-dongtai"
    const val MICROTECH_DONGTAI_PACKAGE = "com.microtechmd.cgms"
    const val MICROTECH_DONGTAI_NAME = "微泰动泰"

    const val SANNUO_ID = "sannuo"
    const val SANNUO_PACKAGE = "com.sino.care"
    const val SANNUO_NAME = "爱看健康"

    const val COFOE_OUTAI_ID = "cofoe-outai"
    const val COFOE_OUTAI_PACKAGE = "com.ottai.tag.cofoe"
    const val COFOE_OUTAI_NAME = "可孚欧态"

    const val WONDFO_ID = "wondfo"
    const val WONDFO_PACKAGE = "com.wondfohealth.cgm"
    const val WONDFO_NAME = "万孚动态"

    const val BEIWEN_ID = "beiwen"
    const val BEIWEN_PACKAGE = "com.microtech.aidexx.bw"
    const val BEIWEN_NAME = "倍稳动态"

    private const val PREFS = "ui_preferences"
    private const val KEY_SELECTED_SOURCE = "selected_source"
    private const val STATE_SELECTED_SOURCE = "glucose_source.selected_id"
    private const val MAX_MIGRATION_ATTEMPTS = 4

    enum class Verification {
        LIVE_NOTIFICATION,
        APK_AND_OFFLINE_TESTS,
        PENDING
    }

    data class Source(
        val id: String,
        val packageName: String,
        val name: String,
        val verification: Verification = Verification.LIVE_NOTIFICATION
    )

    /** Presentation placeholder only: never selectable, persisted, or eligible for output. */
    val unselected = Source(UNSELECTED_ID, "", "未选择来源", Verification.PENDING)

    private val supportedSources = listOf(
        Source(SILICON_Q_ID, SILICON_Q_PACKAGE, SILICON_Q_NAME),
        Source(SILICON_DYNAMIC_ID, SILICON_DYNAMIC_PACKAGE, SILICON_DYNAMIC_NAME),
        Source(SILICON_HEALTH_ID, SILICON_HEALTH_PACKAGE, SILICON_HEALTH_NAME),
        Source(OMRON_DYNAMIC_ID, OMRON_DYNAMIC_PACKAGE, OMRON_DYNAMIC_NAME),
        Source(OUTAI_ID, OUTAI_PACKAGE, OUTAI_NAME),
        Source(YUWELL_ID, YUWELL_PACKAGE, YUWELL_NAME),
        Source(MICROTECH_ID, MICROTECH_PACKAGE, MICROTECH_NAME, Verification.APK_AND_OFFLINE_TESTS),
        Source(
            MICROTECH_DONGTAI_ID,
            MICROTECH_DONGTAI_PACKAGE,
            MICROTECH_DONGTAI_NAME,
            Verification.APK_AND_OFFLINE_TESTS
        ),
        Source(SANNUO_ID, SANNUO_PACKAGE, SANNUO_NAME, Verification.APK_AND_OFFLINE_TESTS),
        Source(COFOE_OUTAI_ID, COFOE_OUTAI_PACKAGE, COFOE_OUTAI_NAME, Verification.PENDING),
        Source(WONDFO_ID, WONDFO_PACKAGE, WONDFO_NAME, Verification.PENDING),
        Source(BEIWEN_ID, BEIWEN_PACKAGE, BEIWEN_NAME, Verification.APK_AND_OFFLINE_TESTS)
    )

    private sealed interface AuthoritativeSelection {
        data class Ready(val selection: Selection) : AuthoritativeSelection
        data object Unselected : AuthoritativeSelection
        data object Unavailable : AuthoritativeSelection
    }

    /**
     * Best-effort selection for presentation-only callers.
     *
     * Safety/output paths must use [selectedPackageForOutput], which fails closed when the
     * cross-process authority cannot be read. Falling back to SharedPreferences here keeps the
     * settings screen usable during a storage incident without treating that cache as permission
     * to parse, alarm, or submit a glucose value.
     */
    fun selected(context: Context): Source =
        when (val selection = authoritativeSelection(context.applicationContext)) {
            is AuthoritativeSelection.Ready -> selection.selection.source
            AuthoritativeSelection.Unselected -> unselected
            AuthoritativeSelection.Unavailable -> legacySelected(context.applicationContext) ?: unselected
        }

    /** The source and its SQLite write time are read from the same committed row. */
    data class Selection(val source: Source, val selectedAt: Long)

    fun confirmedSelection(context: Context): Selection? =
        (authoritativeSelection(context.applicationContext) as? AuthoritativeSelection.Ready)?.selection

    /** Returns null unless the cross-process source selection is durably authoritative. */
    fun selectedPackageForOutput(context: Context): String? =
        when (val selection = authoritativeSelection(context.applicationContext)) {
            is AuthoritativeSelection.Ready -> selection.selection.source.packageName
            AuthoritativeSelection.Unselected -> null
            AuthoritativeSelection.Unavailable -> null
        }

    /**
     * Saves the new selection only when the cross-process authority commits successfully.
     * A nullable result prevents UI callers from announcing or broadcasting a switch that only
     * reached a process-local preference cache.
     */
    fun saveSelected(context: Context, sourceId: String): Source? {
        val appContext = context.applicationContext
        val source = supportedSources.firstOrNull { it.id == sourceId } ?: return null
        val committed = BridgeStateStore.putAll(
            appContext,
            mapOf(STATE_SELECTED_SOURCE to source.id)
        )
        if (!committed) return null

        val legacyMirrored = runCatching {
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SELECTED_SOURCE, source.id)
                .commit()
        }.getOrDefault(false)
        if (!legacyMirrored) {
            BridgeEventStore.recordDetailedThrottled(
                context = appContext,
                category = "consistency",
                throttleKey = "glucose_source_legacy_mirror_failed",
                stage = "save_glucose_source",
                outcome = "LEGACY_MIRROR_FAILED",
                summary = "血糖来源已跨进程保存，但旧版兼容镜像写入失败",
                details = mapOf(
                    "crossProcessStatePersisted" to true,
                    "legacyMirrorPersisted" to false,
                    "sourceValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
        return source
    }

    /** Presentation/legacy convenience only; medical output must use the strict nullable API. */
    fun selectedPackage(context: Context): String = selected(context).packageName

    fun supported(): List<Source> = supportedSources.toList()

    internal fun sourceForSavedId(sourceId: String?): Source? =
        supportedSources.firstOrNull { it.id == sourceId }

    fun isSupportedId(sourceId: String): Boolean = supportedSources.any { it.id == sourceId }

    fun isSupportedPackage(packageName: String): Boolean =
        supportedSources.any { it.packageName == packageName }

    fun verificationForId(sourceId: String): Verification? =
        sourceForSavedId(sourceId)?.verification

    fun packageForId(sourceId: String): String? =
        supportedSources.firstOrNull { it.id == sourceId }?.packageName

    fun displayNameForPackage(packageName: String): String =
        supportedSources.firstOrNull { it.packageName == packageName }?.name ?: packageName

    fun idForPackage(packageName: String): String =
        supportedSources.firstOrNull { it.packageName == packageName }?.id ?: packageName

    /**
     * Migrates a missing state row with a nullable-expected CAS. A delayed legacy reader can never
     * overwrite a source saved by the other Android process between its read and write.
     */
    private fun authoritativeSelection(context: Context): AuthoritativeSelection {
        repeat(MAX_MIGRATION_ATTEMPTS) {
            when (val read = BridgeStateStore.readStringResult(context, STATE_SELECTED_SOURCE)) {
                is BridgeStateStore.ReadResult.Value -> {
                    val source = sourceForSavedId(read.value)
                    if (source != null) return AuthoritativeSelection.Ready(Selection(source, read.updatedAt))
                    recordSelectionUnavailable(context, "INVALID_AUTHORITATIVE_SOURCE")
                    return AuthoritativeSelection.Unavailable
                }
                BridgeStateStore.ReadResult.Missing -> {
                    // Reading a fresh install must not choose a CGM or persist a placeholder.
                    val legacy = legacySelected(context) ?: return AuthoritativeSelection.Unselected
                    when (BridgeStateStore.compareAndSetString(
                            context = context,
                            key = STATE_SELECTED_SOURCE,
                            expectedValue = null,
                            updatedValue = legacy.id
                        )
                    ) {
                        BridgeStateStore.CompareAndSetResult.UPDATED ->
                            Unit // Re-read the committed row, including its timestamp.
                        BridgeStateStore.CompareAndSetResult.MISMATCH -> Unit
                        BridgeStateStore.CompareAndSetResult.FAILED -> {
                            recordSelectionUnavailable(context, "MIGRATION_COMMIT_FAILED")
                            return AuthoritativeSelection.Unavailable
                        }
                    }
                }
                BridgeStateStore.ReadResult.Failure -> {
                    recordSelectionUnavailable(context, "STATE_READ_FAILED")
                    return AuthoritativeSelection.Unavailable
                }
            }
        }
        recordSelectionUnavailable(context, "MIGRATION_RACE_RETRY_EXHAUSTED")
        return AuthoritativeSelection.Unavailable
    }

    private fun legacySelected(context: Context): Source? {
        val legacyId = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SELECTED_SOURCE, null)
        }.getOrNull()
        return sourceForSavedId(legacyId)
    }

    private fun recordSelectionUnavailable(context: Context, reason: String) {
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "consistency",
            throttleKey = "glucose_source_authority_${reason.lowercase()}",
            stage = "read_glucose_source",
            outcome = reason,
            summary = "血糖来源跨进程状态暂不可用，闭环输出必须停止使用缓存来源",
            details = mapOf(
                "strictOutputAllowed" to false,
                "legacyFallbackForPresentationOnly" to true,
                "sourceValueIncluded" to false
            ),
            minIntervalMillis = 30 * 60_000L
        )
    }
}
