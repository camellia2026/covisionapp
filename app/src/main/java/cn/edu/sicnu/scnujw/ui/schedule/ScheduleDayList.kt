package cn.edu.sicnu.scnujw.ui.schedule

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.periodLabelOf
import cn.edu.sicnu.scnujw.ui.common.ScnuTimeline
import cn.edu.sicnu.scnujw.ui.common.ScnuTimelineEntry
import cn.edu.sicnu.scnujw.ui.common.ScheduleEmptyHint
import cn.edu.sicnu.scnujw.ui.common.isSessionOngoing
import cn.edu.sicnu.scnujw.ui.common.rememberMinuteOfDay
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 按日视图：时间轴列出某一天的全部课程。
 *
 * 数据直接来自课表页已有的 sessions（同 selectedWeek），不新增网络/缓存路径；
 * 重叠课程各自成条（时间相同），不做周视图的合卡。
 */
@Composable
fun ScheduleDayList(
    sessions: List<CourseSession>,
    week: Int,
    currentWeek: Int,
    day: Int,
    todayDow: Int,
    onCourseClick: (CourseSession) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = remember(sessions, week, day) { daySessions(sessions, week, day) }
    if (items.isEmpty()) {
        ScheduleEmptyHint(
            title = "这一天没有课",
            body = "切换到其他星期看看",
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    val minute = rememberMinuteOfDay()
    val isToday = week == currentWeek && day == todayDow
    val entries = items.mapIndexed { index, session ->
        ScnuTimelineEntry(
            id = index,
            time = session.startTime.ifBlank { periodLabelOf(session) },
            endTime = session.endTime.takeIf { it.isNotBlank() },
            title = session.name,
            subtitle = listOf(session.room, session.teacher)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            current = isToday && isSessionOngoing(session, minute),
        )
    }
    Column(
        modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuSpace.m),
    ) {
        ScnuTimeline(
            entries = entries,
            onEntryClick = { entry ->
                (entry.id as? Int)?.let { items.getOrNull(it) }?.let(onCourseClick)
            },
        )
    }
}

/** 某天在指定周的课程，按节次/钟点排序；纯函数便于 JVM 单测。 */
internal fun daySessions(
    sessions: List<CourseSession>,
    week: Int,
    day: Int,
): List<CourseSession> = sessions
    .filter { it.activeOn(week) && it.dayOfWeek == day }
    .sortedWith(compareBy({ it.startPeriod }, { it.startTime }, { it.name }))
