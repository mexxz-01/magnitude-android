package dev.magnitude.android.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.magnitude.android.MagnitudeApplication
import dev.magnitude.android.catalog.CatalogModel
import dev.magnitude.android.catalog.DownloadProgress
import dev.magnitude.android.catalog.GgufHeaderInfo
import dev.magnitude.android.catalog.GgufInspector
import dev.magnitude.android.catalog.ModelCatalog
import dev.magnitude.android.catalog.ModelFitAssessment
import dev.magnitude.android.catalog.ModelSolver
import dev.magnitude.android.engine.ChatTurn
import dev.magnitude.android.engine.EngineState
import dev.magnitude.android.engine.GenerationStats
import dev.magnitude.android.hardware.DeviceCapability
import dev.magnitude.android.hardware.HardwareProfiler
import dev.magnitude.android.server.MagnitudeServerService
import dev.magnitude.android.update.UpdateCheckResult
import dev.magnitude.android.update.UpdateChecker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UiChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val stats: GenerationStats? = null
)

data class DownloadedModelItem(
    val file: File,
    val header: GgufHeaderInfo
)

data class DownloadTaskState(
    val modelId: String,
    val progressFraction: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long
)

class MagnitudeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MagnitudeApplication
    private val engine = app.engineManager
    private val downloader = app.modelDownloader

    val engineState: StateFlow<EngineState> = engine.state
    val serverRunning: StateFlow<Boolean> = MagnitudeServerService.serverRunning
    val serverEndpoint: StateFlow<String> = MagnitudeServerService.serverEndpoint

    private val _capability = MutableStateFlow<DeviceCapability?>(null)
    val capability: StateFlow<DeviceCapability?> = _capability.asStateFlow()

    private val _assessments = MutableStateFlow<List<ModelFitAssessment>>(emptyList())
    val assessments: StateFlow<List<ModelFitAssessment>> = _assessments.asStateFlow()

    private val _downloadedModels = MutableStateFlow<List<DownloadedModelItem>>(emptyList())
    val downloadedModels: StateFlow<List<DownloadedModelItem>> = _downloadedModels.asStateFlow()

    private val _activeDownload = MutableStateFlow<DownloadTaskState?>(null)
    val activeDownload: StateFlow<DownloadTaskState?> = _activeDownload.asStateFlow()

    private val _downloadError = MutableStateFlow<String?>(null)
    val downloadError: StateFlow<String?> = _downloadError.asStateFlow()

    private val _messages = MutableStateFlow<List<UiChatMessage>>(emptyList())
    val messages: StateFlow<List<UiChatMessage>> = _messages.asStateFlow()

    private val _temperature = MutableStateFlow(0.7f)
    val temperature: StateFlow<Float> = _temperature.asStateFlow()

    private val _maxTokens = MutableStateFlow(512)
    val maxTokens: StateFlow<Int> = _maxTokens.asStateFlow()

    private val _isBenchmarking = MutableStateFlow(false)
    val isBenchmarking: StateFlow<Boolean> = _isBenchmarking.asStateFlow()

    private val prefs = app.getSharedPreferences("magnitude_prefs", Context.MODE_PRIVATE)

    private val _autoCheckUpdates = MutableStateFlow(prefs.getBoolean("auto_check_updates", true))
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    private val _checkingUpdate = MutableStateFlow(false)
    val checkingUpdate: StateFlow<Boolean> = _checkingUpdate.asStateFlow()

    private val _installingUpdate = MutableStateFlow(false)
    val installingUpdate: StateFlow<Boolean> = _installingUpdate.asStateFlow()

    private val _updateResult = MutableStateFlow<UpdateCheckResult?>(null)
    val updateResult: StateFlow<UpdateCheckResult?> = _updateResult.asStateFlow()

    private var downloadJob: Job? = null
    private var chatJob: Job? = null

    init {
        refreshHardware(benchmarkStorage = false)
        refreshDownloadedModels()
        if (_autoCheckUpdates.value) {
            checkForUpdates()
        }
    }

    fun refreshHardware(benchmarkStorage: Boolean) {
        viewModelScope.launch {
            if (benchmarkStorage) _isBenchmarking.value = true
            val cap = HardwareProfiler.profile(app, benchmarkStorage = benchmarkStorage)
            _capability.value = cap
            _assessments.value = ModelCatalog.curatedModels.map { ModelSolver.assess(it, cap) }
            _isBenchmarking.value = false
        }
    }

    fun refreshDownloadedModels() {
        val files = downloader.listDownloadedModels()
        _downloadedModels.value = files.map { file ->
            DownloadedModelItem(file = file, header = GgufInspector.inspect(file))
        }
    }

    fun downloadCatalogModel(model: CatalogModel) {
        downloadFromUrl(model.id, model.downloadUrl, model.ggufFilename)
    }

    fun downloadCustomModel(url: String, filename: String) {
        val safeName = filename.trim().let {
            if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf"
        }
        downloadFromUrl(safeName, url.trim(), safeName)
    }

    private fun downloadFromUrl(modelId: String, url: String, filename: String) {
        downloadJob?.cancel()
        _downloadError.value = null
        downloadJob = viewModelScope.launch {
            downloader.download(url, filename).collect { progress ->
                when (progress) {
                    is DownloadProgress.Downloading -> {
                        val frac = if (progress.totalBytes > 0) {
                            (progress.bytesDownloaded.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
                        } else 0f
                        _activeDownload.value = DownloadTaskState(
                            modelId = modelId,
                            progressFraction = frac,
                            downloadedBytes = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                            speedBytesPerSec = progress.speedBytesPerSec
                        )
                    }
                    is DownloadProgress.Completed -> {
                        _activeDownload.value = null
                        refreshDownloadedModels()
                    }
                    is DownloadProgress.Failed -> {
                        _activeDownload.value = null
                        _downloadError.value = progress.message
                    }
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        _activeDownload.value = null
    }

    fun deleteDownloadedModel(filename: String) {
        viewModelScope.launch {
            if (engine.activeModelName == filename) {
                engine.unloadModel()
            }
            downloader.deleteModel(filename)
            refreshDownloadedModels()
        }
    }

    fun loadModel(file: File) {
        val cap = _capability.value ?: return
        viewModelScope.launch {
            engine.loadModel(file, cap)
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            engine.unloadModel()
        }
    }

    fun sendMessage(userText: String) {
        val trimmed = userText.trim()
        if (trimmed.isEmpty()) return
        if (engineState.value !is EngineState.Ready) return

        val userMsg = UiChatMessage(
            id = "u-${System.nanoTime()}",
            role = "user",
            content = trimmed
        )
        val assistantId = "a-${System.nanoTime()}"
        val assistantMsg = UiChatMessage(
            id = assistantId,
            role = "assistant",
            content = ""
        )

        _messages.update { it + userMsg + assistantMsg }

        val historyTurns = buildList {
            add(ChatTurn("system", "You are a helpful, concise AI assistant running locally on Android via Magnitude."))
            _messages.value.dropLast(1).takeLast(12).forEach { m ->
                add(ChatTurn(m.role, m.content))
            }
        }

        chatJob = viewModelScope.launch {
            val sb = StringBuilder()
            val stats = engine.generateChat(
                turns = historyTurns,
                maxTokens = _maxTokens.value,
                temperature = _temperature.value,
                topP = 0.9f
            ) { token ->
                sb.append(token)
                val current = sb.toString()
                _messages.update { list ->
                    list.map { msg ->
                        if (msg.id == assistantId) msg.copy(content = current) else msg
                    }
                }
                true
            }

            _messages.update { list ->
                list.map { msg ->
                    if (msg.id == assistantId) {
                        val finalContent = if (msg.content.isEmpty() && stats.error != null) {
                            "[Error: ${stats.error}]"
                        } else msg.content
                        msg.copy(content = finalContent, stats = stats)
                    } else msg
                }
            }
        }
    }

    fun stopGeneration() {
        engine.cancelGeneration()
    }

    fun clearChat() {
        _messages.value = emptyList()
    }

    fun setTemperature(value: Float) {
        _temperature.value = value.coerceIn(0f, 1.5f)
    }

    fun setMaxTokens(value: Int) {
        _maxTokens.value = value.coerceIn(64, 4096)
    }

    fun toggleServer(port: Int = 11434, allowLan: Boolean = false) {
        if (serverRunning.value) {
            MagnitudeServerService.stop(app)
        } else {
            MagnitudeServerService.start(app, port = port, allowLan = allowLan)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        _autoCheckUpdates.value = enabled
        prefs.edit().putBoolean("auto_check_updates", enabled).apply()
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _checkingUpdate.value = true
            _updateResult.value = UpdateChecker.checkLatestRelease()
            _checkingUpdate.value = false
        }
    }

    fun installUpdate(apkUrl: String) {
        viewModelScope.launch {
            _installingUpdate.value = true
            val res = UpdateChecker.downloadAndInstallApk(app, apkUrl)
            if (res.isFailure) {
                _updateResult.value = UpdateCheckResult.Error(
                    res.exceptionOrNull()?.message ?: "Failed to install update"
                )
            }
            _installingUpdate.value = false
        }
    }
}
