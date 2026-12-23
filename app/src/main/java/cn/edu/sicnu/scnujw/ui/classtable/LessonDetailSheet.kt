package cn.edu.sicnu.scnujw.ui.classtable

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.common.ScnuMetaLine
import cn.edu.sicnu.scnujw.ui.common.fmtCredit
import cn.edu.sicnu.scnujw.ui.common.rememberScnuDialogSkin
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpacing
import cn.edu.sicnu.scnujw.ui.theme.ScnuTokens
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.Dialog as CouiDialog

/**
 * 课程详情弹层的一条（班级课表 / 教室占用共用）。
 * 节次与钟点分成两个字段：弹层是键值表，用「A · B」拼接会引入被禁的中点元信息写法（§5）。
 */
data class LessonDetailItem(
    val name: String,
    val courseCode: String,
    val teachers: String,
    val teachingClassName: String,
    val room: String,
    val campus: String,
    val weeksLabel: String,
    val periodsLabel: String,
    val timeLabel: String,
    val group: Int? = null,
    val credits: Double? = null,
)

/** 弹层字段标签列宽：与 `CourseDetailSheet` 同一口径（§3.8「字段标签列 88dp」） */
private val SheetLabelWidth = 88.dp

/**
 * 课程详情底部卡。
 *
 * 容器是 COUI 底部卡：45dp 圆角、底部留白、滚动与进出场都由库管理，本地不再持有 sheetState，
 * 拖动把手随之取消（点外部或「关闭」退出）。详情是只读内容，唯一的动作用次要按钮，不抢主操作位。
 */
@Composable
fun LessonDetailSheet(
    items: List<LessonDetailItem>,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    // 显式传入优先；默认走凝光门槛，不满足时是 null（纯色弹窗）。
    val (material, backdrop) = rememberScnuDialogSkin()
    CouiDialog(
        placement = CouiDialogPlacement.Bottom,
        onDismissRequest = onDismiss,
        confirmAction = CouiDialogAction("关闭", onDismiss),
        material = material,
        backdrop = backdrop,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                // 库只给标题/正文加 24dp，自定义 body 自己对齐同一内距；底部留白由按钮区接管
                .padding(horizontal = CouiDialogDefaults.contentPadding)
                .padding(top = CouiDialogDefaults.contentPadding, bottom = CouiDialogDefaults.messageBottom),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = ScnuSpacing.m),
                        color = MaterialTheme.colorScheme.outline.copy(
                            alpha = ScnuTokens.OutlineAlpha
                        ),
                        thickness = ScnuTokens.Hairline,
                    )
                }
                DetailSection(item)
            }
            Spacer(Modifier.height(ScnuSpacing.m))
            Text(
                "仅展示教学班；排课数据不含行政班",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailSection(item: LessonDetailItem) {
    Text(
        item.name,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    val meta = listOf(
        item.courseCode.takeIf { it.isNotBlank() }?.let { "课程代码 $it" },
        item.credits?.let { "学分 ${fmtCredit(it)}" },
    ).filterNotNull()
    if (meta.isNotEmpty()) {
        Spacer(Modifier.height(ScnuSpacing.xs))
        ScnuMetaLine(meta, style = MaterialTheme.typography.labelMedium)
    }
    Spacer(Modifier.height(ScnuSpacing.m))
    DetailRow("教师", item.teachers)
    DetailRow("教学班", item.teachingClassName)
    DetailRow("教室", item.room)
    DetailRow("校区", item.campus)
    DetailRow("周次", item.weeksLabel)
    DetailRow("节次", item.periodsLabel)
    DetailRow("时间", item.timeLabel)
    DetailRow("分组", item.group?.let { "#$it" }.orEmpty())
}

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = ScnuTokens.ListRowVertical)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(SheetLabelWidth),
        )
        Spacer(Modifier.width(ScnuSpacing.s))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
