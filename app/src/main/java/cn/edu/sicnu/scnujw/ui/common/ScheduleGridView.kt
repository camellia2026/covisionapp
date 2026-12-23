package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import kotlin.math.roundToInt
import cn.edu.sicnu.scnujw.core.jwcxk.CourseColor
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.UnitTimeTable
import cn.edu.sicnu.scnujw.core.jwcxk.periodLabelOf
import cn.edu.sicnu.scnujw.core.jwcxk.slotLabelOf
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.ScheduleText
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * 课表网格（个人课表 / 班级课表 / 教室占用共用）。
 *
 * 几何常量与旧版一致：一格 56dp、一天 86dp、节次轴 30dp、表头 42dp。
 * 个人课表 `maxPeriodCap = 14`（视觉/行为不变）；班级与教室可用 15。
 *
 * 三个页面**只共用骨架与文字标尺**（[ScheduleGridScaffold] + [ScheduleText]），
 * 块内容各自画：个人课表的默认参数与旧版逐像素一致，班级/教室不会反过来改主页观感。
 */
val SCHEDULE_CELL_HEIGHT = 56.dp
val SCHEDULE_DAY_WIDTH = 86.dp
val SCHEDULE_AXIS_WIDTH = 30.dp
val SCHEDULE_DAY_HEADER_HEIGHT = 42.dp

private val DAY_NAMES = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 教室在前、校区在后：窄块里先保证「去哪间教室」可读。
 *
 * 2.2.3：本地课程（学生自己加的）前面加「本地 · 」，与教务课程一眼分开 ——
 * 它不会被教务刷新覆盖，点开也是可编辑的弹层而不是执行计划。
 */
fun defaultBlockMeta(session: CourseSession): String {
    val body = listOf(session.room, session.campus)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    return if (session.local) "本地 · $body" else body
}

@Composable
fun ScheduleWeekGrid(
    sessions: List<CourseSession>,
    week: Int,
    currentWeek: Int,
    todayDow: Int,
    onCourseClick: (CourseSession) -> Unit,
    onCoursesClick: ((List<CourseSession>) -> Unit)? = null,
    modifier: Modifier = Modifier,
    maxPeriodCap: Int = 14,
    blockMeta: (CourseSession) -> String = ::defaultBlockMeta,
    emptyTitle: String = "这一周没有课",
    emptyBody: String = "切换到其他周看看，或点「本周」回到当前周",
    /** 1f = 现有像素基线；只有个人课表页会传非 1 值（班级/教室页用默认值）。 */
    zoom: Float = 1f,
    /** 非空且正在看当前周时，横向滚动到该天（1=周一）。 */
    focusDay: Int? = null,
    /** 平板：日宽撑满可用宽度（不再固定 86dp），手机上宽度不够时无效果。 */
    fillWidth: Boolean = false,
) {
    val dayWidth = SCHEDULE_DAY_WIDTH * zoom
    val cellHeight = SCHEDULE_CELL_HEIGHT * zoom
    val maxPeriod = (sessions.maxOfOrNull { it.startPeriod + it.spanPeriods } ?: maxPeriodCap)
        .coerceIn(1, maxPeriodCap)
    val weekSessions = sessions.filter { it.activeOn(week) }
    // 当前正在上的课：只在查看当前周时计算，用于课程块白环
    val ongoing = rememberOngoingSessions(
        sessions = weekSessions,
        week = week,
        currentWeek = currentWeek,
        todayDow = todayDow,
    )

    ScheduleGridScaffold(
        maxPeriod = maxPeriod,
        week = week,
        currentWeek = currentWeek,
        todayDow = todayDow,
        modifier = modifier,
        dayWidth = dayWidth,
        cellHeight = cellHeight,
        scale = zoom,
        focusDay = focusDay,
        fillWidth = fillWidth,
        overlay = {
            if (weekSessions.isEmpty()) {
                ScheduleEmptyHint(
                    title = emptyTitle,
                    body = emptyBody,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        },
    ) { day, width ->
        ScheduleDayBody(
            maxPeriod = maxPeriod,
            sessions = weekSessions.filter { it.dayOfWeek == day },
            ongoing = ongoing,
            blockMeta = blockMeta,
            onCourseClick = onCourseClick,
            onCoursesClick = onCoursesClick,
            dayWidth = width,
            cellHeight = cellHeight,
            scale = zoom,
        )
    }
}

/**
 * 网格骨架：固定表头（今天列 AccentSoft 底 + Accent 字）+ 节次轴 + 7 天列（横纵双向滚动）+ 空态浮层。
 * 只负责几何；每格画什么由 [dayBody] 决定，[overlay] 画在滚动区之上（空态提示）。
 */
@Composable
fun ScheduleGridScaffold(
    maxPeriod: Int,
    week: Int,
    currentWeek: Int,
    todayDow: Int,
    modifier: Modifier = Modifier,
    dayWidth: Dp = SCHEDULE_DAY_WIDTH,
    cellHeight: Dp = SCHEDULE_CELL_HEIGHT,
    scale: Float = 1f,
    focusDay: Int? = null,
    /** 日宽撑满可用宽度：宽屏上把 7 天空出来的空白还给格子，窄屏自动无效。 */
    fillWidth: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
    /** dayBody 会拿到本行实际日宽（fillWidth 时可能大于 [dayWidth]），块要按它排。 */
    dayBody: @Composable (day: Int, dayWidth: Dp) -> Unit,
) {
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxSize()) {
    // 平板：一天至少 86dp，多出来的宽度 7 天平分；仍然不够时保留横向滚动。
    //
    // 缩放必须叠在「撑满后」的日宽上（perDay * scale）：宽屏上 perDay 恒大于 86dp，
    // 若直接取 perDay，捏合只改行高、列宽不动，双指看起来像没反应；而放大后列宽超过
    // 可用宽度，横向滚动自然恢复。窄屏（手机 360dp 时 perDay 只有 47dp）取 86dp 兜底，
    // 否则教室占用页会把 7 天压成一条，横向滚动的意义也一并消失。
    val perDay = (maxWidth - SCHEDULE_AXIS_WIDTH) / 7
    val fitted = if (fillWidth) {
        maxOf(perDay, SCHEDULE_DAY_WIDTH) * scale
    } else {
        dayWidth
    }

    // 只在「看当前周」时把当天列滚到视口中间；maxValue 要等布局完成才有效。
    //
    // 每条 (week, day) 只自动对焦一次：fitted 会随捏合缩放逐帧变化，若每次都跟着滚，
    // 缩放时画面会被不断拉回今天那一列，看起来像「缩放没生效」。
    // 离开当前周时清掉标记，回到本周再对焦一次。
    var focusedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hScroll.maxValue, week, currentWeek, focusDay, fitted) {
        val day = focusDay
        if (day == null || week != currentWeek) {
            focusedFor = null
            return@LaunchedEffect
        }
        if (hScroll.maxValue <= 0) return@LaunchedEffect
        val token = "$week-$day"
        if (focusedFor == token) return@LaunchedEffect
        focusedFor = token
        val dayPx = with(density) { fitted.toPx() }
        hScroll.scrollTo(focusScrollTarget(day, dayPx, hScroll.viewportSize, hScroll.maxValue))
    }

    Column(Modifier.fillMaxSize()) {
        // 固定表头：今天列用 AccentSoft 圆底 + Accent 文字（仅在查看本周时出现）
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(SCHEDULE_AXIS_WIDTH).height(SCHEDULE_DAY_HEADER_HEIGHT))
            Row(Modifier.horizontalScroll(hScroll)) {
                for (day in 1..7) {
                    ScheduleDayHeader(
                        day = day,
                        isToday = week == currentWeek && day == todayDow,
                        width = fitted,
                        scale = scale,
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = ScnuGeometry.GridLine,
        )

        Box(Modifier.fillMaxWidth().weight(1f)) {
            Row(Modifier.fillMaxSize().verticalScroll(vScroll)) {
                // 时间轴：节次号是数字，走 DataMicro
                Column(Modifier.width(SCHEDULE_AXIS_WIDTH)) {
                    for (period in 1..maxPeriod) {
                        Box(
                            Modifier.fillMaxWidth().height(cellHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$period",
                                style = ScnuType.DataMicro.zoom(scale),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(Modifier.horizontalScroll(hScroll)) {
                    for (day in 1..7) dayBody(day, fitted)
                }
            }
            overlay()
        }
    }
    }
}

@Composable
fun ScheduleDayHeader(day: Int, isToday: Boolean, width: Dp = SCHEDULE_DAY_WIDTH, scale: Float = 1f) {
    Box(
        Modifier.width(width).height(SCHEDULE_DAY_HEADER_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        val label = "周${DAY_NAMES[day - 1]}"
        if (isToday) {
            Box(
                Modifier
                    .height(28.dp)
                    .clip(ScnuGeometry.CapsuleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = ScnuSpace.s),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = ScnuType.Label.copy(fontWeight = FontWeight.SemiBold).zoom(scale),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        } else {
            Text(
                label,
                style = ScnuType.Label.zoom(scale),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScheduleDayBody(
    maxPeriod: Int,
    sessions: List<CourseSession>,
    ongoing: Set<CourseSession>,
    blockMeta: (CourseSession) -> String,
    onCourseClick: (CourseSession) -> Unit,
    onCoursesClick: ((List<CourseSession>) -> Unit)?,
    dayWidth: Dp = SCHEDULE_DAY_WIDTH,
    cellHeight: Dp = SCHEDULE_CELL_HEIGHT,
    scale: Float = 1f,
) {
    // 网格线取 Hairline 色 + 0.5dp：比 outline@0.6 更轻，不抢课程块
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    // 同一天内时间重叠的课必须合成一个卡片：两条并行分组（同课不同教室）
    // 若各自画满整格会完全重叠，屏幕上只剩后画的一条。
    val clusters = remember(sessions) { clusterSessions(sessions) }

    Box(Modifier.width(dayWidth).height(cellHeight * maxPeriod)) {
        for (period in 1..maxPeriod) {
            Box(
                Modifier
                    .offset(y = cellHeight * (period - 1))
                    .fillMaxWidth()
                    .height(cellHeight)
                    .border(ScnuGeometry.GridLine, gridColor)
            )
        }
        clusters.forEach { cluster ->
            if (cluster.sessions.size == 1) {
                val session = cluster.sessions.first()
                ScheduleCourseBlock(
                    session = session,
                    meta = blockMeta(session),
                    current = session in ongoing,
                    onClick = { onCourseClick(session) },
                    dayWidth = dayWidth,
                    cellHeight = cellHeight,
                    scale = scale,
                )
            } else {
                ScheduleCourseGroupBlock(
                    cluster = cluster,
                    current = cluster.sessions.any { it in ongoing },
                    blockMeta = blockMeta,
                    onClick = {
                        onCoursesClick?.invoke(cluster.sessions)
                            ?: onCourseClick(cluster.sessions.first())
                    },
                    dayWidth = dayWidth,
                    cellHeight = cellHeight,
                    scale = scale,
                )
            }
        }
    }
}

/** 课表网格字号随缩放走，避免只放大格子、文字仍按 56dp 排。 */
private fun TextStyle.zoom(scale: Float): TextStyle {
    if (scale == 1f) return this
    return copy(
        fontSize = if (fontSize.isSpecified) fontSize * scale else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * scale else lineHeight,
    )
}

/**
 * 把某天列滚到视口中间时的目标偏移（纯函数，单测覆盖）。
 * 越界由 [maxScroll] 收敛；布局未完成（视口为 0）返回 0。
 */
internal fun focusScrollTarget(
    day: Int,
    dayWidthPx: Float,
    viewportPx: Int,
    maxScroll: Int,
): Int {
    if (viewportPx <= 0 || maxScroll <= 0) return 0
    val target = (day - 1) * dayWidthPx - (viewportPx - dayWidthPx) / 2f
    return target.roundToInt().coerceIn(0, maxScroll)
}

/** 同一天内按时间区间合并的卡片：重叠（含首尾相接同一节）就放进同一张卡 */
internal data class SessionCluster(
    val start: Int,
    val end: Int,
    val sessions: List<CourseSession>,
)

internal fun clusterSessions(sessions: List<CourseSession>): List<SessionCluster> {
    if (sessions.isEmpty()) return emptyList()
    val sorted = sessions.sortedWith(
        compareBy<CourseSession>(
            { it.startPeriod },
            { it.startPeriod + it.spanPeriods - 1 },
            { it.name },
            { it.room },
        )
    )
    val out = ArrayList<SessionCluster>()
    var start = sorted.first().startPeriod
    var end = sorted.first().startPeriod + sorted.first().spanPeriods - 1
    var items = arrayListOf(sorted.first())
    for (session in sorted.drop(1)) {
        val sessionEnd = session.startPeriod + session.spanPeriods - 1
        if (session.startPeriod <= end) {
            end = maxOf(end, sessionEnd)
            items += session
        } else {
            out += SessionCluster(start, end, items.toList())
            start = session.startPeriod
            end = sessionEnd
            items = arrayListOf(session)
        }
    }
    out += SessionCluster(start, end, items.toList())
    return out
}

@Composable
private fun ScheduleCourseBlock(
    session: CourseSession,
    meta: String,
    current: Boolean,
    onClick: () -> Unit,
    dayWidth: Dp = SCHEDULE_DAY_WIDTH,
    cellHeight: Dp = SCHEDULE_CELL_HEIGHT,
    scale: Float = 1f,
) {
    val color = ScnuInk.Course[CourseColor.indexOf(session.lessonId)]

    Box(
        Modifier
            .offset(
                x = 1.dp,
                y = cellHeight * (session.startPeriod - 1) + 1.dp,
            )
            .width(dayWidth - 2.dp)
            .height(cellHeight * session.spanPeriods - 2.dp)
            .clip(ScnuGeometry.CourseShape)
            .background(color)
            .then(
                if (current) {
                    Modifier.border(2.dp, ScnuInk.CourseInk, ScnuGeometry.CourseShape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = listOf(
                    slotTextOf(session),
                    session.name,
                    meta,
                    session.weeksLabel,
                ).filter { it.isNotBlank() }.joinToString(" ")
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ScnuSpace.xxs, vertical = ScnuSpace.xxs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                session.name,
                style = ScheduleText.BlockTitle.copy(fontWeight = FontWeight.SemiBold).zoom(scale),
                color = ScnuInk.CourseInk,
                maxLines = if (session.spanPeriods > 1) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = ScheduleText.BlockMeta.zoom(scale),
                    color = ScnuInk.CourseInkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                slotTextOf(session),
                style = ScheduleText.BlockClock.zoom(scale),
                color = ScnuInk.CourseInkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (session.spanPeriods > 1) {
                Text(
                    session.weeksLabel,
                    style = ScheduleText.BlockMeta.zoom(scale),
                    color = ScnuInk.CourseInkSecondary,
                    maxLines = 1,
                )
            }
        }
        if (current) {
            // 当前课：右上角白点（与课程块白环同一语言，不引入第 9 种颜色）
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(ScnuInk.CourseInk),
            )
        }
    }
}

/**
 * 同格多课（并行分组 / 同时间不同教室）用一张卡片列出所有条目：
 * 同课程名时只写一次课程名，下面逐行列出各自教室；不同课程名时逐条「课程 + 教室」。
 * 这样既不会互相覆盖，也能在 86dp 宽的格子里看到两个教室。
 */
@Composable
private fun ScheduleCourseGroupBlock(
    cluster: SessionCluster,
    current: Boolean,
    blockMeta: (CourseSession) -> String,
    onClick: () -> Unit,
    dayWidth: Dp = SCHEDULE_DAY_WIDTH,
    cellHeight: Dp = SCHEDULE_CELL_HEIGHT,
    scale: Float = 1f,
) {
    val first = cluster.sessions.first()
    val color = ScnuInk.Course[CourseColor.indexOf(first.lessonId)]
    // 组内教室优先只写教室名（10sp 能在 86dp 宽的格子里放下「测试楼A301」），
    // 校区在详情弹层里看；若没有教室则回退校区/线上文字。
    // 2.2.3：本地课程在这一格里也要能认出来，所以「本地」前缀加在教室前面。
    val groupMeta: (CourseSession) -> String = { s ->
        val where = s.room.takeIf { it.isNotBlank() } ?: s.campus
        if (s.local) "本地 · $where" else where
    }
    val desc = buildString {
        append("第${cluster.start}-${cluster.end}节")
        cluster.sessions.forEach { s ->
            append("; ")
            append(s.name)
            val meta = blockMeta(s)
            if (meta.isNotBlank()) {
                append(' ')
                append(meta)
            }
            append(' ')
            append(s.weeksLabel)
        }
    }

    Box(
        Modifier
            .offset(
                x = 1.dp,
                y = cellHeight * (cluster.start - 1) + 1.dp,
            )
            .width(dayWidth - 2.dp)
            .height(cellHeight * (cluster.end - cluster.start + 1) - 2.dp)
            .clip(ScnuGeometry.CourseShape)
            .background(color)
            .then(
                if (current) {
                    Modifier.border(2.dp, ScnuInk.CourseInk, ScnuGeometry.CourseShape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = desc },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ScnuSpace.xxs, vertical = ScnuSpace.xxs),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            val distinctNames = cluster.sessions.map { it.name }.distinct()
            if (distinctNames.size == 1) {
                Text(
                    distinctNames.first(),
                    style = ScheduleText.BlockTitleCompact.copy(fontWeight = FontWeight.SemiBold).zoom(scale),
                    color = ScnuInk.CourseInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                cluster.sessions.take(2).forEach { session ->
                    val meta = groupMeta(session)
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = ScheduleText.BlockMetaDense.zoom(scale),
                            color = ScnuInk.CourseInkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                cluster.sessions.take(2).forEach { session ->
                    Text(
                        session.name,
                        style = ScheduleText.BlockTitleCompact.copy(fontWeight = FontWeight.SemiBold).zoom(scale),
                        color = ScnuInk.CourseInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = groupMeta(session)
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = ScheduleText.BlockMetaDense.zoom(scale),
                            color = ScnuInk.CourseInkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (cluster.sessions.size > 2) {
                Text(
                    "+${cluster.sessions.size - 2}",
                    style = ScheduleText.BlockMetaCompact.zoom(scale),
                    color = ScnuInk.CourseInkSecondary,
                    maxLines = 1,
                )
            }
        }
        if (current) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(ScnuInk.CourseInk),
            )
        }
    }
}

/** 节次文案；口径在 core/jwcxk/CourseClock.kt（课表页、首页、桌面小部件共用）。 */
fun periodTextOf(session: CourseSession): String = periodLabelOf(session)

/** 上课时间段：优先钟点（08:10-09:45），解析缺失时回退节次 */
fun slotTextOf(session: CourseSession): String = slotLabelOf(session)

/** 当前正在上的课：只在查看当前周时判定，跨节次/下课后 30 秒内自行换焦点。 */
@Composable
private fun rememberOngoingSessions(
    sessions: List<CourseSession>,
    week: Int,
    currentWeek: Int,
    todayDow: Int,
): Set<CourseSession> {
    if (week != currentWeek) return emptySet()
    val minute = rememberMinuteOfDay()
    return remember(sessions, todayDow, minute) {
        sessions.filter { it.dayOfWeek == todayDow && isSessionOngoing(it, minute) }.toSet()
    }
}

/** 是否在上课时间内（日视图与周视图共用同一口径）。 */
fun isSessionOngoing(session: CourseSession, nowMinute: Int): Boolean {
    val start = clockMinutesOf(session.startTime)
        ?: clockMinutesOf(UnitTimeTable.start(session.startPeriod))
    val end = clockMinutesOf(session.endTime)
        ?: clockMinutesOf(UnitTimeTable.end(session.startPeriod + session.spanPeriods - 1))
    return start != null && end != null && nowMinute >= start && nowMinute < end
}

private fun clockMinutesOf(raw: String): Int? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

@Composable
fun rememberMinuteOfDay(): Int {
    var minute by remember { mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute }) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            val now = LocalTime.now()
            minute = now.hour * 60 + now.minute
        }
    }
    return minute
}

/** 空周浮层：Card 卡 + 15sp 说明；不画描边，也不换成整页错误面板。 */
@Composable
fun ScheduleEmptyHint(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
) {
    Column(
        modifier
            .padding(ScnuSpace.xl)
            .clip(ScnuGeometry.CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = ScnuSpace.l, vertical = ScnuSpace.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            style = ScnuType.RowTitle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!body.isNullOrBlank()) {
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                body,
                style = ScnuType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
