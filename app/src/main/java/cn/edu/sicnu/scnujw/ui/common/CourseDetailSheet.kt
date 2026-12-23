package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.jw.PlanDetail
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpacing
import cn.edu.sicnu.scnujw.ui.theme.ScnuTokens

/** 弹层里字段标签列的固定宽度（与选课结果展开态保持一致） */
private val SheetLabelWidth = 88.dp

/**
 * 课程详情底部弹层：按 课程名/课程代码 在选课结果里定位执行计划（Zxjhdm），
 * 再读取「执行计划详情」页解析展示（键值对 + 教材表）。
 *
 * 加载逻辑在 [rememberPlanDetail]，与培养计划的课程详情页共用。
 *
 * @param term 成绩行用其学期码；课表用 null（选课结果页默认=当前学期）
 * @param courseCode 课表块没有代码，传空串
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    courseName: String,
    term: String?,
    courseCode: String,
    onDismiss: () -> Unit,
) {
    val (state, retry) = rememberPlanDetail(courseName, term, courseCode)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        // 平板上满宽抽屉会横跨整屏，收到的是一张「网页式」长条；收窄成面板宽度。
        sheetMaxWidth = if (rememberWideLayout()) 720.dp else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScnuSpacing.l)
                .padding(bottom = ScnuSpacing.xl),
        ) {
            Text(
                courseName,
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(ScnuSpacing.l))

            when {
                state.loading -> ScnuStatePanel(
                    title = "正在读取执行计划",
                    body = "正在从教务系统取这门课的执行计划。",
                    loading = true,
                )

                state.error != null -> ScnuStatePanel(
                    title = "执行计划没打开",
                    body = state.error,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = retry,
                )

                state.detail != null -> PlanDetailBody(state.detail!!)
            }
        }
    }
}

/** 执行计划的正文：键值对 + 教材表（详情页与弹层共用）。 */
@Composable
fun PlanDetailBody(detail: PlanDetail) {
    detail.info.entries.filter { it.value.isNotBlank() }.forEach { (k, v) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(
                k,
                modifier = Modifier.width(SheetLabelWidth),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                v,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    if (detail.textbooks.isNotEmpty()) {
        Spacer(Modifier.height(ScnuSpacing.m))
        HorizontalDivider(
            thickness = ScnuTokens.Hairline,
            color = MaterialTheme.colorScheme.outline.copy(alpha = ScnuTokens.OutlineAlpha),
        )
        Spacer(Modifier.height(ScnuSpacing.m))
        Text(
            "教材",
            style = MaterialTheme.typography.titleSmall,
        )
        detail.textbooks.forEach { b ->
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = ScnuSpacing.s),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(Modifier.padding(horizontal = ScnuSpacing.m, vertical = ScnuSpacing.s)) {
                    Text(
                        b.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val meta = listOf(b.author, b.publisher, b.date, b.price)
                        .filter { it.isNotBlank() }
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(ScnuSpacing.xs))
                        Text(
                            meta.joinToString(" / "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (b.isbn.isNotBlank()) {
                        Text(
                            "ISBN ${b.isbn}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
