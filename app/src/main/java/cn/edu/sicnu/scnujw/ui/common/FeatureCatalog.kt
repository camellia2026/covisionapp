package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Class
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.ui.graphics.vector.ImageVector
import cn.edu.sicnu.scnujw.ui.zhxg.ZHXG_ENTRIES

/**
 * 站内功能入口：图标 + 名称 + route。名称即入口名（名词，不写能力清单）。
 *
 * 2026-11 起由 [FeatureCatalog] 独占：首页 4×2 网格、全部功能页、「我的」个性化入口
 * 都从这里取，页面里不得再各写一份标题 / 图标 / 路由。
 */
data class FeatureTile(val label: String, val icon: ImageVector, val route: String)

/**
 * 功能目录唯一来源。
 *
 * - [tiles] 的列表顺序就是默认顺序（`FeatureOrder` 只存 route，不存标题/图标）；
 * - 智慧学工条目继续来自 [ZHXG_ENTRIES]，不在这里复制一遍；
 * 首页网格（[visibleTiles]）与「全部功能」（[defaultRoutes]）共用同一份目录。
 *
 * 新增 / 调整入口只改本文件，不写偏好迁移：`FeatureOrder` 会丢掉旧顺序里的未知 route、
 * 去重、把新条目按默认序追加到末尾。
 */
object FeatureCatalog {

    val tiles: List<FeatureTile> = listOf(
        FeatureTile("川师微生活", Icons.Filled.Storefront, "wsl"),
        FeatureTile("全校班级课表", Icons.Filled.Class, "classtable"),
        FeatureTile("教室占用", Icons.Filled.MeetingRoom, "roomoccupancy"),
        FeatureTile("空闲教室", Icons.Filled.Schedule, "roomfree"),
        FeatureTile("学习进度", Icons.Filled.School, "progress"),
        FeatureTile("QQ频道", Icons.Filled.Search, "qqchannel"),
        // 2.1.9：待办全功能页（首页「今日待办」双击也能进）
        FeatureTile("待办", Icons.Filled.TaskAlt, "todo"),
        FeatureTile("选课结果", Icons.Filled.Checklist, "elect"),
        FeatureTile("校历", Icons.Filled.CalendarMonth, "calendar"),
        // 桌面小部件示例页：两种课程卡预览 + 添加方式说明
        FeatureTile("桌面小部件", Icons.Filled.Dashboard, "widgets"),
        // 2026-11 文案：界面统一用「淋浴」，不再写旧词「热水」（UI_DESIGN §5）
        FeatureTile("淋浴", Icons.Filled.Shower, "shower"),
        FeatureTile("打印证明", Icons.Filled.Print, "proof"),
        // 图书馆服务（2.2.2）：空位 / 座位预约 / 我的预约 / 违约 / 通知 / 网页版收成一个子页
        FeatureTile("图书馆服务", Icons.AutoMirrored.Filled.MenuBook, "library"),
        // 快递取件（2.2.2 起由「身份码」改名）：六家渠道，官方页面承载 + 深链，不保存包裹原文
        FeatureTile("快递取件", Icons.Filled.Inventory2, "pickup"),
        // 住理饮水：登录后扫码/手输设备号，出水是计费写操作（ui/zhuli）
        FeatureTile("饮水", Icons.Filled.LocalDrink, "water"),
    ) + ZHXG_ENTRIES.map { FeatureTile(it.label, it.icon, it.route) }

    /** 默认顺序（route 列表，含当前账号可能不可见的项）；也是 `FeatureOrder.load` 的默认值来源。 */
    val routes: List<String> = tiles.map { it.route }

    /**
     * 只对管理员开放的入口。
     *
     * 判定走 [AdminGate.visible]，与「我的 → 调试」那组入口同一条口径
     * （云端账号 role == admin 或本地管理员测试模式）。
     *
     * | route | 为什么 |
     * |---|---|
     * | `classtable` | 全校所有班级的课表，是给管理员核对课表用的（2.2.15） |
     * | `shower` / `water` | 2.2.18：淋浴与住理饮水还没打磨好，先不对普通用户开放 |
     *
     * 一卡通（`wallet`）不在本目录里 —— 它是 `ServiceCatalog` 的 life 条目，
     * 那一份有自己的 `ADMIN_ONLY_ROUTES`。两处要一起改，别只改一边。
     */
    private val ADMIN_ONLY_ROUTES: Set<String> = setOf("classtable", "shower", "water")

    /**
     * 当前账号可见的入口（按默认序）。
     *
     * 2.2.15：除了原有的研究生闸门（这里目前不分型，保留签名给后续），
     * 还要剔除 [ADMIN_ONLY_ROUTES] —— 按 [AdminGate] 判定。
     */
    fun visibleTiles(ctx: Context): List<FeatureTile> {
        val visible = visibleRoutes(ctx).toHashSet()
        return tiles.filter { it.route in visible }
    }

    /**
     * 当前账号的默认路线顺序：与 [visibleTiles] 同一份过滤结果。
     * `FeatureOrder` / `features` 页用它做缺项补齐与未知项过滤。
     */
    fun defaultRoutes(ctx: Context): List<String> = visibleRoutes(ctx)

    fun byRoute(route: String): FeatureTile? = tiles.firstOrNull { it.route == route }

    /**
     * 当前账号可见的 route 顺序；纯函数版本供 JVM 单测直接覆盖。
     * [tilesFor] / [visibleTiles] / [defaultRoutes] 都从这一处派生。
     */
    fun routesFor(
        @Suppress("UNUSED_PARAMETER") isGraduate: Boolean,
        admin: Boolean = true,
    ): List<String> = routes.filter { admin || it !in ADMIN_ONLY_ROUTES }

    /** 与 [routesFor] 同一份过滤结果，顺序不变；首页网格与全部功能页共用。 */
    fun tilesFor(
        @Suppress("UNUSED_PARAMETER") isGraduate: Boolean,
        admin: Boolean = true,
    ): List<FeatureTile> {
        val allowed = routesFor(isGraduate, admin).toHashSet()
        return tiles.filter { it.route in allowed }
    }

    /**
     * 实际可见的 route 列表。
     *
     * 每次调用都问一次 [AdminGate.visible] —— 它读的是本地缓存的云端 role
     * （`CloudSessionStore.isAdmin`）与构建期常量，不发网络请求、不碰高考验性 IO，
     * 可以安全地在重组里调用（`FeaturesScreen` 用 `remember(ctx)` 缓存一次）。
     */
    private fun visibleRoutes(ctx: Context): List<String> {
        val admin = runCatching { AdminGate.visible(ctx) }.getOrDefault(false)
        return routes.filter { admin || it !in ADMIN_ONLY_ROUTES }
    }
}
