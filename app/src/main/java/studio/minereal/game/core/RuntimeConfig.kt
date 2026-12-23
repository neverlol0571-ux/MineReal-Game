package studio.minereal.game.core

import android.content.Context
import java.io.File

/** Preferences are soft budgets; Android remains in control of process resources. */
class RuntimeConfig(context: Context) {
    private val prefs = context.getSharedPreferences("runtime_config", Context.MODE_PRIVATE)
    var memoryBudgetGb: Int
        get() = prefs.getInt("memory_budget_gb", 4).coerceIn(4, 8)
        set(value) { prefs.edit().putInt("memory_budget_gb", value.coerceIn(4, 8)).apply() }
    var performanceTargetFps: Int
        get() = prefs.getInt("performance_target_fps", 30).coerceIn(15, 60)
        set(value) { prefs.edit().putInt("performance_target_fps", value.coerceIn(15, 60)).apply() }
    /** Soft quota for the private local model catalog, enforced during GGUF import. */
    var storageBudgetGb: Int
        get() = prefs.getInt("storage_budget_gb", 16).coerceIn(4, 128)
        set(value) { prefs.edit().putInt("storage_budget_gb", value.coerceIn(4, 128)).apply() }
    var allowNetworkTools: Boolean
        get() = prefs.getBoolean("allow_network_tools", false)
        set(value) { prefs.edit().putBoolean("allow_network_tools", value).apply() }
    var selectedModelPath: String
        get() = prefs.getString("selected_model_path", "").orEmpty()
        set(value) { prefs.edit().putString("selected_model_path", value).apply() }
    var backgroundWorkEnabled: Boolean
        get() = prefs.getBoolean("background_work_enabled", false)
        set(value) { prefs.edit().putBoolean("background_work_enabled", value).apply() }

    fun selectedModelIsValid(catalog: ModelCatalog): Boolean {
        val path = selectedModelPath
        return path.isNotBlank() && catalog.contains(path) &&
            runCatching { File(path).isFile && File(path).length() > 0 }.getOrDefault(false)
    }
}
