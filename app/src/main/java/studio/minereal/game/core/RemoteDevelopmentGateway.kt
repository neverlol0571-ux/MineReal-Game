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

/**
 * Remote development adapter. The upstream OpenAI secret is NEVER sent to this app.
 * The configured HTTPS gateway authenticates the app session and calls OpenAI Responses
 * server-side using its own secret storage. This adapter uses a bounded JSON response
 * contract and intentionally does not expose provider credentials to Android.
 */
class RemoteDevelopmentGateway(
    private val settingsProvider: RemoteGatewaySettingsProvider,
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
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS) { "Запрос пустой или слишком большой" }
        require(maxTokens in 1..8192) { "Недопустимый лимит ответа" }
        val settings = settingsProvider.current()
        require(settings.enabled) { "Удалённый режим разработки выключен" }
        val baseUri = runCatching { URI(settings.baseUrl) }.getOrNull()
        require(baseUri != null && baseUri.scheme.equals("https", true) &&
            !baseUri.host.isNullOrBlank() && baseUri.userInfo == null && baseUri.query == null && baseUri.fragment == null) {
            "Удалённый шлюз должен использовать корректный HTTPS-адрес без встроенных учётных данных"
        }
        val base = baseUri.toURL()
        val token = settings.sessionToken?.trim().orEmpty()
        require(token.isNotBlank() && token.length in 32..4096) { "Нет действующего токена сессии MineReal Gateway" }
        require(settings.modelId.isNotBlank()) { "Не указана удалённая модель" }

        // Keep the entire UTF-8 JSON request below the gateway's 64 KiB cap,
        // including Cyrillic text and JSON escaping. Preserve the newest history.
        var historyBudget = MAX_HISTORY_CHARS
        val selectedHistory = conversations.messages(sessionId)
            .takeLast(MAX_HISTORY_MESSAGES)
            .asReversed()
            .asSequence()
            .filter { it.role == "user" || it.role == "assistant" }
            .mapNotNull { message ->
                if (historyBudget <= 0) return@mapNotNull null
                val content = message.text.take(minOf(MAX_HISTORY_MESSAGE_CHARS, historyBudget))
                historyBudget -= content.length
                if (content.isBlank()) null else message.role to content
            }
            .toList()
            .asReversed()

        val messages = JSONArray()
        selectedHistory.forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("model", settings.modelId)
            .put("input", messages)
            .put("max_output_tokens", maxTokens)
            .put("project_id", projectId ?: JSONObject.NULL)
        val payloadBytes = payload.toString().toByteArray(Charsets.UTF_8)
        require(payloadBytes.size <= MAX_REQUEST_BYTES) {
            "Контекст диалога слишком велик для безопасной отправки в шлюз"
        }
        val endpoint = URL(base.toString().trimEnd('/') + "/v1/development/generate")
        val answer = withContext(Dispatchers.IO) {
            val connection = endpoint.openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(payloadBytes.size)
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                connection.outputStream.use { it.write(payloadBytes) }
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

    private companion object {
        const val MAX_PROMPT_CHARS = 12_000
        const val MAX_HISTORY_MESSAGES = 32
        const val MAX_HISTORY_CHARS = 6_000
        const val MAX_HISTORY_MESSAGE_CHARS = 3_000
        const val MAX_REQUEST_BYTES = 64 * 1024
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
