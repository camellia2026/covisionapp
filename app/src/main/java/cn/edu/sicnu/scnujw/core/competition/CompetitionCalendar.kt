package cn.edu.sicnu.scnujw.core.competition

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 竞赛赛程的纯计算：把「报名开窗」摊成日历 / 甘特 / 时间线 / 表格四种视图需要的形状。
 *
 * 对齐桌面端 `components/views.tsx` 的口径：
 *  - 日历：按月画格子，某天有「报名开放」或「报名截止」就打标记；
 *  - 甘特：按报名窗口画条带，横轴是月份，范围取数据里真实的最早开始 → 最晚截止；
 *  - 时间线：按**截止日**竖排，过去的节点淡出；
 *  - 表格：一行一赛事，报名窗口与状态同列。
 *
 * 全部是纯函数：日期解析失败一律返回 null，不让一条脏数据把整页打空。
 */
object CompetitionCalendar {

    /** 一条「某天发生了什么」：报名开放 / 报名截止。 */
    enum class MarkKind(val glyph: String) {
        OPEN("开"),
        CLOSE("截"),
    }

    data class DayMark(
        val competition: NavCompetition,
        val kind: MarkKind,
    )

    /** 解析 `yyyy-MM-dd` 或带时间的 ISO 串；只看前 10 位，与数据源一致。 */
    fun parseDay(raw: String?): LocalDate? {
        val text = raw?.trim().orEmpty()
        if (text.length < 10) return null
        return runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
    }

    /** 某赛事的报名窗口；两端都缺失时为 null。 */
    fun windowOf(c: NavCompetition): Pair<LocalDate, LocalDate>? {
        val start = parseDay(c.registration?.start)
        val end = parseDay(c.registration?.end)
        if (start == null && end == null) return null
        return (start ?: end!!) to (end ?: start!!)
    }

    /** 有明确日期的赛事，按报名开始日（缺省用截止日）升序。 */
    fun dated(list: List<NavCompetition>): List<NavCompetition> =
        list.filter { windowOf(it) != null }
            .sortedWith(compareBy({ windowOf(it)?.first }, { it.displayName }))

    /** 按天归集开放 / 截止标记；同一天可能既有人开窗也有人截止。 */
    fun marksByDay(list: List<NavCompetition>): Map<LocalDate, List<DayMark>> {
        val map = LinkedHashMap<LocalDate, MutableList<DayMark>>()
        list.forEach { c ->
            parseDay(c.registration?.start)?.let { day ->
                map.getOrPut(day) { mutableListOf() } += DayMark(c, MarkKind.OPEN)
            }
            parseDay(c.registration?.end)?.let { day ->
                map.getOrPut(day) { mutableListOf() } += DayMark(c, MarkKind.CLOSE)
            }
        }
        return map
    }

    /**
     * 一个月的日历格：周一开头、按周切行，月初/月末用 null 补齐。
     *
     * 补 null 而不是把上月的日子画进来：赛程页是「这个月有什么节点」，
     * 把 31 号后面再接两个月前的灰字只会让人误以为那是本月的截止日。
     */
    fun monthGrid(month: YearMonth): List<List<LocalDate?>> {
        val first = month.atDay(1)
        // DayOfWeek.value：Mon=1 … Sun=7，正好等于「周一开头时前面要空几格」
        val lead = first.dayOfWeek.value - 1
        val days = month.lengthOfMonth()
        val cells = ArrayList<LocalDate?>(lead + days + 6)
        repeat(lead) { cells += null }
        for (d in 1..days) cells += month.atDay(d)
        while (cells.size % 7 != 0) cells += null
        return cells.chunked(7)
    }

    /** 数据覆盖的月份区间；没有带日期的赛事时为 null。 */
    fun monthSpan(list: List<NavCompetition>, cap: Int = 24): List<YearMonth> {
        val windows = list.mapNotNull { windowOf(it) }
        if (windows.isEmpty()) return emptyList()
        val from = YearMonth.from(windows.minOf { it.first })
        val to = YearMonth.from(windows.maxOf { it.second })
        val out = ArrayList<YearMonth>()
        var cursor = from
        while (!cursor.isAfter(to) && out.size < cap) {
            out += cursor
            cursor = cursor.plusMonths(1)
        }
        // 数据跨度超过 cap 个月（不该发生，但外部导入的目录可能）时，至少把首尾两月都带上，
        // 否则表格里会出现「区间存在但空图」。
        if (out.size == cap && YearMonth.from(windows.maxOf { it.second }) != out.last()) {
            out[out.lastIndex] = YearMonth.from(windows.maxOf { it.second })
        }
        return out
    }

    /**
     * 赛程轴的时间窗：**本月往前 6 个月 → 往后 12 个月**，含首尾共 19 个月。
     *
     * ## 为什么不再写死
     *
     * 2.2.0 起窗口是硬编码的 `2026-09 起 18 个月`。它是为「当时的今天」挑的，
     * 于是随着时间推移越来越错位：
     *  - 数据里最早有 2025-12 的赛事，而轴从 2026-09 起 → 这些条被 [barFractions]
     *    夹到最左边一列，堆成一片，**看起来像「所有比赛都 9 月才开始」**；
     *  - 到了 2026 年底，轴的后半段（2027-2028）还空着，前半段却挤爆。
     *
     * 改成跟着「本月」滚动之后，这个错位永远不再出现。
     *
     * ## 为什么按月而不是按天
     *
     * 赛事日期本身精确到月就够用；按天会让轴在月中出现半个缺口，
     * 每个月的宽度也不一致，刻线对不齐。
     *
     * ## 为什么是 -6 / +12 而不是对称
     *
     * 报名通常提前 1–3 个月开始，太靠后的赛程没有参考价值；
     * 而刚过去的赛事还要能回看（补报、查结果）。6 个月 ≈ 一个学期。
     */
    const val WINDOW_BACK_MONTHS: Long = 6
    const val WINDOW_FORWARD_MONTHS: Long = 12

    /** 窗口的月份数（含首尾）：6 + 12 + 1 = 19 */
    const val WINDOW_MONTHS: Int = 19

    /**
     * 以 [today] 为锚点算出窗口。
     *
     * 返回 `(起点, 终点开区间)`：起点是该月 1 日，终点是「本月+12」那个月的月末次日 ——
     * 开区间让 [overlaps] 的 `isBefore(toExclusive)` 判定不需要额外 +1 天。
     */
    fun windowOf(today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate> {
        val anchor = YearMonth.from(today)
        val from = anchor.minusMonths(WINDOW_BACK_MONTHS).atDay(1)
        val toExclusive = anchor.plusMonths(WINDOW_FORWARD_MONTHS).atEndOfMonth().plusDays(1)
        return from to toExclusive
    }

    /** 窗口内的月份序列（供甘特画月刻线）。 */
    fun windowMonths(today: LocalDate = LocalDate.now()): List<YearMonth> {
        val anchor = YearMonth.from(today)
        return (0 until WINDOW_MONTHS).map { anchor.minusMonths(WINDOW_BACK_MONTHS).plusMonths(it.toLong()) }
    }

    /** 一条赛事是否落在窗口内（按它的日期区间与窗口是否相交判断）。 */
    fun inWindow(c: NavCompetition, today: LocalDate = LocalDate.now()): Boolean {
        val span = ganttSpanOf(c) ?: return false
        val (from, toExclusive) = windowOf(today)
        return overlaps(span, from, toExclusive)
    }

    /**
     * 甘特条带：取报名窗口与各赛程阶段的并集，没有日期的返回 null。
     * 只画报名期会把「明年才比赛、现在还没开放报名」的赛事整条丢掉。
     */
    fun ganttSpanOf(c: NavCompetition): Pair<LocalDate, LocalDate>? {
        var first: LocalDate? = null
        var last: LocalDate? = null
        fun take(s: String?, e: String?) {
            val a = parseDay(s) ?: return
            val b = parseDay(e) ?: a
            first = minOf(first ?: a, a)
            last = maxOf(last ?: b, b)
        }
        c.registration?.let { take(it.start, it.end) }
        c.stages.forEach { take(it.start, it.end) }
        val f = first ?: return null
        val l = last ?: return null
        return f to l
    }

    /** 任何有日期的赛事（报名期或赛程阶段），给甘特用；按最早日期排序。 */
    fun allDated(list: List<NavCompetition>): List<NavCompetition> =
        list.mapNotNull { c -> ganttSpanOf(c)?.let { c to it.first } }
            .sortedWith(compareBy({ it.second }, { it.first.displayName }))
            .map { it.first }

    /** 条带是否与 [from, toExclusive) 有交集；没有交集的不画，也不用占一行。 */
    fun overlaps(
        span: Pair<LocalDate, LocalDate>,
        from: LocalDate,
        toExclusive: LocalDate,
    ): Boolean = !span.second.isBefore(from) && span.first.isBefore(toExclusive)

    /** 条带在 [from, toExclusive) 上的位置，返回 (起, 止) 的 0..1 比例。
     * 报名日期窗口两端按含当天处理；轴终点为不包含的次日，保证月份分界与日宽一致。
     */
    fun barFractions(
        start: LocalDate,
        end: LocalDate,
        from: LocalDate,
        toExclusive: LocalDate,
    ): Pair<Float, Float> {
        val first = minOf(start, end)
        val last = maxOf(start, end)
        val totalDays = ChronoUnit.DAYS.between(from, toExclusive).coerceAtLeast(1).toFloat()
        val startDays = ChronoUnit.DAYS.between(from, first).coerceIn(0, totalDays.toLong()).toFloat()
        val endDays = ChronoUnit.DAYS.between(from, last.plusDays(1)).coerceIn(0, totalDays.toLong()).toFloat()
        val left = startDays / totalDays
        val right = maxOf(endDays, startDays + 1f).coerceAtMost(totalDays) / totalDays
        return left.coerceIn(0f, 1f) to right.coerceIn(0f, 1f)
    }

    /**
     * 甘特条的**分段**：报名期一段 + 每个赛程阶段各一段（2.2.1）。
     *
     * 2.2.0 只画一根「并集」胶囊，看不出哪一段是报名、哪一段是省赛。现在把各段拆出来，
     * 由界面在同一根轨道上叠色 —— 时段不重叠时就是彩色分段，重叠时颜色叠加变深，
     * 一眼能看出「报名还没结束，省赛已经开始了」。
     *
     * 每段：`kind` 取 register / school / province / national；`official` = 日期已确认
     * （其余是「预计 / 待公布」，界面画虚线）；缺 `end` 的阶段按起始日单日处理。
     */
    fun ganttSegmentsOf(c: NavCompetition): List<GanttSegment> {
        val out = ArrayList<GanttSegment>(1 + c.stages.size)
        c.registration?.let { reg ->
            val a = parseDay(reg.start) ?: parseDay(reg.end) ?: return@let
            val b = parseDay(reg.end) ?: a
            out += GanttSegment(
                kind = GanttKind.REGISTER,
                start = minOf(a, b),
                end = maxOf(a, b),
                official = reg.status == "confirmed",
            )
        }
        c.stages.forEach { stage ->
            val a = parseDay(stage.start) ?: parseDay(stage.end) ?: return@forEach
            val b = parseDay(stage.end) ?: a
            out += GanttSegment(
                kind = GanttKind.ofStage(stage.type),
                start = minOf(a, b),
                end = maxOf(a, b),
                official = stage.status == "confirmed",
            )
        }
        return out.sortedWith(compareBy({ it.start }, { it.end }))
    }

    /**
     * 打开甘特时横向停在哪：把 [today] 摆到视口左侧 [anchorFraction] 处
     * （默认 1/3 —— 左边三分之一是刚过去的，右边三分之二是要看的东西）。
     *
     * @return 已经夹在 `0..maxScroll` 之间的像素偏移；今天不在窗口内时取窗口两端。
     */
    fun ganttAnchorOffset(
        today: LocalDate,
        from: LocalDate,
        toExclusive: LocalDate,
        pxPerDay: Float,
        viewportPx: Float,
        anchorFraction: Float = 1f / 3f,
    ): Float {
        if (pxPerDay <= 0f || viewportPx <= 0f) return 0f
        val totalDays = ChronoUnit.DAYS.between(from, toExclusive).toFloat().coerceAtLeast(1f)
        val contentPx = totalDays * pxPerDay
        val maxScroll = (contentPx - viewportPx).coerceAtLeast(0f)
        if (today.isBefore(from)) return 0f
        if (!today.isBefore(toExclusive)) return maxScroll
        val daysFromStart = ChronoUnit.DAYS.between(from, today).toFloat()
        return (daysFromStart * pxPerDay - viewportPx * anchorFraction).coerceIn(0f, maxScroll)
    }

    /** 按截止日分组（时间线视图），过去的分组排在前面、但标记为已截止。 */
    fun deadlineGroups(list: List<NavCompetition>): List<Pair<LocalDate, List<NavCompetition>>> {
        val map = sortedMapOf<LocalDate, MutableList<NavCompetition>>()
        list.forEach { c ->
            val end = parseDay(c.registration?.end) ?: return@forEach
            map.getOrPut(end) { mutableListOf() } += c
        }
        return map.map { (day, items) -> day to items.sortedBy { it.displayName } }
    }

    /** 报名窗口的文字形态，表格与卡片共用；两端都没有时给「日期未定」。 */
    fun windowLabel(c: NavCompetition): String {
        val (start, end) = windowOf(c) ?: return "日期未定"
        return if (start == end) start.toString() else "$start → $end"
    }

    /** 在 [today] 看来，这个报名窗口处于哪个阶段。 */
    fun phaseOf(c: NavCompetition, today: LocalDate): RegistrationPhase {
        val (start, end) = windowOf(c) ?: return RegistrationPhase.UNKNOWN
        return when {
            today.isBefore(start) -> RegistrationPhase.UPCOMING
            !today.isAfter(end) -> RegistrationPhase.OPEN
            else -> RegistrationPhase.CLOSED
        }
    }
}


/** 报名窗口的四态。core 侧定义，UI 与 VM 都从这里取，避免两份枚举各说各话。 */
enum class RegistrationPhase { OPEN, UPCOMING, CLOSED, UNKNOWN }

/** 甘特条的阶段类型。顺序即图例顺序。 */
enum class GanttKind(val label: String) {
    REGISTER("报名"),
    SCHOOL("校赛"),
    PROVINCE("省赛"),
    NATIONAL("国赛"),
    ;

    companion object {
        /** 数据里出现过 `register` 阶段的脏值也归到报名，其余未知类型按校赛处理（最保守）。 */
        fun ofStage(type: String): GanttKind = when (type) {
            "register" -> REGISTER
            "province" -> PROVINCE
            "national" -> NATIONAL
            else -> SCHOOL
        }
    }
}

/** 甘特条上的一段：类型 + 真实日期区间（含末日）+ 日期是否已确认。 */
data class GanttSegment(
    val kind: GanttKind,
    val start: LocalDate,
    val end: LocalDate,
    val official: Boolean,
)
