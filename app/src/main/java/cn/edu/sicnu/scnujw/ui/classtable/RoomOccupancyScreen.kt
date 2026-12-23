package cn.edu.sicnu.scnujw.ui.classtable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jwcxk.RoomEntry
import cn.edu.sicnu.scnujw.core.jwcxk.UnitTimeTable
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.SCHEDULE_CELL_HEIGHT
import cn.edu.sicnu.scnujw.ui.common.SCHEDULE_DAY_WIDTH
import cn.edu.sicnu.scnujw.ui.common.ScheduleEmptyHint
import cn.edu.sicnu.scnujw.ui.common.ScheduleGridScaffold
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.WeekNavigator
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.ScheduleText
import java.time.LocalDate

/**
 * 教室占用独立页（route `roomoccupancy`）：校区 → 教学楼 → 教室；展示选中教室一周的课程 / 教师 / 教学班。
 * 排课数据没有行政班字段，所以这里**不显示任何「XX班」**。
 *
 * 与班级课表分成两个目的地（各自一份 VM）：学期这种全局筛选放工具条，页头只交代
 * 「现在在看哪栋楼 / 哪间教室」。版式：页头（52dp）→ 学期工具条 → 页面级提示
 * → 读取条 → 校区 chip → 教学楼 / 教室选择器 → 周导航 → 网格 → 页脚。
 */
@Composable
fun RoomOccupancyScreen(
    nav: NavController? = null,
    vm: ClassTableViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    val todayDow = LocalDate.now().dayOfWeek.value
    var buildingSheet by remember { mutableStateOf(false) }
    var roomSheet by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<List<RoomEntry>?>(null) }

    // 「去验证」写死本页落点：auth 成功后先清到图根、以课表为根，再按 ret 回到这里；
    // 回来是新目的地（新 VM），会重新走 loadInitial / ensureRoomData。
    val onVerifyAuth: () -> Unit = {
        nav?.navigate("auth?system=jwcxk&mode=reauth&ret=roomoccupancy")
        Unit
    }

    // 本页不需要整学期班级列表（实测 1018 条），只取学期上下文
    LaunchedEffect(Unit) {
        if (!vm.initialized) vm.loadInitial(ctx, withClassList = false)
        vm.ensureRoomData(ctx)
    }
    ScnuResumeRefresh { vm.onRoomResume(ctx) }

    val occupancy = vm.occupancy
    val occupiedRooms = remember(occupancy) {
        occupancy?.entries?.map { it.room }?.distinct()?.size ?: 0
    }
    val issue = vm.roomIssue

    ScnuPage(
        title = "教室占用",
        subtitle = roomSubtitle(vm),
        onBack = { nav?.popBackStack() },
        largeTitle = false,
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset(), bottom = LocalScnuNavBarInset.current),
        ) {
            // 学期 + 数据源角标一行（与班级课表同一信息结构）：
            // 页头只留标题与当前上下文，学期这种「全局筛选」放工具条
            ClassTableToolbar(
                vm = vm,
                ctx = ctx,
                source = vm.roomSource,
                refreshing = vm.roomRefreshing,
                onRefresh = { vm.refreshRooms(ctx) },
                withClassList = false,
            )

            ClassTableNoticeRow(
                text = vm.roomNotice,
                showAuthAction = issue == DataIssue.AUTH_EXPIRED,
                onVerifyAuth = onVerifyAuth,
            )

            // 读取条只写「正在做什么」，不遮挡内容，紧贴工具条下方
            if (vm.buildingsLoading) {
                ScnuNotice(
                    "正在读取教学楼",
                    modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                    tone = ScnuNoticeTone.Info,
                )
            }
            if (vm.roomsLoading) {
                ScnuNotice(
                    "正在读取本楼教室",
                    modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                    tone = ScnuNoticeTone.Info,
                )
            }
            if (vm.occRefreshing && occupancy != null) {
                ScnuNotice(
                    "正在刷新本楼排课",
                    modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                    tone = ScnuNoticeTone.Info,
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = ScnuSpace.m),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClassTableViewModel.ROOM_CAMPUSES.forEach { campus ->
                    ScnuChip(
                        selected = vm.campusId == campus.id,
                        onClick = { vm.selectCampus(ctx, campus.id) },
                        label = campus.name,
                    )
                }
            }

            // 教学楼（长名字，最多占剩余宽度并省略）/ 教室（短名字，按内容宽度）共用同一种胶囊选择器；
            // fill = false：名字短时两个选择器紧挨着，不会把「教室」推到屏幕另一端。
            Row(
                Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                Box(Modifier.weight(1f, fill = false)) {
                    ScnuPickerChip(
                        label = "教学楼",
                        value = vm.selectedBuilding?.name ?: "选择",
                        onClick = { buildingSheet = true },
                        enabled = vm.buildings.isNotEmpty(),
                    )
                }
                ScnuPickerChip(
                    label = "教室",
                    value = vm.selectedRoom ?: "选择",
                    onClick = { roomSheet = true },
                    enabled = vm.rooms.isNotEmpty(),
                )
            }

            when {
                // 学期取不到时本页没有任何可查数据：主体让位给重试 / 去验证
                vm.initialized && vm.semesters.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ClassTableIssuePanel(
                        issue = vm.classIssue ?: DataIssue.SERVER,
                        subject = "教室占用",
                        onVerifyAuth = onVerifyAuth,
                        onRetry = { vm.loadInitial(ctx, force = true, withClassList = false) },
                    )
                }

                vm.selectedBuilding == null -> {
                    if (issue != null && vm.buildings.isEmpty()) {
                        Box(
                            Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            ClassTableIssuePanel(issue, "教室占用", onVerifyAuth) {
                                vm.loadBuildings(ctx, force = true)
                            }
                        }
                    } else {
                        Box(
                            Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            ScnuStateView(
                                title = "选择教学楼查看教室占用",
                                body = "按楼读取本学期排课，只展示选中教室的课程、教师、教学班。",
                            )
                        }
                    }
                }

                occupancy == null && issue != null -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ClassTableIssuePanel(issue, "教室占用", onVerifyAuth) {
                        vm.loadRoomsAndOccupancy(ctx, force = true)
                    }
                }

                occupancy == null -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ScnuStateView(
                        title = "正在读取本楼排课",
                        body = "首次选择教学楼需要从教务系统拉取该楼本学期排课，约需数秒。",
                        loading = true,
                    )
                }

                vm.rooms.isEmpty() -> {
                    val roomIssue = vm.roomsIssue
                    Box(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (roomIssue != null) {
                            ClassTableIssuePanel(roomIssue, "教室占用", onVerifyAuth) {
                                vm.loadRoomsAndOccupancy(ctx, force = true)
                            }
                        } else {
                            ScnuStateView(
                                title = "该楼暂无教室字典",
                                body = "教务系统没有返回该楼的教室列表，无法把排课落到具体教室。",
                                actionLabel = RETRY,
                                onAction = { vm.loadRoomsAndOccupancy(ctx, force = true) },
                            )
                        }
                    }
                }

                vm.selectedRoom == null -> Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ScnuStateView(
                        title = "选择教室",
                        body = "点上方「教室」查看本周占用。",
                    )
                }

                else -> {
                    WeekNavigator(
                        week = vm.selectedWeek,
                        currentWeek = vm.currentWeek,
                        onPrev = vm::prevWeek,
                        onNext = vm::nextWeek,
                        onThisWeek = vm::thisWeek,
                        // 与班级课表同一节奏：选择器下方只留 4dp
                        modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                        showThisWeek = vm.isCurrentSemester,
                    )
                    val room = vm.selectedRoom ?: ""
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        RoomWeekGrid(
                            entries = occupancy.entries,
                            room = room,
                            week = vm.selectedWeek,
                            currentWeek = if (vm.isCurrentSemester) vm.currentWeek else -1,
                            todayDow = todayDow,
                            maxPeriod = 15,
                            onCellClick = { detail = it },
                        )
                    }
                    FootNotes(occupancy.unmatchedEntries, occupancy.onlineOrOtherCount)
                }
            }
        }
    }

    if (buildingSheet) {
        ScnuOptionDialog(
            visible = true,
            title = "选择教学楼",
            options = vm.buildings.map { ScnuOption(id = it.id.toString(), label = it.name) },
            selected = vm.selectedBuilding?.id?.toString(),
            onSelect = { id ->
                vm.buildings.firstOrNull { it.id.toString() == id }?.let { vm.selectBuilding(ctx, it) }
            },
            onDismissRequest = { buildingSheet = false },
        )
    }

    if (roomSheet) {
        val roomCounts = remember(occupancy) {
            occupancy?.entries?.groupingBy { it.room }?.eachCount().orEmpty()
        }
        ScnuOptionDialog(
            visible = true,
            title = if (occupiedRooms > 0) "选择教室（$occupiedRooms 间有排课）" else "选择教室",
            options = vm.rooms.map { room ->
                val count = roomCounts[room.name] ?: 0
                ScnuOption(
                    id = room.name,
                    label = room.name,
                    // 楼层｜座位｜排课条数：弹层没有独立角标位，用次行保留原有的排课信息
                    subtitle = listOfNotNull(
                        room.floor.takeIf { it > 0 }?.let { "$it 楼" },
                        room.seats.takeIf { it > 0 }?.let { "$it 座" },
                        if (count > 0) "$count 条排课" else "无排课",
                    ).joinToString("｜"),
                )
            },
            selected = vm.selectedRoom,
            onSelect = { name -> vm.selectRoom(name) },
            onDismissRequest = { roomSheet = false },
            // 按楼可能上百间，搜索框常驻（键盘检索是主路径）
            searchable = true,
        )
    }

    detail?.let { entries ->
        LessonDetailSheet(
            items = entries.map { it.toDetailItem() },
            onDismiss = { detail = null },
        )
    }
}

/** 页头副标题：只说「现在在看哪栋楼 / 哪间教室」；没有上下文时留空 */
private fun roomSubtitle(vm: ClassTableViewModel): String? =
    listOf(vm.selectedBuilding?.name.orEmpty(), vm.selectedRoom.orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .ifBlank { null }

/** 页脚说明：一行事实 + 一行数据质量补充（两条补充合成一句，避免页脚吃掉网格高度） */
@Composable
private fun FootNotes(unmatched: Int, onlineOrOther: Int) {
    val extra = when {
        unmatched > 0 && onlineOrOther > 0 ->
            "另有 $unmatched 条排课未匹配到本楼教室字典，$onlineOrOther 条线上 / 校外安排未纳入。"
        unmatched > 0 -> "另有 $unmatched 条排课未匹配到本楼教室字典，未显示。"
        onlineOrOther > 0 -> "另有 $onlineOrOther 条线上 / 校外安排未纳入。"
        else -> null
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
    ) {
        val style = ScnuType.Description
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            "仅按排课显示，不含考试与调课；空白不代表教室可用。",
            style = style,
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (extra != null) {
            Text(extra, style = style, color = color)
        }
    }
}

// ── 教室占用网格 ─────────────────────────────────────────────────

private data class RoomBlock(
    val start: Int,
    val end: Int,
    val entries: List<RoomEntry>,
)

@Composable
private fun RoomWeekGrid(
    entries: List<RoomEntry>,
    room: String,
    week: Int,
    currentWeek: Int,
    todayDow: Int,
    maxPeriod: Int,
    onCellClick: (List<RoomEntry>) -> Unit,
) {
    val active = remember(entries, room, week) {
        entries.filter { it.room == room && week in it.weeks }
    }

    ScheduleGridScaffold(
        maxPeriod = maxPeriod,
        week = week,
        currentWeek = currentWeek,
        todayDow = todayDow,
        fillWidth = true,
        overlay = {
            if (active.isEmpty()) {
                ScheduleEmptyHint(
                    title = "这一周按排课没有记录",
                    body = "空白不代表教室可用。",
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        },
    ) { day, dayWidth ->
        RoomDayBody(
            maxPeriod = maxPeriod,
            entries = active.filter { it.day == day },
            onCellClick = onCellClick,
            dayWidth = dayWidth,
        )
    }
}

@Composable
private fun RoomDayBody(
    maxPeriod: Int,
    entries: List<RoomEntry>,
    onCellClick: (List<RoomEntry>) -> Unit,
    dayWidth: Dp = SCHEDULE_DAY_WIDTH,
) {
    // 网格线与个人课表同一口径：0.5dp Hairline
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val blocks = remember(entries) { clusterBlocks(entries) }
    Box(Modifier.width(dayWidth).height(SCHEDULE_CELL_HEIGHT * maxPeriod)) {
        for (period in 1..maxPeriod) {
            Box(
                Modifier
                    .offset(y = SCHEDULE_CELL_HEIGHT * (period - 1))
                    .fillMaxWidth()
                    .height(SCHEDULE_CELL_HEIGHT)
                    .border(ScnuGeometry.GridLine, gridColor)
            )
        }
        blocks.forEach { block ->
            RoomBlockCell(block, dayWidth) { onCellClick(block.entries) }
        }
    }
}

/** 同一天内重叠/相接的 entry 合并成一个块（重叠课程一起列出） */
private fun clusterBlocks(entries: List<RoomEntry>): List<RoomBlock> {
    if (entries.isEmpty()) return emptyList()
    val sorted = entries.sortedWith(compareBy({ it.start }, { it.end }, { it.courseName }))
    val out = ArrayList<RoomBlock>()
    var start = sorted.first().start
    var end = sorted.first().end
    var items = ArrayList<RoomEntry>().apply { add(sorted.first()) }
    for (e in sorted.drop(1)) {
        if (e.start <= end) {
            end = maxOf(end, e.end)
            items += e
        } else {
            out += RoomBlock(start, end, items.toList())
            start = e.start
            end = e.end
            items = ArrayList<RoomEntry>().apply { add(e) }
        }
    }
    out += RoomBlock(start, end, items.toList())
    return out
}

@Composable
private fun RoomBlockCell(block: RoomBlock, dayWidth: Dp, onClick: () -> Unit) {
    val first = block.entries.first()
    val color = ScnuInk.Course[(first.lessonId.hashCode().ushr(1)) % ScnuInk.Course.size]
    val names = remember(block) {
        block.entries.map { it.courseName }.filter { it.isNotBlank() }.distinct()
    }
    val teachers = remember(block) {
        block.entries.map { it.teachers }.filter { it.isNotBlank() }.distinct().joinToString("、")
    }
    val clock = remember(block) { UnitTimeTable.range(block.start, block.end) }
    val span = block.end - block.start + 1

    Column(
        Modifier
            .offset(
                x = 1.dp,
                y = SCHEDULE_CELL_HEIGHT * (block.start - 1) + 1.dp,
            )
            .width(dayWidth - 2.dp)
            .height(SCHEDULE_CELL_HEIGHT * span - 2.dp)
            .clip(ScnuGeometry.CourseShape)
            .background(color)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = buildString {
                    append("周${"一二三四五六日"[first.day - 1]}")
                    append(" 第${block.start}-${block.end}节 ")
                    append(names.take(2).joinToString("、"))
                    if (clock.isNotBlank()) append(" $clock")
                    if (teachers.isNotBlank()) append(" $teachers")
                }
            }
            .padding(horizontal = ScnuSpace.xxs, vertical = ScnuSpace.xxs),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        names.take(if (span > 1) 2 else 1).forEach { name ->
            Text(
                name,
                style = ScheduleText.BlockTitleCompact,
                color = ScnuInk.CourseInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (names.size > 2) {
            Text(
                "+${names.size - 2}",
                style = ScheduleText.BlockMetaCompact,
                color = ScnuInk.CourseInkSecondary,
                maxLines = 1,
            )
        }
        if (teachers.isNotBlank()) {
            Text(
                teachers,
                style = ScheduleText.BlockMetaCompact,
                color = ScnuInk.CourseInkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (clock.isNotBlank()) {
            Text(
                clock,
                style = ScheduleText.BlockClockCompact,
                color = ScnuInk.CourseInkSecondary,
                maxLines = 1,
            )
        }
    }
}

private fun RoomEntry.toDetailItem(): LessonDetailItem = LessonDetailItem(
    name = courseName,
    courseCode = "",
    teachers = teachers,
    teachingClassName = teachingClassName,
    room = room,
    campus = "",
    weeksLabel = weeksLabel(weeks),
    periodsLabel = if (start == end) "第${start}节" else "第${start}-${end}节",
    timeLabel = UnitTimeTable.range(start, end),
    group = group,
)

private fun weeksLabel(weeks: Set<Int>): String {
    if (weeks.isEmpty()) return ""
    val sorted = weeks.sorted()
    val sb = StringBuilder()
    var start = sorted.first()
    var prev = start
    for (w in sorted.drop(1)) {
        if (w == prev + 1) {
            prev = w
            continue
        }
        if (sb.isNotEmpty()) sb.append(',')
        sb.append(if (start == prev) "$start" else "$start-$prev")
        start = w
        prev = w
    }
    if (sb.isNotEmpty()) sb.append(',')
    sb.append(if (start == prev) "$start" else "$start-$prev")
    return "$sb 周"
}
