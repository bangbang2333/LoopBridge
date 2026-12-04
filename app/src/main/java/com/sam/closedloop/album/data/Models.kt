package com.sam.closedloop.album.data

import org.json.JSONArray
import org.json.JSONObject

enum class ReportKind(val code: String, val displayName: String) {
    LAB_REPORT("lab_report", "检验报告"),
    PHYSICAL_EXAM("physical_exam", "体检报告"),
    MEDICAL_REPORT("medical_report", "检查报告"),
    NON_REPORT("non_report", "非报告图片"),
    UNCERTAIN("uncertain", "其他检查资料"),
    UNKNOWN("unknown", "检查资料");

    companion object {
        fun fromCode(value: String): ReportKind = entries.firstOrNull { it.code == value } ?: UNKNOWN
    }
}

enum class ReportAnalysisStatus(val code: String) {
    VERIFIED("verified"),
    NEEDS_CONFIRMATION("needs_confirmation"),
    NO_STRUCTURED_DATA("no_structured_data"),
    NOT_ANALYZED("not_analyzed");

    companion object {
        fun fromCode(value: String): ReportAnalysisStatus =
            entries.firstOrNull { it.code == value } ?: NOT_ANALYZED
    }
}

enum class ReportDateSource(val code: String) {
    OCR("ocr"),
    FILE_NAME("file_name"),
    FALLBACK_TODAY("fallback_today"),
    USER("user"),
    LEGACY("legacy");

    companion object {
        fun fromCode(value: String): ReportDateSource =
            entries.firstOrNull { it.code == value } ?: LEGACY
    }
}

enum class CategoryAssignmentSource(val code: String) {
    AUTO_HIGH("auto_high"),
    AUTO_LOW("auto_low"),
    MANUAL("manual"),
    MIGRATED("migrated");

    companion object {
        fun fromCode(value: String): CategoryAssignmentSource =
            entries.firstOrNull { it.code == value } ?: MIGRATED
    }
}

data class ReportRecord(
    val id: String,
    val imageFileName: String,
    val originalDisplayName: String,
    val examDate: String,
    val hospital: String = "",
    val addedAt: Long,
    val reportKind: ReportKind = ReportKind.UNKNOWN,
    val analysisStatus: ReportAnalysisStatus = ReportAnalysisStatus.NOT_ANALYZED,
    val analysisNote: String = "",
    val contentHash: String = "",
    val dateSource: ReportDateSource = ReportDateSource.LEGACY,
    val dateNeedsReview: Boolean = false,
    val personName: String = "",
    val personNeedsReview: Boolean = true,
)

data class ProjectCategory(
    val id: String,
    val name: String,
    val isPreset: Boolean,
    val groupName: String = "其他项目",
)

/**
 * A many-to-many link between an original report image and a category. This is the user-facing
 * organization model. The confidence and review flag describe only the category suggestion.
 */
data class ReportCategoryAssignment(
    val reportId: String,
    val categoryId: String,
    val source: CategoryAssignmentSource,
    val confidence: Int,
    val needsReview: Boolean,
    val createdAt: Long,
)

/** Background-only OCR index. No UI may display these parsed fields. */
data class MeasurementRecord(
    val id: String,
    val reportId: String,
    val categoryId: String,
    val originalName: String,
    val result: String,
    val unit: String,
    val referenceText: String,
    val referenceLow: Double?,
    val referenceHigh: Double?,
    val createdAt: Long,
)

data class VaultState(
    val reports: List<ReportRecord> = emptyList(),
    val categories: List<ProjectCategory> = defaultCategories(),
    val measurements: List<MeasurementRecord> = emptyList(),
    val categoryAssignments: List<ReportCategoryAssignment> = emptyList(),
    val knownPeople: List<String> = emptyList(),
    val hasImportedReports: Boolean = false,
) {
    companion object {
        val presetNames = listOf(
            "糖化血红蛋白",
            "空腹血糖",
            "餐后血糖",
            "空腹 C 肽",
            "餐后 C 肽",
            "尿微量白蛋白",
            "尿白蛋白/肌酐比",
            "肌酐",
            "肾小球滤过率",
            "总胆固醇",
            "甘油三酯",
            "低密度脂蛋白",
            "高密度脂蛋白",
            "谷丙转氨酶",
            "谷草转氨酶",
        )

        fun defaultCategories(): List<ProjectCategory> = presetNames.mapIndexed { index, name ->
            ProjectCategory("preset-${index + 1}", name, true, ProjectTaxonomy.groupFor(name))
        }
    }
}

object VaultJson {
    const val FORMAT_VERSION = 3

    fun encode(state: VaultState): String = JSONObject().apply {
        put("formatVersion", FORMAT_VERSION)
        put("hasImportedReports", state.hasImportedReports)
        put("reports", JSONArray().apply {
            state.reports.forEach { report ->
                put(JSONObject().apply {
                    put("id", report.id)
                    put("imageFileName", report.imageFileName)
                    put("originalDisplayName", report.originalDisplayName)
                    put("examDate", report.examDate)
                    put("hospital", report.hospital)
                    put("addedAt", report.addedAt)
                    put("reportKind", report.reportKind.code)
                    put("analysisStatus", report.analysisStatus.code)
                    put("analysisNote", report.analysisNote)
                    put("contentHash", report.contentHash)
                    put("dateSource", report.dateSource.code)
                    put("dateNeedsReview", report.dateNeedsReview)
                    put("personName", report.personName)
                    put("personNeedsReview", report.personNeedsReview)
                })
            }
        })
        put("categories", JSONArray().apply {
            state.categories.forEach { category ->
                put(JSONObject().apply {
                    put("id", category.id)
                    put("name", category.name)
                    put("isPreset", category.isPreset)
                    put("groupName", category.groupName)
                })
            }
        })
        put("measurements", JSONArray().apply {
            state.measurements.forEach { measurement ->
                put(JSONObject().apply {
                    put("id", measurement.id)
                    put("reportId", measurement.reportId)
                    put("categoryId", measurement.categoryId)
                    put("originalName", measurement.originalName)
                    put("result", measurement.result)
                    put("unit", measurement.unit)
                    put("referenceText", measurement.referenceText)
                    putNullable("referenceLow", measurement.referenceLow)
                    putNullable("referenceHigh", measurement.referenceHigh)
                    put("createdAt", measurement.createdAt)
                })
            }
        })
        put("categoryAssignments", JSONArray().apply {
            state.categoryAssignments.forEach { assignment ->
                put(JSONObject().apply {
                    put("reportId", assignment.reportId)
                    put("categoryId", assignment.categoryId)
                    put("source", assignment.source.code)
                    put("confidence", assignment.confidence)
                    put("needsReview", assignment.needsReview)
                    put("createdAt", assignment.createdAt)
                })
            }
        })
        put("knownPeople", JSONArray().apply {
            state.knownPeople.forEach(::put)
        })
    }.toString(2)

    fun decode(raw: String): VaultState {
        val root = JSONObject(raw)
        val formatVersion = root.optInt("formatVersion", -1)
        require(formatVersion in 1..FORMAT_VERSION) { "不支持的备份格式" }
        val reports = root.getJSONArray("reports").objects().map { item ->
            val imageFileName = item.getString("imageFileName")
            require(BackupService.isSafeFileName(imageFileName)) { "备份包含无效原图文件名" }
            ReportRecord(
                id = item.getString("id"),
                imageFileName = imageFileName,
                originalDisplayName = item.optString("originalDisplayName"),
                examDate = item.getString("examDate"),
                hospital = item.optString("hospital"),
                addedAt = item.optLong("addedAt"),
                reportKind = ReportKind.fromCode(item.optString("reportKind")),
                analysisStatus = ReportAnalysisStatus.fromCode(item.optString("analysisStatus")),
                analysisNote = item.optString("analysisNote"),
                contentHash = item.optString("contentHash"),
                dateSource = ReportDateSource.fromCode(item.optString("dateSource")),
                dateNeedsReview = item.optBoolean("dateNeedsReview", false),
                personName = item.optString("personName"),
                personNeedsReview = item.optBoolean("personNeedsReview", true),
            )
        }
        val categories = root.optJSONArray("categories")?.objects()?.map { item ->
            ProjectCategory(
                id = item.getString("id"),
                name = item.getString("name"),
                isPreset = item.optBoolean("isPreset"),
                groupName = item.optString("groupName").ifBlank {
                    ProjectTaxonomy.groupFor(item.getString("name"))
                },
            )
        }.orEmpty().ifEmpty { VaultState.defaultCategories() }
        val measurements = root.optJSONArray("measurements")?.objects()?.map { item ->
            MeasurementRecord(
                id = item.getString("id"),
                reportId = item.getString("reportId"),
                categoryId = item.getString("categoryId"),
                originalName = item.optString("originalName"),
                result = item.optString("result"),
                unit = item.optString("unit"),
                referenceText = item.optString("referenceText"),
                referenceLow = item.nullableDouble("referenceLow"),
                referenceHigh = item.nullableDouble("referenceHigh"),
                createdAt = item.optLong("createdAt"),
            )
        }.orEmpty()
        val explicitAssignments = root.optJSONArray("categoryAssignments")?.objects()?.map { item ->
            ReportCategoryAssignment(
                reportId = item.getString("reportId"),
                categoryId = item.getString("categoryId"),
                source = CategoryAssignmentSource.fromCode(item.optString("source")),
                confidence = item.optInt("confidence", 0).coerceIn(0, 100),
                needsReview = item.optBoolean("needsReview", false),
                createdAt = item.optLong("createdAt"),
            )
        }.orEmpty()
        val assignedKeys = explicitAssignments.mapTo(mutableSetOf()) { it.reportId to it.categoryId }
        val migratedAssignments = measurements.asSequence()
            .filter { (it.reportId to it.categoryId) !in assignedKeys }
            .distinctBy { it.reportId to it.categoryId }
            .map { measurement ->
                ReportCategoryAssignment(
                    reportId = measurement.reportId,
                    categoryId = measurement.categoryId,
                    source = CategoryAssignmentSource.MIGRATED,
                    confidence = 100,
                    needsReview = false,
                    createdAt = measurement.createdAt,
                )
            }.toList()
        return VaultState(
            reports = reports,
            hasImportedReports = root.optBoolean("hasImportedReports", false),
            categories = categories,
            measurements = measurements,
            categoryAssignments = explicitAssignments + migratedAssignments,
            knownPeople = root.optJSONArray("knownPeople")?.let { names ->
                buildList {
                    for (index in 0 until names.length()) {
                        names.optString(index).takeIf(String::isNotBlank)?.let(::add)
                    }
                }
            }.orEmpty(),
        )
    }

    private fun JSONObject.putNullable(key: String, value: Double?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.nullableDouble(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key).takeUnless { it.isNaN() }

    private fun JSONArray.objects(): List<JSONObject> =
        (0 until length()).map { index -> getJSONObject(index) }
}
