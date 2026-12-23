package studio.minereal.game.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class RemoteGatewaySettings(
    val baseUrl: String,
    val modelId: String,
    val sessionToken: String?,
    val enabled: Boolean
)

interface RemoteGatewaySettingsProvider {
    fun current(): RemoteGatewaySettings
}

/**
 * Stores only the MineReal gateway session token, encrypted with an Android Keystore
 * AES-GCM key. The upstream OpenAI sk- credential belongs on the server, never here.
 */
class RemoteGatewaySettingsStore(context: Context) : RemoteGatewaySettingsProvider {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("remote_gateway", Context.MODE_PRIVATE)
    private val secretAlias = "minereal_remote_gateway_session_v1"

    val enabled: Boolean get() = prefs.getBoolean("enabled", false)
    val hasSessionToken: Boolean get() = !decryptOrNull(prefs.getString("session_token_enc", null)).isNullOrBlank()
    val baseUrl: String get() = prefs.getString("base_url", "").orEmpty()
    val modelId: String get() = prefs.getString("model_id", "gpt-6.3-astra").orEmpty()

    fun saveConnection(url: String, model: String, sessionToken: String) {
        val uri = runCatching { URI(url.trim()) }.getOrNull()
        require(uri != null && uri.scheme.equals("https", true) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Шлюз должен иметь HTTPS-адрес без логина, пароля, query и fragment"
        }
        require(model.matches(Regex("[A-Za-z0-9._:-]{1,120}"))) { "Некорректный ID модели" }
        require(sessionToken.isNotBlank() && sessionToken.length in 32..4096) {
            "Токен сессии шлюза должен содержать от 32 до 4096 символов"
        }
        val encrypted = encrypt(sessionToken.trim())
        prefs.edit()
            .putString("base_url", url.trim().trimEnd('/'))
            .putString("model_id", model.trim())
            .putString("session_token_enc", encrypted)
            .apply()
    }

    fun setEnabled(value: Boolean) {
        if (value) {
            require(baseUrl.isNotBlank() && modelId.isNotBlank() && hasSessionToken) {
                "Сначала сохрани HTTPS-адрес шлюза, модель и токен сессии"
            }
        }
        prefs.edit().putBoolean("enabled", value).apply()
    }

    fun clearSessionToken() {
        prefs.edit().remove("session_token_enc").putBoolean("enabled", false).apply()
    }

    override fun current(): RemoteGatewaySettings = RemoteGatewaySettings(
        baseUrl = baseUrl,
        modelId = modelId,
        sessionToken = decryptOrNull(prefs.getString("session_token_enc", null)),
        enabled = enabled
    )

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decryptOrNull(encoded: String?): String? = runCatching {
        require(!encoded.isNullOrBlank())
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.size > 12 + 16)
        val iv = bytes.copyOfRange(0, 12)
        val encrypted = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(secretAlias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                secretAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
