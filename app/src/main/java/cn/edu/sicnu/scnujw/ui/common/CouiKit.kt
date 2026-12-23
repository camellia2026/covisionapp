package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionColors
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.Dialog as CouiDialog
import com.itos.coui.theme.CouiTheme
import com.itos.coui.switch.CouiSwitchDefaults
import com.itos.coui.switch.Switch as CouiSwitch

/**
 * COUI 组件的项目内薄封装。
 *
 * 只做两件事：把 `dark` 留给 `LocalCouiDarkTheme`（由 [cn.edu.sicnu.scnujw.ui.theme.ScnuJwTheme]
 * 注入），以及把主操作配色统一接到宿主 `primary`。业务语义仍由调用方持有，
 * 不在这里包状态、不吞回调。
 */

/** 与 M3 `Switch` 同形的 COUI 开关；`onCheckedChange = null` 时只显示状态（整行点击场景）。 */
@Composable
fun ScnuCouiSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /**
     * 请求进行中：COUI 在拇指位置画 loader 并禁用输入。
     * 与 `enabled = false` 不是一回事 —— 后者只是变灰，用户看不出「还在处理」。
     */
    loading: Boolean = false,
    loadingDescription: String? = null,
) {
    // 不显式给色时 COUI 取库内原生强调色（蓝），会和宿主配色方案脱节；
    // 这里统一接 M3 primary，三套配色（官方/银杏/动态取色）都跟着走。
    CouiSwitch(
        modifier = modifier,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        loading = loading,
        loadingDescription = loadingDescription,
        dark = CouiTheme.isDark,
        colors = CouiSwitchDefaults.colors(
            accent = MaterialTheme.colorScheme.primary,
            dark = CouiTheme.isDark,
        ),
    )
}

/**
 * 两操作 COUI 弹窗。标题/正文是纯文本；需要输入框、列表等富内容时用 [content] 插槽。
 *
 * - `destructive = true` 时主操作取 `error` 色（删除、退出等）；
 * - 主操作文字色取宿主的 `onPrimary` / `onError`，不沿用 COUI 内置的白色：
 *   深色主题的银杏金在白色文字上对比度不足；
 * - `dismissText = null` 表示只有一个操作；
 * - 关闭按钮与遮罩点击统一走 [onDismissRequest]，除非显式传 [onDismiss]；
 * - [dismissEnabled] = false 只禁用次要操作按钮，遮罩点击仍由 [onDismissRequest] 自行判断。
 */
@Composable
fun ScnuCouiDialog(
    title: String?,
    message: String?,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    dismissEnabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val accent = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val onAccent = if (destructive) {
        MaterialTheme.colorScheme.onError
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    // COUI 的 primaryColors 固定白字；深色色板的银杏金需要换成 onPrimary 才达可读对比度。
    val actionColors = CouiDialogActionColors(
        surface = accent,
        content = onAccent,
        disabledSurface = accent.copy(alpha = DisabledAlpha),
        disabledContent = onAccent.copy(alpha = DisabledAlpha),
    )
    CouiDialog(
        modifier = modifier,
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
        content = content,
    )
}

/** 禁用态沿用 COUI 的 0x4D 透明度档。 */
private const val DisabledAlpha = 0x4D / 255f
