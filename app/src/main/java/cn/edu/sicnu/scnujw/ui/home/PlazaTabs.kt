package cn.edu.sicnu.scnujw.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

/**
 * 生活广场的顶栏 Tab（2.2.5，对标小红书的「五个名字等宽排一行」）。
 *
 * 为什么不用 `ScrollableTabRow` 或 `ScnuSegmented`：
 *  - 项目里零 `TabRow` 用法，且 M3 的 TabRow 自带指示器与高度约束，与广场的内容区风格对不上；
 *  - `ScnuSegmented` 是**分段控件**语义（胶囊底 + 选中位移），五个中文标签挤在胶囊里像过滤器，
 *    不像导航。
 * 所以这里自绘：选中加粗 + 下划线 + primary 色，未选中 `onSurfaceVariant`。
 *
 * 宽度策略（用户确认「等宽 + 可横滑」）：
 *  - 四项的自然宽之和 ≤ 可用宽 → **等宽**平分（小红书形态）；
 *  - 否则按自然宽排并允许横滑（窄屏兜底），自动滚到选中项。
 * 自然宽按 `字数 × 字号 + 20dp` 估（两边各 10dp）。
 */
@Composable
internal fun PlazaTabBar(
    selected: PlazaTab,
    onSelect: (PlazaTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    // 文字宽度：CJK 按字号算一个字。标签全是中文，不需要真实测量。
    //
    // 必须先把 sp 换成 dp 再比宽度：字号档位（`FontScaleState`）会改变实际像素，
    // 直接拿 `fontSize.value` 当 dp 用在大字号下会估小，结果就是标签被截成省略号而不自动横滑。
    val textSize = ScnuType.RowTitle.fontSize.value
    val density = LocalDensity.current
    // 两项宽度：
    //  - [textWidth]：只要文字本身。**等宽模式用它判**，因为等宽时不留横向内边距；
    //  - [natural]：文字 + 两边各 10dp 留白，横滑模式按它排。
    // 拿同一个宽度判两件事会在边界上出错（392dp 手机上「川师微生活」90dp 槽位放 80dp 文字够，
    // 但加上 20dp 留白就变成 100dp，会被误判成「放不下」而去横滑）。
    val textWidth = remember(textSize, density) {
        PlazaTab.entries.associateWith {
            with(density) { (it.label.length * textSize).sp.toDp() }
        }
    }
    val natural = remember(textWidth) { textWidth.mapValues { it.value + 20.dp } }
    val widest = textWidth.values.max()

    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 等宽成立的条件是「**最宽的那一项**放得下」，不是「总和放得下」。
        //
        // 这一点 2.2.6 开发时算错过：用总和 ≤ 可用宽 判断「能不能等宽」，但等宽时每项只拿
        // `可用宽 / 项数`（这里 4 项），于是出现「总和够、但最长的那项还是被截」
        // 的真机现象（川师微生活 → 川师微…）。现在按每项宽度判，不够就径直横滑。
        val perSlot = maxWidth / PlazaTab.entries.size
        val equal = perSlot >= widest
        val rowModifier = if (equal) {
            Modifier.fillMaxWidth()
        } else {
            Modifier.horizontalScroll(scroll)
        }
        // 横滑时把选中项滚进视野（按前面几项的真实宽度累加，不用固定步长）
        LaunchedEffect(selected, equal) {
            if (!equal) {
                val idx = PlazaTab.entries.indexOf(selected)
                val offset = PlazaTab.entries.take(idx).fold(0.dp) { acc, t -> acc + natural.getValue(t) }
                scope.launch { scroll.animateScrollTo(with(density) { offset.roundToPx() }) }
            }
        }
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
            PlazaTab.entries.forEach { tab ->
                val on = tab == selected
                val width = if (equal) {
                    Modifier.weight(1f)
                } else {
                    Modifier.widthIn(min = natural.getValue(tab))
                }
                androidx.compose.foundation.layout.Column(
                    width
                        .clip(CircleShape)
                        .clickable(role = Role.Tab, onClick = { onSelect(tab) })
                        // 等宽时不留横向内边距：每项已经只有 `可用宽 / 4`，再扣 16dp
                        // 就会把「川师微生活」挤成省略号。横滑时才用 `natural` 里的 20dp 留白。
                        .padding(horizontal = if (equal) 0.dp else ScnuSpace.xs, vertical = ScnuSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        tab.label,
                        style = ScnuType.RowTitle.copy(
                            fontSize = textSize.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (on) cs.onSurface else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .height(2.dp)
                            .widthIn(min = if (on) 18.dp else 0.dp)
                            .clip(CircleShape)
                            .background(if (on) cs.primary else Color.Transparent),
                    )
                }
            }
        }
    }
}
