package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import android.content.SharedPreferences

/**
 * 功能目录的显示顺序 + 隐藏集合（设备级 UI 偏好，与主题模式同落 `scnu_prefs`）。
 *
 * - 顺序：[KEY]（`feature_order_v1`，兼容旧版本只写过顺序的偏好）；
 * - 隐藏：[KEY_HIDDEN]（`feature_hidden_v1`，2026-11 新增，旧数据没有这个键 = 无隐藏）。
 *
 * 只存 route：标题 / 图标 / 路由仍由 [FeatureCatalog] 唯一提供，所以新增条目不需要迁移——
 * 旧顺序读出来后自动把未知 route 丢掉、把新条目按默认序追加到末尾，长度恒等于默认序。
 *
 * 任何偏好损坏（null / 空串 / 非法字符 / 读取异常）都回退到默认序 + 空隐藏集，
 * 不允许因为偏好损坏让入口消失。
 */
data class FeatureOrderState(
    /** 完整顺序（含隐藏项）；首页网格 / 全部功能列表用 [visible]。 */
    val order: List<String>,
    /** 隐藏集合；全部功能编辑态仍要展示这些行并标「已隐藏」。 */
    val hidden: Set<String>,
) {
    val visible: List<String>
        get() = order.filterNot { it in hidden }
}

object FeatureOrder {
    private const val PREFS = "scnu_prefs"

    /** 顺序键（旧版本已存在，读取兼容）。 */
    const val KEY = "feature_order_v1"

    /** 隐藏键（2026-11 新增）。 */
    const val KEY_HIDDEN = "feature_hidden_v1"

    /**
     * 读取顺序（含隐藏项），并按 [defaults] 补齐 / 过滤。
     *
     * 优先级：未知丢弃 → 重复去重保首个 → 缺失按默认序追加 → 异常回默认。
     */
    fun load(ctx: Context, defaults: List<String>): List<String> =
        loadState(ctx, defaults).order

    /**
     * 只取隐藏集合（未知项、已从目录移除的 route 一并丢弃）。
     *
     * 目录默认取 [FeatureCatalog.defaultRoutes]（已按研究生闸门过滤），
     * 保证 `features` 页不把不存在的 route 当作隐藏项。
     */
    fun hidden(ctx: Context): Set<String> = hidden(ctx, FeatureCatalog.defaultRoutes(ctx))

    /** 只取隐藏集合（未知项、已从目录移除的 route 一并丢弃）。 */
    fun hidden(ctx: Context, defaults: List<String>): Set<String> =
        loadState(ctx, defaults).hidden

    /** 顺序 + 隐藏集合一起读；两个键分别容错，互不影响。 */
    fun loadState(ctx: Context, defaults: List<String>): FeatureOrderState {
        val savedOrder = runCatching { prefs(ctx).getString(KEY, null) }.getOrNull()
        val savedHidden = runCatching { prefs(ctx).getString(KEY_HIDDEN, null) }.getOrNull()
        return sanitize(savedOrder, savedHidden, defaults)
    }

    /** 拖拽结束 / 无障碍「上移·下移」后落盘顺序；不触碰隐藏集合。 */
    fun save(ctx: Context, order: List<String>) {
        runCatching { prefs(ctx).edit().putString(KEY, order.joinToString(",")).apply() }
    }

    /** 只落隐藏集合；不触碰顺序（`features` 编辑态逐项切换显隐时用）。 */
    fun saveHidden(ctx: Context, hidden: Set<String>) {
        val cleaned = hidden.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        runCatching {
            prefs(ctx).edit().putString(KEY_HIDDEN, cleaned.joinToString(",")).apply()
        }
    }

    /** 顺序 + 隐藏一起保存（全部功能编辑态的「保存」走这里）。 */
    fun saveState(ctx: Context, state: FeatureOrderState) {
        runCatching {
            prefs(ctx).edit()
                .putString(KEY, state.order.joinToString(","))
                .putString(KEY_HIDDEN, state.hidden.joinToString(","))
                .apply()
        }
    }

    /** 恢复默认：删掉两个键，下次读取即默认序 + 无隐藏。 */
    fun reset(ctx: Context) {
        runCatching { prefs(ctx).edit().remove(KEY).remove(KEY_HIDDEN).apply() }
    }

    /** 只恢复隐藏集合（顺序保留）。 */
    fun resetHidden(ctx: Context) {
        runCatching { prefs(ctx).edit().remove(KEY_HIDDEN).apply() }
    }

    /**
     * 纯校验（供 JVM 单测直接覆盖）：
     * 未知 route 丢弃、重复去重保首个、缺失按 [defaults] 顺序追加；隐藏集合同样只保留已知项。
     */
    fun sanitize(
        savedOrder: String?,
        savedHidden: String?,
        defaults: List<String>,
    ): FeatureOrderState {
        val allowed = defaults.toSet()
        val kept = savedOrder.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it in allowed }
            .distinct()
        val order = kept + defaults.filterNot { it in kept }
        val hidden = savedHidden.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it in allowed }
            .toSet()
        return FeatureOrderState(order = order, hidden = hidden)
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** 把 [from] 位置的元素移到 [to]；拖拽与无障碍动作共用同一套重排语义。 */
fun <T> List<T>.move(from: Int, to: Int): List<T> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
