package studio.minereal.game.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ApiProvider(val title: String, val defaultBaseUrl: String, val defaultModel: String) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4.1-mini"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4.1-mini"),
    CUSTOM("Совместимый API", "", "")
}

/** Credentials are encrypted with an AES-256-GCM key held by Android Keystore. */
class ProviderKeyVault(context: Context) {
    private val prefs = context.getSharedPreferences("provider_credentials", Context.MODE_PRIVATE)
    private val alias = "minereal_provider_key_v1"

    @Synchronized fun save(provider: ApiProvider, key: String) {
        require(key.isNotBlank() && key.length <= 4096) { "Некорректный API-ключ" }
        val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
        val encrypted = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(nonce + encrypted, Base64.NO_WRAP)
        check(prefs.edit().putString(provider.name, packed).commit()) { "Не удалось сохранить ключ" }
    }

    @Synchronized fun read(provider: ApiProvider): String? {
        val packed = prefs.getString(provider.name, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(packed, Base64.NO_WRAP)
            require(bytes.size > 28)
            val nonce = bytes.copyOfRange(0, 12)
            val payload = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        }.getOrNull()
    }

    fun hasKey(provider: ApiProvider): Boolean = prefs.contains(provider.name)
    fun delete(provider: ApiProvider) { prefs.edit().remove(provider.name).apply() }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}

data class RemoteProviderSettings(
    val provider: ApiProvider = ApiProvider.OPENAI,
    val baseUrl: String = ApiProvider.OPENAI.defaultBaseUrl,
    val model: String = ApiProvider.OPENAI.defaultModel
) {
    companion object {
        fun load(context: Context): RemoteProviderSettings {
            val p = context.getSharedPreferences("provider_settings", Context.MODE_PRIVATE)
            val provider = runCatching { ApiProvider.valueOf(p.getString("provider", ApiProvider.OPENAI.name)!!) }.getOrDefault(ApiProvider.OPENAI)
            return RemoteProviderSettings(provider,
                p.getString("base_url", provider.defaultBaseUrl) ?: provider.defaultBaseUrl,
                p.getString("model", provider.defaultModel) ?: provider.defaultModel)
        }
    }
    fun save(context: Context) {
        require(baseUrl.startsWith("https://") && baseUrl.length <= 512) { "Адрес API должен начинаться с HTTPS" }
        require(model.isNotBlank() && model.length <= 160) { "Укажи название модели" }
        context.getSharedPreferences("provider_settings", Context.MODE_PRIVATE).edit()
            .putString("provider", provider.name).putString("base_url", baseUrl.trim().trimEnd('/'))
            .putString("model", model.trim()).apply()
    }
}
