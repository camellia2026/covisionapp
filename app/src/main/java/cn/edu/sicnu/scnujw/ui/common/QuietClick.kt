package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier

/**
 * 无涟漪、无按压态的点击扩展（2.2.13）。
 *
 * 用于「文字链接」这类不该有按钮反馈的地方（「忘记密码？」「← 返回登录」）。
 * 涟漪会让一行小字看起来像按钮，反而降低「这是次要操作」的暗示。
 *
 * 从 `AiServiceScreen` 的私有扩展提到这里：账号页也要用，
 * 复制一份迟早会漂移（一份加了无障碍语义、另一份没加）。
 */
fun Modifier.quiet(onClick: () -> Unit): Modifier = this.clickable(
    interactionSource = MutableInteractionSource(),
    indication = null,
    onClick = onClick,
)
