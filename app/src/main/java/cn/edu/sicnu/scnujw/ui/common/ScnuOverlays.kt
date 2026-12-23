package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.EffectPrefsState
import cn.edu.sicnu.scnujw.ui.theme.ScnuEffect
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionColors
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogMaterial
import com.itos.coui.dialog.Dialog as CouiDialog
import com.itos.coui.dialog.InputDialog as CouiInputDialog
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.theme.CouiTheme

/**
 * 弹窗材质与窗口采样源：两道门槛只在都成立时给材质。
 *
 * 库内 `material != null` 时强制 `check(API 33)` + `checkNotNull(窗口源)`，
 * 缺一个就直接抛异常，不会自己降级，所以 null 判断不能省。
 */
@Composable
internal fun rememberScnuDialogSkin(): Pair<CouiDialogMaterial?, CouiBackdrop?> {
    val backdrop = rememberCouiWindowBackdrop()
    val material = ScnuEffect.dialogMaterialOrNull(
        dark = CouiTheme.isDark,
        hasWindowBackdrop = backdrop != null,
        enabled = EffectPrefsState.contour,
    )
    return material to backdrop
}

/** 两操作（或单操作）确认弹窗；破坏性主操作取 error 色。 */
@Composable
fun ScnuDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String?,
    message: String?,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    dismissEnabled: Boolean = true,
    // material/backdrop 放在 content 之前：HolidayForm / SeatScreens 用尾随 lambda 绑定 content，
    // 若追加在 content 之后，尾随 lambda 会落到 backdrop 上导致编译失败。
    material: CouiDialogMaterial? = null,
    backdrop: CouiBackdrop? = null,
    /**
     * 自定义 content 槽的水平内边距。默认 24dp 与库的 title/message 对齐；
     * 整行列表（动作菜单等，行自带 16dp 内距）传 0，避免二次缩进。
     */
    contentHorizontalPadding: Dp = ScnuSpace.l,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (destructive) cs.error else cs.primary
    val onAccent = if (destructive) cs.onError else cs.onPrimary
    val actionColors = CouiDialogActionColors(
        surface = accent,
        content = onAccent,
        disabledSurface = accent.copy(alpha = 0.30f),
        disabledContent = onAccent.copy(alpha = 0.45f),
    )
    // 显式传入优先；默认走凝光门槛，不满足时是 null（纯色弹窗）。
    val (autoMaterial, windowBackdrop) = rememberScnuDialogSkin()
    CouiDialog(
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        message = message,
        confirmAction = CouiDialogAction(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            style = CouiDialogActionStyle.Primary,
            colors = actionColors,
        ),
        dismissAction = dismissText?.let {
            CouiDialogAction(text = it, onClick = onDismiss ?: onDismissRequest, enabled = dismissEnabled)
        },
        material = material ?: autoMaterial,
        backdrop = backdrop ?: windowBackdrop,
        // COUI 只给 title/message 加内边距，自定义 content 槽是贴边的：
        // 这里补上同一档水平内边距，否则正文会顶到卡片边缘、和标题错开。
        content = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = contentHorizontalPadding, vertical = ScnuSpace.xs),
            ) { content() }
        },
    )
}

/**
 * 输入型弹窗：标题 + 说明 + 输入框 + 计数 + 主/次操作。
 *
 * 用 COUI `InputDialog` 而不是往 `ScnuDialog` 的 content 里塞 `ScnuTextField`：
 * 前者负责窗口获焦后的自动聚焦、键盘避让、清除按钮与计数排版，后者全留给调用方。
 * 库没有校验器（`counterIsError` 只给计数文字上色），长度与合法性仍由 [onValueChange] 过滤。
 */
@Composable
fun ScnuInputDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    placeholder: String? = null,
    counter: String? = null,
    counterIsError: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    clearDescription: String = "清除",
    autoFocus: Boolean = true,
    material: CouiDialogMaterial? = null,
    backdrop: CouiBackdrop? = null,
) {
    val cs = MaterialTheme.colorScheme
    val actionColors = CouiDialogActionColors(
        surface = cs.primary,
        content = cs.onPrimary,
        disabledSurface = cs.primary.copy(alpha = 0.30f),
        disabledContent = cs.onPrimary.copy(alpha = 0.45f),
    )
    // 外层只传 String，本层再转 TextFieldValue：否则每次重组都会把光标打回末尾。
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    }
    val (autoMaterial, windowBackdrop) = rememberScnuDialogSkin()
    CouiInputDialog(
        modifier = modifier,
        value = field,
        onValueChange = { next ->
            field = next
            onValueChange(next.text)
        },
        onDismissRequest = onDismissRequest,
        confirmAction = CouiDialogAction(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            style = CouiDialogActionStyle.Primary,
            colors = actionColors,
        ),
        dark = CouiTheme.isDark,
        accent = cs.primary,
        clearContentDescription = clearDescription,
        title = title,
        message = message,
        placeholder = placeholder,
        counter = counter,
        counterIsError = counterIsError,
        dismissAction = dismissText?.let {
            CouiDialogAction(text = it, onClick = onDismiss ?: onDismissRequest)
        },
        material = material ?: autoMaterial,
        backdrop = backdrop ?: windowBackdrop,
        autoFocus = autoFocus,
        visible = visible,
    )
}

/**
 * 单选列表弹窗：学期 / 教学楼 / 教室 / 楼层 / 房间等统一入口。
 * 选项超过 12 项自动出搜索框；选中即回调并关闭。
 *
 * 复用 [ScnuOption]（id / label / subtitle / group），与旧 `ScnuOptionSheet` 同一数据模型。
 */
@Composable
fun ScnuOptionDialog(
    visible: Boolean,
    title: String,
    options: List<ScnuOption>,
    selected: String?,
    onSelect: (String) -> Unit,
    onDismissRequest: () -> Unit,
    searchable: Boolean = options.size > 12,
    emptyText: String = "没有匹配项",
    searchPlaceholder: String = "搜索",
    modifier: Modifier = Modifier,
    material: CouiDialogMaterial? = null,
    backdrop: CouiBackdrop? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(visible) { if (visible) query = "" }
    // 过滤与分组复用 [ScnuOption.matches] / [buildOptionRows]：规则只留这一份。
    val filtered = remember(options, query) {
        if (query.isBlank()) options else options.filter { it.matches(query) }
    }
    val rows = remember(filtered) { buildOptionRows(filtered) }
    // 显式传入优先；默认走凝光门槛，不满足时是 null（纯色弹窗）。
    val (autoMaterial, windowBackdrop) = rememberScnuDialogSkin()
    CouiDialog(
        modifier = modifier,
        visible = visible,
        onDismissRequest = onDismissRequest,
        title = title,
        confirmAction = CouiDialogAction("取消", onDismissRequest),
        material = material ?: autoMaterial,
        backdrop = backdrop ?: windowBackdrop,
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (searchable) {
                ScnuSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = searchPlaceholder,
                    modifier = Modifier.padding(horizontal = ScnuSpace.l, vertical = ScnuSpace.xs),
                )
                Spacer(Modifier.height(ScnuSpace.xs))
            }
            rows.forEach { row ->
                when (row) {
                    is SheetRow.Header -> Text(
                        row.title,
                        style = ScnuType.GroupTitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = ScnuSpace.l,
                            end = ScnuSpace.l,
                            top = ScnuSpace.s,
                            bottom = ScnuSpace.xxs,
                        ),
                    )

                    is SheetRow.Option -> OptionRow(
                        option = row.option,
                        selected = row.option.id == selected,
                        onClick = {
                            onSelect(row.option.id)
                            onDismissRequest()
                        },
                    )
                }
            }
            if (rows.isEmpty()) {
                Text(
                    emptyText,
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(ScnuSpace.l),
                )
            }
        }
    }
}

@Composable
private fun OptionRow(
    option: ScnuOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .couiButtonFeedback(dark, source, true, list = true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.l, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                option.label,
                style = ScnuType.RowTitle,
                color = if (selected) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!option.subtitle.isNullOrBlank()) {
                Text(
                    option.subtitle,
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(ScnuSpace.xs))
            Icon(
                Icons.Filled.Check,
                contentDescription = "已选中",
                tint = cs.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 简单操作行（用于「更多 → 移除设备」这类少量动作）；不做选项选择。 */
@Composable
fun ScnuActionRow(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(ScnuGeometry.FieldShape)
            .couiButtonFeedback(dark, source, true, list = true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style = ScnuType.RowTitle,
            color = if (destructive) cs.error else cs.onSurface,
            maxLines = 1,
        )
    }
}
