package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 一格柱子。
 *
 * [label] 画在柱子下面（日期数字/日号），[value] 给无障碍读屏用 ——
 * 柱子本身没有文字，不补语义的话读屏用户只会听到「最近 14 天」。
 */
data class BarPoint(
    val label: String,
    val value: Long,
    val highlighted: Boolean = false,
)

/**
 * 一排柱状趋势图（2.2.12）。
 *
 * 原来这是 `ui/todo/TodoScreen.kt` 里的私有 `TrendCard`。2.2.12 的「AI 服务」页
 * 要做用量趋势，两处要的东西一模一样（等宽柱 + 当日高亮 + 空日子留底条），
 * 所以提到这里共用，避免第二份手抄的版本慢慢走样。
 *
 * 几个刻意的细节（都是原来那版踩出来的）：
 *  - 空日子也留 10dp 的底条：全 0 时整行会看不见，用户会以为图没加载出来；
 *  - 最大值取 `coerceAtLeast(1)`：全 0 时不能除零；
 *  - 今天的柱子用 `primary`，其余用 `secondary`，一眼能定位「今天在哪」。
 */
@Composable
fun ScnuBarChart(
    points: List<BarPoint>,
    modifier: Modifier = Modifier,
    title: String? = null,
    barHeight: Int = 92,
    emptyText: String = "还没有数据",
    /**
     * 每根柱子的分段（2.2.15）。
     *
     * 传了就把柱子按这些值**从下往上堆叠**，不传就仍然是一根单色柱。
     * 用途是「AI 服务」的用量图：自配与官方是两笔不同的账，堆在一起才看得出
     * 这一天的总量，分开着色才看得出各占多少。
     *
     * `value` 仍由 [BarPoint.value] 给（它决定柱高），`segments` 只决定怎么分色；
     * 两者不一致时以 `value` 为准，分段按比例缩放到柱高。
     */
    segments: ((String) -> List<Pair<Long, androidx.compose.ui.graphics.Color>>)? = null,
    /** 分段图的图例；空则不画。 */
    legend: List<Pair<String, androidx.compose.ui.graphics.Color>> = emptyList(),
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(title, style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.height(ScnuSpace.s))
        }
        if (points.all { it.value <= 0L }) {
            // 一条都还没有：给一句话，而不是一排扁平的灰条让人猜
            Text(emptyText, style = ScnuType.Caption, color = cs.onSurfaceVariant)
            return
        }
        val max = (points.maxOfOrNull { it.value } ?: 0L).coerceAtLeast(1L)
        Row(
            Modifier.fillMaxWidth().height((barHeight + 28).dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            points.forEach { point ->
                val fraction = point.value.toFloat() / max.toFloat()
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    val parts = segments?.invoke(point.label)
                        ?.filter { it.first > 0L }
                        .orEmpty()
                    val barModifier = Modifier
                        .fillMaxWidth()
                        .height((10 + barHeight * fraction).dp)
                        .clip(RoundedCornerShape(4.dp))
                        .semantics { contentDescription = "${point.label}：${point.value}" }
                    if (parts.isEmpty()) {
                        Box(
                            barModifier.background(
                                when {
                                    point.value <= 0L -> cs.surfaceVariant
                                    point.highlighted -> cs.primary
                                    else -> cs.secondary
                                },
                            ),
                        )
                    } else {
                        // 分段柱：从下往上堆，最后一段吃掉取整误差，柱顶才不会缺一条缝。
                        Column(barModifier.background(cs.surfaceVariant)) {
                            val sum = parts.sumOf { it.first }.coerceAtLeast(1L)
                            Spacer(Modifier.weight(1f, fill = false))
                            parts.reversed().forEach { (value, color) ->
                                val h = (10 + barHeight * fraction) * (value.toFloat() / sum.toFloat())
                                Box(Modifier.fillMaxWidth().height(h.dp).background(color))
                            }
                        }
                    }
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        point.label,
                        style = ScnuType.Caption,
                        color = if (point.highlighted) cs.primary else cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        if (legend.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.m)) {
                legend.forEach { (label, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(color),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(label, style = ScnuType.Caption, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
