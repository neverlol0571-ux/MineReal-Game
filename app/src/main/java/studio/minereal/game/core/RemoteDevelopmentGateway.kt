package studio.minereal.game.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.io.ByteArrayOutputStream

/** Supplies a short-lived app session token issued by the trusted MineReal backend. */
fun interface GatewaySessionTokenProvider {
    fun currentToken(): String?
}

/**
 * Remote development adapter. The upstream OpenAI secret is NEVER sent to this app.
 * The configured HTTPS gateway authenticates the app session and calls OpenAI Responses
 * server-side using its own secret storage. This adapter uses a bounded JSON response
 * contract and intentionally does not expose provider credentials to Android.
 */
class RemoteDevelopmentGateway(
    private val gatewayBaseUrl: String,
    private val modelId: String,
    private val tokenProvider: GatewaySessionTokenProvider,
    private val conversations: ConversationStore,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 90_000
) : TaskGenerationProvider {
    override fun stream(
        sessionId: String,
        prompt: String,
        maxTokens: Int,
        projectId: String?
    ): Flow<String> = flow {
        require(sessionId.isNotBlank()) { "Не выбрана сессия" }
        require(prompt.isNotBlank() && prompt.length <= 48_000) { "Запрос пустой или слишком большой" }
        require(maxTokens in 1..8192) { "Недопустимый лимит ответа" }
        val baseUri = runCatching { URI(gatewayBaseUrl) }.getOrNull()
        require(baseUri != null && baseUri.scheme.equals("https", true) &&
            !baseUri.host.isNullOrBlank() && baseUri.userInfo == null && baseUri.query == null && baseUri.fragment == null) {
            "Удалённый шлюз должен использовать корректный HTTPS-адрес без встроенных учётных данных"
        }
        val base = baseUri.toURL()
        val token = tokenProvider.currentToken()?.trim().orEmpty()
        require(token.isNotBlank() && token.length <= 4096) { "Нет действующего токена сессии MineReal Gateway" }

        val history = conversations.messages(sessionId).takeLast(32)
        val messages = JSONArray()
        history.forEach { message ->
            if (message.role == "user" || message.role == "assistant") {
                messages.put(JSONObject().put("role", message.role).put("content", message.text.take(12_000)))
            }
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("model", modelId)
            .put("input", messages)
            .put("max_output_tokens", maxTokens)
            .put("project_id", projectId ?: JSONObject.NULL)
        val endpoint = URL(base.toString().trimEnd('/') + "/v1/development/generate")
        val answer = withContext(Dispatchers.IO) {
            val connection = endpoint.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_RESPONSE_BYTES) { "Ответ шлюза превышает допустимый размер" }
                        output.write(buffer, 0, count)
                    }
                    output.toString(Charsets.UTF_8.name())
                }.orEmpty()
                if (code !in 200..299) {
                    val safeMessage = runCatching { JSONObject(body).optString("error", "") }
                        .getOrNull().orEmpty().take(500)
                    throw IllegalStateException("MineReal Gateway вернул HTTP $code" + if (safeMessage.isBlank()) "" else ": $safeMessage")
                }
                val json = JSONObject(body)
                val text = json.optString("output_text", "").ifBlank {
                    json.optString("text", "")
                }
                require(text.isNotBlank()) { "Шлюз не вернул текстовый результат" }
                text
            } finally {
                connection.disconnect()
            }
        }
        conversations.append(sessionId, "user", prompt)
        conversations.append(sessionId, "assistant", answer)
        emit(answer)
    }

    private companion object { const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024 }
}
