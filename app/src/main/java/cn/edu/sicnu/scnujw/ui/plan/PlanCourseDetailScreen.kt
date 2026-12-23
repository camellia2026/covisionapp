package cn.edu.sicnu.scnujw.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.plan.CourseStatus
import cn.edu.sicnu.scnujw.core.plan.PlanCourseDetail
import cn.edu.sicnu.scnujw.core.plan.fmtCredits
import cn.edu.sicnu.scnujw.core.plan.semesterLabel
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.ui.common.PlanDetailBody
import cn.edu.sicnu.scnujw.ui.common.PlanDetailUiState
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.rememberPlanDetail
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 课程详情（手机全屏页 / 平板右栏共用同一份内容）。
 *
 * 数据只来自 [PlanCourseDetail]（方案 + 教务 + 本机手录的合并结果），
 * 执行计划详情再走教务的缓存优先链路。没有简介文本时不编造。
 */
@Composable
fun PlanCourseDetailPage(
    vm: PlanViewModel,
    detail: PlanCourseDetail,
    onBack: () -> Unit,
) {
    ScnuPage(
        title = detail.course.name,
        largeTitle = false,
        onBack = onBack,
    ) { padding ->
        PlanCourseDetailBody(
            vm = vm,
            detail = detail,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = scnuTopInset() + ScnuSpace.m,
                bottom = ScnuSpace.xl + cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset.current,
            ),
            onClose = null,
        )
    }
}

@Composable
fun PlanCourseDetailBody(
    vm: PlanViewModel,
    detail: PlanCourseDetail,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    onClose: (() -> Unit)?,
) {
    val course = detail.course
    val courseCode = if (course.id.startsWith("name:")) "" else course.id
    // 最新一条修读记录的学期码用于定位执行计划；没有记录时走当前学期选课结果。
    val term = detail.attempts.firstOrNull()?.term
    val (planState, retry) = rememberPlanDetail(course.name, term, courseCode)

    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
    ) {
        if (onClose != null) {
            item(key = "detail-close") {
                Text(
                    "← 收起，回到模块学分总览",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onClose)
                        .padding(vertical = ScnuSpace.xs),
                )
            }
        }
        item(key = "detail-hero") { HeroCard(detail) }
        item(key = "detail-status") { StatusCard(vm, detail) }
        item(key = "detail-grade") { GradeCard(detail) }
        item(key = "detail-attempts") { AttemptsCard(detail) }
        item(key = "detail-info") { InfoCard(detail) }
        item(key = "detail-plan") { PlanDetailCard(planState, retry) }
    }
}

@Composable
private fun HeroCard(detail: PlanCourseDetail) {
    val cs = MaterialTheme.colorScheme
    val course = detail.course
    ScnuDataCard(header = {
        Text(course.name, style = ScnuType.RowTitle, color = cs.onSurface)
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(course.id, style = ScnuType.Caption, color = cs.onSurfaceVariant)
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            ScnuBadge("${fmtCredits(course.credits)} 学分", tone = ScnuBadgeTone.Accent)
            if (course.isCore) ScnuBadge("核心", tone = ScnuBadgeTone.Accent)
            if (course.isExam) ScnuBadge("考试")
            if (detail.isKey) ScnuBadge("重点", tone = ScnuBadgeTone.Accent)
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            buildString {
                append(detail.module?.name ?: "未分模块")
                append(" · 建议 ${semesterLabel(course.semester)}")
                if (detail.isCurrentSemester) append(" · 本学期")
            },
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusCard(vm: PlanViewModel, detail: PlanCourseDetail) {
    val cs = MaterialTheme.colorScheme
    val course = detail.course
    val status = detail.progress.status
    ScnuGroup(title = "学业状态") {
        Column(Modifier.fillMaxWidth().padding(ScnuSpace.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(detailStatusLabel(status, detail), style = ScnuType.RowTitle, color = cs.onSurface)
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge(
                    if (status == CourseStatus.COMPLETED) "计入已获学分" else "不计入已获学分",
                    tone = if (status == CourseStatus.COMPLETED) ScnuBadgeTone.Accent else ScnuBadgeTone.Neutral,
                )
            }
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                if (detail.fromJw) {
                    "成绩与状态由教务处提供，本机不可修改。"
                } else {
                    "这门课还没有教务记录，可以手动标记状态或录入成绩。"
                },
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
            if (!detail.fromJw) {
                Spacer(Modifier.height(ScnuSpace.s))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScnuChip(
                        selected = status == CourseStatus.PENDING,
                        onClick = { vm.setStatus(course, CourseStatus.PENDING) },
                        label = "未修",
                    )
                    ScnuChip(
                        selected = status == CourseStatus.IN_PROGRESS,
                        onClick = { vm.setStatus(course, CourseStatus.IN_PROGRESS) },
                        label = "在修",
                    )
                    ScnuChip(
                        selected = status == CourseStatus.COMPLETED,
                        onClick = {
                            vm.setStatus(course, CourseStatus.COMPLETED)
                            vm.beginGrade(course)
                        },
                        label = "已通过",
                    )
                }
            }
        }
    }
}

@Composable
private fun GradeCard(detail: PlanCourseDetail) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(title = "成绩") {
        Column(Modifier.fillMaxWidth().padding(ScnuSpace.m)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    detail.grade?.let { fmt(it) } ?: "—",
                    style = ScnuType.PageTitleExpanded,
                    color = if (detail.grade != null) cs.primary else cs.onSurfaceVariant,
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(
                    detail.gpa?.let { "绩点 %.2f（4.0 制）".format(it) } ?: "绩点 —",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                if (detail.fromJw) "来自教务处成绩" else "来自本机记录",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AttemptsCard(detail: PlanCourseDetail) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(title = "修读记录") {
        if (detail.attempts.isEmpty()) {
            Text(
                "教务暂无修读记录",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(ScnuSpace.m),
            )
        } else {
            detail.attempts.forEachIndexed { index, row ->
                if (index > 0) ScnuDivider()
                AttemptRow(row)
            }
        }
    }
}

@Composable
private fun AttemptRow(row: ScoreRow) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.termLabel.ifBlank { row.term }, style = ScnuType.RowSummary, color = cs.onSurface)
                if (row.retake) {
                    Spacer(Modifier.width(ScnuSpace.xs))
                    ScnuBadge("重修", tone = ScnuBadgeTone.Accent)
                }
            }
            val meta = listOf(row.teacher, row.college).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = ScnuType.Caption, color = cs.onSurfaceVariant)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(row.scoreText.ifBlank { "—" }, style = ScnuType.RowTitle, color = cs.onSurface)
            row.gpa?.let {
                Text("GPA %.2f".format(it), style = ScnuType.Caption, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun InfoCard(detail: PlanCourseDetail) {
    val course = detail.course
    ScnuGroup(title = "课程信息") {
        Column(Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs)) {
            InfoRow("学分", "${fmtCredits(course.credits)} 学分")
            InfoRow("学时", if (course.totalHours > 0) "${course.totalHours} 学时" else "—")
            InfoRow("理论 / 实验", "${course.theoryHours} / ${course.labHours} 学时")
            InfoRow("考核方式", if (course.isExam) "考试" else "考查")
            InfoRow("所属模块", detail.module?.name ?: "—")
            InfoRow("课程性质", if (course.isCore) "核心课程" else "普通课程")
            InfoRow("建议学期", semesterLabel(course.semester))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            label,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(88.dp),
        )
        Text(value, style = ScnuType.RowSummary, color = cs.onSurface)
    }
}

@Composable
private fun PlanDetailCard(state: PlanDetailUiState, retry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(title = "执行计划（教务）") {
        Column(Modifier.fillMaxWidth().padding(ScnuSpace.m)) {
            when {
                state.loading -> Text(
                    "正在读取执行计划…",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )

                state.error != null -> {
                    Text(
                        state.error,
                        style = ScnuType.RowSummary,
                        color = cs.error,
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuPrimaryButton(
                        text = "重试",
                        onClick = retry,
                        variant = ScnuButtonVariant.Text,
                    )
                }

                state.detail != null -> PlanDetailBody(state.detail!!)

                else -> Text(
                    "暂无可展示内容",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

private fun detailStatusLabel(status: CourseStatus, detail: PlanCourseDetail): String = when (status) {
    CourseStatus.PENDING -> detail.grade?.let { "未通过 %.0f" .format(it) } ?: "未修"
    CourseStatus.IN_PROGRESS -> "在修"
    CourseStatus.COMPLETED -> detail.grade?.let { "已通过 · %.0f 分".format(it) } ?: "已通过"
}
