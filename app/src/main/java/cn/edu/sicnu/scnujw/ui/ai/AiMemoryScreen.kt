package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 「记忆」（route `ai_memory_page`，2.2.14）。
 *
 * 入口在「AI 服务 → 维护 → 记忆」。这一页**只放记忆** ——
 * 带用量的是「记忆与用量统计」（从 AI 助手抽屉进），两页职责不同：
 * 这一个是「管理」，那一个是「了解」。
 *
 * 数据是同一个 [AiInsightViewModel] 的存储路径（同一份 `AiMemoryStore`、同一个 owner），
 * 列表也复用 [MemoryList]，所以两边永远一致。
 */
@Composable
fun AiMemoryScreen(
    nav: NavController,
    vm: AiInsightViewModel = viewModel(),
) {
    val sessionKey = CloudSessionStore.load(LocalContext.current).token.orEmpty()
    LaunchedEffect(sessionKey) { vm.load() }

    ScnuPage(
        title = "记忆",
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
            MemoryList(
                memories = vm.memories,
                onForget = vm::forget,
                onClear = vm::clearMemories,
            )
        }
    }
}
