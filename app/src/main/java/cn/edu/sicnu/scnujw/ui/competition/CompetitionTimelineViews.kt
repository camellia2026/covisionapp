package cn.edu.sicnu.scnujw.ui.competition

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.competition.CompetitionCalendar
import cn.edu.sicnu.scnujw.core.competition.GanttKind
import cn.edu.sicnu.scnujw.core.competition.GanttSegment
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.RegistrationPhase
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 竞赛指南 · 平板的「赛程」工作区。
 *
 * 手机端只有一条竖排列表（屏幕只够这一个形态）；平板屏幕够大，直接还原桌面参考实现
 * 的四种可视化：**日历 / 甘特 / 时间线 / 表格**，同一份数据换四种看法：
 *  - 日历：这个月哪天开窗、哪天截止，一眼看出撞车；
 *  - 甘特：全年报名窗口摊平成条带，适合判断「什么时候该准备」；
 *  - 时间线：按截止日竖排，最近的节点在最上面；
 *  - 表格：紧凑扫一遍，找特定赛事最快。
 *
 * 四种视图共用 [CompetitionCalendar] 的纯函数（单测覆盖），这里只负责画。
 */
@Composable
internal fun TimelinePaneWide(list: List<NavCompetition>, open: (String) -> Unit) {
    // 2.2.13：四个视图统一到同一个时间窗 [本月-6, 本月+12]。
    //
    // 之前只有甘特有窗口（而且是硬编码的），日历/时间线/表格直接全量列出，
    // 于是 2025-03 的赛事也会出现在「本学年」视图里，四个视图的条目数互相矛盾。
    val today = LocalDate.now()
    val (winFrom, winTo) = remember(today) { CompetitionCalendar.windowOf(today) }
    val inWindow = remember(list, winFrom, winTo) {
        list.filter { c ->
            CompetitionCalendar.ganttSpanOf(c)?.let { CompetitionCalendar.overlaps(it, winFrom, winTo) }
                ?: false
        }
    }
    val dated = remember(inWindow) { CompetitionCalendar.dated(inWindow) }
    // 甘特还要画「报名期未定、但已排了赛程阶段」的未来赛事，不能只看报名日期。
    val allDated = remember(inWindow) { CompetitionCalendar.allDated(inWindow) }
    var viewIndex by rememberSaveable { mutableIntStateOf(TimelineView.values().indexOf(TimelineView.TIMELINE)) }
    val view = TimelineView.entries[viewIndex]
    val viewStateHolder = rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = ScnuSpace.m, end = ScnuSpace.m, top = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // 甘特按 allDated 画（含「报名未定、只排了赛程」的赛事），两者数量本来就不同；
                // 在甘特视图里说明一句，免得顶部 170 与图例 103 看起来自相矛盾。
                if (view == TimelineView.GANTT) {
                    "${dated.size} 项有明确日期；${allDated.size} 项可用于赛程轴"
                } else {
                    "${dated.size} 项有明确日期"
                },
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.width(300.dp)) {
                ScnuSegmented(
                    options = TimelineView.entries,
                    selected = view,
                    onSelect = { viewIndex = TimelineView.entries.indexOf(it) },
                    label = { it.label },
                )
            }
        }
        if (dated.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "目录里还没有带日期的赛事。",
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }
        viewStateHolder.SaveableStateProvider(view) {
            when (view) {
                TimelineView.CALENDAR -> CalendarView(dated, open)
                TimelineView.GANTT -> GanttView(allDated, open)
                TimelineView.TIMELINE -> DeadlineTimelineView(dated, open)
                TimelineView.TABLE -> TableView(dated, open)
            }
        }
    }
}

/** 4 种可视化。顺序即分段控件的顺序：先时间尺度（日历 / 甘特），再清单（时间线 / 表格）。 */
internal enum class TimelineView(val label: String) {
    CALENDAR("日历"),
    GANTT("甘特"),
    TIMELINE("时间线"),
    TABLE("表格"),
}

/* ─────────────────────────── 日历 ─────────────────────────── */

@Composable
private fun CalendarView(list: List<NavCompetition>, open: (String) -> Unit) {
    val today = remember { LocalDate.now() }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    val month = remember(monthOffset) { YearMonth.from(today).plusMonths(monthOffset.toLong()) }
    // 2.2.13：翻页限制在窗口内（本月-6 … 本月+12）。没有上限时会一路翻到 2025 年，
    // 看到一片没有赛事的空月 —— 那不是「查历史」，是「走错地方了」。
    val minOffset = -CompetitionCalendar.WINDOW_BACK_MONTHS.toInt()
    val maxOffset = CompetitionCalendar.WINDOW_FORWARD_MONTHS.toInt()
    val marks = remember(list) { CompetitionCalendar.marksByDay(list) }
    val grid = remember(month) { CompetitionCalendar.monthGrid(month) }
    val monthItems = remember(marks, month) {
        marks.filterKeys { YearMonth.from(it) == month }.toSortedMap()
    }

    Row(Modifier.fillMaxSize().padding(ScnuSpace.m), Arrangement.spacedBy(ScnuSpace.l)) {
        Column(Modifier.weight(0.7f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonthButton(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    enabled = monthOffset > minOffset,
                ) { monthOffset-- }
                Spacer(Modifier.width(ScnuSpace.xs))
                MonthButton(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    enabled = monthOffset < maxOffset,
                ) { monthOffset++ }
                Spacer(Modifier.width(ScnuSpace.s))
                Text(
                    "${month.year} 年 ${month.monthValue} 月",
                    style = ScnuType.SectionTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                if (monthOffset != 0) {
                    Text(
                        "回到本月",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { monthOffset = 0 }
                            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xxs),
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.s))
            Row(Modifier.fillMaxWidth()) {
                WEEKDAY_LABELS.forEach { label ->
                    Text(
                        label,
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            grid.forEach { week ->
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    week.forEach { day ->
                        DayCell(
                            day = day,
                            marks = day?.let { marks[it].orEmpty() }.orEmpty(),
                            isToday = day == today,
                            open = open,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
        Column(Modifier.weight(0.3f).fillMaxHeight()) {
            ScnuSectionTitle("本月节点", count = "${monthItems.size} 天")
            Spacer(Modifier.height(ScnuSpace.xs))
            LazyColumn(
                contentPadding = PaddingValues(bottom = ScnuSpace.xl),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            ) {
                if (monthItems.isEmpty()) {
                    item { Text("这个月没有报名开放或截止的赛事。", style = ScnuType.Description, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                monthItems.forEach { (day, dayMarks) ->
                    item(key = "d-$day") {
                        Column {
                            Text(
                                "${day.monthValue} 月 ${day.dayOfMonth} 日",
                                style = ScnuType.Label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            dayMarks.forEach { mark ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { open(mark.competition.id) }
                                        .padding(vertical = ScnuSpace.xxs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(18.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (mark.kind == CompetitionCalendar.MarkKind.OPEN) {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.errorContainer
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            mark.competition.level,
                                            style = ScnuType.Caption,
                                            color = if (mark.kind == CompetitionCalendar.MarkKind.OPEN) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            },
                                        )
                                    }
                                    Spacer(Modifier.width(ScnuSpace.xs))
                                    Text(
                                        mark.competition.displayName,
                                        style = ScnuType.RowSummary,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: LocalDate?,
    marks: List<CompetitionCalendar.DayMark>,
    isToday: Boolean,
    open: (String) -> Unit,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    if (day == null) {
        Box(modifier)
        return
    }
    Column(
        modifier
            .padding(2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isToday) cs.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .padding(horizontal = 4.dp, vertical = 3.dp),
    ) {
        Text(
            day.dayOfMonth.toString(),
            style = ScnuType.Caption,
            color = if (isToday) cs.primary else cs.onSurfaceVariant,
        )
        marks.take(2).forEach { mark ->
            Text(
                "${mark.competition.level} ${mark.competition.displayName}",
                style = ScnuType.Caption,
                color = if (mark.kind == CompetitionCalendar.MarkKind.OPEN) cs.secondary else cs.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(3.dp))
                    .clickable { open(mark.competition.id) },
            )
        }
        if (marks.size > 2) {
            Text(
                "+${marks.size - 2}",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MonthButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            // 到边界的那个方向降权：按了没反应比按了变灰更让人困惑
            tint = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = if (enabled) 1f else 0.3f),
            modifier = Modifier.size(20.dp),
        )
    }
}

private val WEEKDAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

/* ─────────────────────────── 甘特 ─────────────────────────── */

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GanttView(list: List<NavCompetition>, open: (String) -> Unit) {
    // 2.2.13：窗口不再是常量，而是 [本月-6, 本月+12] —— 见 CompetitionCalendar.windowOf。
    // 每次组合都取一次「今天」，跨月后重新进页面即自动滑动。
    val today = LocalDate.now()
    val months = remember(today) { CompetitionCalendar.windowMonths(today) }
    val (from, toExclusive) = remember(today) { CompetitionCalendar.windowOf(today) }
    // 窗口外的赛事不画：以前轴是硬编码的 2026-09，导致更早的赛事全被夹在最左一列。
    val spans = remember(list, from, toExclusive) {
        list.mapNotNull { c -> CompetitionCalendar.ganttSpanOf(c)?.let { c to it } }
            .filter { (_, span) -> CompetitionCalendar.overlaps(span, from, toExclusive) }
    }
    val totalDays = ChronoUnit.DAYS.between(from, toExclusive).toFloat().coerceAtLeast(1f)
    val years = remember(months) {
        months.groupBy { it.year }.map { (year, group) ->
            year to group.sumOf { it.lengthOfMonth() }.toFloat()
        }
    }
    val density = LocalDensity.current
    // 负值 = 用户还没拖过：首次进入按「今天落在视口左边三分之一」定位。
    var scrollOffsetPx by rememberSaveable { mutableFloatStateOf(-1f) }
    var dragGuideX by remember { mutableFloatStateOf(-1f) }
    // 左栏按月份筛选后集合会变；用户上一轮拖到的位置多半落在新集合之外，
    // 看上去就是「筛完一片空白」。集合一变就重新按今天定位一次。
    val listSignature = remember(list) { "${list.size}:${list.firstOrNull()?.id}" }
    var anchoredSignature by rememberSaveable { mutableStateOf<String?>(null) }
    if (anchoredSignature != listSignature) {
        anchoredSignature = listSignature
        scrollOffsetPx = -1f
    }

    fun onChartDrag(delta: Float, maxScroll: Float, viewport: Float) {
        val base = scrollOffsetPx.coerceAtLeast(0f)
        scrollOffsetPx = (base - delta).coerceIn(0f, maxScroll)
        val guide = if (dragGuideX < 0f) viewport / 2f else dragGuideX
        dragGuideX = (guide + delta).coerceIn(0f, viewport)
    }

    Column(Modifier.fillMaxSize().padding(ScnuSpace.m)) {
        ScnuSectionTitle(
            // 起止都写「年-月」：只写年份时 2026-09 起 18 个月会被念成「2028-9」。
            title = "报名与赛程 ${months.first().year}-${months.first().monthValue} → " +
                "${months.last().year}-${months.last().monthValue}",
            count = "${months.size} 个月 · ${spans.size} 场",
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        // 2.2.1：一个月格宽 = 该月天数 × pxPerDay，和条带、网格线用同一套坐标。
        // 2.2.0 是「表头每月固定 48dp、条带按天数」，越往右偏得越多（到 2028-02 差约 2.2dp），
        // 这就是用户说的「甘特图有失真」。
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val chartAreaWidth = maxWidth - GANTT_NAME_WIDTH
            val viewportPx = with(density) { chartAreaWidth.toPx() }
            // 够宽就铺满整窗（不留白、不用拖）；不够宽时每月至少 GANTT_MIN_MONTH_WIDTH。
            val pxPerDay = with(density) {
                maxOf(viewportPx / totalDays, GANTT_MIN_MONTH_WIDTH.toPx() / DAYS_PER_MONTH)
            }
            val chartWidth = with(density) { (totalDays * pxPerDay).toDp() }
            if (scrollOffsetPx < 0f) {
                scrollOffsetPx = CompetitionCalendar.ganttAnchorOffset(
                    today = today,
                    from = from,
                    toExclusive = toExclusive,
                    pxPerDay = pxPerDay,
                    viewportPx = viewportPx,
                )
            }
            val maxScrollPx = (with(density) { chartWidth.toPx() } - viewportPx).coerceAtLeast(0f)
            val offset = scrollOffsetPx.coerceIn(0f, maxScrollPx)
            // 条带颜色：浅色档。重叠时两次叠上去自然变深 —— 比分泳道更好读，也不占额外高度。
            val cs = MaterialTheme.colorScheme
            val segmentColors = remember(cs) {
                mapOf(
                    GanttKind.REGISTER to cs.primaryContainer,
                    GanttKind.SCHOOL to cs.secondaryContainer,
                    GanttKind.PROVINCE to cs.tertiaryContainer,
                    GanttKind.NATIONAL to cs.errorContainer,
                )
            }
            val pendingBorder = cs.onSurfaceVariant.copy(alpha = 0.55f)

            LazyColumn(Modifier.fillMaxSize()) {
                stickyHeader(key = "gantt-year") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(cs.background)
                            .padding(top = ScnuSpace.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.width(GANTT_NAME_WIDTH))
                        GanttPanViewport(
                            modifier = Modifier.weight(1f).height(22.dp),
                            chartWidth = chartWidth,
                            scrollOffsetPx = offset,
                            dragGuideX = -1f,
                            onDragStart = { dragGuideX = it },
                            onDrag = ::onChartDrag,
                            onDragEnd = { dragGuideX = -1f },
                        ) {
                            Row(Modifier.fillMaxSize()) {
                                years.forEach { (year, days) ->
                                    Box(
                                        Modifier.width(chartWidth * (days / totalDays)).fillMaxHeight(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            year.toString(),
                                            style = ScnuType.Caption,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                stickyHeader(key = "gantt-head") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(cs.background)
                            .padding(bottom = ScnuSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "赛事",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.width(GANTT_NAME_WIDTH).padding(start = ScnuSpace.xs),
                        )
                        GanttPanViewport(
                            modifier = Modifier.weight(1f).height(28.dp),
                            chartWidth = chartWidth,
                            scrollOffsetPx = offset,
                            dragGuideX = dragGuideX,
                            onDragStart = { dragGuideX = it },
                            onDrag = ::onChartDrag,
                            onDragEnd = { dragGuideX = -1f },
                        ) {
                            Row(Modifier.fillMaxSize()) {
                                months.forEach { month ->
                                    Box(
                                        Modifier.width(with(density) { (month.lengthOfMonth() * pxPerDay).toDp() }).fillMaxHeight(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "${month.monthValue}月",
                                            style = ScnuType.Caption,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items(spans, key = { it.first.id }) { (competition, _) ->
                    val segments = remember(competition) {
                        CompetitionCalendar.ganttSegmentsOf(competition)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(GANTT_ROW_HEIGHT)
                            .clickable { open(competition.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.width(GANTT_NAME_WIDTH).padding(start = ScnuSpace.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ScnuBadge(text = competition.level, tone = ScnuBadgeTone.Accent)
                            Spacer(Modifier.width(ScnuSpace.xxs))
                            Text(
                                shortGanttName(competition.displayName),
                                style = ScnuType.RowSummary,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        GanttPanViewport(
                            modifier = Modifier.weight(1f).height(GANTT_ROW_HEIGHT),
                            chartWidth = chartWidth,
                            scrollOffsetPx = offset,
                            dragGuideX = dragGuideX,
                            onDragStart = { dragGuideX = it },
                            onDrag = ::onChartDrag,
                            onDragEnd = { dragGuideX = -1f },
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                // 月份分界：和表头同一条坐标（每月宽度 = 天数 × pxPerDay）。
                                var cursor = 0.dp
                                months.dropLast(1).forEach { month ->
                                    cursor += with(density) { (month.lengthOfMonth() * pxPerDay).toDp() }
                                    Box(
                                        Modifier
                                            .offset(x = cursor)
                                            .width(0.5.dp)
                                            .fillMaxHeight()
                                            .background(cs.outline.copy(alpha = 0.28f)),
                                    )
                                }
                                GanttTrack(
                                    segments = segments,
                                    from = from,
                                    toExclusive = toExclusive,
                                    chartWidth = chartWidth,
                                    colors = segmentColors,
                                    pendingBorder = pendingBorder,
                                    trackColor = cs.surfaceContainerHighest,
                                )
                                if (!today.isBefore(from) && today.isBefore(toExclusive)) {
                                    val (todayStart, _) = CompetitionCalendar.barFractions(
                                        today, today, from, toExclusive,
                                    )
                                    Box(
                                        Modifier
                                            .offset(x = chartWidth * todayStart - 0.75.dp)
                                            .width(1.5.dp)
                                            .fillMaxHeight()
                                            .background(cs.error.copy(alpha = 0.55f)),
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "gantt-legend") {
                    GanttLegend(colors = segmentColors, count = spans.size)
                }
            }
        }
    }
}

/** 甘特一行的高度：条带 12dp + 上下各留 14dp。107 行全画，行太高会滑到手软。 */
private val GANTT_ROW_HEIGHT = 40.dp

/** 每月最小宽度：再窄就看不出「这一段是几号到几号」了，此时允许横向拖动。 */
private val GANTT_MIN_MONTH_WIDTH = 56.dp

/** 一个月的平均天数，用来把「每月最小宽度」换算成「每天多少 dp」。 */
private const val DAYS_PER_MONTH = 30.44f
private const val GANTT_SEGMENT_ALPHA = 0.75f

/**
 * 一行里的一根条：先铺一层并集底条，再把报名 / 校赛 / 省赛 / 国赛各段按真实日期叠上去。
 *
 * Colors stay in the requested light pastel range and every segment uses 75% opacity, so overlaps
 * show up as darker intersections. Pending/estimated dates additionally get a border.
 */
@Composable
private fun BoxScope.GanttTrack(
    segments: List<GanttSegment>,
    from: LocalDate,
    toExclusive: LocalDate,
    chartWidth: androidx.compose.ui.unit.Dp,
    colors: Map<GanttKind, Color>,
    pendingBorder: Color,
    trackColor: Color,
) {
    if (segments.isEmpty()) return
    val first = segments.minOf { it.start }
    val last = segments.maxOf { it.end }
    val (trackLeft, trackRight) = CompetitionCalendar.barFractions(first, last, from, toExclusive)
    val barHeight = 12.dp
    val top = (GANTT_ROW_HEIGHT - barHeight) / 2

    // 并集底条：很浅，只交代「这一场从哪到哪」，不抢分段颜色。
    Box(
        Modifier
            .offset(x = chartWidth * trackLeft, y = top)
            .width((chartWidth * (trackRight - trackLeft)).coerceAtLeast(4.dp))
            .height(barHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(trackColor),
    )
    segments.forEach { segment ->
        val (left, right) = CompetitionCalendar.barFractions(
            segment.start, segment.end, from, toExclusive,
        )
        val width = (chartWidth * (right - left)).coerceAtLeast(3.dp)
        val color = colors[segment.kind] ?: colors.getValue(GanttKind.SCHOOL)
        Box(
            Modifier
                .offset(x = chartWidth * left, y = top)
                .width(width)
                .height(barHeight)
                .clip(RoundedCornerShape(6.dp))
                .background(color.copy(alpha = GANTT_SEGMENT_ALPHA))
                .then(
                    if (segment.official) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, pendingBorder, RoundedCornerShape(6.dp))
                    },
                ),
        )
    }
}

/** 甘特图例：四类阶段 + 「虚线 = 预计」+ 落在窗口内的场数。 */
@Composable
private fun GanttLegend(colors: Map<GanttKind, Color>, count: Int) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = ScnuSpace.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.m)) {
            GanttKind.entries.forEach { kind ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(width = 14.dp, height = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors[kind] ?: cs.surfaceVariant),
                    )
                    Spacer(Modifier.width(ScnuSpace.xxs))
                    Text(kind.label, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "虚化 + 描边 = 日期为「预计」或「待公布」；两段颜色叠在一起 = 时间重叠。" +
                "红线是今天，拖动时虚线标出定位位置。共 $count 场落在本窗口内。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun GanttPanViewport(
    modifier: Modifier,
    chartWidth: Dp,
    scrollOffsetPx: Float,
    dragGuideX: Float,
    onDragStart: (Float) -> Unit,
    onDrag: (delta: Float, maxScroll: Float, viewport: Float) -> Unit,
    onDragEnd: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier.clipToBounds()) {
        val viewportPx = with(LocalDensity.current) { maxWidth.toPx() }
        val contentPx = with(LocalDensity.current) { chartWidth.toPx() }
        val maxScroll = (contentPx - viewportPx).coerceAtLeast(0f)
        val dragState = rememberDraggableState { delta -> onDrag(delta, maxScroll, viewportPx) }
        Box(
            Modifier
                .fillMaxSize()
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = dragState,
                    onDragStarted = { onDragStart(it.x) },
                    onDragStopped = { onDragEnd() },
                ),
        ) {
            Box(
                Modifier
                    .width(chartWidth)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = -scrollOffsetPx },
                content = content,
            )
            if (dragGuideX >= 0f) {
                val guideColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                Canvas(Modifier.fillMaxSize()) {
                    drawLine(
                        color = guideColor,
                        start = Offset(dragGuideX, 0f),
                        end = Offset(dragGuideX, size.height),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                    )
                }
            }
        }
    }
}

private fun shortGanttName(name: String): String =
    if (name.length <= 5) name else name.take(5) + "…"

private val GANTT_NAME_WIDTH = 144.dp

/* ─────────────────────────── 时间线 ─────────────────────────── */

@Composable
private fun DeadlineTimelineView(list: List<NavCompetition>, open: (String) -> Unit) {
    val today = remember { LocalDate.now() }
    val groups = remember(list) { CompetitionCalendar.deadlineGroups(list) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        items(groups, key = { "g-${it.first}" }) { (day, items) ->
            val past = day.isBefore(today)
            Row(Modifier.fillMaxWidth()) {
                // 左侧竖轴 + 节点：位置对齐第一行文字，不用画整页长线
                Column(Modifier.width(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (past) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary),
                    )
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        buildString {
                            append(day.toString())
                            if (past) append(" · 已截止")
                        },
                        style = ScnuType.Label,
                        color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                    items.forEach { c ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { open(c.id) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ScnuBadge(
                                text = c.level,
                                tone = if (past) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
                            )
                            Spacer(Modifier.width(ScnuSpace.xs))
                            Text(
                                c.displayName,
                                style = ScnuType.RowSummary,
                                color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (c.registration?.status == "estimated") {
                                Text("预计", style = ScnuType.Caption, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 表格 ─────────────────────────── */

@Composable
private fun TableView(list: List<NavCompetition>, open: (String) -> Unit) {
    val today = remember { LocalDate.now() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
        ) {
            TableHead("级别", 0.10f)
            TableHead("名称", 0.34f)
            TableHead("报名窗口", 0.24f)
            TableHead("状态", 0.14f)
            TableHead("主办", 0.18f)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { c ->
                val phase = CompetitionCalendar.phaseOf(c, today)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open(c.id) }
                        .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(0.10f)) {
                        ScnuBadge(text = c.level, tone = if (phase == RegistrationPhase.OPEN) ScnuBadgeTone.Accent else ScnuBadgeTone.Neutral)
                    }
                    Text(
                        c.displayName,
                        style = ScnuType.RowSummary,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // 表头列等宽但不留缝时，长名称会贴到下一列的文字上；给每列右侧留 8dp。
                        modifier = Modifier.weight(0.34f).padding(end = ScnuSpace.xs),
                    )
                    Text(
                        CompetitionCalendar.windowLabel(c),
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.24f),
                    )
                    Text(
                        phaseLabel(phase),
                        style = ScnuType.Caption,
                        color = when (phase) {
                            RegistrationPhase.OPEN -> MaterialTheme.colorScheme.primary
                            RegistrationPhase.UPCOMING -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(0.14f),
                    )
                    Text(
                        c.organizer,
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.18f),
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(ScnuGeometry.Hairline)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TableHead(label: String, weight: Float) {
    Text(
        label,
        style = ScnuType.Caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.weight(weight),
        maxLines = 1,
    )
}

internal fun phaseLabel(phase: RegistrationPhase): String = when (phase) {
    RegistrationPhase.OPEN -> "报名中"
    RegistrationPhase.UPCOMING -> "即将开始"
    RegistrationPhase.CLOSED -> "已截止"
    RegistrationPhase.UNKNOWN -> "日期未定"
}
