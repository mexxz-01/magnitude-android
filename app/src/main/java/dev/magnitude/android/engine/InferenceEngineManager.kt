package dev.magnitude.android.engine

import dev.magnitude.android.hardware.DeviceCapability
import dev.magnitude.android.nativebridge.NativeInference
import dev.magnitude.android.nativebridge.TokenCallback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class LoadedModelInfo(
    val description: String = "",
    val nParams: Long = 0,
    val sizeBytes: Long = 0,
    val nCtxTrain: Int = 0,
    val nEmbd: Int = 0,
    val nLayer: Int = 0
)

@Serializable
data class GenerationStats(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val promptMs: Double = 0.0,
    val evalMs: Double = 0.0,
    val tokensPerSec: Double = 0.0,
    val cancelled: Boolean = false,
    val error: String? = null
)

data class ChatTurn(
    val role: String,
    val content: String
)

sealed class EngineState {
    data object Idle : EngineState()
    data class Loading(val modelName: String) : EngineState()
    data class Ready(
        val modelName: String,
        val modelPath: String,
        val info: LoadedModelInfo,
        val nCtx: Int,
        val nThreads: Int,
        val mmapEnabled: Boolean
    ) : EngineState()

    data class Generating(val modelName: String) : EngineState()
    data class Error(val message: String) : EngineState()
}

class InferenceEngineManager {
    private val json = Json { ignoreUnknownKeys = true }
    private val opMutex = Mutex()

    @Volatile
    private var nativeHandle: Long = 0L

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _lastStats = MutableStateFlow<GenerationStats?>(null)
    val lastStats: StateFlow<GenerationStats?> = _lastStats.asStateFlow()

    var activeModelName: String? = null
        private set

    suspend fun loadModel(
        file: File,
        capability: DeviceCapability,
        nCtxOverride: Int? = null,
        nThreadsOverride: Int? = null
    ): Boolean = withContext(Dispatchers.IO) {
        opMutex.withLock {
            try {
                unloadInternal()
                _state.value = EngineState.Loading(file.name)

                val nCtx = nCtxOverride ?: capability.recommendedContextLength
                val nThreads = nThreadsOverride ?: capability.recommendedThreads
                val nBatch = capability.recommendedBatchSize

                val handle = NativeInference.loadModel(
                    path = file.absolutePath,
                    nCtx = nCtx,
                    nBatch = nBatch,
                    nThreads = nThreads,
                    useMmap = true,
                    useMlock = false
                )

                if (handle == 0L) {
                    activeModelName = null
                    val nativeErr = runCatching { NativeInference.getLastError() }.getOrDefault("")
                    val msg = if (nativeErr.isNotBlank()) {
                        "Failed to load ${file.name}: $nativeErr"
                    } else {
                        "Failed to load ${file.name}"
                    }
                    _state.value = EngineState.Error(msg)
                    return@withContext false
                }

                nativeHandle = handle
                activeModelName = file.name
                val rawInfo = NativeInference.getModelInfoJson(handle)
                val info = runCatching {
                    json.decodeFromString<LoadedModelInfo>(rawInfo)
                }.getOrDefault(LoadedModelInfo())

                _state.value = EngineState.Ready(
                    modelName = file.name,
                    modelPath = file.absolutePath,
                    info = info,
                    nCtx = nCtx,
                    nThreads = nThreads,
                    mmapEnabled = true
                )
                true
            } catch (t: Throwable) {
                activeModelName = null
                _state.value = EngineState.Error("Load error: ${t.message ?: t.javaClass.simpleName}")
                false
            }
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        opMutex.withLock {
            unloadInternal()
            _state.value = EngineState.Idle
        }
    }

    private fun unloadInternal() {
        val h = nativeHandle
        if (h != 0L) {
            NativeInference.unloadModel(h)
            nativeHandle = 0L
        }
        activeModelName = null
    }

    fun cancelGeneration() {
        val h = nativeHandle
        if (h != 0L) {
            NativeInference.cancelGeneration(h)
        }
    }

    suspend fun generateChat(
        turns: List<ChatTurn>,
        maxTokens: Int = 512,
        temperature: Float = 0.7f,
        topP: Float = 0.9f,
        onToken: (String) -> Boolean
    ): GenerationStats = withContext(Dispatchers.IO) {
        opMutex.withLock {
            val h = nativeHandle
            if (h == 0L) {
                return@withContext GenerationStats(error = "No model loaded")
            }

            val prevState = _state.value
            val modelName = activeModelName ?: "model"
            _state.value = EngineState.Generating(modelName)

            val roles = turns.map { it.role }.toTypedArray()
            val contents = turns.map { it.content }.toTypedArray()
            val formattedPrompt = NativeInference.formatChatPrompt(h, roles, contents, true)

            val rawStats = NativeInference.generateStream(
                handle = h,
                prompt = formattedPrompt,
                maxTokens = maxTokens,
                temperature = temperature,
                topP = topP,
                callback = object : TokenCallback {
                    override fun onTokenBytes(bytes: ByteArray): Boolean =
                        onToken(String(bytes, Charsets.UTF_8))
                }
            )

            val stats = runCatching {
                json.decodeFromString<GenerationStats>(rawStats)
            }.getOrDefault(GenerationStats(error = "Invalid stats output"))

            _lastStats.value = stats
            if (prevState is EngineState.Ready) {
                _state.value = prevState
            } else {
                _state.value = EngineState.Idle
            }
            stats
        }
    }
}
