package cn.edu.sicnu.scnujw.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.calendar.AcademicCalendar
import cn.edu.sicnu.scnujw.core.calendar.AcademicCalendarRepository
import cn.edu.sicnu.scnujw.core.calendar.CalendarSemester
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPaneDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

/** 「第 N 周」列宽：25 行日期左缘必须对齐，所以用固定列宽（组件几何常量） */
private val WeekIndexWidth = 56.dp

/**
 * 校历查询：数据来自 APK 内置的 `assets/calendar/academic_calendar.json`（不联网）。
 * 更新方式：改 JSON → 发版；顶栏徽章显示数据版本日期。
 *
 * 版式（分组原型）：页头（校历 + 来源副标题 + 内置版本徽章）→ 学期 chip
 * → 汇总数据卡 → 周行 Group（当前周 AccentSoft）→ 备注数据卡。
 */
@Composable
fun AcademicCalendarScreen(nav: androidx.navigation.NavController?) {
    val ctx = LocalContext.current
    val loaded = remember {
        runCatching { AcademicCalendarRepository.load(ctx) }
    }
    val calendar = loaded.getOrNull()

    ScnuPage(
        title = "校历",
        wideMaxWidth = 1200.dp,
        subtitle = calendar?.source,
        // 2.2.2：改成**打开即定位到本周**之后，首帧要把列表滚到本周那一行。
        // 程序化 `scrollToItem` 不走嵌套滚动，折叠式大标题收不到这次位移，
        // 结果是大标题停在展开态、压在周次行上。这里改用固定 52dp 的紧凑标题栏，
        // 与课表、成绩这些同样会被定位的列表页保持一致。
        largeTitle = false,
        onBack = nav?.let { n -> { n.navigateUp() } },
        actions = {
            calendar?.let { ScnuBadge("内置 ${it.updatedAt}") }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (calendar == null) {
                CalendarMissing()
                return@Column
            }
            CalendarBody(calendar)
        }
    }
}

/** 内置 JSON 读失败：数据页空/错态走 [ScnuStateView]，不写文件路径这类技术细节。 */
@Composable
private fun CalendarMissing() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ScnuStateView(
            title = "校历数据缺失",
            body = "校历数据缺失，请升级 App 后使用",
            isError = true,
        )
    }
}

@Composable
private fun CalendarBody(calendar: AcademicCalendar) {
    val today = remember { LocalDate.now() }
    val semesters = calendar.semesters
    if (semesters.isEmpty()) {
        CalendarMissing()
        return
    }

    val defaultIndex = remember(today, semesters) {
        semesters.indexOfFirst { it.weekOf(today) != null }.takeIf { it >= 0 } ?: 0
    }
    var selectedIndex by rememberSaveable { mutableIntStateOf(defaultIndex) }
    val index = selectedIndex.coerceIn(0, semesters.lastIndex)
    val selected = semesters[index]
    val currentWeek = remember(selected, today) { selected.weekOf(today) }
    val notes = calendar.notes + selected.notes
    // 2.2.2：周次一律 1→N 自然顺序，打开时**定位到本周**，上下滑看其他周。
    // 之前把本周钉在最上面：用户滑下去之后，上面的「本周」早滚出了屏幕，
    // 想回来只能手动往上滑 —— 列表顺序因此变成了假的「1→N」。
    val weeks = remember(selected) { (1..selected.weekCount).toList() }
    // 手机：周次是独立的 Lazy 项（不是一整块 ScnuGroup），否则滚动定位只能定位到
    // 「整块周次表」的顶部，定位到本周就成了空话。前面固定有 2 项：学期 chip 与汇总卡。
    val anchorIndex = calendarAnchorIndex(headItems = ITEM_OFFSET_PHONE, week = currentWeek)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var anchoredFor by rememberSaveable { mutableStateOf<Int?>(null) }
    // 只有首次进入与切学期时定位一次；用户手动滑动后不再抢滚动位置。
    LaunchedEffect(index, anchorIndex) {
        if (anchoredFor != index) {
            anchoredFor = index
            if (anchorIndex > 0) runCatching { listState.scrollToItem(anchorIndex) }
        }
    }

    // 平板：两个学期并排各占一栏，学期切换控件在这种情况下是多余的。
    if (rememberTwoPane() && semesters.size > 1) {
        Row(Modifier.fillMaxSize()) {
            semesters.forEachIndexed { i, semester ->
                if (i > 0) ScnuPaneDivider()
                CalendarSemesterPane(
                    semester = semester,
                    today = today,
                    currentWeek = remember(semester, today) { semester.weekOf(today) },
                    // 全局备注（学年口径）只在左栏出现一次：两栏并排时重复同一段说明，
                    // 看起来像渲染错误；右栏只留该学期自己的备注。
                    notes = if (i == 0) calendar.notes + semester.notes else semester.notes,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    topInset = scnuTopInset() + ScnuSpace.xs,
                )
            }
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        // Group 自带 16dp 横向页边距：LazyColumn 不再加左右 inset，其余卡自带 padding 对齐
        contentPadding = PaddingValues(
            top = scnuTopInset() + ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item(key = "semesters") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpace.m)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                semesters.forEachIndexed { i, semester ->
                    ScnuChip(
                        selected = i == index,
                        onClick = { selectedIndex = i },
                        label = semester.name,
                    )
                }
            }
        }

        item(key = "summary") {
            Box(Modifier.padding(horizontal = ScnuSpace.m)) {
                SummaryCard(
                    semester = selected,
                    currentWeek = currentWeek,
                    onBackToThisWeek = {
                        scope.launch {
                            runCatching { listState.animateScrollToItem(anchorIndex) }
                        }
                    },
                )
            }
        }

        // 一整张卡里逐行渲染（每行自己带 separator），不再包 ScnuGroup：
        // 组是单个 composable，滚到组首才算「滚到周次」，定位不到具体某周。
        item(key = "weeks-start") { WeekListCardTop() }
        itemsIndexed(weeks, key = { _, week -> "week-$week" }) { i, week ->
            if (i > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
            WeekRow(semester = selected, week = week, isCurrent = week == currentWeek)
        }
        item(key = "weeks-end") { WeekListCardBottom() }

        if (notes.isNotEmpty()) {
            item(key = "notes") {
                Box(Modifier.padding(horizontal = ScnuSpace.m)) { NotesCard(notes) }
            }
        }
    }
}

/** 平板上一个学期的整栏：汇总卡 + 周次表 + 备注，自己滚动。 */
@Composable
private fun CalendarSemesterPane(
    semester: CalendarSemester,
    today: LocalDate,
    currentWeek: Int?,
    notes: List<String>,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
) {
    // 与手机同一口径（2.2.2）：1→N 自然序，打开即定位到本周，两栏各自定位互不影响。
    val weeks = remember(semester) { (1..semester.weekCount).toList() }
    val anchorIndex = calendarAnchorIndex(headItems = ITEM_OFFSET_TABLET, week = currentWeek)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(semester.name, anchorIndex) {
        if (anchorIndex > 0) runCatching { listState.scrollToItem(anchorIndex) }
    }
    LazyColumn(
        modifier,
        state = listState,
        contentPadding = PaddingValues(top = topInset, bottom = ScnuSpace.xl),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item(key = "summary-${semester.name}") {
            Box(Modifier.padding(horizontal = ScnuSpace.m)) {
                SummaryCard(
                    semester = semester,
                    currentWeek = currentWeek,
                    onBackToThisWeek = {
                        scope.launch {
                            runCatching { listState.animateScrollToItem(anchorIndex) }
                        }
                    },
                )
            }
        }
        item(key = "weeks-start-${semester.name}") { WeekListCardTop() }
        itemsIndexed(weeks, key = { _, week -> "week-${semester.name}-$week" }) { i, week ->
            if (i > 0) ScnuDivider(startIndent = ScnuGeometry.CardInset)
            WeekRow(semester = semester, week = week, isCurrent = week == currentWeek)
        }
        item(key = "weeks-end-${semester.name}") { WeekListCardBottom() }
        if (notes.isNotEmpty()) {
            item(key = "notes-${semester.name}") {
                Box(Modifier.padding(horizontal = ScnuSpace.m)) { NotesCard(notes) }
            }
        }
    }
}

/**
 * 周次表卡片的顶/底封口。手机上周次是独立的 Lazy 项（只有这样才能滚动定位到某一周），
 * 所以圆角与卡面由这三段拼出来：顶圆角、中间行、底圆角。中间行的左右页边距由
 * [WeekRow] 自己的 `ScnuGeometry.PageMargin` 保证。
 */
@Composable
private fun WeekListCardTop() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.PageMargin)
            .height(ScnuSpace.s)
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(MaterialTheme.colorScheme.surface),
    )
}

@Composable
private fun WeekListCardBottom() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.PageMargin)
            .height(ScnuSpace.s)
            .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
            .background(MaterialTheme.colorScheme.surface),
    )
}

/**
 * 列表里「本周」那一行的下标。
 *
 * [headItems] 是第 1 周**之前**已经占掉的项数（含周次卡的顶封口那一项 —— 它也是独立
 * Lazy 项，数漏一个就会永远停在上一周）。没有当前周（历史学期）时回到列表顶部。
 */
fun calendarAnchorIndex(headItems: Int, week: Int?): Int =
    if (week == null || week < 1) 0 else headItems + week - 1

/**
 * 手机列表在第 1 周之前有三项：学期 chip、汇总卡、周次卡顶封口。
 */
private const val ITEM_OFFSET_PHONE = 3

/** 平板每一栏在第 1 周之前有两项：汇总卡、周次卡顶封口。 */
private const val ITEM_OFFSET_TABLET = 2

/**
 * 汇总卡：学期全名 20sp + 开学日 / 总周数 13sp + 当前周 Accent 徽章。
 *
 * [onBackToThisWeek]（2.2.2）：当前周徽章变成可点，点一下滚回本周 ——
 * 打开即定位到本周之后，滑远了总得有个不必用手指翻回去的入口。
 */
@Composable
private fun SummaryCard(
    semester: CalendarSemester,
    currentWeek: Int?,
    onBackToThisWeek: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDataCard {
        Column(Modifier.padding(top = ScnuSpace.m)) {
            Text(
                semester.fullName,
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                listOf(
                    "开学 ${semester.startDate.format(DateTimeFormatter.ISO_DATE)}",
                    "共 ${semester.weekCount} 周",
                ).joinToString("  "),
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
            if (currentWeek != null) {
                Spacer(Modifier.height(ScnuSpace.s))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badge: @Composable () -> Unit = {
                        ScnuBadge("第 $currentWeek 周", tone = ScnuBadgeTone.Accent)
                    }
                    if (onBackToThisWeek != null) {
                        Box(
                            Modifier
                                .clip(ScnuGeometry.CapsuleShape)
                                .clickable(onClick = onBackToThisWeek)
                                .semantics { contentDescription = "回到本周" },
                        ) { badge() }
                    } else {
                        badge()
                    }
                    val phase = semester.phaseOf(currentWeek)
                    if (phase.isNotBlank()) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        Text(
                            phase,
                            style = ScnuType.RowSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 周行：56dp；当前周用 AccentSoft 内嵌块 + Accent 文字（不贴卡边，避免圆角裁切），
 * 右侧阶段说明保持次级色。
 */
@Composable
private fun WeekRow(semester: CalendarSemester, week: Int, isCurrent: Boolean) {
    val cs = MaterialTheme.colorScheme
    val monday = semester.weekStart(week)
    val sunday = semester.weekEnd(week)
    val phase = semester.phaseOf(week)

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ScnuGeometry.RowMinHeight)
            .padding(horizontal = if (isCurrent) ScnuSpace.xxs else 0.dp)
            .then(
                if (isCurrent) {
                    Modifier
                        .clip(ScnuGeometry.InnerShape)
                        .background(cs.primaryContainer)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WeekIndex(week = week, highlight = isCurrent, modifier = Modifier.width(WeekIndexWidth))
        Text(
            "${monday.format(DATE_FMT)} ~ ${sunday.format(DATE_FMT)}",
            style = ScnuType.RowSummary,
            color = if (isCurrent) cs.primary else cs.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (isCurrent) {
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuBadge("本周", tone = ScnuBadgeTone.Neutral)
        }
        if (phase.isNotBlank()) {
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                phase,
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 「第 N 周」：中文标签 + 等宽数字（与 WeekNavigator 的「第 N 周」同一构成，降到行内档） */
@Composable
private fun WeekIndex(week: Int, highlight: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "第",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            "$week",
            style = ScnuType.DataMicro,
            // 1dp 只为让中文与数字在基线上留出光学间隙，不是布局间距
            modifier = Modifier.alignByBaseline().padding(horizontal = 1.dp),
            color = if (highlight) cs.primary else cs.onSurface,
        )
        Text(
            "周",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/** 备注卡：标题 + 0.33dp 分隔线 + 圆点行 */
@Composable
private fun NotesCard(notes: List<String>) {
    ScnuDataCard {
        Column(Modifier.padding(top = ScnuSpace.m)) {
            Text(
                "备注",
                style = ScnuType.RowTitle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuDivider(startIndent = 0.dp)
            Spacer(Modifier.height(ScnuSpace.xs))
            Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                notes.forEach { note -> NoteRow(note) }
            }
        }
    }
}

@Composable
private fun NoteRow(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                // 圆点与首行视觉居中：正文行高 22dp、(22 - 4) / 2 = 9dp
                .padding(top = 9.dp)
                .size(4.dp)
                .clip(CircleShape)
                .background(cs.onSurfaceVariant),
        )
        Spacer(Modifier.width(ScnuSpace.s))
        Text(
            text,
            style = ScnuType.Body,
            color = cs.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}
