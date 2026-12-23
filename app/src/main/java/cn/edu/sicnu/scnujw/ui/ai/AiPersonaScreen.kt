package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.quiet
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 「人设」（route `ai_persona`，2.2.14）。
 *
 * 入口在「AI 服务 → 维护 → 人设」，**本版只对管理员显示**。
 *
 * 每行只给「名字 + 一句话性格特点」—— 完整的提示词正文留在服务端，
 * 选择页不需要它，多给一份等于把五张卡全下发。
 */
@Composable
fun AiPersonaScreen(
    nav: NavController,
    vm: AiPersonaViewModel = viewModel(),
) {
    val cs = MaterialTheme.colorScheme
    val sessionKey = CloudSessionStore.load(LocalContext.current).token.orEmpty()
    LaunchedEffect(sessionKey) { vm.load() }

    ScnuPage(
        title = "人设",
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
            Text(
                "每位同学会被分配到一位性格不同的助手。这里可以改成你更喜欢的那一位。",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
            )

            vm.notice?.let { text ->
                ScnuNotice(
                    text = text,
                    tone = ScnuNoticeTone.Info,
                    action = {
                        Text(
                            "知道了",
                            style = ScnuType.Caption,
                            color = cs.primary,
                            modifier = Modifier
                                .quiet(vm::clearNotice),
                        )
                    },
                )
            }

            vm.error?.let { text ->
                ScnuNotice(text = text, tone = ScnuNoticeTone.Error)
            }

            ScnuSectionTitle("可选的人设")
            ScnuGroup {
                vm.options.forEachIndexed { index, option ->
                    if (index > 0) ScnuDivider(startIndent = 56.dp)
                    val isCurrent = vm.current?.id == option.id
                    ScnuRow(
                        title = "${option.name}（${option.englishName}）",
                        summary = buildString {
                            append(option.tagline)
                            if (option.id == vm.assignedId) {
                                append(" · 默认分配给你的")
                            }
                        },
                        icon = null,
                        trailing = {
                            Text(
                                if (isCurrent) "●" else "○",
                                style = ScnuType.RowTitle,
                                color = if (isCurrent) cs.primary else cs.onSurfaceVariant,
                            )
                        },
                        onClick = { if (!isCurrent) vm.select(option.id) },
                    )
                }
            }

            ScnuPrimaryButton(
                text = "恢复成默认分配的人设",
                onClick = { vm.select(null) },
                variant = ScnuButtonVariant.Text,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                "换人设只影响**新开的对话**。正在进行的对话会保持原来的性格，" +
                    "因为它的上下文里已经写着「我是谁」，中途换会让前后说法自相矛盾。",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
