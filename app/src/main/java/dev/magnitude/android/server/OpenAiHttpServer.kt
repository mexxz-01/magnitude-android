package dev.magnitude.android.server

import dev.magnitude.android.engine.ChatTurn
import dev.magnitude.android.engine.InferenceEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID

@Serializable
data class OpenAiMessage(
    val role: String,
    val content: String
)

@Serializable
data class OpenAiChatRequest(
    val model: String? = null,
    val messages: List<OpenAiMessage> = emptyList(),
    val max_tokens: Int = 512,
    val temperature: Float = 0.7f,
    val top_p: Float = 0.9f,
    val stream: Boolean = false
)

@Serializable
data class OpenAiChoiceMessage(
    val role: String,
    val content: String
)

@Serializable
data class OpenAiChoice(
    val index: Int,
    val message: OpenAiChoiceMessage,
    val finish_reason: String
)

@Serializable
data class OpenAiUsage(
    val prompt_tokens: Int,
    val completion_tokens: Int,
    val total_tokens: Int
)

@Serializable
data class OpenAiChatResponse(
    val id: String,
    val `object`: String = "chat.completion",
    val created: Long,
    val model: String,
    val choices: List<OpenAiChoice>,
    val usage: OpenAiUsage
)

@Serializable
data class OpenAiDelta(
    val role: String? = null,
    val content: String? = null
)

@Serializable
data class OpenAiStreamChoice(
    val index: Int = 0,
    val delta: OpenAiDelta,
    val finish_reason: String? = null
)

@Serializable
data class OpenAiStreamChunk(
    val id: String,
    val `object`: String = "chat.completion.chunk",
    val created: Long,
    val model: String,
    val choices: List<OpenAiStreamChoice>
)

@Serializable
data class OpenAiModelEntry(
    val id: String,
    val `object`: String = "model",
    val created: Long,
    val owned_by: String = "magnitude-android"
)

@Serializable
data class OpenAiModelsList(
    val `object`: String = "list",
    val data: List<OpenAiModelEntry>
)

class OpenAiHttpServer(
    private val engine: InferenceEngineManager,
    private val port: Int = 11434,
    private val bindAddress: String = "127.0.0.1"
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start() {
        if (isRunning) return
        val addr = InetAddress.getByName(bindAddress)
        serverSocket = ServerSocket(port, 32, addr)
        isRunning = true

        acceptJob = scope.launch {
            while (isRunning) {
                try {
                    val client = serverSocket?.accept() ?: break
                    launch { handleClient(client) }
                } catch (_: Exception) {
                    if (!isRunning) break
                }
            }
        }
    }

    fun stop() {
        isRunning = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 120_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = BufferedOutputStream(sock.getOutputStream())

            val headerBytes = ByteArrayOutputStream()
            var prev4 = 0
            while (true) {
                val b = input.read()
                if (b == -1) return
                headerBytes.write(b)
                prev4 = ((prev4 shl 8) or (b and 0xFF))
                if (prev4 == 0x0D0A0D0A) break
                if (headerBytes.size() > 65536) return
            }

            val headerText = headerBytes.toString(StandardCharsets.UTF_8.name())
            val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
            if (lines.isEmpty()) return

            val requestLineParts = lines.first().split(" ")
            if (requestLineParts.size < 2) return
            val method = requestLineParts[0].uppercase()
            val path = requestLineParts[1].substringBefore("?")

            var contentLength = 0
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val name = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    if (name == "content-length") {
                        contentLength = value.toIntOrNull() ?: 0
                    }
                }
            }

            val bodyBytes = if (contentLength > 0 && contentLength <= 8 * 1024 * 1024) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val r = input.read(buf, readTotal, contentLength - readTotal)
                    if (r == -1) break
                    readTotal += r
                }
                String(buf, 0, readTotal, StandardCharsets.UTF_8)
            } else {
                ""
            }

            when {
                method == "OPTIONS" -> {
                    writeJson(output, 204, "No Content", "")
                }
                method == "GET" && path == "/health" -> {
                    val model = engine.activeModelName ?: "none"
                    writeJson(output, 200, "OK", """{"status":"ok","model":"$model"}""")
                }
                method == "GET" && path == "/v1/models" -> {
                    val model = engine.activeModelName
                    val entries = if (model != null) {
                        listOf(OpenAiModelEntry(id = model, created = System.currentTimeMillis() / 1000L))
                    } else {
                        emptyList()
                    }
                    writeJson(output, 200, "OK", json.encodeToString(OpenAiModelsList(data = entries)))
                }
                method == "POST" && path == "/v1/chat/completions" -> {
                    handleChatCompletion(output, bodyBytes)
                }
                else -> {
                    writeJson(output, 404, "Not Found", """{"error":{"message":"Route not found: $method $path"}}""")
                }
            }
        }
    }

    private fun handleChatCompletion(output: BufferedOutputStream, body: String) {
        val modelName = engine.activeModelName
        if (modelName == null) {
            writeJson(output, 503, "Service Unavailable", """{"error":{"message":"No model loaded in Magnitude"}}""")
            return
        }

        val req = runCatching { json.decodeFromString<OpenAiChatRequest>(body) }.getOrNull()
        if (req == null || req.messages.isEmpty()) {
            writeJson(output, 400, "Bad Request", """{"error":{"message":"Invalid JSON or empty messages"}}""")
            return
        }

        val turns = req.messages.map { ChatTurn(role = it.role, content = it.content) }
        val completionId = "chatcmpl-${UUID.randomUUID().toString().take(12)}"
        val created = System.currentTimeMillis() / 1000L

        if (req.stream) {
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/event-stream; charset=utf-8\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: close\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("\r\n")
            }
            output.write(headers.toByteArray(StandardCharsets.UTF_8))
            output.flush()

            val firstChunk = OpenAiStreamChunk(
                id = completionId,
                created = created,
                model = modelName,
                choices = listOf(OpenAiStreamChoice(delta = OpenAiDelta(role = "assistant")))
            )
            writeSseLine(output, json.encodeToString(firstChunk))

            runBlocking {
                engine.generateChat(
                    turns = turns,
                    maxTokens = req.max_tokens,
                    temperature = req.temperature,
                    topP = req.top_p
                ) { token ->
                    val chunk = OpenAiStreamChunk(
                        id = completionId,
                        created = created,
                        model = modelName,
                        choices = listOf(OpenAiStreamChoice(delta = OpenAiDelta(content = token)))
                    )
                    try {
                        writeSseLine(output, json.encodeToString(chunk))
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
            }

            val endChunk = OpenAiStreamChunk(
                id = completionId,
                created = created,
                model = modelName,
                choices = listOf(OpenAiStreamChoice(delta = OpenAiDelta(), finish_reason = "stop"))
            )
            runCatching {
                writeSseLine(output, json.encodeToString(endChunk))
                output.write("data: [DONE]\n\n".toByteArray(StandardCharsets.UTF_8))
                output.flush()
            }
        } else {
            val sb = StringBuilder()
            val stats = runBlocking {
                engine.generateChat(
                    turns = turns,
                    maxTokens = req.max_tokens,
                    temperature = req.temperature,
                    topP = req.top_p
                ) { token ->
                    sb.append(token)
                    true
                }
            }

            val response = OpenAiChatResponse(
                id = completionId,
                created = created,
                model = modelName,
                choices = listOf(
                    OpenAiChoice(
                        index = 0,
                        message = OpenAiChoiceMessage(role = "assistant", content = sb.toString()),
                        finish_reason = "stop"
                    )
                ),
                usage = OpenAiUsage(
                    prompt_tokens = stats.promptTokens,
                    completion_tokens = stats.generatedTokens,
                    total_tokens = stats.promptTokens + stats.generatedTokens
                )
            )
            writeJson(output, 200, "OK", json.encodeToString(response))
        }
    }

    private fun writeSseLine(output: BufferedOutputStream, jsonPayload: String) {
        output.write("data: $jsonPayload\n\n".toByteArray(StandardCharsets.UTF_8))
        output.flush()
    }

    private fun writeJson(output: BufferedOutputStream, code: Int, status: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Authorization\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }
}
