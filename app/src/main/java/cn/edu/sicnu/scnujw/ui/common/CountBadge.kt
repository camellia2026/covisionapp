package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 计数小气泡（2.2.13）—— 用在「教务管理」右侧表示有几个系统连不上。
 *
 * 视觉参照 IM 的未读角标：红色实心、白字、最小 18dp 圆。
 * 两位数时**横向拉成胶囊**而不是缩小字号 —— 缩小会让数字变得认不出来。
 *
 * 为什么不复用 [ScnuBadge]：那个是**文字徽标**（如首页的「本地测试」），
 * 圆角矩形 + 内边距，放个「2」会显得很宽；角标要的是紧凑的圆形。
 *
 * @param count 要显示的数字。<= 0 时不画任何东西（调用方不必自己判断）。
 */
@Composable
fun CountBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    // 超过 99 也写 99：这里的语义是「有很多个出问题了」，
    // 精确到个位数没有意义，而三位数会把行尾挤变形。
    val text = if (count > 99) "99" else count.toString()
    Box(
        modifier
            .heightIn(min = 18.dp)
            .widthIn(min = 18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = if (text.length > 1) 5.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onError,
        )
    }
}
