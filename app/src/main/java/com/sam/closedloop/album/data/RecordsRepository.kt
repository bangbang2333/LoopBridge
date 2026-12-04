package com.sam.closedloop.album.data

import android.content.Context
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.sam.closedloop.album.ocr.OcrLineParser
import com.sam.closedloop.album.ocr.OcrCandidate
import com.sam.closedloop.album.ocr.OcrCandidateCache
import com.sam.closedloop.album.ocr.PatientNameExtractor
import com.sam.closedloop.album.ocr.PatientNamePrior
import com.sam.closedloop.album.ocr.ParsedLine
import com.sam.closedloop.album.ocr.ReportAnalyzer
import com.sam.closedloop.album.ocr.ReportCategoryPlanner
import com.sam.closedloop.album.ocr.RowCheckStatus
import com.sam.closedloop.album.util.DateSuggestion
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID

data class PendingImage(
    val uri: Uri,
    val displayName: String,
    val suggestedDate: String,
    val dateSource: ReportDateSource,
)

data class GalleryImage(
    val uri: Uri,
    val displayName: String,
    val capturedAt: Long,
)

data class GalleryAlbum(
    val bucketId: Long,
    val name: String,
    val coverUri: Uri,
    val imageCount: Int,
    val latestAt: Long,
)

data class ReportImportAnalysis(
    val kind: ReportKind,
    val status: ReportAnalysisStatus,
    val note: String,
    val backgroundRows: List<ParsedLine>,
    val categories: List<ImportCategorySuggestion>,
    val personName: String = "",
    val personNeedsReview: Boolean = true,
)

data class ImportCategorySuggestion(
    val name: String,
    val groupName: String,
    val confidence: Int,
    val needsReview: Boolean,
    val source: CategoryAssignmentSource,
)

data class BatchImportResult(
    val reportsAdded: Int,
    val categoryAssignmentsAdded: Int,
    val duplicatesSkipped: Int,
)

data class ClearAllResult(
    val reportsDeleted: Int,
    val categoryAssignmentsDeleted: Int,
)

data class PersonRefreshResult(
    val reportsChecked: Int,
    val reportsRecognized: Int,
    val reportsStillPending: Int,
)

data class DataLoadIssue(
    val reason: String,
    val preservedFileName: String?,
)

internal data class VaultLoadResult(
    val state: VaultState,
    val issue: DataLoadIssue?,
)

class RecordsRepository(private val context: Context) {
    private val dataFile = File(AlbumStorage.directory(context), "vault.json")
    val reportsDirectory = File(AlbumStorage.directory(context), "reports").apply { mkdirs() }
    private val writeMutex = Mutex()
    private val categorySeparatorRegex = Regex("[\\s._·:：()（）|丨¦-]")
    private val initialLoad = VaultDataLoader.load(dataFile)
    private val _state = MutableStateFlow(initialLoad.state)
    val state: StateFlow<VaultState> = _state.asStateFlow()
    private val _dataLoadIssue = MutableStateFlow(initialLoad.issue)
    val dataLoadIssue: StateFlow<DataLoadIssue?> = _dataLoadIssue.asStateFlow()
    private val _displayState = MutableStateFlow(AlbumExamples.presentation(
        AlbumExamples.withoutLegacyExamples(initialLoad.state), loadFailed = initialLoad.issue != null))
    val displayState: StateFlow<VaultState> = _displayState.asStateFlow()

    init {
        if (initialLoad.issue == null && (initialLoad.state.reports.any(AlbumExamples::isLegacyExample) ||
                (initialLoad.state.reports.isNotEmpty() && !initialLoad.state.hasImportedReports))) {
            runCatching { updateAndSave(initialLoad.state) }.onFailure {
                _dataLoadIssue.value = DataLoadIssue("示例资料迁移未完成，原资料已保留", null)
                _displayState.value = _state.value
            }
        }
    }

    fun reportFile(report: ReportRecord): File {
        if (!AlbumExamples.isPreview(report)) return File(reportsDirectory, report.imageFileName)
        return synchronized(this) {
            val file = File(context.cacheDir, "album_examples/${report.imageFileName}")
            if (!file.isFile) {
                file.parentFile?.mkdirs()
                context.assets.open("album-examples/${report.imageFileName}").use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            }
            file
        }
    }

    fun reportOcrFile(report: ReportRecord): File = File(reportsDirectory, "${report.id}.ocr.json")

    fun prepareImages(uris: List<Uri>): List<PendingImage> = uris.distinct().map { uri ->
        val name = queryDisplayName(uri) ?: "检查报告"
        val suggestion = DateSuggestion.suggestFromFileName(name)
        PendingImage(uri, name, suggestion.isoDate, suggestion.source)
    }

    suspend fun loadGalleryAlbums(): List<GalleryAlbum> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
        )
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media.DATE_TAKEN} DESC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val bucketIdIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val bucketNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val takenIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val addedIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val albums = linkedMapOf<Long, GalleryAlbum>()
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                val bucketId = cursor.getLong(bucketIdIndex)
                val capturedAt = cursor.getLong(takenIndex).takeIf { it > 0L }
                    ?: cursor.getLong(addedIndex).times(1_000L)
                val existing = albums[bucketId]
                if (existing == null) {
                    albums[bucketId] = GalleryAlbum(
                        bucketId = bucketId,
                        name = cursor.getString(bucketNameIndex)?.takeIf { it.isNotBlank() } ?: "未命名相册",
                        coverUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                        imageCount = 1,
                        latestAt = capturedAt,
                    )
                } else {
                    albums[bucketId] = existing.copy(imageCount = existing.imageCount + 1)
                }
            }
            albums.values.toList()
        }.orEmpty()
    }

    suspend fun loadGalleryImages(bucketId: Long): List<GalleryImage> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
        )
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Images.Media.BUCKET_ID} = ?",
            arrayOf(bucketId.toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media.DATE_TAKEN} DESC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val takenIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val addedIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val capturedAt = cursor.getLong(takenIndex).takeIf { it > 0L }
                        ?: cursor.getLong(addedIndex).times(1_000L)
                    add(
                        GalleryImage(
                            uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                            displayName = cursor.getString(nameIndex) ?: "检查报告",
                            capturedAt = capturedAt,
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    suspend fun importImages(
        items: List<PendingImage>,
        dates: Map<Uri, String>,
        dateSources: Map<Uri, ReportDateSource>,
        hospitals: Map<Uri, String> = emptyMap(),
        ocrCandidateFiles: Map<Uri, File> = emptyMap(),
        analyses: Map<Uri, ReportImportAnalysis> = emptyMap(),
    ) =
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val imported = mutableListOf<Pair<ReportRecord, Uri>>()
                val createdImages = mutableListOf<File>()
                var duplicatesSkipped = 0
                try {
                    val reportsWithHashes = _state.value.reports.map { report ->
                        if (report.contentHash.isNotBlank()) report
                        else reportFile(report).takeIf(File::isFile)?.let { file ->
                            report.copy(contentHash = sha256(file))
                        } ?: report
                    }
                    val knownHashes = reportsWithHashes.mapNotNullTo(mutableSetOf()) { report ->
                        report.contentHash.takeIf(String::isNotBlank)
                    }
                    items.forEach { item ->
                        val id = UUID.randomUUID().toString()
                        val extension = extensionFor(item.uri, item.displayName)
                        val fileName = "$id.$extension"
                        val destination = File(reportsDirectory, fileName)
                        val digest = MessageDigest.getInstance("SHA-256")
                        context.contentResolver.openInputStream(item.uri).use { source ->
                            val input = requireNotNull(source) { "无法读取 ${item.displayName}" }
                            createdImages += destination
                            DigestInputStream(input, digest).use { digestInput ->
                                destination.outputStream().use { output -> digestInput.copyTo(output) }
                            }
                        }
                        val contentHash = digest.digest().toHex()
                        if (!knownHashes.add(contentHash)) {
                            destination.delete()
                            createdImages.remove(destination)
                            duplicatesSkipped++
                            return@forEach
                        }
                        val analysis = analyses[item.uri]
                        val dateSource = dateSources[item.uri] ?: item.dateSource
                        imported += ReportRecord(
                            id = id,
                            imageFileName = fileName,
                            originalDisplayName = item.displayName,
                            examDate = dates[item.uri] ?: item.suggestedDate,
                            hospital = hospitals[item.uri].orEmpty().trim(),
                            addedAt = System.currentTimeMillis(),
                            reportKind = analysis?.kind ?: ReportKind.UNKNOWN,
                            analysisStatus = analysis?.status ?: ReportAnalysisStatus.NOT_ANALYZED,
                            analysisNote = analysis?.note.orEmpty(),
                            contentHash = contentHash,
                            dateSource = dateSource,
                            dateNeedsReview = dateSource !in setOf(ReportDateSource.OCR, ReportDateSource.USER),
                            personName = PersonOrganization.normalizeName(analysis?.personName.orEmpty()),
                            personNeedsReview = analysis?.personNeedsReview ?: true,
                        ) to item.uri
                        ocrCandidateFiles[item.uri]?.takeIf(File::isFile)?.let { source ->
                            val destinationCache = File(reportsDirectory, "$id.ocr.json")
                            source.copyTo(destinationCache, overwrite = true)
                            createdImages += destinationCache
                        }
                    }
                    val reportsBeforeBackfill = reportsWithHashes + imported.map { it.first }
                    val ownerName = com.sam.closedloop.data.UserPreferencesStore.profile(context).name
                    val reports = reportsBeforeBackfill.map { it.copy(personName = ownerName, personNeedsReview = false) }
                    var next = _state.value.copy(
                        reports = reports,
                        knownPeople = PatientNamePrior.persistedNames(
                            reports,
                            _state.value.knownPeople,
                        ),
                    )
                    var assignmentCount = 0
                    imported.forEach { (report, sourceUri) ->
                        val appended = appendImportAnalysis(next, report.id, analyses[sourceUri])
                        next = appended.state
                        assignmentCount += appended.assignmentsAdded
                    }
                    updateAndSave(next)
                    BatchImportResult(imported.size, assignmentCount, duplicatesSkipped)
                } catch (error: Throwable) {
                    createdImages.forEach(File::delete)
                    imported.forEach { (report, _) -> reportOcrFile(report).delete() }
                    throw error
                }
            }
        }

    suspend fun updateReport(id: String, examDate: String, hospital: String, personName: String) = mutate { current ->
        val normalizedPerson = PersonOrganization.normalizeName(personName)
        current.copy(
            reports = current.reports.map { report ->
                if (report.id == id) report.copy(
                    examDate = examDate,
                    hospital = hospital.trim(),
                    dateSource = ReportDateSource.USER,
                    dateNeedsReview = false,
                    personName = normalizedPerson,
                    personNeedsReview = normalizedPerson.isBlank(),
                ) else report
            },
            knownPeople = addKnownPerson(current.knownPeople, normalizedPerson),
        )
    }

    suspend fun setReportPerson(reportId: String, personName: String) = mutate { current ->
        val normalized = PersonOrganization.normalizeName(personName)
        require(current.reports.any { it.id == reportId }) { "原始报告不存在" }
        current.copy(
            reports = current.reports.map { report ->
                if (report.id == reportId) report.copy(
                    personName = normalized,
                    personNeedsReview = normalized.isBlank(),
                ) else report
            },
            knownPeople = addKnownPerson(current.knownPeople, normalized),
        )
    }

    suspend fun renamePerson(from: String, to: String) {
        mergePersons(setOf(from), to)
    }

    suspend fun mergePersons(names: Set<String>, into: String) = mutate { current ->
        val sourceKeys = names.mapTo(linkedSetOf(), PersonOrganization::normalizeName)
        val target = PersonOrganization.normalizeName(into)
        require(target.isNotBlank()) { "归属人姓名不能为空" }
        require(sourceKeys.isNotEmpty()) { "请选择要合并的归属人" }
        current.copy(
            reports = current.reports.map { report ->
                if (PersonOrganization.keyFor(report) in sourceKeys) report.copy(
                    personName = target,
                    personNeedsReview = false,
                ) else report
            },
            knownPeople = (current.knownPeople
                .filterNot { PersonOrganization.normalizeName(it) in sourceKeys } + target)
                .distinct(),
        )
    }

    suspend fun reidentifyPendingPeople(): PersonRefreshResult = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val current = _state.value
            val establishedNames = PatientNamePrior.established(current.reports, current.knownPeople)
            var checked = 0
            var recognized = 0
            val reports = current.reports.map { report ->
                if (!report.personNeedsReview && report.personName.isNotBlank()) return@map report
                checked++
                val candidates = OcrCandidateCache.read(reportOcrFile(report))
                val result = PatientNameExtractor.extract(candidates)
                    .takeIf { it.name.isNotBlank() }
                    ?: PatientNamePrior.match(candidates, establishedNames)
                if (result == null) {
                    report.copy(personName = "", personNeedsReview = true)
                } else {
                    recognized++
                    report.copy(personName = result.name, personNeedsReview = result.needsReview)
                }
            }
            updateAndSave(current.copy(
                reports = reports,
                knownPeople = PatientNamePrior.persistedNames(reports, current.knownPeople),
            ))
            PersonRefreshResult(
                reportsChecked = checked,
                reportsRecognized = recognized,
                reportsStillPending = reports.count { it.personName.isBlank() || it.personNeedsReview },
            )
        }
    }

    /** Rebuilds only machine-generated categories. Manual corrections always win and are kept. */
    suspend fun refreshAutoCategories(): Int = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val current = _state.value
            val manualAssignments = current.categoryAssignments.filter {
                it.source == CategoryAssignmentSource.MANUAL
            }
            val manuallyOrganizedReports = manualAssignments.mapTo(hashSetOf()) { it.reportId }
            var next = current.copy(categoryAssignments = manualAssignments)
            var refreshed = 0
            current.reports.forEach { report ->
                if (report.id in manuallyOrganizedReports) return@forEach
                val candidates = OcrCandidateCache.read(reportOcrFile(report))
                if (candidates.isEmpty()) return@forEach
                val analysis = ReportAnalyzer.analyze(candidates)
                val suggestions = ReportCategoryPlanner.suggestions(analysis, candidates)
                val selectedGroups = ProjectTaxonomy.mutuallyExclusiveGroups(
                    suggestions.map(ImportCategorySuggestion::groupName),
                )
                val rows = analysis.rows
                    .filter { row ->
                        row.status != RowCheckStatus.REJECTED && ProjectTaxonomy.canonicalGroup(row.groupName) in selectedGroups
                    }
                    .map { it.parsed }
                next = appendImportAnalysis(
                    next,
                    report.id,
                    ReportImportAnalysis(
                        kind = analysis.kind,
                        status = analysis.status,
                        note = analysis.summaryNote(),
                        backgroundRows = rows,
                        categories = suggestions,
                    ),
                ).state
                refreshed++
            }
            updateAndSave(next)
            refreshed
        }
    }

    suspend fun deleteReport(id: String) = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val report = _state.value.reports.firstOrNull { it.id == id } ?: return@withContext
            val next = _state.value.copy(
                reports = _state.value.reports.filterNot { it.id == id },
                measurements = _state.value.measurements.filterNot { it.reportId == id },
                categoryAssignments = _state.value.categoryAssignments.filterNot { it.reportId == id },
            )
            updateAndSave(next)
            reportFile(report).delete()
            reportOcrFile(report).delete()
        }
    }

    suspend fun clearAllData(): ClearAllResult = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val current = _state.value
            val result = ClearAllResult(
                reportsDeleted = current.reports.size,
                categoryAssignmentsDeleted = current.categoryAssignments.size,
            )
            updateAndSave(VaultState())
            val undeleted = reportsDirectory.listFiles().orEmpty().filterNot { it.deleteRecursively() }
            check(undeleted.isEmpty()) { "记录已清空，但有 ${undeleted.size} 个原图文件删除失败" }
            result
        }
    }

    suspend fun loadOcrCandidates(report: ReportRecord): List<OcrCandidate> = withContext(Dispatchers.IO) {
        OcrCandidateCache.read(reportOcrFile(report))
    }

    suspend fun saveOcrCandidates(report: ReportRecord, candidates: List<OcrCandidate>) = withContext(Dispatchers.IO) {
        OcrCandidateCache.write(reportOcrFile(report), candidates)
    }

    suspend fun createCategory(name: String): String {
        val normalized = name.trim()
        require(normalized.isNotEmpty()) { "项目类别不能为空" }
        _state.value.categories.firstOrNull { it.name.equals(normalized, true) }?.let { return it.id }
        val id = UUID.randomUUID().toString()
        mutate { current ->
            current.copy(categories = current.categories + ProjectCategory(
                id,
                normalized,
                false,
                ProjectTaxonomy.groupFor(normalized),
            ))
        }
        return id
    }

    suspend fun setReportCategoryNames(reportId: String, categoryNames: Set<String>) = mutate { current ->
        require(_state.value.reports.any { it.id == reportId }) { "原始报告不存在" }
        val categories = current.categories.toMutableList()
        val selected = categoryNames.mapNotNull { rawName ->
            val name = rawName.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            categories.firstOrNull { normalizeCategoryName(it.name) == normalizeCategoryName(name) }
                ?: ProjectTaxonomy.suggest(name).let { suggestion ->
                    ProjectCategory(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        isPreset = false,
                        groupName = suggestion.groupName,
                    ).also(categories::add)
                }
        }.distinctBy { it.id }
        val now = System.currentTimeMillis()
        current.copy(
            categories = categories,
            categoryAssignments = current.categoryAssignments.filterNot { it.reportId == reportId } +
                selected.map { category ->
                    ReportCategoryAssignment(
                        reportId = reportId,
                        categoryId = category.id,
                        source = CategoryAssignmentSource.MANUAL,
                        confidence = 100,
                        needsReview = false,
                        createdAt = now,
                    )
                },
        )
    }

    suspend fun setReportGroupNames(reportId: String, groupNames: Set<String>) = mutate { current ->
        require(current.reports.any { it.id == reportId }) { "原始报告不存在" }
        val selectedGroups = ProjectTaxonomy.mutuallyExclusiveGroups(groupNames.mapNotNull { rawName ->
            rawName.trim().takeIf(String::isNotEmpty)?.let(ProjectTaxonomy::canonicalGroup)
        })
        val categories = current.categories.toMutableList()
        val categoriesById = categories.associateBy(ProjectCategory::id)
        val now = System.currentTimeMillis()
        val keptAssignments = current.categoryAssignments.filter { assignment ->
            if (assignment.reportId != reportId) return@filter false
            val category = categoriesById[assignment.categoryId] ?: return@filter false
            val group = ProjectTaxonomy.canonicalGroup(
                category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
            )
            group in selectedGroups
        }.map { assignment ->
            assignment.copy(
                source = CategoryAssignmentSource.MANUAL,
                confidence = 100,
                needsReview = false,
            )
        }
        val representedGroups = keptAssignments.mapNotNullTo(linkedSetOf()) { assignment ->
            categoriesById[assignment.categoryId]?.let { category ->
                ProjectTaxonomy.canonicalGroup(
                    category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
                )
            }
        }
        val addedAssignments = (selectedGroups - representedGroups).map { group ->
            val category = categories.firstOrNull { existing ->
                normalizeCategoryName(existing.name) == normalizeCategoryName(group) &&
                    ProjectTaxonomy.canonicalGroup(
                        existing.groupName.ifBlank { ProjectTaxonomy.groupFor(existing.name) },
                    ) == group
            } ?: ProjectCategory(
                id = UUID.randomUUID().toString(),
                name = group,
                isPreset = false,
                groupName = group,
            ).also(categories::add)
            ReportCategoryAssignment(
                reportId = reportId,
                categoryId = category.id,
                source = CategoryAssignmentSource.MANUAL,
                confidence = 100,
                needsReview = false,
                createdAt = now,
            )
        }
        current.copy(
            categories = categories,
            categoryAssignments = current.categoryAssignments.filterNot { it.reportId == reportId } +
                keptAssignments + addedAssignments,
        )
    }

    suspend fun confirmReportCategory(reportId: String, categoryId: String) = mutate { current ->
        current.copy(categoryAssignments = current.categoryAssignments.map { assignment ->
            if (assignment.reportId == reportId && assignment.categoryId == categoryId) {
                assignment.copy(
                    source = CategoryAssignmentSource.MANUAL,
                    confidence = 100,
                    needsReview = false,
                )
            } else assignment
        })
    }

    private fun appendBackgroundMeasurement(
        current: VaultState,
        reportId: String,
        categoryId: String,
        row: ParsedLine,
    ): VaultState {
        if (row.originalName.isBlank() || row.result.isBlank()) return current
        val duplicate = current.measurements.any { measurement ->
            measurement.reportId == reportId &&
                normalizeCategoryName(measurement.originalName) == normalizeCategoryName(row.originalName) &&
                measurement.result.trim() == row.result.trim() &&
                measurement.unit.trim().equals(row.unit.trim(), ignoreCase = true) &&
                measurement.referenceText.trim() == row.referenceText.trim()
        }
        if (duplicate) return current
        val (low, high) = OcrLineParser.parseReference(row.referenceText)
        return current.copy(
            measurements = current.measurements + MeasurementRecord(
                id = UUID.randomUUID().toString(),
                reportId = reportId,
                categoryId = categoryId,
                originalName = row.originalName.trim(),
                result = row.result.trim(),
                unit = row.unit.trim(),
                referenceText = row.referenceText.trim(),
                referenceLow = low,
                referenceHigh = high,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun inspectBackup(): BackupInspection = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            BackupService.inspect(_state.value, reportsDirectory)
        }
    }

    suspend fun exportTo(uri: Uri, allowPartial: Boolean = false): BackupExportResult = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            BackupService.export(context, uri, _state.value, reportsDirectory, allowPartial)
        }
    }

    suspend fun importFrom(uri: Uri): BackupImportResult = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val payload = BackupService.read(context, uri)
            val copiedFiles = mutableListOf<File>()
            try {
                val current = _state.value
                val existingReportIds = current.reports.mapTo(mutableSetOf()) { it.id }
                val existingCategoryIds = current.categories.mapTo(mutableSetOf()) { it.id }
                val existingMeasurementIds = current.measurements.mapTo(mutableSetOf()) { it.id }
                val existingAssignmentKeys = current.categoryAssignments.mapTo(mutableSetOf()) {
                    it.reportId to it.categoryId
                }
                val newReports = payload.state.reports.filterNot { it.id in existingReportIds }
                val newCategories = payload.state.categories.filterNot { it.id in existingCategoryIds }
                val validReportIds = existingReportIds + newReports.map { it.id }
                val validCategoryIds = existingCategoryIds + newCategories.map { it.id }
                val newMeasurements = payload.state.measurements.filter { measurement ->
                    measurement.id !in existingMeasurementIds &&
                        measurement.reportId in validReportIds &&
                        measurement.categoryId in validCategoryIds
                }
                val newAssignments = payload.state.categoryAssignments.filter { assignment ->
                    (assignment.reportId to assignment.categoryId) !in existingAssignmentKeys &&
                        assignment.reportId in validReportIds &&
                        assignment.categoryId in validCategoryIds
                }
                newReports.forEach { report ->
                    val source = File(payload.imagesDirectory, report.imageFileName)
                    require(source.isFile) { "备份中缺少原图：${report.originalDisplayName}" }
                    require(BackupService.matchesContentHash(source, report.contentHash)) {
                        "备份原图校验失败：${report.originalDisplayName}"
                    }
                    val destination = reportFile(report)
                    source.copyTo(destination, overwrite = false)
                    copiedFiles += destination
                }
                updateAndSave(VaultState(
                    reports = current.reports + newReports,
                    categories = current.categories + newCategories,
                    measurements = current.measurements + newMeasurements,
                    categoryAssignments = current.categoryAssignments + newAssignments,
                ))
                BackupImportResult(
                    reportsAdded = newReports.size,
                    categoryAssignmentsAdded = newAssignments.size,
                    wasPartialBackup = !payload.metadata.isComplete,
                )
            } catch (error: Throwable) {
                copiedFiles.forEach(File::delete)
                throw error
            } finally {
                payload.stagingDirectory.deleteRecursively()
            }
        }
    }

    private suspend fun mutate(block: (VaultState) -> VaultState) = writeMutex.withLock {
        withContext(Dispatchers.IO) { updateAndSave(block(_state.value)) }
    }

    private fun updateAndSave(next: VaultState) {
        val clean = AlbumExamples.afterSave(_state.value, next)
        val obsoleteExamples = (_state.value.reports + next.reports)
            .filter(AlbumExamples::isLegacyExample).distinctBy { it.id }
        val temporary = File(AlbumStorage.directory(context), "vault.json.tmp")
        temporary.writeText(VaultJson.encode(clean), Charsets.UTF_8)
        check(temporary.renameTo(dataFile) || run {
            temporary.copyTo(dataFile, overwrite = true)
            temporary.delete()
            true
        }) { "无法保存记录" }
        _state.value = clean
        _dataLoadIssue.value = null
        _displayState.value = AlbumExamples.presentation(clean)
        // Cleanup happens after committing real records and must never roll back their image files.
        runCatching {
            obsoleteExamples.forEach { example ->
                val file = File(reportsDirectory, example.imageFileName)
                if (clean.reports.none { it.imageFileName == example.imageFileName } &&
                    file.isFile && BackupService.matchesContentHash(file, example.contentHash)) {
                    file.delete()
                    reportOcrFile(example).delete()
                }
            }
            if (clean.hasImportedReports) File(context.cacheDir, "album_examples").deleteRecursively()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            DigestInputStream(input, digest).use { digestInput ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (digestInput.read(buffer) >= 0) Unit
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun extensionFor(uri: Uri, name: String): String {
        val mime = context.contentResolver.getType(uri).orEmpty()
        return when {
            mime.equals("image/png", true) -> "png"
            mime.equals("image/webp", true) -> "webp"
            name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp") ->
                name.substringAfterLast('.').lowercase().replace("jpeg", "jpg")
            else -> "jpg"
        }
    }

    private fun normalizeCategoryName(value: String): String =
        value.lowercase().replace(categorySeparatorRegex, "")

    private fun addKnownPerson(existing: List<String>, name: String): List<String> =
        if (name.length < 2) existing else (existing + name).distinct()

    private data class AppendImportResult(val state: VaultState, val assignmentsAdded: Int)

    private fun appendImportAnalysis(
        current: VaultState,
        reportId: String,
        analysis: ReportImportAnalysis?,
    ): AppendImportResult {
        if (analysis == null) return AppendImportResult(current, 0)
        val categories = current.categories.toMutableList()
        val assignments = current.categoryAssignments.toMutableList()
        val selectedCategories = linkedMapOf<String, ProjectCategory>()
        var assignmentsAdded = 0
        analysis.categories.distinctBy { normalizeCategoryName(it.name) }.forEach { suggestion ->
            val normalizedName = normalizeCategoryName(suggestion.name)
            val category = categories.firstOrNull { normalizeCategoryName(it.name) == normalizedName }
                ?: ProjectCategory(
                    id = UUID.randomUUID().toString(),
                    name = suggestion.name.trim(),
                    isPreset = false,
                    groupName = suggestion.groupName,
                ).also(categories::add)
            selectedCategories[normalizedName] = category
            if (assignments.none { it.reportId == reportId && it.categoryId == category.id }) {
                assignments += ReportCategoryAssignment(
                    reportId = reportId,
                    categoryId = category.id,
                    source = suggestion.source,
                    confidence = suggestion.confidence.coerceIn(0, 100),
                    needsReview = suggestion.needsReview,
                    createdAt = System.currentTimeMillis(),
                )
                assignmentsAdded++
            }
        }
        var next = current.copy(categories = categories, categoryAssignments = assignments)
        analysis.backgroundRows.distinctBy { row ->
            listOf(row.originalName, row.result, row.unit, row.referenceText)
                .joinToString("|") { normalizeCategoryName(it) }
        }.forEach { row ->
            val taxonomy = ProjectTaxonomy.suggestMeasurement(row.originalName, row.result)
            val category = selectedCategories[normalizeCategoryName(taxonomy.categoryName)]
                ?: categories.firstOrNull { existing ->
                    normalizeCategoryName(existing.name) == normalizeCategoryName(taxonomy.categoryName) &&
                        assignments.any { it.reportId == reportId && it.categoryId == existing.id }
                }
            if (category != null) next = appendBackgroundMeasurement(next, reportId, category.id, row)
        }
        return AppendImportResult(next, assignmentsAdded)
    }
}

internal object VaultDataLoader {
    fun load(dataFile: File): VaultLoadResult {
        if (!dataFile.exists()) return VaultLoadResult(VaultState(), null)
        return try {
            VaultLoadResult(VaultJson.decode(dataFile.readText(Charsets.UTF_8)), null)
        } catch (error: Throwable) {
            val preserved = preserveUnreadableFile(dataFile)
            VaultLoadResult(
                state = VaultState(),
                issue = DataLoadIssue(
                    reason = error.message?.takeIf(String::isNotBlank) ?: "本地资料索引格式异常",
                    preservedFileName = preserved?.name,
                ),
            )
        }
    }

    private fun preserveUnreadableFile(dataFile: File): File? = runCatching {
        val signature = "${dataFile.lastModified()}-${dataFile.length()}"
        val destination = File(dataFile.parentFile, "vault-unreadable-$signature.json")
        if (!destination.exists()) dataFile.copyTo(destination, overwrite = false)
        destination
    }.getOrNull()
}

data class BackupImportResult(
    val reportsAdded: Int,
    val categoryAssignmentsAdded: Int,
    val wasPartialBackup: Boolean,
)
