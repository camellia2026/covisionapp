package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 平板版式的共享原语。
 *
 * 约定（2.1.4）：
 *  - 顶栏让位由宿主统一加一次 `scnuTopInset()`，分栏里的每一栏自己不再调用；
 *  - 每一栏各自滚动，不共用一个 LazyColumn；
 *  - 分隔线用 0.5dp `outline`，与根壳左轨保持一致。
 */
val ScnuPaneGutter: Dp = 0.5.dp

/** 两栏之间的竖分隔线。 */
@Composable
fun ScnuPaneDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxHeight()
            .width(ScnuPaneGutter)
            .background(MaterialTheme.colorScheme.outline),
    )
}

/** 分栏里的小节标题（左栏「学期」「模块」这类）。 */
@Composable
fun ScnuPaneHeading(
    title: String,
    modifier: Modifier = Modifier,
    count: String? = null,
) {
    Row(modifier.fillMaxWidth().padding(
        start = ScnuSpace.m,
        end = ScnuSpace.m,
        top = ScnuSpace.s,
        bottom = ScnuSpace.xs,
    ), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (!count.isNullOrBlank()) {
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                count,
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
            )
        }
    }
}

/**
 * 侧栏列表的一行：选中时铺 `secondaryContainer` 圆角底，右侧可放计数。
 *
 * 颜色只在选中态变化，不做按压缩放 —— 侧栏是导航，不是卡片。
 */
@Composable
fun ScnuSideListRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: String? = null,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.xs, vertical = 1.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .background(if (selected) cs.secondaryContainer else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = ScnuType.RowTitle,
                color = if (selected) cs.onSecondaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = ScnuType.Caption,
                    color = (if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant)
                        .copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                trailing,
                style = ScnuType.Caption,
                color = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 阅读/表单类页面在平板上的居中宽度（与 `ScnuPage(wideMaxWidth)` 同口径）。 */
@Composable
fun ScnuCenteredColumn(
    maxWidth: Dp = 860.dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = maxWidth)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
            content = content,
        )
    }
}
