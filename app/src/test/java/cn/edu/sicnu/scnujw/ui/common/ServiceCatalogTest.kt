package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务清单（2.2.5）。«我的» 与 «生活广场» 读同一份，所以这里钉住三件事：
 * route 唯一、每个入口要么有 route 要么有 url、外链项的 url 是 https。
 */
class ServiceCatalogTest {

    private val all = ServiceCatalog.life + ServiceCatalog.school + ServiceCatalog.wsl

    @Test
    fun `每个入口要么有站内路由，要么有外链，不会两者皆空`() {
        all.forEach { e ->
            assertTrue("${e.label} 既没有 route 也没有 url", e.route != null || e.url != null)
            // 也不会两者都有（那会让点击行为含糊）
            assertFalse("${e.label} 同时有 route 与 url", e.route != null && e.url != null)
        }
    }

    @Test
    fun `外链一律是 https`() {
        all.filter { it.url != null }.forEach {
            assertTrue("${it.label} 的外链不是 https：${it.url}", it.url!!.startsWith("https://"))
        }
    }

    @Test
    fun `同一份清单里 route 不重复`() {
        listOf(ServiceCatalog.life, ServiceCatalog.school, ServiceCatalog.wsl).forEach { list ->
            val routes = list.mapNotNull { it.route }
            assertEquals(routes.size, routes.distinct().size)
        }
    }

    @Test
    fun `生活服务含淋浴取件一卡通电费饮水`() {
        val routes = ServiceCatalog.life.mapNotNull { it.route }
        listOf("shower", "pickup", "wallet", "wsl/electricity", "water").forEach {
            assertTrue("生活服务缺少 $it", it in routes)
        }
    }

    @Test
    fun `川师微生活自带四个原生子块，且不再出现在学校服务里`() {
        val wsl = ServiceCatalog.wsl.mapNotNull { it.route }
        listOf("wsl", "wsl/electricity", "wsl/seat", "wsl/repair", "wsl/supervision").forEach {
            assertTrue("微生活板块缺少 $it", it in wsl)
        }
        // 2.2.5：微生活整族从「学校服务」移出（避免两处入口）
        assertFalse(ServiceCatalog.school.any { it.route == "wsl" })
    }

    /**
     * 2.2.8：广场两份清单与「我的」页脱钩（用户要求只改广场），所以这里钉的是
     * 「广场该有什么、不该有什么」，而不是「谁是谁的派生」。
     */
    @Test
    fun `广场校园生活：快递取件第一，且不含搬走的四项`() {
        val plaza = ServiceCatalog.campusPlaza
        assertEquals("快递取件", plaza.first().label)
        val keys = plaza.map { it.route ?: it.url }
        assertEquals("广场校园生活有重复入口", keys.size, keys.distinct().size)
        // 搬去「川师微生活」或直接去掉的四项
        listOf("features", "library", "zhxg_holiday", "wallet").forEach {
            assertFalse("校园生活不该再有 $it", it in keys)
        }
        // 微生活大厅本身不进这一栏（它自己是一栏）。
        // 注意「宿舍电费」的 route 是 `wsl/electricity` —— 它走的是微生活后端的接口，
        // 但入口语义是生活服务，一直留在这一栏里，不要按前缀一刀切。
        assertFalse(plaza.any { it.route == "wsl" })
    }

    @Test
    fun `广场校园生活：新加的四条都在`() {
        val routes = ServiceCatalog.campusPlaza.mapNotNull { it.route }
        listOf("calendar", "widgets", "proof", "qqchannel").forEach {
            assertTrue("校园生活缺少 $it", it in routes)
        }
    }

    @Test
    fun `广场川师微生活：五个子块之后接图书馆一卡通学习进度假期登记`() {
        val plaza = ServiceCatalog.wslPlaza
        val routes = plaza.mapNotNull { it.route }
        listOf("wsl", "wsl/electricity", "wsl/seat", "wsl/repair", "wsl/supervision").forEach {
            assertTrue("微生活缺少 $it", it in routes)
        }
        // 四个新搬来的入口，顺序也钉住（用户点名「放到川师微生活」）
        assertEquals(
            listOf("library", "wallet", "progress", "zhxg_holiday"),
            routes.takeLast(4),
        )
        assertEquals("微生活清单有重复入口", routes.size, routes.distinct().size)
    }

    @Test
    fun `广场独有入口的标题图标来自 FeatureCatalog`() {
        // 这几条的 title/icon 不在本文件里写第二份，必须能在功能目录里找到同 route 的条目。
        listOf("calendar", "widgets", "proof", "qqchannel", "progress").forEach { route ->
            val entry = ServiceCatalog.wslPlaza.firstOrNull { it.route == route }
                ?: ServiceCatalog.campusPlaza.first { it.route == route }
            val tile = FeatureCatalog.byRoute(route)
            assertTrue("FeatureCatalog 里没有 $route", tile != null)
            assertEquals(tile!!.label, entry.label)
            assertEquals(tile.icon, entry.icon)
        }
    }

    @Test
    fun `广场两份清单的每条都有非空 hint`() {
        (ServiceCatalog.campusPlaza + ServiceCatalog.wslPlaza).forEach {
            assertTrue("${it.label} 缺少 hint", it.hint.isNotBlank())
        }
    }

    @Test
    fun `每个入口都有非空 hint（广场卡片会用它做副标题）`() {
        all.forEach { assertTrue("${it.label} 缺少 hint", it.hint.isNotBlank()) }
    }

    /* ─────────────────── 管理员专属（2.2.18）─────────────────── */

    @Test
    fun `非管理员看不到 淋浴 一卡通 住理饮水`() {
        val hidden = setOf("shower", "wallet", "water")
        listOf(
            "life" to ServiceCatalog.life,
            "campusPlaza" to ServiceCatalog.campusPlaza,
            "wslPlaza" to ServiceCatalog.wslPlaza,
        ).forEach { (name, list) ->
            val visible = ServiceCatalog.visible(list, admin = false)
            val routes = visible.mapNotNull { it.route }.toSet()
            hidden.forEach { route ->
                assertFalse("$name 非管理员不该看到 $route", route in routes)
            }
        }
    }

    @Test
    fun `管理员看到的与清单本体完全一致`() {
        // 过滤只在渲染层发生，清单本体不动 —— 两套清单必然漂移（2.2.5 的教训）。
        listOf(
            ServiceCatalog.life,
            ServiceCatalog.school,
            ServiceCatalog.wsl,
            ServiceCatalog.campusPlaza,
            ServiceCatalog.wslPlaza,
        ).forEach { list ->
            assertEquals(list, ServiceCatalog.visible(list, admin = true))
            assertEquals(list.size, ServiceCatalog.visible(list, admin = true).size)
        }
    }

    @Test
    fun `isAdminOnly 只认那三条路由`() {
        assertTrue(ServiceCatalog.isAdminOnly("shower"))
        assertTrue(ServiceCatalog.isAdminOnly("wallet"))
        assertTrue(ServiceCatalog.isAdminOnly("water"))
        assertFalse(ServiceCatalog.isAdminOnly("pickup"))
        assertFalse(ServiceCatalog.isAdminOnly(null))
    }
}
