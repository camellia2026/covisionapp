package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import android.content.SharedPreferences

/**
 * 首页快捷卡的顺序与显隐（设备级 UI 偏好，与主题模式同落 `scnu_prefs`）。
 *
 * 卡片 id 直接用目的 route，首页拿它就能跳转：
 * `shower` 淋浴、`pickup` 身份码、`vcard` 一卡通、`libic` 图书馆、`wsl/electricity` 电费、`water` 饮水。
 *
 * 存储格式（单键 [KEY]，PAGE_LAYOUTS §1.4「三张快捷卡顺序 + 隐藏集合」）：
 * 逗号分隔，`route` = 显示，`-route` = 隐藏；顺序即首页从上到下的顺序。
 * 例：`shower,-libic,wsl/electricity`。
 *
 * 读取规则：未知项丢弃、重复去重保首个、缺失补默认、隐藏集合只保留已知项；
 * 至少保留 1 张可见卡（全隐藏时取消第一张的隐藏），首页不允许没有快捷卡。
 * 任何异常都回默认（默认 = 六张全显示，顺序 淋浴 / 身份码 / 一卡通 / 图书馆 / 电费 / 饮水）。
 *
 * 旧偏好一次性迁移：`pickup` 插到淋浴之后；`vcard` 插到身份码之后（没有身份码就插到淋浴之后），
 * 而不是按默认序追加到末尾，避免升级后新卡落在图书馆/电费下面。
 */
data class HomeCardState(
    val order: List<String>,
    val hidden: Set<String>,
) {
    /** 首页实际渲染顺序。 */
    val visible: List<String>
        get() = order.filterNot { it in hidden }
}

object HomeCardPrefs {
    private const val PREFS = "scnu_prefs"

    /** PAGE_LAYOUTS §1.4 的键名。 */
    const val KEY = "home_cards_v1"

    /**
     * 五张快捷卡（列表顺序 = 默认顺序）：淋浴 / 快递取件 / 一卡通 / 电费 / 饮水。
     *
     * 2.2.2 去掉 `libic`（图书馆）：它的空位与预约都收进「图书馆服务」子页，
     * 首页不再单独占一张卡，也不再在首页插一条预约提醒条。旧偏好里的 `libic`
     * 由 [sanitize] 的白名单直接丢掉，不需要迁移代码。
     */
    val defaultOrder: List<String> =
        listOf("shower", "pickup", "vcard", "wsl/electricity", "water")

    /** [defaultOrder] 的别名，兼容既有调用方。 */
    val cards: List<String> get() = defaultOrder

    private const val HIDDEN_PREFIX = "-"

    val defaults: HomeCardState = HomeCardState(order = defaultOrder, hidden = emptySet())

    /** 当前顺序（含隐藏项），已按目录补齐 / 过滤。 */
    fun loadOrder(ctx: Context): List<String> = load(ctx).order

    /** 当前隐藏集合（只含已知卡片）。 */
    fun loadHidden(ctx: Context): Set<String> = load(ctx).hidden

    fun load(ctx: Context): HomeCardState {
        val raw = runCatching { prefs(ctx).getString(KEY, null) }.getOrNull()
        return sanitize(raw)
    }

    /** 只改顺序，保留当前隐藏集合；未知 / 缺项按默认规则校正。 */
    fun saveOrder(ctx: Context, order: List<String>) {
        val hidden = loadHidden(ctx)
        save(ctx, sanitize(order.joinToString(","), hidden.joinToString(",")))
    }

    /** 只改隐藏集合，保留当前顺序；至少保留 1 张可见卡。 */
    fun saveHidden(ctx: Context, hidden: Set<String>) {
        val order = loadOrder(ctx)
        save(ctx, sanitize(order.joinToString(","), hidden.joinToString(",")))
    }

    fun save(ctx: Context, state: HomeCardState) {
        runCatching {
            prefs(ctx).edit().putString(KEY, encode(state)).apply()
        }
    }

    /** 恢复默认：清空隐藏集合并写回默认顺序。 */
    fun reset(ctx: Context): HomeCardState {
        save(ctx, defaults)
        return defaults
    }

    fun encode(state: HomeCardState): String = state.order
        .filter { it in defaultOrder }
        .distinct()
        .joinToString(",") { route ->
            if (route in state.hidden) HIDDEN_PREFIX + route else route
        }

    /**
     * 纯校验（供单测直接覆盖）：
     * 未知丢弃 → 重复去重（先出现的可见性生效）→ 缺失按默认序追加 → 至少 1 张可见。
     */
    fun sanitize(raw: String?): HomeCardState =
        sanitize(raw, savedHidden = null)

    /**
     * 顺序与隐藏分开编码（顺序键不带前缀、隐藏键逗号分隔）时的校验入口；
     * 首页编辑态保存两个独立值时复用同一套规则。
     */
    fun sanitize(rawOrder: String?, savedHidden: String?): HomeCardState {
        val allowed = defaultOrder.toSet()
        val order = mutableListOf<String>()
        val hidden = mutableSetOf<String>()

        rawOrder.orEmpty().split(',').forEach { token ->
            val trimmed = token.trim()
            if (trimmed.isEmpty()) return@forEach
            val isHidden = trimmed.startsWith(HIDDEN_PREFIX)
            val route = if (isHidden) trimmed.removePrefix(HIDDEN_PREFIX).trim() else trimmed
            if (route !in allowed || route in order) return@forEach
            order += route
            if (isHidden) hidden += route
        }

        savedHidden.orEmpty().split(',').forEach { token ->
            val route = token.trim()
            if (route in allowed) hidden += route
        }

        // 一次性迁移：旧偏好里完全没有身份码时，插到淋浴之后（没有淋浴就放最前）。
        // 只对「已存有至少一张卡」的顺序生效，空偏好仍走下面的默认补齐。
        if (order.isNotEmpty() && "pickup" !in order) {
            val showerIndex = order.indexOf("shower")
            order.add(if (showerIndex >= 0) showerIndex + 1 else 0, "pickup")
        }

        // 一卡通同理：优先插到身份码之后；身份码也不在（更旧的偏好）就插到淋浴之后。
        if (order.isNotEmpty() && "vcard" !in order) {
            val pickupIndex = order.indexOf("pickup")
            val showerIndex = order.indexOf("shower")
            val at = when {
                pickupIndex >= 0 -> pickupIndex + 1
                showerIndex >= 0 -> showerIndex + 1
                else -> 0
            }
            order.add(at, "vcard")
        }

        // 缺项补默认（新卡片不会因为旧偏好而不出现）
        defaultOrder.filterNot { it in order }.forEach { order += it }

        // 至少保留 1 张可见：全隐藏属于损坏偏好，取消第一张的隐藏
        if (order.isNotEmpty() && order.all { it in hidden }) {
            hidden -= order.first()
        }
        return HomeCardState(order = order, hidden = hidden.toSet())
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
