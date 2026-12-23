package cn.edu.sicnu.scnujw.ui.features

import android.content.Context
import android.content.SharedPreferences

/**
 * 「最近使用」本地记录（PAGE_LAYOUTS §3.3：最近使用本地记录，不上传）。
 *
 * 只存 route，最多 [LIMIT] 条，最新在前；标题 / 图标仍由 `FeatureCatalog` 唯一提供，
 * 这里不复制任何入口文案。读取时未知 route（已下线 / 研究生闸门剔除 / 已被隐藏）一律丢弃，
 * 偏好损坏回退空列表——任何异常都不能让页面崩溃或让入口消失。
 *
 * 与 `FeatureOrder` / `HomeCardPrefs` 同落 `scnu_prefs`，不引入第二套存储。
 */
object RecentFeatures {
    private const val PREFS = "scnu_prefs"

    /** 设备级偏好键（本机记录，不上传、不跨账号同步）。 */
    const val KEY = "feature_recent_v1"

    /** 最近使用最多 3 项（§3.3）。 */
    const val LIMIT = 3

    /**
     * 读取最近使用，按 [allowed]（目录当前可见 route）过滤。
     * 最近使用只做展示，不参与顺序 / 显隐计算。
     */
    fun load(ctx: Context, allowed: Collection<String>): List<String> =
        sanitize(runCatching { prefs(ctx).getString(KEY, null) }.getOrNull(), allowed)

    /**
     * 记录一次打开：置顶、去重、只留 [LIMIT] 条。
     * [route] 不在 [allowed] 内（目录里不存在 / 不在当前可见集合）时不写入。
     */
    fun record(ctx: Context, route: String, allowed: Collection<String>): List<String> {
        if (route !in allowed) return load(ctx, allowed)
        val raw = runCatching { prefs(ctx).getString(KEY, null) }.getOrNull()
        val merged = buildString {
            append(route)
            if (!raw.isNullOrBlank()) {
                append(',')
                append(raw)
            }
        }
        val next = sanitize(merged, allowed)
        runCatching {
            prefs(ctx).edit().putString(KEY, next.joinToString(",")).apply()
        }
        return next
    }

    /** 清空记录（预留：页面暂不暴露清空入口，便于后续「清除最近使用」）。 */
    fun clear(ctx: Context) {
        runCatching { prefs(ctx).edit().remove(KEY).apply() }
    }

    /**
     * 纯函数（供 JVM 单测直接覆盖）：未知 route 丢弃 → 重复去重保首个 → 截断到 [limit]。
     * 空串 / 只有逗号 / null 都得到空列表。
     */
    fun sanitize(raw: String?, allowed: Collection<String>, limit: Int = LIMIT): List<String> =
        raw.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it in allowed }
            .distinct()
            .take(limit)

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
