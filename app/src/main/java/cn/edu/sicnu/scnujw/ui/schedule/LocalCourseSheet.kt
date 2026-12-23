package cn.edu.sicnu.scnujw.ui.schedule

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.schedule.LocalCourse
import cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.widget.WidgetRefresh

/**
 * 本地课程详情（2.2.3）。
 *
 * 与 `CourseDetailSheet` 分开：那个是根据课程名去教务找「执行计划」，本地课程在教务里
 * 根本不存在，走它只会得到一句「没找到」。这里只展示学生自己填的字段 + 删除入口。
 *
 * 编辑只保留「删除」：改字段的入口在 AI 与（将来的）手动编辑，这里不做一个半成品表单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalCourseSheet(
    course: LocalCourse,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    val ctx = LocalContext.current
    var confirming by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }


    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetMaxWidth = if (cn.edu.sicnu.scnujw.ui.common.rememberWideLayout()) 720.dp
        else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScnuSpace.l)
                .padding(bottom = ScnuSpace.xl),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            Text("本地课程", style = ScnuType.Description, color = MaterialTheme.colorScheme.primary)
            Text(course.name, style = ScnuType.RowTitle, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(ScnuSpace.s))

            ScnuSectionTitle("时间")
            Text(timingText(course), style = ScnuType.Body, color = MaterialTheme.colorScheme.onSurface)

            if (course.teacher.isNotBlank() || course.room.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.s))
                ScnuSectionTitle("地点与教师")
                Text(
                    listOf(course.room, course.campus, course.teacher)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifBlank { "未填写" },
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(Modifier.height(ScnuSpace.m))
            Text(
                "这门课是你自己加的，不会同步回教务，也不会被课表刷新覆盖。",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.s))
            ScnuPrimaryButton(
                text = "删除这门本地课程",
                onClick = { confirming = true },
                variant = ScnuButtonVariant.Destructive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (confirming) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirming = false },
            title = "删除「${course.name}」？",
            message = "只删这门本地课程，教务课表不受影响。",
            confirmText = "删除",
            dismissText = "取消",
            destructive = true,
            onConfirm = {
                confirming = false
                deleteLocalCourse(ctx, course.id)
                onDismiss()
                onDeleted()
            },
        )
    }
}

private fun deleteLocalCourse(ctx: Context, id: String) {
    LocalCourseStore.remove(ctx, id)
    // 课表页/首页/小部件都读合并后的快照：删完立刻重画，不能等下次刷新
    WidgetRefresh.updateAllAsync(ctx)
    WidgetRefresh.reschedule(ctx)
}

internal fun timingText(course: LocalCourse): String {
    val day = if (course.isSingle) {
        course.date
    } else {
        "周" + listOf("一", "二", "三", "四", "五", "六", "日")
            .getOrElse(course.dayOfWeek - 1) { "?" }
    }
    val periods = if (course.spanPeriods > 1) {
        "第${course.startPeriod}-${course.startPeriod + course.spanPeriods - 1}节"
    } else {
        "第${course.startPeriod}节"
    }
    val weeks = if (course.isSingle || course.weeks.size >= 30) {
        ""
    } else {
        "（" + course.weeks.sorted().let { list ->
            if (list.isEmpty()) "" else "${list.first()}-${list.last()} 周"
        } + "）"
    }
    return "$day $periods$weeks"
}
