package cn.edu.sicnu.scnujw.ui.classtable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.jwcxk.ClassTimetable
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.UnitTimeTable
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScheduleWeekGrid
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.WeekNavigator
import cn.edu.sicnu.scnujw.ui.common.defaultBlockMeta
import cn.edu.sicnu.scnujw.ui.common.periodTextOf
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace

/**
 * 班级周课表：周导航 + 网格 + 「未排课」区。
 * 默认当前教学周；历史学期默认第 1 周并隐藏「本周」。
 *
 * 与主页课表共用 [ScheduleWeekGrid] 的默认参数（单课块、双行课程名、钟点、周次），
 * 不传任何块级样式，所以主页不会因为班级页的改动而变样。
 */
@Composable
fun ClassWeekPane(
    vm: ClassTableViewModel,
    todayDow: Int,
    onVerifyAuth: () -> Unit,
) {
    val ctx = LocalContext.current
    val timetable = vm.timetable
    var detail by remember { mutableStateOf<List<CourseSession>?>(null) }

    Column(Modifier.fillMaxSize()) {
        WeekNavigator(
            week = vm.selectedWeek,
            currentWeek = vm.currentWeek,
            onPrev = vm::prevWeek,
            onNext = vm::nextWeek,
            onThisWeek = vm::thisWeek,
            modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
            showThisWeek = vm.isCurrentSemester,
        )

        when {
            timetable == null && vm.ttIssue != null -> {
                val issue = vm.ttIssue ?: DataIssue.SERVER
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ClassTableIssuePanel(
                        issue = issue,
                        subject = "班级课表",
                        onVerifyAuth = onVerifyAuth,
                        onRetry = { vm.loadTimetable(ctx, force = true) },
                    )
                }
            }

            timetable == null -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "正在读取班级课表",
                    body = "正在获取排课信息",
                    loading = true,
                )
            }

            timetable.rowCount == 0 -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "该班级本学期没有排课记录",
                    body = "该班本学期还没有排课",
                    actionLabel = RETRY,
                    onAction = { vm.loadTimetable(ctx, force = true) },
                )
            }

            else -> {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    ScheduleWeekGrid(
                        sessions = timetable.sessions,
                        week = vm.selectedWeek,
                        currentWeek = if (vm.isCurrentSemester) vm.currentWeek else -1,
                        todayDow = todayDow,
                        onCourseClick = { detail = listOf(it) },
                        onCoursesClick = { detail = it },
                        maxPeriodCap = 15,
                        blockMeta = ::defaultBlockMeta,
                        fillWidth = rememberTwoPane(),
                    )
                }
                if (timetable.unscheduled.isNotEmpty()) {
                    UnscheduledSection(timetable)
                }
            }
        }
    }

    detail?.let { sessions ->
        LessonDetailSheet(
            items = sessions.map { it.toDetailItem(timetable) },
            onDismiss = { detail = null },
        )
    }
}

/**
 * 未排课区：网格下方的小节，标题写清数量（`未排课 · 3 门`），
 * 行内不再逐条重复「未排课」；高度上限 180dp，超出在小节内滚动。
 */
@Composable
private fun UnscheduledSection(timetable: ClassTimetable) {
    Column(Modifier.fillMaxWidth()) {
        ScnuSectionTitle(
            title = "未排课",
            count = "${timetable.unscheduled.size} 门",
            modifier = Modifier.padding(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = ScnuSpace.s,
                bottom = 0.dp,
            ),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .couiVerticalScroll(rememberScrollState()),
        ) {
            ScnuGroup {
                timetable.unscheduled.forEachIndexed { index, lesson ->
                    if (index > 0) ScnuDivider()
                    ScnuRow(
                        title = lesson.name,
                        summary = lesson.teachers.ifBlank { null },
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xs))
        }
    }
}

private fun CourseSession.toDetailItem(timetable: ClassTimetable?): LessonDetailItem {
    val info = timetable?.lessonInfo?.get(lessonId)
    return LessonDetailItem(
        name = name,
        courseCode = info?.courseCode.orEmpty(),
        teachers = teacher,
        teachingClassName = info?.teachingClassName.orEmpty(),
        room = room,
        campus = campus,
        weeksLabel = weeksLabel,
        periodsLabel = periodTextOf(this),
        timeLabel = UnitTimeTable.range(startPeriod, startPeriod + spanPeriods - 1),
        credits = info?.credits,
    )
}
