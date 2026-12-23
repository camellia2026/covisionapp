package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 官方服务的「今日剩余」（2.2.14）。
 *
 * ## 为什么是百分比而不是 token 数
 *
 * 产品口径是「额度只在我们后台算，不明文告知用户」。显示绝对剩余量
 * （「还剩 6.2 万」）用两次就能反推出总额，「不明文」就白说了。百分比能表达
 * 「还够用多久」，但推不出配额。
 *
 * 服务端从 2.2.14 起也只下发 `remainingRatio` —— 这是真的拿不到，
 * 不是这边「不显示」。之前那句「额度在我们后台算」当时只是界面上没写，
 * 任何人拿 token 调一次接口就看到 `limit: 100000`。
 *
 * ## 三个视觉决定
 *
 *  - **填充方向是剩余**：用完那天是空条。空条配一圈描边，才分得清
 *    「用完了」和「没加载出来」—— 没有描边的空条看起来就是个坏掉的组件。
 *  - **条加粗到 10dp**：6dp 在平板上几乎看不见，而这是这一页最主要的那个数字。
 *  - **低于 20% 变红**：不是「已用超 90%」而是「只剩不到两成」——
 *    用户关心的是还剩多少，不是已经花了多少。
 */
@Composable
fun QuotaRemainingBar(
    percent: Int,
    resetText: String,
    modifier: Modifier = Modifier,
    unlimited: Boolean = false,
    barHeight: Dp = 14.dp,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        // 2.2.15：百分比右靠齐、字号收小。
        //
        // 原来这一行是「今日剩余」+ 56sp 的百分比挨着排，56sp 比这一页
        // 「今天用了多少 token」还大，主次反了；而且数字长短一变，
        // 整行就往右探头。改成两端对齐：左边标签固定在左，右边数字固定贴右。
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text("今日剩余", style = ScnuType.Caption, color = cs.onSurfaceVariant)
            if (unlimited) {
                Text(
                    "不限",
                    style = ScnuType.DataMetric,
                    color = cs.primary,
                )
            } else {
                Text(
                    "$percent%",
                    style = ScnuType.DataMetric,
                    color = if (percent <= 20) cs.error else cs.primary,
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        if (!unlimited) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(RoundedCornerShape(barHeight / 2))
                    .background(cs.surfaceVariant)
                    // 描边：空条时靠它区分「用完了」和「没渲染出来」
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(barHeight / 2))
                    .semantics { contentDescription = "今日剩余 $percent%" },
            ) {
                val fraction = (percent.coerceIn(0, 100)) / 100f
                if (fraction > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(barHeight)
                            .clip(RoundedCornerShape(barHeight / 2))
                            .background(if (percent <= 20) cs.error else cs.primary),
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
        }
        Text(resetText, style = ScnuType.Caption, color = cs.onSurfaceVariant)
    }
}
