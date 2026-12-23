package cn.edu.sicnu.scnujw.ui.classtable

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme

/**
 * 全校班级课表 / 教室占用两个独立页共用的页头以下配件。
 *
 * 两页拆成独立目的地后各自一份 VM，但降级提示、错误面板、学期选择的形态必须一致，
 * 所以放在同包 `internal` 里共用一份；若各自复制，文案与边距迟早漂移。
 */

/**
 * 数据源文案 → 新鲜度：只有「实时」走 Accent 圆点，其余一律缓存口径；
 * [refreshing] 期间切到 Live，让胶囊显示「更新中…」。
 */
internal fun classTableFreshness(source: String, refreshing: Boolean): ScnuFreshness =
    if (refreshing || source == DATA_SOURCE_LIVE) ScnuFreshness.Live else ScnuFreshness.Cached

/**
 * 工具条：学期 picker chip（`学期：26-27-1 ▾`）+ 右侧数据源角标。
 *
 * 学期是全局筛选，页头只留标题与当前上下文；页内只此一处学期入口。
 * [withClassList] 由调用页决定：教室占用页只需要学期上下文，不需要整学期班级列表。
 */
@Composable
internal fun ClassTableToolbar(
    vm: ClassTableViewModel,
    ctx: Context,
    source: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    withClassList: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            SemesterMenu(vm, ctx, withClassList)
        }
        if (source.isNotBlank()) {
            ScnuFreshnessPill(
                freshness = classTableFreshness(source, refreshing),
                onRefresh = onRefresh,
                refreshing = refreshing,
            )
        }
    }
}

/** 工具栏里的学期选择：`ScnuPickerChip` + `ScnuOptionDialog`；选中即关闭弹层再切学期。 */
@Composable
internal fun SemesterMenu(
    vm: ClassTableViewModel,
    ctx: Context,
    withClassList: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    ScnuPickerChip(
        label = "学期",
        value = vm.selectedSemesterName.ifBlank { "选择" },
        onClick = { open = true },
        enabled = vm.semesters.isNotEmpty(),
    )
    if (open) {
        ScnuOptionDialog(
            visible = true,
            title = "选择学期",
            options = vm.semesters.map { ScnuOption(id = it.id, label = it.name) },
            selected = vm.selectedSemesterId,
            onSelect = { id -> vm.selectSemester(ctx, id, withClassList = withClassList) },
            onDismissRequest = { open = false },
        )
    }
}

/**
 * 页面级降级提示（§8.1）：行内提示 + 可选「去验证」，不整页替换已有数据。
 * 两页共用一处，避免各自写一条导致左右边距不一致。
 */
@Composable
internal fun ClassTableNoticeRow(
    text: String?,
    showAuthAction: Boolean,
    onVerifyAuth: () -> Unit,
) {
    if (text.isNullOrBlank()) return
    val action: (@Composable () -> Unit)? = if (showAuthAction) {
        { NoticeTextAction(label = "去验证", onClick = onVerifyAuth) }
    } else {
        null
    }
    ScnuNotice(
        text,
        modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
        tone = ScnuNoticeTone.Warning,
        action = action,
    )
}

/** 提示条右侧文字动作：12sp Accent + 40dp 触控区，不做描边按钮。 */
@Composable
internal fun NoticeTextAction(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(CouiTheme.isDark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ScnuType.Label, color = cs.primary, maxLines = 1)
    }
}

/** 班级列表 / 班级课表 / 教室占用共用的错误面板（数据页例外：标题 + 正文 + 动作） */
@Composable
internal fun ClassTableIssuePanel(
    issue: DataIssue,
    subject: String,
    onVerifyAuth: () -> Unit,
    onRetry: () -> Unit,
) {
    val copy = issueCopy(issue, subject = subject)
    ScnuStateView(
        title = copy.title,
        body = copy.body,
        isError = copy.isError,
        actionLabel = if (issue == DataIssue.AUTH_EXPIRED) "去验证" else copy.action,
        onAction = {
            if (issue == DataIssue.AUTH_EXPIRED) onVerifyAuth() else onRetry()
        },
        secondaryLabel = if (issue == DataIssue.AUTH_EXPIRED) "重新加载" else null,
        onSecondaryAction = if (issue == DataIssue.AUTH_EXPIRED) onRetry else null,
    )
}
