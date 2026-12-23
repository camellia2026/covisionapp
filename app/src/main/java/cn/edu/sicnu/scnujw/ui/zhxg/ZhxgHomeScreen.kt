package cn.edu.sicnu.scnujw.ui.zhxg

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 智慧学工模块主页：Hero + 入口 Group。
 *
 * 版式：入口只来自 [ZHXG_ENTRIES]；route 为 null 的条目显示「暂未开放」且不可点。
 * Hero 用一块 Ink Panel（全页最多一块），不另起品牌渐变。
 */
@Composable
fun ZhxgHomeScreen(nav: NavController) {
    ScnuPage(title = "智慧学工", onBack = { nav.navigateUp() }, wideMaxWidth = 900.dp) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin),
        ) {
            // 顶栏是浮层：首项前补栏高，滚动时内容从栏下穿过（模糊才有东西可糊）。
            Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xs))
            ScnuInkPanel {
                Text(
                    "学生事务",
                    style = ScnuType.DataValue,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "假期去向登记与历史记录",
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(ScnuSpace.m))
            ScnuSectionTitle(title = "服务入口")
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuGroup {
                ZHXG_ENTRIES.forEachIndexed { index, entry ->
                    if (index > 0) ScnuDivider(startIndent = 56.dp)
                    ScnuRow(
                        title = entry.label,
                        summary = entry.sub,
                        icon = entry.icon,
                        iconTint = if (entry.available) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        enabled = entry.available,
                        onClick = if (entry.available) {
                            { nav.navigate(entry.route) }
                        } else {
                            null
                        },
                        trailing = {
                            if (entry.available) {
                                Icon(
                                    Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                ScnuBadge("暂未开放", tone = ScnuBadgeTone.Neutral)
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.l))
        }
    }
}
