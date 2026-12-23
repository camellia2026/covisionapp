package cn.edu.sicnu.scnujw.core.competition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * 赛程四种视图的纯计算：日期解析、窗口合并、日历格、甘特比例、阶段判定。
 *
 * 这些函数决定「某天有没有标记」「条带画在哪一格」，算错一位用户就会看到
 * 主办方写错的截止日贴到了相邻日期上，所以全部在 JVM 上锁住。
 */
class CompetitionCalendarTest {

    private fun comp(
        id: String,
        name: String = id,
        start: String = "",
        end: String = "",
        status: String = "confirmed",
        stages: List<NavStage> = emptyList(),
    ) = NavCompetition(
        id = id,
        name = name,
        shortName = name,
        level = "A1",
        subjects = listOf("计算机"),
        organizer = "主办方",
        summary = "",
        requirements = "",
        assessment = "",
        registration = if (start.isBlank() && end.isBlank()) {
            null
        } else {
            NavWindow(start = start, end = end, status = status, note = "")
        },
        stages = stages,
        links = emptyList(),
        entryType = "",
        season = "",
        verifiedAt = "",
        foreignFeature = false,
        tagline = "",
        grades = "",
        format = "",
    )

    @Test
    fun `日期解析只认前 10 位，坏日期返回 null`() {
        assertEquals(LocalDate.of(2026, 3, 1), CompetitionCalendar.parseDay("2026-03-01"))
        assertEquals(LocalDate.of(2026, 3, 1), CompetitionCalendar.parseDay("2026-03-01T08:00:00"))
        assertNull(CompetitionCalendar.parseDay("2026-3-1"))
        assertNull(CompetitionCalendar.parseDay(""))
        assertNull(CompetitionCalendar.parseDay(null))
    }

    @Test
    fun `窗口：只有一端时两端都取那一端`() {
        assertEquals(LocalDate.of(2026, 3, 1) to LocalDate.of(2026, 3, 1), CompetitionCalendar.windowOf(comp("a", start = "2026-03-01")))
        assertEquals(LocalDate.of(2026, 5, 9) to LocalDate.of(2026, 5, 9), CompetitionCalendar.windowOf(comp("a", end = "2026-05-09")))
        assertNull(CompetitionCalendar.windowOf(comp("a")))
    }

    @Test
    fun `有日期的赛事按开始日升序，无日期的被剔除`() {
        val list = listOf(
            comp("b", start = "2026-05-01"),
            comp("x"),
            comp("a", start = "2026-03-01"),
        )
        assertEquals(listOf("a", "b"), CompetitionCalendar.dated(list).map { it.id })
    }

    @Test
    fun `同一天既有开窗又有截止时两条标记都在`() {
        val list = listOf(
            comp("a", start = "2026-03-01", end = "2026-04-01"),
            comp("b", start = "2026-04-01", end = "2026-05-01"),
        )
        val marks = CompetitionCalendar.marksByDay(list)
        val april = marks[LocalDate.of(2026, 4, 1)].orEmpty()
        assertEquals(2, april.size)
        assertEquals(1, april.count { it.kind == CompetitionCalendar.MarkKind.OPEN })
        assertEquals(1, april.count { it.kind == CompetitionCalendar.MarkKind.CLOSE })
    }

    @Test
    fun `月历按周一开头补齐，行数覆盖整月`() {
        // 2026-03-01 是周日：前面应空 6 格
        val march = CompetitionCalendar.monthGrid(YearMonth.of(2026, 3))
        assertEquals(6, march.first().takeWhile { it == null }.size)
        assertEquals(LocalDate.of(2026, 3, 1), march.first()[6])
        assertEquals(31, march.flatten().count { it != null })
        assertTrue(march.all { it.size == 7 })
        // 2026-02-01 是周日、共 28 天：正好 5 行
        assertEquals(5, CompetitionCalendar.monthGrid(YearMonth.of(2026, 2)).size)
    }

    @Test
    fun `月份区间从最早开始到最晚截止，按月切分`() {
        val list = listOf(
            comp("a", start = "2026-03-05", end = "2026-04-01"),
            comp("b", start = "2026-06-01", end = "2026-06-30"),
        )
        assertEquals(
            listOf(YearMonth.of(2026, 3), YearMonth.of(2026, 4), YearMonth.of(2026, 5), YearMonth.of(2026, 6)),
            CompetitionCalendar.monthSpan(list),
        )
        assertEquals(emptyList<YearMonth>(), CompetitionCalendar.monthSpan(listOf(comp("x"))))
    }

    @Test
    fun `甘特条带：单日窗口也占一天宽度，边界落在 0 与 1`() {
        val from = LocalDate.of(2026, 3, 1)
        val toExclusive = LocalDate.of(2026, 4, 1)
        val lastDay = toExclusive.minusDays(1)
        val (l1, r1) = CompetitionCalendar.barFractions(from, from, from, toExclusive)
        assertEquals(0f, l1, 0.001f)
        assertTrue(r1 > 0f)

        val (l2, r2) = CompetitionCalendar.barFractions(lastDay, lastDay, from, toExclusive)
        assertTrue(l2 > 0.9f)
        assertEquals(1f, r2, 0.001f)

        // 起止颠倒的脏数据也不越界
        val (l3, r3) = CompetitionCalendar.barFractions(lastDay, from, from, toExclusive)
        assertTrue(l3 <= 1f && r3 <= 1f && l3 >= 0f && r3 >= 0f)
    }

    @Test
    fun `窗口按本月滚动：本月-6 到 本月+12`() {
        // 2.2.13：轴不再是常量，改成 [本月-6, 本月+12] 共 19 个月。
        // 原来的硬编码 2026-09 会让更早的赛事全被夹到最左一列。
        val today = LocalDate.of(2026, 12, 13)
        val (from, toExclusive) = CompetitionCalendar.windowOf(today)
        assertEquals(LocalDate.of(2026, 6, 1), from)
        // 本月+12 = 2027-12，取月末次日
        assertEquals(LocalDate.of(2028, 1, 1), toExclusive)
        assertEquals(19, CompetitionCalendar.windowMonths(today).size)
    }

    @Test
    fun `窗口跨年也正确`() {
        val jan = CompetitionCalendar.windowOf(LocalDate.of(2026, 1, 15))
        assertEquals(LocalDate.of(2025, 7, 1), jan.first)
        // 2026-01 +12 = 2027-01，取该月月末次日 → 2027-02-01
        assertEquals(LocalDate.of(2027, 2, 1), jan.second)

        val dec = CompetitionCalendar.windowOf(LocalDate.of(2027, 12, 1))
        assertEquals(LocalDate.of(2027, 6, 1), dec.first)
        assertEquals(LocalDate.of(2029, 1, 1), dec.second)
    }

    @Test
    fun `闰年二月不会把窗口算短`() {
        // 2028 是闰年；起点落在 2 月时要取到 29 日
        val w = CompetitionCalendar.windowOf(LocalDate.of(2028, 8, 10))
        assertEquals(LocalDate.of(2028, 2, 1), w.first)
        assertEquals(LocalDate.of(2029, 9, 1), w.second)
    }

    @Test
    fun `甘特条带取报名期与赛程阶段的并集`() {
        val c = comp(
            "x",
            start = "2026-10-01",
            end = "2026-11-30",
            stages = listOf(
                NavStage("register", "2026-10-01", "2026-11-30", "confirmed", ""),
                NavStage("national", "2027-08-01", "2027-11-30", "estimated", ""),
            ),
        )
        val span = CompetitionCalendar.ganttSpanOf(c)!!
        assertEquals(LocalDate.of(2026, 10, 1), span.first)
        assertEquals(LocalDate.of(2027, 11, 30), span.second)
    }

    @Test
    fun `只有赛程阶段没有报名期的赛事也进甘特`() {
        val c = comp(
            "y",
            status = "tba",
            start = "",
            end = "",
            stages = listOf(NavStage("province", "2027-05-01", "2027-06-30", "estimated", "")),
        )
        assertEquals(listOf("y"), CompetitionCalendar.allDated(listOf(c)).map { it.id })
        assertTrue(CompetitionCalendar.overlaps(
            CompetitionCalendar.ganttSpanOf(c)!!,
            LocalDate.of(2026, 9, 1),
            LocalDate.of(2028, 3, 1),
        ))
    }

    @Test
    fun `甘特条带按真实天数排列，月末与次月首日连续`() {
        val from = LocalDate.of(2026, 9, 1)
        val toExclusive = LocalDate.of(2026, 10, 1)
        val (left, right) = CompetitionCalendar.barFractions(
            LocalDate.of(2026, 9, 30),
            LocalDate.of(2026, 9, 30),
            from,
            toExclusive,
        )
        assertEquals(29f / 30f, left, 0.001f)
        assertEquals(1f, right, 0.001f)
    }

    @Test
    fun `截止日分组按日期升序，缺截止日的不进时间线`() {
        val list = listOf(
            comp("late", start = "2026-03-01", end = "2026-09-01"),
            comp("early", start = "2026-03-01", end = "2026-04-01"),
            comp("open-end", start = "2026-03-01"),
        )
        val groups = CompetitionCalendar.deadlineGroups(list)
        assertEquals(listOf(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 9, 1)), groups.map { it.first })
        assertEquals(listOf("early", "late"), groups.flatMap { it.second }.map { it.id })
    }

    @Test
    fun `阶段判定：开始前 即将开始、窗口内 报名中、结束后 已截止`() {
        val c = comp("a", start = "2026-03-10", end = "2026-04-10")
        assertEquals(RegistrationPhase.UPCOMING, CompetitionCalendar.phaseOf(c, LocalDate.of(2026, 3, 9)))
        assertEquals(RegistrationPhase.OPEN, CompetitionCalendar.phaseOf(c, LocalDate.of(2026, 3, 10)))
        assertEquals(RegistrationPhase.OPEN, CompetitionCalendar.phaseOf(c, LocalDate.of(2026, 4, 10)))
        assertEquals(RegistrationPhase.CLOSED, CompetitionCalendar.phaseOf(c, LocalDate.of(2026, 4, 11)))
        assertEquals(RegistrationPhase.UNKNOWN, CompetitionCalendar.phaseOf(comp("x"), LocalDate.of(2026, 4, 11)))
    }

    @Test
    fun `窗口文字：同日只写一次，缺失给日期未定`() {
        assertEquals("2026-03-01 → 2026-04-01", CompetitionCalendar.windowLabel(comp("a", start = "2026-03-01", end = "2026-04-01")))
        assertEquals("2026-03-01", CompetitionCalendar.windowLabel(comp("a", start = "2026-03-01", end = "2026-03-01")))
        assertEquals("日期未定", CompetitionCalendar.windowLabel(comp("a")))
    }

    @Test
    fun `甘特分段：报名与各赛程阶段各一段，缺 end 的阶段按单日`() {
        val c = comp(
            "a",
            start = "2026-10-01",
            end = "2026-10-20",
            stages = listOf(
                NavStage(type = "province", start = "2027-05-08", end = "2027-05-20", status = "confirmed", note = ""),
                NavStage(type = "national", start = "2027-11-01", end = "", status = "estimated", note = ""),
            ),
        )
        val segs = CompetitionCalendar.ganttSegmentsOf(c)
        assertEquals(listOf(GanttKind.REGISTER, GanttKind.PROVINCE, GanttKind.NATIONAL), segs.map { it.kind })
        assertTrue(segs[0].official)
        assertTrue(segs[1].official)
        assertEquals(LocalDate.of(2027, 11, 1), segs[2].start)
        assertEquals(LocalDate.of(2027, 11, 1), segs[2].end)
        assertTrue(!segs[2].official)
    }

    @Test
    fun `甘特分段：没有任何日期时为空`() {
        assertTrue(CompetitionCalendar.ganttSegmentsOf(comp("none")).isEmpty())
    }

    @Test
    fun `甘特分段：未知阶段类型归到校赛`() {
        val c = comp(
            "a",
            start = "2026-10-01",
            end = "2026-10-02",
            stages = listOf(NavStage(type = "weird", start = "2027-01-01", end = "2027-01-02", status = "confirmed", note = "")),
        )
        assertEquals(GanttKind.SCHOOL, CompetitionCalendar.ganttSegmentsOf(c).last().kind)
    }

    @Test
    fun `开图定位：今天落在视口左侧三分之一`() {
        val from = LocalDate.of(2026, 9, 1)
        val toExclusive = LocalDate.of(2028, 3, 1)
        val today = LocalDate.of(2027, 1, 1)
        // 每天 2dp、可视 600dp：今天距起点 122 天 → 内容坐标 244dp，减掉视口 1/3（200dp）
        val offset = CompetitionCalendar.ganttAnchorOffset(today, from, toExclusive, 2f, 600f)
        assertEquals(44f, offset, 0.5f)
    }

    @Test
    fun `开图定位：窗口首尾被夹住`() {
        val from = LocalDate.of(2026, 9, 1)
        val toExclusive = LocalDate.of(2028, 3, 1)
        assertEquals(0f, CompetitionCalendar.ganttAnchorOffset(from, from, toExclusive, 2f, 600f), 0.01f)
        val maxScroll = (java.time.temporal.ChronoUnit.DAYS.between(from, toExclusive) * 2f) - 600f
        assertEquals(
            maxScroll,
            CompetitionCalendar.ganttAnchorOffset(LocalDate.of(2028, 2, 1), from, toExclusive, 2f, 600f),
            0.5f,
        )
    }
}
