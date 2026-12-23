package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Chair
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusRepository
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 图书馆服务（route `library`，2.2.2 新增）。
 *
 * 为什么要这一页：「图书馆」在 2.2.1 之前散成了四个入口 —— 我的里的「图书馆座位」与
 * 「图书馆」（同一路由）、学校服务里的「图书馆通知」、首页的图书馆快捷卡与预约条。
 * 用户在四个地方看到五个名字，其实只有一套系统。现在收成一页，入口只剩一个。
 *
 * 它与「川师微生活」里的座位预约**不是同一套**（那边是青橄榄 `library-reservation`），
 * 本页只服务 libic（`libic.sicnu.edu.cn/ic-web/`）。两套系统的预约不互通，文案不能混。
 *
 * 页内只做导航，不自己拉数据：顶部摘要读 [LibicStatusRepository] 的共享快照
 * （与首页原来的图书馆卡是同一份，请求合并与 2.5 秒串行由仓库负责），
 * 每一行都跳到已有的 libic 页面，行为与 2.2.1 完全一致。
 */
@Composable
fun LibicServicesScreen(nav: NavController) {
    val snapshot by LibicStatusRepository.state.collectAsState()
    val loggedIn = snapshot?.loggedIn == true || LibicSession.isLoggedIn

    ScnuPage(
        title = "图书馆服务",
        subtitle = "座位预约 · 空位 · 我的预约",
        largeTitle = false,
        onBack = { nav.navigateUp() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = ScnuGeometry.PageMargin,
                        end = ScnuGeometry.PageMargin,
                        top = scnuTopInset() + ScnuSpace.s,
                        bottom = ScnuSpace.xl,
                    ),
                ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            LibicSummaryCard(
                available = snapshot?.available,
                used = snapshot?.used,
                loggedIn = loggedIn,
                onLogin = { nav.navigate("libic/login") },
            )

            ScnuGroup(title = "图书馆服务") {
                LIBIC_SERVICE_ROWS.forEachIndexed { index, row ->
                    if (index > 0) ScnuDivider(startIndent = 56.dp)
                    ScnuRow(
                        title = row.label,
                        summary = row.summary,
                        icon = row.icon,
                        iconTint = MaterialTheme.colorScheme.primary,
                        trailing = {
                            Icon(
                                Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outlineVariant,
                            )
                        },
                        onClick = { nav.navigate(row.route) },
                    )
                }
            }

            Text(
                text = "「川师微生活 → 座位预约」是后勤的另一套系统，与本页的图书馆座位不互通。",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = ScnuSpace.xxs),
            )
        }
    }
}

private data class LibicServiceRow(
    val label: String,
    val summary: String,
    val icon: ImageVector,
    val route: String,
)

/**
 * 四行；顺序按「来这一页最常干的事」：先看有没有空位 → 预约 → 看自己的预约 → 通知。
 * 违约记录与网页版都长在 `libic` 首页里，不另开入口 —— 拆出来只会让人以为点错了页面。
 */
private val LIBIC_SERVICE_ROWS = listOf(
    LibicServiceRow(
        label = "空位与校区余位",
        summary = "实时空位、各校区还有多少座",
        icon = Icons.Filled.Chair,
        route = "libic",
    ),
    LibicServiceRow(
        label = "座位预约",
        summary = "选校区、楼层与时段",
        icon = Icons.Filled.DateRange,
        route = "libic/seat/0",
    ),
    LibicServiceRow(
        label = "我的预约",
        summary = "进行中与最近的预约记录",
        icon = Icons.Filled.EventAvailable,
        route = "libic/orders",
    ),
    LibicServiceRow(
        label = "图书馆通知",
        summary = "闭馆、开放时间调整等公告",
        icon = Icons.Filled.Notifications,
        route = "libic/notices",
    ),
)

@Composable
private fun LibicSummaryCard(
    available: Int?,
    used: Int?,
    loggedIn: Boolean,
    onLogin: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDataCard {
        Column(Modifier.padding(ScnuSpace.m)) {
            Text(
                text = "图书馆空间",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
            )
            Text(
                text = when {
                    available == null && used == null -> "还没读到空位数据，进「空位与校区余位」刷新一次"
                    else -> buildString {
                        append("当前空位 ${available ?: "—"}")
                        used?.let { append(" · 已用 $it") }
                    }
                },
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = ScnuSpace.xxs),
            )
            if (!loggedIn) {
                ScnuBadge("未登录 · 预约与通知需要登录", tone = ScnuBadgeTone.Muted)
                ScnuPrimaryButton(
                    text = "登录图书馆",
                    onClick = onLogin,
                    variant = ScnuButtonVariant.Text,
                    modifier = Modifier.padding(top = ScnuSpace.xs),
                )
            }
        }
    }
}
