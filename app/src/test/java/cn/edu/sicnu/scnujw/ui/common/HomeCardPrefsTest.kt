package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页五张快捷卡的纯校验（PAGE_LAYOUTS §1.4 / §9.3「HomeCardPrefs」）。
 *
 * 2.2.2：图书馆卡去掉了（图书馆整族收进「图书馆服务」子页），默认序从六张变五张；
 * 旧偏好里残留的 `libic` 必须被白名单直接丢掉，不能当成未知项崩掉或补回来。
 *
 * 只覆盖不碰 Context 的 [HomeCardPrefs.sanitize] / [HomeCardPrefs.encode]；
 * load / save / reset 需要 SharedPreferences，归 Robolectric 或真机验证。
 */
class HomeCardPrefsTest {

    private val defaultOrder =
        listOf("shower", "pickup", "vcard", "wsl/electricity", "water")

    /** 旧偏好里没有 water；sanitize 会把它补到末尾。 */
    private fun ids(vararg items: String): List<String> = items.toList() + "water"

    @Test
    fun `空偏好回默认顺序且五张全显示`() {
        assertEquals(HomeCardState(defaultOrder, emptySet()), HomeCardPrefs.sanitize(null))
        assertEquals(HomeCardPrefs.defaults, HomeCardPrefs.sanitize(""))
        assertEquals(defaultOrder, HomeCardPrefs.sanitize(null).visible)
        assertEquals(defaultOrder, HomeCardPrefs.defaultOrder)
        assertEquals(HomeCardPrefs.defaultOrder, HomeCardPrefs.cards)
    }

    @Test
    fun `未知项丢弃且缺失卡片仍补齐`() {
        val got = HomeCardPrefs.sanitize("unknown,libic")
        // libic 已不在目录里（2.2.2 移出首页），和 unknown 一样被丢掉；
        // 全部被丢掉之后等于「空偏好」→ 直接回默认序（「缺卡插到淋浴之后」那条迁移
        // 只对「已存有至少一张卡」的顺序生效）。
        assertEquals(defaultOrder, got.order)
        assertEquals(emptySet<String>(), got.hidden)
        assertEquals(got.order, got.visible)
    }

    @Test
    fun `重复项去重且先出现的可见性生效`() {
        assertEquals(
            HomeCardState(defaultOrder, emptySet()),
            HomeCardPrefs.sanitize("libic,-libic"),
        )
        assertEquals(
            HomeCardState(
                ids("shower", "pickup", "vcard", "wsl/electricity"),
                setOf("shower"),
            ),
            HomeCardPrefs.sanitize("-shower,shower"),
        )
    }

    @Test
    fun `隐藏集合只保留已知卡片且至少保留一张可见`() {
        val allHidden = HomeCardPrefs.sanitize("-shower,-libic,-wsl/electricity")
        assertEquals(defaultOrder, allHidden.order)
        // 旧偏好隐藏了三张旧卡：libic 被丢弃，新加的一卡通与饮水仍可见
        assertEquals(setOf("shower", "wsl/electricity"), allHidden.hidden)
        assertEquals(listOf("pickup", "vcard", "water"), allHidden.visible)

        val oneVisible = HomeCardPrefs.sanitize("-shower,libic,wsl/electricity")
        assertEquals(setOf("shower"), oneVisible.hidden)
        assertEquals(
            listOf("pickup", "vcard", "wsl/electricity", "water"),
            oneVisible.visible,
        )

        val unknownHidden = HomeCardPrefs.sanitize("shower,-unknown")
        assertEquals(emptySet<String>(), unknownHidden.hidden)
        assertEquals(defaultOrder, unknownHidden.order)
    }

    @Test
    fun `顺序键里的 - 前缀表示隐藏并忽略空白`() {
        val got = HomeCardPrefs.sanitize(" -wsl/electricity , shower ")
        assertEquals(
            ids("wsl/electricity", "shower", "pickup", "vcard"),
            got.order,
        )
        assertEquals(setOf("wsl/electricity"), got.hidden)
    }

    @Test
    fun `独立隐藏键只接受已知 route`() {
        val got = HomeCardPrefs.sanitize(null, "wsl/electricity, unknown, -shower, libic")
        assertEquals(defaultOrder, got.order)
        // 隐藏键是裸 route 列表，带 - 前缀的写法不是合法 route；libic 已不在目录里
        assertEquals(setOf("wsl/electricity"), got.hidden)
        assertEquals(
            listOf("shower", "pickup", "vcard", "water"),
            got.visible,
        )
    }

    @Test
    fun `独立隐藏键覆盖全隐藏时仍留一张可见`() {
        val got = HomeCardPrefs.sanitize(
            "shower,wsl/electricity",
            "shower,wsl/electricity",
        )
        // 已存有 shower / wsl/electricity；pickup 与 vcard 按迁移规则插到淋浴之后。
        assertEquals(
            ids("shower", "pickup", "vcard", "wsl/electricity"),
            got.order,
        )
        assertEquals(setOf("shower", "wsl/electricity"), got.hidden)
        assertEquals(listOf("pickup", "vcard", "water"), got.visible)
    }

    @Test
    fun `旧偏好缺 pickup 时插到热水之后`() {
        assertEquals(
            ids("shower", "pickup", "vcard", "wsl/electricity"),
            HomeCardPrefs.sanitize("shower,wsl/electricity").order,
        )
        assertEquals(
            ids("shower", "pickup", "vcard", "wsl/electricity"),
            HomeCardPrefs.sanitize("shower").order,
        )
        assertEquals(
            ids("shower", "pickup", "vcard", "wsl/electricity"),
            HomeCardPrefs.sanitize("shower,pickup,wsl/electricity").order,
        )
    }

    @Test
    fun `旧偏好缺 vcard 时插到 pickup 之后`() {
        assertEquals(
            ids("shower", "wsl/electricity", "pickup", "vcard"),
            HomeCardPrefs.sanitize("shower,wsl/electricity,pickup").order,
        )
        assertEquals(
            ids("pickup", "vcard", "shower", "wsl/electricity"),
            HomeCardPrefs.sanitize("pickup").order,
        )
    }

    @Test
    fun `encode 过滤未知与重复并带隐藏前缀`() {
        assertEquals(
            "shower,pickup,vcard,-wsl/electricity,water",
            HomeCardPrefs.encode(HomeCardState(defaultOrder, setOf("wsl/electricity"))),
        )
        assertEquals(
            "shower",
            HomeCardPrefs.encode(
                HomeCardState(listOf("libic", "libic", "nope", "shower"), emptySet()),
            ),
        )
        assertEquals(
            "shower,pickup,vcard,wsl/electricity,water",
            HomeCardPrefs.encode(HomeCardState(defaultOrder, setOf("nope"))),
        )
    }

    @Test
    fun `encode 与 sanitize 往返后仍满足契约`() {
        val state = HomeCardState(
            order = listOf("wsl/electricity", "vcard", "shower", "pickup"),
            hidden = setOf("shower"),
        )
        val decoded = HomeCardPrefs.sanitize(HomeCardPrefs.encode(state))
        // 旧偏好没有 water：往返后按契约补到末尾
        assertEquals(state.order + "water", decoded.order)
        assertEquals(state.hidden, decoded.hidden)
        assertEquals(listOf("wsl/electricity", "vcard", "pickup", "water"), decoded.visible)
    }

    @Test
    fun `任何损坏输入都补齐五张且至少一张可见`() {
        val raws = listOf(
            null, "", " ", ",", ",,", "unknown", "-unknown", "-", "--shower",
            "shower,shower,-shower", "-shower,-wsl/electricity", " , -wsl/electricity , ",
        )
        for (raw in raws) {
            val got = HomeCardPrefs.sanitize(raw, null)
            val where = "raw=$raw got=$got"
            assertEquals(where, HomeCardPrefs.defaultOrder.toSet(), got.order.toSet())
            assertEquals(where, HomeCardPrefs.defaultOrder.size, got.order.size)
            assertEquals(where, got.order.distinct(), got.order)
            assertTrue(where, got.visible.isNotEmpty())
            assertTrue(where, got.hidden.all { it in HomeCardPrefs.defaultOrder })
        }
        assertNull(HomeCardPrefs.sanitize("shower").hidden.firstOrNull())
    }
}
