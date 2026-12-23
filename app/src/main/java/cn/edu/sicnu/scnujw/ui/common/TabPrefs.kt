package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Route
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 可进底栏中间槽的一个页面级目的地（标签固定 2–4 个汉字，不带副标题 / 计数）。
 *
 * [selectedIcon] 默认与 [icon] 相同；需要「选中变实心」的图标在这里给两份。
 */
data class TabItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)

/**
 * 底栏中间槽的 route 顺序（设备级 UI 偏好，与主题模式同落 `scnu_prefs`）。
 *
 * 结构：首页固定第 1、我的固定最后，中间槽从 [catalog] 的页面级目的地里选。
 * **2.1.9 起不再限定 5 槽**：中间槽可以是 [MIN_SLOTS]..[MAX_SLOTS] 个，
 * 编辑页改成「勾选即加入 / 取消即移除」，不再是「3 槽互换」。
 *
 * 读取规则（PAGE_LAYOUTS §1.4）：未知 route 丢弃、重复去重保首个、结果为空时回默认序、
 * 多余项按当前顺序截到 [MAX_SLOTS]。**不再补满到固定个数** —— 用户删到只剩 1 个就是 1 个。
 * 2.0.x 存下的 `schedule,scores,exams` 会全部被判为未知项并回落到新默认序，不需要迁移代码。
 */
object TabPrefs {
    private const val PREFS = "scnu_prefs"

    /** PAGE_LAYOUTS §1.4 的键名。 */
    const val KEY = "tab_prefs_v1"

    /** 中间槽下限：至少留一个，底栏不能只剩首页和我的。 */
    const val MIN_SLOTS = 1

    /** 中间槽上限：再加就超过 6 项，底栏按不动了。 */
    const val MAX_SLOTS = 4

    /** 目录的渲染元信息（顺序即编辑页展示顺序，也是 [catalog] 的唯一来源）。 */
    val items: List<TabItem> = listOf(
        // 2.1.0：底栏从「教务工具集」改为「成长工具集」。课表并入首页，成绩/考试降级到
        // 「我的 → 学校服务」，图书馆/微生活/全部功能同样走「我的」。
        TabItem("plan", "培养计划", Icons.Filled.Route),
        TabItem("competitions", "竞赛指南", Icons.Filled.EmojiEvents),
        TabItem("ai", "AI 助手", AiIcons.Sparkles),
        // 2.2.5：生活广场开放进底栏目录（用户在「编辑底栏」自己勾）。
        // **不加进 UNDERGRAD_DEFAULTS** —— 老用户升级后底栏不该凭空空出一格。
        TabItem("plaza", "生活广场", Icons.Filled.Forum),
    )

    /** 可选目录 route（顺序与 [items] 一致）。 */
    val catalog: List<String> = items.map { it.route }

    private val UNDERGRAD_DEFAULTS = listOf("plan", "competitions", "ai")

    /** 默认中间槽（当前账号）。 */
    fun defaults(ctx: Context): List<String> = defaultsFor(false)

    /** 当前账号可选目录（带标签 / 图标），供 `edit_tabs` 编辑页直接渲染。 */
    fun itemsFor(ctx: Context): List<TabItem> = catalogFor(false)

    /** 当前账号可选目录。 */
    fun catalogFor(@Suppress("UNUSED_PARAMETER") isGraduate: Boolean): List<TabItem> = items

    fun byRoute(route: String): TabItem? = items.firstOrNull { it.route == route }

    /**
     * 默认中间槽（均已在目录内，个数在 [MIN_SLOTS]..[MAX_SLOTS] 之间）。
     *
     * 2.2.5 起**只取 [UNDERGRAD_DEFAULTS]**，不再「顺手把目录里其余的补在末尾」。
     * 为什么改：`plaza` 进了目录但默认不该占一格 —— 老用户升级后底栏多出一项是明确的体验倒退。
     * 目录里其余项由用户在「编辑底栏」自己勾。
     */
    fun defaultsFor(@Suppress("UNUSED_PARAMETER") isGraduate: Boolean): List<String> {
        val allowed = catalog.toSet()
        return UNDERGRAD_DEFAULTS.filter { it in allowed }.distinct().take(MAX_SLOTS)
    }

    /** 当前账号的中间槽；偏好损坏在这里收口。 */
    fun load(ctx: Context): List<String> = load(ctx, false)

    fun load(ctx: Context, isGraduate: Boolean): List<String> {
        val raw = runCatching { prefs(ctx).getString(KEY, null) }.getOrNull()
        return sanitize(raw, isGraduate)
    }

    /**
     * 保存中间槽。只落 route；写入前做最基本的清洗（空白 / 未知 / 重复 / 超过上限），
     * 不做账号过滤——未知 route 在读取时由 [sanitize] 统一丢弃。
     */
    fun save(ctx: Context, routes: List<String>) {
        val cleaned = sanitize(routes.joinToString(","), false)
        runCatching {
            prefs(ctx).edit().putString(KEY, cleaned.joinToString(",")).apply()
        }
    }

    /** 恢复默认（当前账号）：写入并返回默认中间槽。 */
    fun reset(ctx: Context): List<String> = reset(ctx, false)

    /** 恢复默认：写入并返回默认中间槽。 */
    fun reset(ctx: Context, isGraduate: Boolean): List<String> {
        val defaults = defaultsFor(isGraduate)
        save(ctx, defaults)
        return defaults
    }

    /**
     * 勾选 / 取消一个目录项，返回新的中间槽列表（纯函数，供编辑页与单测共用）。
     *
     *  - 未选 → 追加到末尾；已到 [MAX_SLOTS] 时原样返回（调用方据此提示「最多 4 个」）。
     *  - 已选 → 移除；只剩 [MIN_SLOTS] 个时原样返回（提示「至少保留 1 个」）。
     *  - 目录外的 route 一律忽略。
     */
    fun toggle(slots: List<String>, route: String, isGraduate: Boolean = false): List<String> =
        toggleIn(slots, route, catalogFor(isGraduate).map { it.route })

    /**
     * [toggle] 的纯实现。目录作为参数传进来，单测可以造一个比线上目录更长的清单，
     * 从而覆盖「到上限不再追加」这条分支（线上目录只有 3 项，永远到不了 4）。
     */
    internal fun toggleIn(slots: List<String>, route: String, catalog: List<String>): List<String> {
        if (route !in catalog) return slots
        return if (route in slots) {
            if (slots.size <= MIN_SLOTS) slots else slots.filterNot { it == route }
        } else {
            if (slots.size >= MAX_SLOTS) slots else slots + route
        }
    }

    /**
     * 纯校验（供单测直接覆盖）：未知丢弃 → 去重保首个 → 超过上限截断 → 空结果回默认序。
     * 返回值个数在 [MIN_SLOTS]..[MAX_SLOTS] 之间且全部在 [catalogFor] 内。
     */
    fun sanitize(raw: String?, isGraduate: Boolean): List<String> {
        val allowed = catalogFor(isGraduate).map { it.route }.toSet()
        val kept = raw.orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it in allowed }
            .distinct()
            .take(MAX_SLOTS)
        if (kept.size >= MIN_SLOTS) return kept
        return defaultsFor(isGraduate)
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
