package studio.minereal.game.core

import android.content.Context

/**
 * User preferences are budgets, not hard reservations. Android can reclaim memory
 * and the app must reduce work under thermal or memory pressure.
 */
class RuntimeConfig(context: Context) {
    private val prefs = context.getSharedPreferences("runtime_config", Context.MODE_PRIVATE)
    var memoryBudgetGb: Int
        get() = prefs.getInt("memory_budget_gb", 4).coerceIn(4, 8)
        set(value) { prefs.edit().putInt("memory_budget_gb", value.coerceIn(4, 8)).apply() }
    var performanceTargetFps: Int
        get() = prefs.getInt("performance_target_fps", 30).coerceIn(15, 60)
        set(value) { prefs.edit().putInt("performance_target_fps", value.coerceIn(15, 60)).apply() }
    var allowNetworkTools: Boolean
        get() = prefs.getBoolean("allow_network_tools", false)
        set(value) { prefs.edit().putBoolean("allow_network_tools", value).apply() }
}
