package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context

/**
 * 自习室上次选中的楼栋。
 *
 * 存名称路径而不是下标：楼栋树来自服务端，学期/维护后顺序与数量都可能变，
 * 下标会静默指到别的楼。任一段对不上时由调用方静默忽略，不影响默认选择。
 */
object SeatPrefs {
    private const val PREFS = "scnu_prefs"
    private const val KEY_LAST_BUILDING = "seat_last_building"
    private const val SEPARATOR = "/"

    data class Target(val campus: String, val area: String, val building: String)

    fun load(ctx: Context): Target? = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_BUILDING, null)
            ?: return@runCatching null
        val parts = raw.split(SEPARATOR)
        if (parts.size != 3 || parts.any { it.isBlank() }) return@runCatching null
        Target(parts[0], parts[1], parts[2])
    }.getOrNull()

    fun save(ctx: Context, campus: String, area: String, building: String) {
        if (campus.isBlank() || area.isBlank() || building.isBlank()) return
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_BUILDING, listOf(campus, area, building).joinToString(SEPARATOR))
                .apply()
        }
    }
}
