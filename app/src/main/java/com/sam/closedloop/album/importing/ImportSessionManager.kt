package com.sam.closedloop.album.importing

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.sam.closedloop.album.data.PendingImage
import com.sam.closedloop.album.data.ReportDateSource
import com.sam.closedloop.album.ocr.OcrCandidate
import com.sam.closedloop.album.ocr.OcrCandidateCache
import com.sam.closedloop.album.ocr.OcrEngine
import com.sam.closedloop.album.ocr.OcrProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

sealed interface ImportItemState {
    data object Pending : ImportItemState
    data class Scanning(val progress: OcrProgress) : ImportItemState
    data object Done : ImportItemState
    data class Failed(val message: String) : ImportItemState
}

data class ImportSessionState(
    val pending: List<PendingImage> = emptyList(),
    val items: Map<String, ImportItemState> = emptyMap(),
) {
    val isActive: Boolean get() = pending.isNotEmpty()
}

/**
 * Owns the current OCR batch outside the Activity/Compose lifecycle.
 *
 * Completed OCR candidates are cached after every image. If Android destroys the Activity or
 * process, reopening the app restores the same batch and continues at the first unfinished image.
 */
class ImportSessionManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val sessionDirectory = File(com.sam.closedloop.album.data.AlbumStorage.directory(appContext), "pending_import")
    private val manifestFile = File(sessionDirectory, "session.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(loadSession())
    val state: StateFlow<ImportSessionState> = _state.asStateFlow()
    private var scanJob: Job? = null
    private var generation: Long = 0

    init {
        resume()
    }

    @Synchronized
    fun start(pending: List<PendingImage>) {
        generation++
        scanJob?.cancel()
        sessionDirectory.deleteRecursively()
        sessionDirectory.mkdirs()
        writeManifest(pending)
        _state.value = ImportSessionState(
            pending = pending,
            items = pending.associate { it.uri.toString() to ImportItemState.Pending },
        )
        resume()
    }

    @Synchronized
    fun resume() {
        val current = _state.value
        if (!current.isActive || scanJob?.isActive == true) return
        val scanGeneration = generation
        scanJob = scope.launch { scan(current.pending, scanGeneration) }
    }

    fun discard() {
        clearSession()
    }

    fun finish() {
        clearSession()
    }

    suspend fun candidatesFor(uri: Uri): List<OcrCandidate> = withContext(Dispatchers.IO) {
        val index = _state.value.pending.indexOfFirst { it.uri == uri }
        if (index < 0) emptyList() else OcrCandidateCache.read(cacheFile(index))
    }

    fun candidateCacheFileFor(uri: Uri): File? {
        val index = _state.value.pending.indexOfFirst { it.uri == uri }
        return index.takeIf { it >= 0 }?.let(::cacheFile)?.takeIf(File::isFile)
    }

    @Synchronized
    private fun clearSession() {
        generation++
        scanJob?.cancel()
        scanJob = null
        sessionDirectory.deleteRecursively()
        _state.value = ImportSessionState()
    }

    private suspend fun scan(pending: List<PendingImage>, scanGeneration: Long) {
        var engine: OcrEngine? = null
        var processedWithEngine = 0
        try {
            pending.forEachIndexed { index, item ->
                val key = item.uri.toString()
                val cache = cacheFile(index)
                if (cache.isFile) {
                    updateItem(key, ImportItemState.Done, scanGeneration)
                    return@forEachIndexed
                }
                updateItem(key, ImportItemState.Scanning(OcrProgress(0, 1)), scanGeneration)
                val activeEngine = engine ?: OcrEngine().also { engine = it }
                runCatching {
                    activeEngine.scan(appContext, item.uri) { progress ->
                        updateItem(key, ImportItemState.Scanning(progress), scanGeneration)
                    }
                }.onSuccess { candidates ->
                    if (cacheCandidatesIfActive(cache, candidates, scanGeneration)) {
                        updateItem(key, ImportItemState.Done, scanGeneration)
                    }
                }.onFailure { error ->
                    updateItem(key, ImportItemState.Failed(error.message ?: "识别失败"), scanGeneration)
                }
                processedWithEngine++
                if (processedWithEngine >= IMAGES_PER_RECOGNIZER) {
                    activeEngine.close()
                    engine = null
                    processedWithEngine = 0
                    Runtime.getRuntime().gc()
                }
            }
        } finally {
            engine?.close()
        }
    }

    @Synchronized
    private fun updateItem(key: String, itemState: ImportItemState, scanGeneration: Long) {
        if (scanGeneration != generation) return
        val current = _state.value
        if (!current.isActive || key !in current.items) return
        _state.value = current.copy(items = current.items + (key to itemState))
    }

    @Synchronized
    private fun cacheCandidatesIfActive(
        cache: File,
        candidates: List<OcrCandidate>,
        scanGeneration: Long,
    ): Boolean {
        if (scanGeneration != generation) return false
        OcrCandidateCache.write(cache, candidates)
        return true
    }

    private fun loadSession(): ImportSessionState = runCatching {
        if (!manifestFile.isFile) return ImportSessionState()
        val array = JSONObject(manifestFile.readText(Charsets.UTF_8)).getJSONArray("items")
        val pending = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    PendingImage(
                        uri = item.getString("uri").toUri(),
                        displayName = item.optString("displayName", "检查报告"),
                        suggestedDate = item.getString("suggestedDate"),
                        dateSource = ReportDateSource.valueOf(item.getString("dateSource")),
                    ),
                )
            }
        }
        ImportSessionState(
            pending = pending,
            items = pending.mapIndexed { index, item ->
                val cache = cacheFile(index)
                item.uri.toString() to if (cache.isFile) {
                    ImportItemState.Done
                } else {
                    ImportItemState.Pending
                }
            }.toMap(),
        )
    }.getOrElse {
        sessionDirectory.deleteRecursively()
        ImportSessionState()
    }

    private fun writeManifest(pending: List<PendingImage>) {
        val payload = JSONObject().put(
            "items",
            JSONArray().apply {
                pending.forEach { item ->
                    put(
                        JSONObject()
                            .put("uri", item.uri.toString())
                            .put("displayName", item.displayName)
                            .put("suggestedDate", item.suggestedDate)
                            .put("dateSource", item.dateSource.name),
                    )
                }
            },
        ).toString()
        val temporary = File(sessionDirectory, "session.json.tmp")
        temporary.writeText(payload, Charsets.UTF_8)
        check(temporary.renameTo(manifestFile) || run {
            temporary.copyTo(manifestFile, overwrite = true)
            temporary.delete()
        }) { "无法保存导入任务" }
    }

    private fun cacheFile(index: Int) = File(sessionDirectory, "ocr-$index.json")

    companion object {
        private const val IMAGES_PER_RECOGNIZER = 8

        @Volatile
        private var instance: ImportSessionManager? = null

        fun get(context: Context): ImportSessionManager = instance ?: synchronized(this) {
            instance ?: ImportSessionManager(context).also { instance = it }
        }
    }
}
