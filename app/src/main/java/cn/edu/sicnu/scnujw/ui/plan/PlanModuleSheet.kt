package cn.edu.sicnu.scnujw.ui.plan

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.plan.CurriculumCourse
import cn.edu.sicnu.scnujw.core.plan.ModuleRollup
import cn.edu.sicnu.scnujw.core.plan.fmtCredits
import cn.edu.sicnu.scnujw.core.plan.isKeyCourse
import cn.edu.sicnu.scnujw.core.plan.semesterLabel
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 模块介绍子页（2.2.4）：手机整屏 / 平板右栏共用同一份内容。
 *
 * 三块内容严格按「有据可依」排：
 *  1. **学分**：模块要求与已获 —— 教务学习进度页有就用教务口径（`JwPlanBridge.modulesFrom`
 *     已经合过），没有就退回培养方案；
 *  2. **模块说明**：只显示教务页写的那段备注原文。方案文件里没有简介字段，**不编造** ——
 *     没有就整块不画，页面只剩客观数字；
 *  3. **课程**：这个模块下的全部课程，点行进课程详情。
 *
 * 不复用 `PlanCourseRow`：那个组件带着「点胶囊改状态」的交互，在模块页里改状态会让脚下的
 * 汇总数字当场跳变，很容易误操作。这里只做「看 + 进详情」。
 */
@Composable
fun PlanModulePage(
    vm: PlanViewModel,
    module: ModuleRollup,
    onBack: () -> Unit,
    onOpenCourse: (String) -> Unit,
) {
    ScnuPage(
        title = module.shortLabel,
        largeTitle = false,
        onBack = onBack,
    ) { padding ->
        PlanModuleBody(
            vm = vm,
            module = module,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = scnuTopInset() + ScnuSpace.m,
                bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
            ),
            onClose = null,
            onOpenCourse = onOpenCourse,
        )
    }
}

@Composable
fun PlanModuleBody(
    vm: PlanViewModel,
    module: ModuleRollup,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    onClose: (() -> Unit)?,
    onOpenCourse: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val color = moduleColor(module.colorIndex)
    val courses = vm.moduleCourses(module.code)
    val note = vm.moduleNote(module.code)

    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
    ) {
        item(key = "module-head") {
            ScnuDataCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(color),
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        module.name,
                        style = ScnuType.RowTitle,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (module.remaining > 0) {
                        ScnuBadge("还差 ${fmt(module.remaining)}", tone = ScnuBadgeTone.Neutral)
                    } else {
                        ScnuBadge("已达标", tone = ScnuBadgeTone.Accent)
                    }
                }
                Spacer(Modifier.height(ScnuSpace.s))
                Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.l)) {
                    ModuleStat("已获", fmt(module.earned), cs.onSurface)
                    ModuleStat("要求", fmt(module.required), cs.onSurfaceVariant)
                    ModuleStat("在修", fmt(module.inProgress), cs.onSurfaceVariant)
                    ModuleStat(
                        "已通过",
                        "${module.completedCount}/${module.courseCount} 门",
                        cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(ScnuSpace.s))
                ProgressBar(
                    ratio = if (module.required > 0) {
                        (module.earned / module.required).toFloat()
                    } else {
                        0f
                    },
                    color = color,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 只有教务页写过备注才画这一块。没有就整块不出现 —— 拿「该模块主要培养……」这类
        // 空话凑数看起来像事实，其实无出处，宁可不写。
        if (!note.isNullOrBlank()) {
            item(key = "module-note") {
                Column {
                    ScnuSectionTitle("模块说明")
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuGroup {
                        Text(
                            note,
                            style = ScnuType.Body,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(ScnuSpace.m),
                        )
                    }
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        "来自教务学习进度页",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        item(key = "module-courses-title") {
            ScnuSectionTitle("课程", count = "${courses.size} 门")
        }
        item(key = "module-courses") {
            if (courses.isEmpty()) {
                Text(
                    "这个模块下没有课程记录",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            } else {
                ScnuGroup {
                    courses.forEachIndexed { index, course ->
                        if (index > 0) ScnuDivider(startIndent = ScnuSpace.m)
                        ModuleCourseRow(
                            course = course,
                            color = color,
                            onClick = { onOpenCourse(course.id) },
                        )
                    }
                }
            }
        }

        if (onClose != null) {
            item(key = "module-close") {
                ScnuPrimaryButton(
                    text = "返回培养计划",
                    onClick = onClose,
                    variant = ScnuButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ModuleStat(label: String, value: String, valueColor: Color) {
    Column {
        Text(value, style = ScnuType.RowValue, color = valueColor)
        Text(label, style = ScnuType.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 模块内的一门课：只读一行，点进课程详情。 */
@Composable
private fun ModuleCourseRow(course: CurriculumCourse, color: Color, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                if (isKeyCourse(course)) cs.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = ScnuSpace.s,
                bottom = ScnuSpace.s,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Spacer(Modifier.width(ScnuSpace.s))
        Column(Modifier.weight(1f)) {
            Text(
                course.name,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(course.id)
                    append(" · ${fmtCredits(course.credits)} 学分")
                    append(" · ${semesterLabel(course.semester)}")
                    if (course.totalHours > 0) append(" · ${course.totalHours} 学时")
                },
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (course.isCore) ScnuBadge("核心", tone = ScnuBadgeTone.Accent)
    }
}
