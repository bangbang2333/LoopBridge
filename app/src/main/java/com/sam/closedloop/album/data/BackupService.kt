package com.sam.closedloop.album.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupMetadata(
    val isComplete: Boolean,
    val totalReports: Int,
    val reportsIncluded: Int,
)

data class BackupPayload(
    val state: VaultState,
    val stagingDirectory: File,
    val imagesDirectory: File,
    val metadata: BackupMetadata,
)

data class BackupInspection(
    val totalReports: Int,
    val availableReports: Int,
    val missingReports: List<ReportRecord>,
) {
    val isComplete: Boolean get() = missingReports.isEmpty()
}

data class BackupExportResult(
    val reportsExported: Int,
    val reportsSkipped: Int,
    val isComplete: Boolean,
)

class IncompleteBackupException(val inspection: BackupInspection) : IllegalStateException(
    "有 ${inspection.missingReports.size} 份应用内原图缺失，无法生成完整备份",
)

object BackupService {
    private const val MANIFEST = "manifest.json"
    private const val BACKUP_INFO = "backup-info.json"
    private const val MAX_ENTRIES = 10_000
    private const val MAX_UNCOMPRESSED_BYTES = 1_000_000_000L

    fun inspect(state: VaultState, reportsDirectory: File): BackupInspection {
        val missing = state.reports.filterNot { report ->
            File(reportsDirectory, report.imageFileName).isFile
        }
        return BackupInspection(
            totalReports = state.reports.size,
            availableReports = state.reports.size - missing.size,
            missingReports = missing,
        )
    }

    fun export(
        context: Context,
        uri: Uri,
        state: VaultState,
        reportsDirectory: File,
        allowPartial: Boolean = false,
    ): BackupExportResult {
        val plan = prepareExport(state, reportsDirectory, allowPartial)
        context.contentResolver.openOutputStream(uri, "w").use { rawOutput ->
            requireNotNull(rawOutput) { "无法创建备份文件" }
            writeArchive(rawOutput, plan.state, reportsDirectory, plan.metadata)
        }
        return plan.result
    }

    internal fun export(
        output: OutputStream,
        state: VaultState,
        reportsDirectory: File,
        allowPartial: Boolean = false,
    ): BackupExportResult {
        val plan = prepareExport(state, reportsDirectory, allowPartial)
        writeArchive(output, plan.state, reportsDirectory, plan.metadata)
        return plan.result
    }

    private fun prepareExport(
        state: VaultState,
        reportsDirectory: File,
        allowPartial: Boolean,
    ): ExportPlan {
        val inspection = inspect(state, reportsDirectory)
        if (!inspection.isComplete && !allowPartial) throw IncompleteBackupException(inspection)
        val includedIds = state.reports.asSequence()
            .filter { File(reportsDirectory, it.imageFileName).isFile }
            .mapTo(linkedSetOf(), ReportRecord::id)
        val exportState = if (inspection.isComplete) state else state.copy(
            reports = state.reports.filter { it.id in includedIds },
            measurements = state.measurements.filter { it.reportId in includedIds },
            categoryAssignments = state.categoryAssignments.filter { it.reportId in includedIds },
        )
        val metadata = BackupMetadata(
            isComplete = inspection.isComplete,
            totalReports = inspection.totalReports,
            reportsIncluded = exportState.reports.size,
        )
        return ExportPlan(
            state = exportState,
            metadata = metadata,
            result = BackupExportResult(
                reportsExported = exportState.reports.size,
                reportsSkipped = inspection.missingReports.size,
                isComplete = inspection.isComplete,
            ),
        )
    }

    private fun writeArchive(
        output: OutputStream,
        state: VaultState,
        reportsDirectory: File,
        metadata: BackupMetadata,
    ) {
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(VaultJson.encode(state).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BACKUP_INFO))
            zip.write(encodeMetadata(metadata).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            state.reports.forEach { report ->
                val image = File(reportsDirectory, report.imageFileName)
                require(image.isFile) { "备份过程中原图已不可用：${report.originalDisplayName}" }
                zip.putNextEntry(ZipEntry("images/${report.imageFileName}"))
                image.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun read(context: Context, uri: Uri): BackupPayload {
        val staging = File(context.cacheDir, "backup-${UUID.randomUUID()}")
        try {
            context.contentResolver.openInputStream(uri).use { rawInput ->
                requireNotNull(rawInput) { "无法读取备份文件" }
                return read(rawInput, staging)
            }
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    internal fun read(input: InputStream, staging: File): BackupPayload {
        val images = File(staging, "images")
        check(images.mkdirs()) { "无法准备导入目录" }
        var totalBytes = 0L
        var entries = 0
        val entryNames = mutableSetOf<String>()
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries += 1
                    require(entries <= MAX_ENTRIES) { "备份文件条目过多" }
                    require(isSafeEntry(entry.name)) { "备份包含不安全路径" }
                    require(entryNames.add(entry.name)) { "备份包含重复文件" }
                    if (entry.isDirectory) continue
                    val destination = File(staging, entry.name)
                    destination.parentFile?.mkdirs()
                    destination.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            totalBytes += count
                            require(totalBytes <= MAX_UNCOMPRESSED_BYTES) { "备份文件过大" }
                            output.write(buffer, 0, count)
                        }
                    }
                    zip.closeEntry()
                }
            }
            val manifest = File(staging, MANIFEST)
            require(manifest.isFile) { "这不是有效的检查单备份" }
            val state = VaultJson.decode(manifest.readText(Charsets.UTF_8))
            val metadataFile = File(staging, BACKUP_INFO)
            val metadata = if (metadataFile.isFile) {
                decodeMetadata(metadataFile.readText(Charsets.UTF_8))
            } else {
                BackupMetadata(isComplete = true, totalReports = state.reports.size, reportsIncluded = state.reports.size)
            }
            require(metadata.reportsIncluded == state.reports.size) { "备份清单与报告数量不一致" }
            require(metadata.totalReports >= metadata.reportsIncluded) { "备份报告数量无效" }
            return BackupPayload(state, staging, images, metadata)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    fun matchesContentHash(file: File, expectedHash: String): Boolean {
        if (expectedHash.isBlank()) return true
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            DigestInputStream(input, digest).use { digestInput ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (digestInput.read(buffer) >= 0) Unit
            }
        }
        val actual = digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return actual.equals(expectedHash, ignoreCase = true)
    }

    fun isSafeEntry(name: String): Boolean {
        if (name.isBlank() || name.startsWith('/') || name.startsWith('\\')) return false
        val parts = name.replace('\\', '/').split('/')
        return parts.none { it == ".." || it.isBlank() }
    }

    fun isSafeFileName(name: String): Boolean =
        name.isNotBlank() &&
            name !in setOf(".", "..") &&
            '/' !in name &&
            '\\' !in name &&
            name.matches(Regex("[A-Za-z0-9._-]+"))

    private fun encodeMetadata(metadata: BackupMetadata): String = JSONObject().apply {
        put("formatVersion", 1)
        put("complete", metadata.isComplete)
        put("totalReports", metadata.totalReports)
        put("reportsIncluded", metadata.reportsIncluded)
    }.toString(2)

    private fun decodeMetadata(raw: String): BackupMetadata {
        val root = JSONObject(raw)
        require(root.optInt("formatVersion", -1) == 1) { "不支持的备份说明格式" }
        return BackupMetadata(
            isComplete = root.getBoolean("complete"),
            totalReports = root.getInt("totalReports"),
            reportsIncluded = root.getInt("reportsIncluded"),
        )
    }

    private data class ExportPlan(
        val state: VaultState,
        val metadata: BackupMetadata,
        val result: BackupExportResult,
    )
}
