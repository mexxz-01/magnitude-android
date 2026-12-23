package dev.magnitude.android.nativebridge

interface TokenCallback {
    fun onTokenBytes(bytes: ByteArray): Boolean
}

object NativeInference {
    init {
        System.loadLibrary("magnitude_native")
    }

    external fun initBackend()

    external fun getLastError(): String

    external fun loadModel(
        path: String,
        nCtx: Int,
        nBatch: Int,
        nThreads: Int,
        useMmap: Boolean,
        useMlock: Boolean
    ): Long

    external fun unloadModel(handle: Long)

    external fun cancelGeneration(handle: Long)

    external fun getModelInfoJson(handle: Long): String

    external fun formatChatPrompt(
        handle: Long,
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean
    ): String

    external fun generateStream(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        callback: TokenCallback
    ): String
}
