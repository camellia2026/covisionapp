package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.ui.common.BarPoint
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBarChart
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.aiservice.formatTokens
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 「记忆与用量统计」（route `ai_insight`，2.2.14）。
 *
 * 从 AI 助手抽屉进来。这一页只做两件事：**看还剩多少额度**、**管记忆**。
 * 服务来源、自配接口、各种开关都在「AI 服务」页，不在这里重复。
 *
 * 与「AI 服务 → 维护 → 记忆」的区别：那一页只放记忆（管理），
 * 这一页带用量（了解）。同一份数据，两个视角 —— 用户要的东西不同。
 */
@Composable
fun AiInsightScreen(
    nav: NavController,
    vm: AiInsightViewModel = viewModel(),
) {
    // 登录态变了要重读（换账号 = 换记忆桶）
    val sessionKey = CloudSessionStore.load(LocalContext.current).token.orEmpty()
    LaunchedEffect(sessionKey) { vm.load() }

    ScnuPage(
        title = "记忆与用量统计",
        wideMaxWidth = 720.dp,
        onBack = { nav.popBackStack() },
        largeTitle = false,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = scnuTopInset() + ScnuSpace.s,
                        bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                    ),
                ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            UsageSection(vm)

            ScnuSectionTitle("记忆", count = if (vm.memories.isEmpty()) null else "${vm.memories.size} 条")
            MemoryList(
                memories = vm.memories,
                onForget = vm::forget,
                onClear = vm::clearMemories,
            )
        }
    }
}

/* ─────────────────────────── 用量 ─────────────────────────── */

/**
 * 用量：**只看用户自己配置的接口**（2.2.18）。
 *
 * 「官方服务」那一整块（额度条 + 今日官方 token + 近 7/30 天官方 + 柱图里的官方色段）
 * 全部删掉。那笔账是服务器在算的运营数据；放在学生的「记忆与用量」页里，
 * 既解释不清也不该由这个页面负责。官方额度现在只在「AI 服务」页以一条比例条出现
 * —— 那里是「今天还能不能问」，不是「我这个月花了多少」。
 */
@Composable
private fun UsageSection(vm: AiInsightViewModel) {
    val cs = MaterialTheme.colorScheme
    ScnuSectionTitle("用量")

    ScnuGroup(title = "今天") {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            if (vm.selfToday.requests > 0) {
                Text(
                    "${formatTokens(vm.selfToday.total)} token",
                    style = ScnuType.PageTitleExpanded,
                    color = cs.onSurface,
                )
                Text(
                    "自己配置的接口 · " +
                        "输入 ${formatTokens(vm.selfToday.tokensIn)} · " +
                        "输出 ${formatTokens(vm.selfToday.tokensOut)} · " +
                        "${vm.selfToday.requests} 次请求",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            } else {
                Text(
                    "今天还没用过。发一条消息试试。",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }

    if (vm.hasSelfConfig) {
        ScnuGroup {
            Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
                Text(
                    "自己配置的接口",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "近 7 天 ${formatTokens(vm.selfWeek.total)} token · " +
                        "近 30 天 ${formatTokens(vm.selfMonth.total)} token",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        ScnuGroup {
            Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
                ScnuBarChart(
                    points = vm.selfTrend.map { (day, total) ->
                        BarPoint(
                            label = day.takeLast(2),
                            value = total,
                            highlighted = day == vm.selfTrend.lastOrNull()?.first,
                        )
                    },
                    title = "最近 14 天",
                    emptyText = "这段时间还没有用量。",
                )
            }
        }
    }

    Text(
        "用量由本机统计，不记录对话内容。官方服务的剩余额度在「AI 服务」页。",
        style = ScnuType.Caption,
        color = cs.onSurfaceVariant,
    )
}
