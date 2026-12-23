package cn.edu.sicnu.scnujw.ui.todo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.todo.DayView
import cn.edu.sicnu.scnujw.core.todo.TodoDay
import cn.edu.sicnu.scnujw.core.todo.TodoItem
import cn.edu.sicnu.scnujw.core.todo.TodoProject
import cn.edu.sicnu.scnujw.core.todo.TodoProjectTask
import cn.edu.sicnu.scnujw.core.todo.TodoProjects
import cn.edu.sicnu.scnujw.core.todo.TodoRoutine
import cn.edu.sicnu.scnujw.core.todo.TodoRoutines
import cn.edu.sicnu.scnujw.core.todo.TodoRules
import cn.edu.sicnu.scnujw.core.todo.TodoStats
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInputDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import java.time.LocalDate
import java.time.YearMonth

/**
 * 待办页的工作区。
 *
 * 2.2.1：原来的「历史」不再是独立工作区 —— 它和统计回答的是同一类问题（过去发生了什么），
 * 挂成「统计」页底部的一个块（见 [historyBlock]）。旧版本存下的 `HISTORY` 由 [fromName]
 * 回落成 [TODAY]，不会因为序号错位而还原到别的页。
 */
enum class TodoSection(val label: String) {
    TODAY("今日"),
    COLLECTION("待办集"),
    ROUTINES("长期任务"),
    STATS("统计"),
    ;

    companion object {
        /** 按名字还原（存档里存名字而不是序号，枚举增删才不会错位）。 */
        fun fromName(name: String?): TodoSection? = entries.firstOrNull { it.name == name }

        /** `rememberSaveable` 用的 saver：存名字，坏的/过期的值一律回落 [TODAY]。 */
        val Saver = androidx.compose.runtime.saveable.Saver<TodoSection, String>(
            save = { it.name },
            restore = { fromName(it) ?: TODAY },
        )
    }
}

/** 待办集里的四种视图（对齐桌面端 日 / 周 / 月 / 项目）。 */
enum class CollectionMode(val label: String) {
    DAY("日"),
    WEEK("周"),
    MONTH("月"),
    PROJECT("项目"),
}

/**
 * 待办全功能页（route `todo`）。
 *
 * 对应桌面端「每日待办」控制台的五个页面：今日待办 / 待办集（日·周·月·项目）/
 * 长期任务 / 历史任务 / 统计数据。
 *
 * 移动端取舍：
 *  - 不做左侧导航栏（手机上没有那个宽度），五个工作区做成顶部单行分段控件；
 *    平板上由宿主改成分栏 + 竖排导航（见 [TodoScreen]）。
 *  - **待办集**的四视图再套一层分段控件，只有在这一段里出现。
 *  - 所有写操作都直接落盘（`TodoViewModel`），没有「保存」按钮 —— 待办是随手记的，
 *    加一层保存等于每次都要确认。
 */
@Composable
fun TodoScreen(
    onBack: () -> Unit,
    vm: TodoViewModel,
) {
    val ctx = LocalContext.current
    // 2.2.7：本页自己触发一次读盘。此前只靠首页两张卡的 LaunchedEffect 先跑过，
    // 所有入口都经过首页所以看不出来；一旦将来有「直接落到待办页」的入口，
    // 表现就是永远空列表。`load` 本身幂等（`startedLoad` 守门）。
    LaunchedEffect(Unit) { vm.load(ctx) }
    var section by rememberSaveable(stateSaver = TodoSection.Saver) { mutableStateOf(TodoSection.TODAY) }

    cn.edu.sicnu.scnujw.ui.common.ScnuPage(
        title = "待办",
        largeTitle = false,
        onBack = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = cn.edu.sicnu.scnujw.ui.common.scnuTopInset()),
        ) {
            ScnuSegmented(
                options = TodoSection.entries,
                selected = section,
                onSelect = { section = it },
                label = { it.label },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
            )
            TodoPane(
                vm = vm,
                section = section,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onSectionChange = { section = it },
            )
        }
    }
}

/**
 * 五个工作区的内容体（不带页面壳）。
 *
 * 独立出来是为了让平板首页右栏的「待办」tab 与全功能页共用同一份实现 ——
 * 用户明确要求「右栏 tab 直接复用全功能子页」，两份各写一遍必然会漂。
 *
 * @param showSectionNav 为 false 时不在内部画顶部工作区切换（外层已经画了 / 由宿主决定）。
 */
@Composable
fun TodoPane(
    vm: TodoViewModel,
    section: TodoSection,
    modifier: Modifier = Modifier,
    showSectionNav: Boolean = false,
    onSectionChange: (TodoSection) -> Unit = {},
) {
    Column(modifier) {
        if (showSectionNav) {
            ScnuSegmented(
                options = TodoSection.entries,
                selected = section,
                onSelect = onSectionChange,
                label = { it.label },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
            )
        }
        when (section) {
            TodoSection.TODAY -> TodaySection(vm)
            TodoSection.COLLECTION -> CollectionSection(vm)
            TodoSection.ROUTINES -> RoutinesSection(vm)
            TodoSection.STATS -> StatsSection(vm)
        }
    }
}

/* ─────────────────────────── 今日 ─────────────────────────── */

@Composable
private fun TodaySection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    val view = vm.todayView()
    var showDone by rememberSaveable { mutableStateOf(true) }
    val pending = view.items.filter { !it.done }
    val done = view.items.filter { it.done }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item("todo-ring") {
            TodayRingCard(view)
        }
        item("todo-input") {
            ScnuGroup {
                TodoInput(
                    value = vm.draft,
                    onValueChange = { vm.draft = it },
                    placeholder = "加一件今天要做的事，回车确认",
                    onAdd = { vm.add(ctx) },
                    enabled = vm.loaded,
                )
            }
        }
        if (pending.isEmpty() && done.isEmpty()) {
            item("todo-empty") {
                ScnuGroup {
                    Text(
                        "今天是一张白纸，写下第一件事吧。",
                        style = ScnuType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuGeometry.CardInset),
                    )
                }
            }
        }
        if (pending.isNotEmpty()) {
            item("todo-pending") {
                ScnuGroup {
                    pending.forEachIndexed { index, item ->
                        if (index > 0) ScnuDivider(startIndent = 34.dp)
                        TodoItemRow(
                            item = item,
                            onToggle = { vm.toggleItem(ctx, item) },
                            onDelete = { vm.remove(ctx, item.id) },
                        )
                    }
                }
            }
        }
        if (done.isNotEmpty()) {
            item("todo-done") {
                ScnuGroup {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showDone = !showDone }
                            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (showDone) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(ScnuSpace.xxs))
                        Text(
                            "已完成 ${done.size}",
                            style = ScnuType.RowSummary,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "清空",
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { vm.clearDone(ctx, vm.today) }
                                .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
                        )
                    }
                    if (showDone) {
                        ScnuDivider(startIndent = 34.dp)
                        done.forEachIndexed { index, item ->
                            if (index > 0) ScnuDivider(startIndent = 34.dp)
                            TodoItemRow(
                                item = item,
                                onToggle = { vm.toggleItem(ctx, item) },
                                onDelete = { vm.remove(ctx, item.id) },
                            )
                        }
                    }
                }
            }
        }
        item("todo-carry") {
            ScnuGroup {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("未完成任务延续", style = ScnuType.RowTitle, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "开启后，没做完的会顺延到第二天；关闭则留在历史任务里。",
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(ScnuSpace.s))
                    cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch(
                        checked = vm.doc.carryOver,
                        onCheckedChange = { vm.setCarryOver(ctx, it) },
                    )
                }
            }
        }
    }
}

/** 今日进度环 + 一句状态。全完成时转成功色。 */
@Composable
private fun TodayRingCard(view: DayView) {
    val cs = MaterialTheme.colorScheme
    val done = view.done
    val total = view.total
    val ratio = view.ratio
    val ringColor = if (total > 0 && done == total) cs.primary else cs.secondary

    ScnuGroup {
        Row(
            Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = size.minDimension * 0.11f
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(
                        color = cs.surfaceVariant,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke),
                    )
                    if (ratio > 0f) {
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * ratio,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                        )
                    }
                }
                Text(
                    text = if (total == 0) "0" else "${(ratio * 100).toInt()}%",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                )
            }
            Spacer(Modifier.width(ScnuSpace.m))
            Column(Modifier.weight(1f)) {
                Text("今天", style = ScnuType.RowTitle, color = cs.onSurface)
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    text = when {
                        total == 0 -> "还没有安排"
                        done == total -> "全部完成啦"
                        else -> "完成 $done / $total · 还有 ${total - done} 件"
                    },
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/* ─────────────────────────── 待办集（日 / 周 / 月 / 项目） ─────────────────────────── */

@Composable
private fun CollectionSection(vm: TodoViewModel) {
    var mode by rememberSaveable { mutableStateOf(CollectionMode.DAY) }
    Column(Modifier.fillMaxSize()) {
        ScnuSegmented(
            options = CollectionMode.entries,
            selected = mode,
            onSelect = { mode = it },
            label = { it.label },
            modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xs),
        )
        when (mode) {
            CollectionMode.DAY -> DayCollection(vm)
            CollectionMode.WEEK -> WeekCollection(vm)
            CollectionMode.MONTH -> MonthCollection(vm)
            CollectionMode.PROJECT -> ProjectCollection(vm)
        }
    }
}

@Composable
private fun DayCollection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    val date = vm.browsing
    val view = vm.viewOf(date)
    var draft by remember(date) { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item("day-nav") {
            DayNavigator(
                date = date,
                today = vm.today,
                onPrev = { vm.browseTo(date.minusDays(1)) },
                onNext = { vm.browseTo(date.plusDays(1)) },
                onToday = { vm.browseTo(vm.today) },
            )
        }
        item("day-input") {
            ScnuGroup {
                TodoInput(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = "给这一天加一条",
                    onAdd = {
                        if (TodoRules.normalize(draft).isNotEmpty()) {
                            vm.addAt(ctx, draft, date)
                            draft = ""
                        }
                    },
                    enabled = vm.loaded,
                )
            }
        }
        item("day-list") {
            ScnuGroup {
                if (view.items.isEmpty()) {
                    Text(
                        "这一天还没有安排。",
                        style = ScnuType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuGeometry.CardInset),
                    )
                } else {
                    view.items.forEachIndexed { index, item ->
                        if (index > 0) ScnuDivider(startIndent = 34.dp)
                        TodoItemRow(
                            item = item,
                            onToggle = { vm.toggleItem(ctx, item) },
                            onDelete = { vm.remove(ctx, item.id) },
                            showOrigin = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayNavigator(
    date: LocalDate,
    today: LocalDate,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isToday = date == today
    ScnuGroup {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "前一天",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = onPrev),
            )
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "${date.monthValue} 月 ${date.dayOfMonth} 日 ${weekdayCn(date)}",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                )
                if (isToday) {
                    ScnuBadge("今天", tone = ScnuBadgeTone.Accent)
                } else {
                    Text(
                        "回到今天",
                        style = ScnuType.Caption,
                        color = cs.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onToday)
                            .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "后一天",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = onNext),
            )
        }
    }
}

@Composable
private fun WeekCollection(vm: TodoViewModel) {
    val monday = TodoDay.mondayOf(vm.browsing)
    var weekStart by rememberSaveable { mutableStateOf(monday.toString()) }
    // 首次进入按当前浏览日定位；之后用户翻周不再跟随
    val start = runCatching { LocalDate.parse(weekStart) }.getOrDefault(monday)
    val days = TodoDay.week(start)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("week-nav") {
            ScnuGroup {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "上一周",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50))
                            .clickable { weekStart = start.minusWeeks(1).toString() },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${start.monthValue}/${start.dayOfMonth} — ${start.plusDays(6).monthValue}/${start.plusDays(6).dayOfMonth}",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "本周",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { weekStart = monday.toString() }
                            .padding(horizontal = ScnuSpace.xs),
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "下一周",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50))
                            .clickable { weekStart = start.plusWeeks(1).toString() },
                    )
                }
            }
        }
        // 窄屏：七天竖排小节（横向七列在 400dp 宽的手机上每列只剩 50dp，读不了）
        days.forEach { date ->
            item("week-$date") {
                DayCard(
                    date = date,
                    today = vm.today,
                    view = vm.viewOf(date),
                    onOpen = { vm.browseTo(date) },
                    vm = vm,
                )
            }
        }
    }
}

@Composable
private fun DayCard(
    date: LocalDate,
    today: LocalDate,
    view: DayView,
    onOpen: () -> Unit,
    vm: TodoViewModel,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    ScnuGroup {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        weekdayCn(date),
                        style = ScnuType.RowTitle,
                        color = if (date == today) cs.primary else cs.onSurface,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        "${date.monthValue}/${date.dayOfMonth}",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                    )
                    if (date == today) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge("今天", tone = ScnuBadgeTone.Accent)
                    }
                }
                if (view.total > 0) {
                    Text(
                        "完成 ${view.done}/${view.total}",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            Text(
                "安排",
                style = ScnuType.Caption,
                color = cs.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onOpen)
                    .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
            )
        }
        val shown = view.items.take(3)
        if (shown.isNotEmpty()) {
            shown.forEachIndexed { index, item ->
                if (index > 0) ScnuDivider(startIndent = 34.dp)
                TodoItemRow(
                    item = item,
                    onToggle = { vm.toggleItem(ctx, item) },
                    onDelete = { vm.remove(ctx, item.id) },
                )
            }
            if (view.items.size > shown.size) {
                Text(
                    "还有 ${view.items.size - shown.size} 条",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
                )
            }
        }
    }
}

@Composable
private fun MonthCollection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    var cursor by rememberSaveable { mutableStateOf(YearMonth.from(vm.today).toString()) }
    val month = runCatching { YearMonth.parse(cursor) }.getOrDefault(YearMonth.from(vm.today))
    val cells = remember(month) { monthCells(month) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("month-nav") {
            ScnuGroup {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "上个月",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50))
                            .clickable { cursor = month.minusMonths(1).toString() },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${month.year} 年 ${month.monthValue} 月",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "本月",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { cursor = YearMonth.from(vm.today).toString() }
                            .padding(horizontal = ScnuSpace.xs),
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "下个月",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50))
                            .clickable { cursor = month.plusMonths(1).toString() },
                    )
                }
            }
        }
        item("month-grid") {
            MonthGrid(
                month = month,
                cells = cells,
                today = vm.today,
                browsing = vm.browsing,
                dayView = { date -> vm.viewOf(date) },
                onPick = { vm.browseTo(it) },
            )
        }
        item("month-day") {
            ScnuGroup {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${vm.browsing.monthValue} 月 ${vm.browsing.dayOfMonth} 日 ${weekdayCn(vm.browsing)}",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "在「日」视图里编辑",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val view = vm.viewOf(vm.browsing)
                if (view.items.isEmpty()) {
                    Text(
                        "这一天还没有安排。",
                        style = ScnuType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = ScnuGeometry.CardInset,
                            end = ScnuGeometry.CardInset,
                            bottom = ScnuGeometry.CardInset,
                        ),
                    )
                } else {
                    view.items.forEachIndexed { index, item ->
                        if (index > 0) ScnuDivider(startIndent = 34.dp)
                        TodoItemRow(
                            item = item,
                            onToggle = { vm.toggleItem(ctx, item) },
                            onDelete = { vm.remove(ctx, item.id) },
                        )
                    }
                }
            }
        }
    }
}

/** 月历格：周一开头，每格显示「完成/总数」。 */
@Composable
private fun MonthGrid(
    month: YearMonth,
    cells: List<List<LocalDate?>>,
    today: LocalDate,
    browsing: LocalDate,
    dayView: (LocalDate) -> DayView,
    onPick: (LocalDate) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(ScnuSpace.s)) {
            Row(Modifier.fillMaxWidth()) {
                TodoDay.WEEKDAY_LABELS.forEach { label ->
                    Text(
                        label,
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            cells.forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { date ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .padding(1.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        date == null -> Color.Transparent
                                        date == browsing -> cs.primaryContainer
                                        date == today -> cs.secondaryContainer
                                        else -> Color.Transparent
                                    },
                                )
                                .then(
                                    if (date != null) Modifier.clickable { onPick(date) } else Modifier,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (date != null) {
                                val view = dayView(date)
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        style = ScnuType.Caption,
                                        color = cs.onSurface,
                                    )
                                    if (view.total > 0) {
                                        Text(
                                            "${view.done}/${view.total}",
                                            style = ScnuType.Caption,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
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
}

@Composable
private fun ProjectCollection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var projectName by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var addingTaskTo by remember { mutableStateOf<String?>(null) }
    var dialogDraft by remember { mutableStateOf("") }
    val projects = vm.projects()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("proj-add") {
            ScnuGroup {
                Row(
                    Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "新建项目",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { projectName = ""; adding = true }
                            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
                    )
                }
            }
        }
        if (projects.isEmpty()) {
            item("proj-empty") {
                ScnuGroup {
                    Text(
                        "把大目标拆成任务放进来，再挑几条加入今天。",
                        style = ScnuType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuGeometry.CardInset),
                    )
                }
            }
        }
        projects.forEach { project ->
            item("proj-${project.id}") {
                ProjectCard(
                    project = project,
                    expanded = project.id in expanded,
                    onToggleExpand = {
                        expanded = if (project.id in expanded) expanded - project.id else expanded + project.id
                    },
                    onAddTask = { addingTaskTo = project.id; dialogDraft = "" },
                    onAddToToday = { vm.pushProjectToDay(ctx, project, null, vm.today) },
                    onRemove = { vm.removeProject(ctx, project.id) },
                    onToggleTask = { vm.updateProject(ctx, TodoProjects.toggleTask(project, it)) },
                    onToggleSubtask = { tid, sid -> vm.updateProject(ctx, TodoProjects.toggleSubtask(project, tid, sid)) },
                    onRemoveTask = { vm.updateProject(ctx, TodoProjects.removeTask(project, it)) },
                )
            }
        }
    }

    ScnuInputDialog(
        visible = adding,
        onDismissRequest = { adding = false },
        title = "新建项目",
        value = projectName,
        onValueChange = { projectName = it },
        confirmText = "创建",
        onConfirm = {
            vm.addProject(ctx, projectName)
            adding = false
        },
        placeholder = "比如：毕业论文",
        counter = "${projectName.length}/${TodoProjects.MAX_NAME}",
    )

    ScnuInputDialog(
        visible = addingTaskTo != null,
        onDismissRequest = { addingTaskTo = null },
        title = "加一个任务",
        value = dialogDraft,
        onValueChange = { dialogDraft = it },
        confirmText = "添加",
        onConfirm = {
            val pid = addingTaskTo
            val project = projects.firstOrNull { it.id == pid }
            if (project != null) vm.updateProject(ctx, TodoProjects.addTask(project, dialogDraft))
            addingTaskTo = null
        },
        placeholder = "这一步要做什么",
    )
}

@Composable
private fun ProjectCard(
    project: TodoProject,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onAddTask: () -> Unit,
    onAddToToday: () -> Unit,
    onRemove: () -> Unit,
    onToggleTask: (String) -> Unit,
    onToggleSubtask: (String, String) -> Unit,
    onRemoveTask: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val color = Color(TodoProjects.colorOf(project.color))
    ScnuGroup {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color))
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                project.name,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${project.doneCount}/${project.total}",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (expanded) {
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
            project.tasks.forEachIndexed { index, task ->
                if (index > 0) ScnuDivider(startIndent = 34.dp)
                ProjectTaskRow(
                    task = task,
                    onToggle = { onToggleTask(task.id) },
                    onRemove = { onRemoveTask(task.id) },
                    onToggleSubtask = { onToggleSubtask(task.id, it) },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "加任务",
                    style = ScnuType.Caption,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onAddTask)
                        .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "整个项目加入今天",
                    style = ScnuType.Caption,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onAddToToday)
                        .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "删除项目",
                    tint = cs.outline,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onRemove)
                        .padding(2.dp),
                )
            }
        }
    }
}

@Composable
private fun ProjectTaskRow(
    task: TodoProjectTask,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    onToggleSubtask: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xxs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(50)).clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (task.done) cs.primary else Color.Transparent)
                        .then(
                            if (task.done) Modifier else Modifier.borderColor(cs.outline),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (task.done) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(12.dp))
                    }
                }
            }
            Text(
                task.text,
                style = ScnuType.Body,
                color = if (task.done) cs.onSurfaceVariant else cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (task.subtasks.isNotEmpty()) {
                Text("${task.subtaskDone}/${task.subtasks.size}", style = ScnuType.Caption, color = cs.onSurfaceVariant)
                Spacer(Modifier.width(ScnuSpace.xs))
            }
            Icon(
                Icons.Filled.Close,
                contentDescription = "删除任务",
                tint = cs.outline,
                modifier = Modifier.size(15.dp).clip(RoundedCornerShape(50)).clickable(onClick = onRemove).padding(1.dp),
            )
        }
        task.subtasks.forEach { sub ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, top = 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onToggleSubtask(sub.id) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = if (sub.done) cs.primary else cs.outline,
                    modifier = Modifier.size(12.dp),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(
                    sub.text,
                    style = ScnuType.Caption,
                    color = if (sub.done) cs.onSurfaceVariant else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/* ─────────────────────────── 长期任务 ─────────────────────────── */

@Composable
private fun RoutinesSection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    var draft by remember { mutableStateOf("") }
    val routines = vm.routines()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item("routine-input") {
            ScnuGroup {
                TodoInput(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = "长期任务，比如：每周三交作业",
                    onAdd = {
                        if (TodoRules.normalize(draft).isNotEmpty()) {
                            vm.routineDraft = draft
                            vm.addRoutine(ctx)
                            draft = ""
                        }
                    },
                    enabled = vm.loaded,
                )
            }
        }
        item("routine-tip") {
            Text(
                "写成「每周三交作业」或「每 3 天跑步」会自动识别重复方式；默认 90 天，到期可续期。",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (routines.isEmpty()) {
            item("routine-empty") {
                ScnuGroup {
                    Text(
                        "还没有长期任务。健身、每周三交作业这类事放这里，到日子会自动出现在今天。",
                        style = ScnuType.Body,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuGeometry.CardInset),
                    )
                }
            }
        } else {
            item("routine-list") {
                ScnuGroup {
                    routines.forEachIndexed { index, routine ->
                        if (index > 0) ScnuDivider(startIndent = 34.dp)
                        RoutineRow(
                            routine = routine,
                            today = vm.today,
                            onToggle = { vm.toggleRoutine(ctx, routine.id) },
                            onRenew = { vm.renewRoutine(ctx, routine.id) },
                            onRemove = { vm.removeRoutine(ctx, routine.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineRow(
    routine: TodoRoutine,
    today: LocalDate,
    onToggle: () -> Unit,
    onRenew: () -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val expired = TodoRoutines.isExpired(routine, today)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                routine.text,
                style = ScnuType.Body,
                color = if (routine.active && !expired) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScnuBadge(TodoRoutines.label(routine.repeat), tone = ScnuBadgeTone.Neutral)
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(
                    when {
                        expired -> "已到期"
                        !routine.active -> "已暂停"
                        else -> "还剩 ${TodoRoutines.daysLeft(routine, today)} 天"
                    },
                    style = ScnuType.Caption,
                    color = if (expired) cs.error else cs.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        if (expired) {
            Text(
                "续期",
                style = ScnuType.Caption,
                color = cs.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onRenew)
                    .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
            )
        } else {
            cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch(
                checked = routine.active,
                onCheckedChange = { onToggle() },
            )
        }
        Icon(
            Icons.Filled.Close,
            contentDescription = "删除长期任务",
            tint = cs.outline,
            modifier = Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onRemove)
                .padding(2.dp),
        )
    }
}

/* ─────────────────────────── 历史（统计页的一个块） ─────────────────────────── */

/**
 * 「历史任务」块（2.2.1 起并入统计页，放在「最近完成」下面）。
 *
 * 抽成 [androidx.compose.foundation.lazy.LazyListScope] 扩展而不是一个独立 `@Composable`，
 * 是为了让它直接长在统计页那条 LazyColumn 里：两段各自套一层 LazyColumn 会在嵌套滚动上打架。
 */
private fun LazyListScope.historyBlock(
    vm: TodoViewModel,
    today: LocalDate,
    onRestore: (TodoItem) -> Unit,
    onDelete: (TodoItem) -> Unit,
    onClear: () -> Unit,
) {
    val history = vm.history()
    item("history-head") {
        Text(
            "没做完的会留在这里 ${TodoRules.HISTORY_KEEP_DAYS} 天，之后只记条数。",
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (history.isEmpty()) {
        item("history-empty") {
            ScnuGroup {
                Text(
                    "没有历史任务。",
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(ScnuGeometry.CardInset),
                )
            }
        }
    } else {
        item("history-list") {
            ScnuGroup {
                history.forEachIndexed { index, item ->
                    if (index > 0) ScnuDivider(startIndent = 34.dp)
                    HistoryRow(
                        item = item,
                        today = today,
                        onRestore = { onRestore(item) },
                        onDelete = { onDelete(item) },
                    )
                }
            }
        }
        item("history-clear") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ScnuPrimaryButton(
                    text = "清空历史任务",
                    onClick = onClear,
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
    }
    if (vm.doc.archived > 0) {
        item("history-archived") {
            Text(
                "更早的 ${vm.doc.archived} 条已归档",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HistoryRow(
    item: TodoItem,
    today: LocalDate,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.text,
                style = ScnuType.Body,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                relativeDay(item.date, today),
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
        Text(
            "放回今天",
            style = ScnuType.Caption,
            color = cs.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onRestore)
                .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Icon(
            Icons.Filled.Close,
            contentDescription = "删除",
            tint = cs.outline,
            modifier = Modifier.size(16.dp).clip(RoundedCornerShape(50)).clickable(onClick = onDelete).padding(2.dp),
        )
    }
}

/* ─────────────────────────── 统计 ─────────────────────────── */

@Composable
private fun StatsSection(vm: TodoViewModel) {
    val ctx = LocalContext.current
    val stats = vm.stats()
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item("stats-cards") {
            Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s)) {
                StatCard("累计完成", stats.totalDone.toString(), Modifier.weight(1f))
                StatCard("连续打卡", "${stats.streakDays}", Modifier.weight(1f))
            }
        }
        item("stats-cards2") {
            Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s)) {
                StatCard("近 7 天", stats.last7Days.toString(), Modifier.weight(1f))
                StatCard("完成率", "${(stats.completionRate * 100).toInt()}%", Modifier.weight(1f))
            }
        }
        item("stats-trend") {
            TrendCard(stats)
        }
        item("stats-heat") {
            HeatmapCard(stats)
        }
        if (stats.recent.isNotEmpty()) {
            item("stats-recent") {
                ScnuSectionTitle("最近完成")
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuGroup {
                    stats.recent.forEachIndexed { index, event ->
                        if (index > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                        ScnuRow(
                            title = event.text,
                            summary = event.source,
                            trailing = { Text("完成", style = ScnuType.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        )
                    }
                }
            }
        }
        // 2.2.1：原来的「历史」工作区并到这里 —— 和统计一样在讲「过去」，
        // 放在「最近完成」下面，顺理成章地接在同一页里。
        item("stats-history-title") {
            ScnuSectionTitle("历史任务")
        }
        historyBlock(
            vm = vm,
            today = vm.today,
            onRestore = { vm.restore(ctx, it.id) },
            onDelete = { vm.remove(ctx, it.id) },
            onClear = { confirmClear = true },
        )
    }

    ScnuDialog(
        visible = confirmClear,
        onDismissRequest = { confirmClear = false },
        title = "清空历史任务？",
        message = "只清空这个列表，不影响今天的待办与统计。",
        confirmText = "清空",
        onConfirm = {
            vm.clearHistory(ctx)
            confirmClear = false
        },
        dismissText = "取消",
        destructive = true,
    )
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            Text(label, style = ScnuType.Caption, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(value, style = ScnuType.PageTitleExpanded, color = cs.onSurface)
        }
    }
}

@Composable
private fun TrendCard(stats: TodoStats) {
    val cs = MaterialTheme.colorScheme
    val max = (stats.daily.maxOfOrNull { it.done } ?: 0).coerceAtLeast(1)
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            Text("最近 14 天", style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.height(ScnuSpace.s))
            Row(
                Modifier.fillMaxWidth().height(120.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val today = stats.daily.lastOrNull()?.date
                stats.daily.forEach { day ->
                    val fraction = day.done.toFloat() / max
                    val isToday = day.date == today
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        // 空日子也留 10dp 的底条：全 0 时整行都看不见，会以为图没加载出来
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((10 + 92 * fraction).dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when {
                                        day.done == 0 -> cs.surfaceVariant
                                        isToday -> cs.primary
                                        else -> cs.secondary
                                    },
                                ),
                        )
                        Spacer(Modifier.height(ScnuSpace.xxs))
                        Text(
                            day.date.dayOfMonth.toString(),
                            style = ScnuType.Caption,
                            color = if (isToday) cs.primary else cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapCard(stats: TodoStats) {
    val cs = MaterialTheme.colorScheme
    val max = (stats.heatmap.flatten().maxOrNull() ?: 0).coerceAtLeast(1)
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            Text("最近 15 周", style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.height(ScnuSpace.s))
            // 格子撑满可用宽度：15 周 × 7 天固定 14dp 在手机上只占一半，右边会空一大块。
            // 行优先画（先周一那一行），跟日历的阅读顺序一致。
            val cellGap = 3.dp
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cell = ((maxWidth - cellGap * (stats.heatmap.size - 1)) / stats.heatmap.size)
                    .coerceAtMost(18.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(cellGap)) {
                    stats.heatmap.forEach { week ->
                        Column(verticalArrangement = Arrangement.spacedBy(cellGap)) {
                            week.forEach { count ->
                                val alpha = if (count == 0) 0f else (0.25f + 0.75f * (count.toFloat() / max))
                                Box(
                                    Modifier
                                        .size(cell)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(
                                            if (count == 0) cs.surfaceVariant
                                            else cs.primary.copy(alpha = alpha.coerceIn(0.25f, 1f)),
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 工具 ─────────────────────────── */

/** 周一开头的月历格（本地实现，避免与竞赛赛程的月历耦合）。 */
private fun monthCells(month: YearMonth): List<List<LocalDate?>> {
    val first = month.atDay(1)
    val lead = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val cells = ArrayList<LocalDate?>(lead + days + 6)
    repeat(lead) { cells += null }
    for (d in 1..days) cells += month.atDay(d)
    while (cells.size % 7 != 0) cells += null
    return cells.chunked(7)
}

private fun weekdayCn(date: LocalDate): String =
    "周" + "一二三四五六日"[date.dayOfWeek.value - 1]

/** 「昨天」「3 天前」「6/12」这类相对日期。 */
internal fun relativeDay(raw: String, today: LocalDate): String {
    val date = TodoDay.parse(raw) ?: return raw
    val days = TodoDay.daysBetween(date, today)
    return when {
        days <= 0L -> "${date.monthValue}/${date.dayOfMonth}"
        days == 1L -> "昨天（${date.monthValue}/${date.dayOfMonth}）"
        days < 7L -> "$days 天前（${date.monthValue}/${date.dayOfMonth}）"
        else -> "${date.monthValue}/${date.dayOfMonth}"
    }
}

/** 一个带 1dp 描边的方框（项目任务的小勾选框用；Material 没有直接对应 API）。 */
private fun Modifier.borderColor(color: Color): Modifier =
    this.border(1.5.dp, color, RoundedCornerShape(5.dp))
