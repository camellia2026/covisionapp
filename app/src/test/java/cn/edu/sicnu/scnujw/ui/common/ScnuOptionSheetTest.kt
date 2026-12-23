package cn.edu.sicnu.scnujw.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ScnuOptionSheet` 里**不碰 Compose** 的纯逻辑（§3.6 / §3.8）：
 *  - [ScnuOption.matches]：查询词命中主行 / 次行 / 分组名的规则；
 *  - [buildOptionRows]：分组小标题的插入边界与稳定的行 key。
 *
 * 只测数据推导；弹层渲染、56dp 行高、`selectable` 语义等仍在 UI / 截图验证。
 * 这两个函数为测试从 private 放宽到 internal，行为未改。
 */
class ScnuOptionSheetTest {

    private fun option(
        id: String,
        label: String = id,
        subtitle: String? = null,
        group: String? = null,
    ) = ScnuOption(id = id, label = label, subtitle = subtitle, group = group)

    @Test
    fun `matches 命中主行 次行和分组名`() {
        val o = option("1", label = "高等数学", subtitle = "张三老师", group = "2025-2026 秋")
        assertTrue("主行", o.matches("数学"))
        assertTrue("主行前缀", o.matches("高等"))
        assertTrue("次行", o.matches("张三"))
        assertTrue("分组名", o.matches("2025"))
        assertFalse("都不含", o.matches("英语"))
    }

    @Test
    fun `matches 忽略大小写`() {
        val o = option("1", label = "Math", subtitle = "Prof. Lee", group = "Autumn")
        assertTrue(o.matches("math"))
        assertTrue(o.matches("PROF"))
        assertTrue(o.matches("autumn"))
        assertFalse(o.matches("physics"))
    }

    @Test
    fun `matches 在次行与分组名为空时只看主行`() {
        val o = option("1", label = "全部学期")
        assertFalse(o.matches("2025"))
        assertTrue(o.matches("全部"))
    }

    @Test
    fun `过滤保留原顺序并丢掉不命中项`() {
        val options = listOf(
            option("1", label = "高等数学", group = "理科"),
            option("2", label = "大学英语", subtitle = "外语学院"),
            option("3", label = "线性代数", group = "理科"),
        )
        assertEquals(
            listOf("1", "3"),
            options.filter { it.matches("理科") }.map { it.id },
        )
        assertEquals(
            listOf("2"),
            options.filter { it.matches("外语") }.map { it.id },
        )
    }

    @Test
    fun `buildOptionRows 在分组变化时插入小标题并保留原顺序`() {
        val rows = buildOptionRows(
            listOf(
                option("1", label = "A", group = "大一"),
                option("2", label = "B", group = "大一"),
                option("3", label = "C", group = "大二"),
            ),
        )
        assertEquals(listOf("h:0", "o:0:1", "o:1:2", "h:2", "o:2:3"), rows.map { it.key })
        assertEquals("大一", (rows[0] as SheetRow.Header).title)
        assertEquals("B", (rows[2] as SheetRow.Option).option.label)
        assertEquals("大二", (rows[3] as SheetRow.Header).title)
    }

    @Test
    fun `buildOptionRows 无分组或空白分组不插入标题`() {
        assertTrue(buildOptionRows(emptyList()).isEmpty())

        val rows = buildOptionRows(
            listOf(
                option("1", group = null),
                option("2", group = "   "),
            ),
        )
        assertEquals(listOf("o:0:1", "o:1:2"), rows.map { it.key })
        assertTrue(rows.all { it is SheetRow.Option })
    }

    @Test
    fun `buildOptionRows 重复 id 也生成唯一 key`() {
        val rows = buildOptionRows(listOf(option("dup"), option("dup")))
        assertEquals(listOf("o:0:dup", "o:1:dup"), rows.map { it.key })
        assertEquals(2, rows.map { it.key }.toSet().size)
    }

    @Test
    fun `buildOptionRows 分组中断后同组再出现会重新插入标题`() {
        // group 为空的项把「上一组」清空，后面的同组项因此重新起一个小标题
        val rows = buildOptionRows(
            listOf(
                option("1", group = "A"),
                option("2", group = null),
                option("3", group = "A"),
            ),
        )
        assertEquals(listOf("h:0", "o:0:1", "o:1:2", "h:2", "o:2:3"), rows.map { it.key })
    }
}
