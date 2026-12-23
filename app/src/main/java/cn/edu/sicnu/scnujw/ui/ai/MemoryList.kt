package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.ai.AiMemory
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 记忆列表 —— 「记忆与用量统计」子页与「AI 服务 → 维护 → 记忆」共用（2.2.14）。
 *
 * 抽出来不是因为代码短，是因为两处必须**长得一样**：同一个数据在两页里
 * 用两种排版、两种删除交互，用户会以为是两套东西。
 *
 * 「清空全部」只在 [onClear] 非空时出现 —— 抽屉里那个嵌在首页的子页用不上它。
 */
@Composable
fun MemoryList(
    memories: List<AiMemory>,
    onForget: (String) -> Unit,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    var confirming by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth()) {
        if (memories.isEmpty()) {
            ScnuNotice(
                text = "还没有记住任何事。聊过几轮之后，助手会自动记住你的专业、目标与固定安排。",
                tone = ScnuNoticeTone.Info,
            )
        } else {
            ScnuGroup {
                memories.forEachIndexed { index, memory ->
                    if (index > 0) ScnuDivider(startIndent = ScnuSpace.m)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                    ) {
                        Text(
                            memory.text,
                            style = ScnuType.RowSummary,
                            color = cs.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "忘记这条",
                            tint = cs.outline,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { onForget(memory.id) }
                                .padding(2.dp),
                        )
                    }
                }
            }
        }

        if (onClear != null && memories.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuPrimaryButton(
                text = "清空全部记忆",
                onClick = { confirming = true },
                variant = ScnuButtonVariant.Text,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            "记忆是助手对你的长期了解，最多保留 ${cn.edu.sicnu.scnujw.core.ai.AiMemoryStore.MAX_ITEMS} 条、" +
                "每条不超过 ${cn.edu.sicnu.scnujw.core.ai.AiMemoryStore.MAX_TEXT} 字。" +
                "它只存在这台设备上，不会因为你换了账号就被另一个人看到。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }

    if (confirming && onClear != null) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirming = false },
            title = "清空全部记忆？",
            message = "助手会忘掉这 ${memories.size} 条关于你的信息。聊天记录不受影响。",
            confirmText = "清空",
            onConfirm = {
                onClear()
                confirming = false
            },
            dismissText = "取消",
            destructive = true,
        )
    }
}
