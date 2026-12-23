package studio.minereal.game.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** OpenAI-compatible HTTPS client. Credentials and request bodies are never logged. */
class RemoteProviderClient(private val vault: ProviderKeyVault) {
    suspend fun complete(settings: RemoteProviderSettings, prompt: String, maxTokens: Int = 1024): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(prompt.isNotBlank()) { "Пустой запрос" }
                require(maxTokens in 1..4096)
                val key = vault.read(settings.provider) ?: error("Для выбранного провайдера не добавлен API-ключ")
                val base = settings.baseUrl.trim().trimEnd('/')
                require(base.startsWith("https://")) { "Разрешены только HTTPS API" }
                val connection = (URL("$base/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20_000
                    readTimeout = 90_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $key")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    if (settings.provider == ApiProvider.OPENROUTER) {
                        setRequestProperty("HTTP-Referer", "https://github.com/neverlol0571-ux/MineReal-Game")
                        setRequestProperty("X-Title", "MineReal-Game")
                    }
                }
                try {
                    val body = JSONObject()
                        .put("model", settings.model)
                        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
                        .put("max_tokens", maxTokens)
                        .put("stream", false)
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val status = connection.responseCode
                    val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (status !in 200..299) {
                        val message = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                        error("API вернул HTTP $status" + (message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
                    }
                    JSONObject(response).getJSONArray("choices")
                        .getJSONObject(0).getJSONObject("message").getString("content")
                } finally { connection.disconnect() }
            }
        }
}
