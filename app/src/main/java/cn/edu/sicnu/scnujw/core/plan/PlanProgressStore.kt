package cn.edu.sicnu.scnujw.core.plan

import android.content.Context

/**
 * 培养计划里「我修到哪了」的本机存储。
 *
 * 归属按**学号**隔离（键 `plan_progress_v1:<学号>`，没有学号时用 `plan_progress_v1:local`）。
 * 2.1.2 及以前是设备级单键 `plan_progress_v1`，换号会把上一个人的手录记录带过去；
 * 首次读取时若新键为空而旧键有值，一次性迁移后删掉旧键。
 *
 * 这里只存**用户手录**的部分。教务拉回来的成绩与学分由 `JwPlanBridge` 每次现算，不落这个键 ——
 * 两边混存会让「教务说不及格、本机说已通过」这种矛盾长期留在盘上。
 *
 * 容错口径（与 `FeatureOrder` / `HomeCardPrefs` 一致）：
 *  - 读失败 / JSON 坏 / 未知课程 id → 丢弃，不让一条脏数据把整页打回空白；
 *  - 状态值非法 → 回落 `PENDING`；
 *  - 写入用 `apply()`，不阻塞主线程。
 */
object PlanProgressStore {
    private const val PREFS = "scnu_prefs"

    /** `文件结构.md §11` 的键名前缀，新增键必须同步写文档。 */
    const val KEY = "plan_progress_v1"

    /** 2.1.2 及以前的设备级旧键，只用于一次性迁移。 */
    private const val LEGACY_KEY = KEY

    /** 键的拼法单独抽出来：单测锁住「按学号隔离、无学号落 local」。 */
    internal fun keyOf(owner: String?): String =
        "$KEY:" + (owner?.trim()?.takeIf { it.isNotEmpty() } ?: "local")

    /**
     * 读本机手录。
     *
     * @param knownIds 只保留这些课程 id；传 null 表示「还不知道用哪份方案」，先全量读出来
     *   （合成方案是从学习进度现算的，课程 id 就是教务课程代码，按内置方案过滤会把手录记录全丢掉）。
     */
    fun load(
        ctx: Context,
        owner: String? = null,
        knownIds: Set<String>? = null,
    ): Map<String, CourseProgress> {
        val prefs = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }.getOrNull()
            ?: return emptyMap()
        val key = keyOf(owner)
        val raw = runCatching { prefs.getString(key, null) }.getOrNull()
            ?: takeOver(prefs, key, LEGACY_KEY)
            // 管理员本地测试模式里录过进度（无学号 → :local），登录后入学号键，先搬过去
            ?: keyOf(null).takeIf { it != key }?.let { takeOver(prefs, key, it) }

        val decoded = CurriculumRepository.decodeProgress(raw)
        if (decoded.isEmpty()) return emptyMap()
        return if (knownIds == null) decoded else decoded.filterKeys { it in knownIds }
    }

    /** 把 [sourceKey] 的值搬到 [targetKey]。只搬一次，搬完删源键，避免下个账号再读一遍。 */
    private fun takeOver(
        prefs: android.content.SharedPreferences,
        targetKey: String,
        sourceKey: String,
    ): String? {
        if (targetKey == sourceKey) return null
        val legacy = runCatching { prefs.getString(sourceKey, null) }.getOrNull() ?: return null
        runCatching {
            prefs.edit().putString(targetKey, legacy).remove(sourceKey).apply()
        }
        return legacy
    }

    fun save(
        ctx: Context,
        progress: Map<String, CourseProgress>,
        owner: String? = null,
    ) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(keyOf(owner), CurriculumRepository.encodeProgress(progress))
                .apply()
        }
    }

    fun clear(ctx: Context, owner: String? = null) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(keyOf(owner))
                .apply()
        }
    }
}
