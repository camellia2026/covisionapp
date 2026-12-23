package cn.edu.sicnu.scnujw.ui.home

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 首页顶部的「登录 Dreamcamellia 账号」横幅（2.2.13）。
 *
 * ## 为什么放在首页而不是只放「我的」
 *
 * 2.2.11 起账号只用来做云同步，藏在一个二级页里无所谓。2.2.13 起它还决定两件事：
 * **官方 AI 服务能不能用**、**管理员入口出不出现**。把入口只留在「我的 → 个性化」
 * 里，用户点了 AI 助手看到「需要登录」却不知道去哪儿登录。
 *
 * ## 关闭状态怎么记
 *
 * 记在 `scnu_prefs`，**不按日期重置** —— 关掉之后就一直不出现，直到用户登录成功
 * （登录成功后这个横幅本来就不画了）。用日期重置会变成「每天都来烦你一次」，
 * 那是让人卸载 App 的做法。
 */
private const val PREFS = "scnu_prefs"
private const val KEY_DISMISSED = "account_prompt_dismissed"

/**
 * 现在该不该显示横幅。
 *
 * 刻意**不用** `@Composable` + `remember`：它只是个读盘判断，
 * 调用方在自己的 `mutableStateOf` 里存结果即可。做成 Composable 会让人
 * 以为它会自动跟随登录状态变化 —— 它不会，只有重组时才会重算。
 */
fun shouldShowAccountPrompt(ctx: Context): Boolean {
    val prefs = runCatching {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull() ?: return false
    if (prefs.getBoolean(KEY_DISMISSED, false)) return false
    return CloudSessionStore.load(ctx).session == null
}

/**
 * 横幅本体。
 *
 * 只在「未登录云账号」且「没关过」时由调用方决定是否加入列表。
 * 视觉上刻意做得比数据卡轻：它是一条提示，不是首页的主内容。
 */
@Composable
fun AccountPromptRow(
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "登录 Dreamcamellia 账号",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = "解锁官方 AI 与多设备同步",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
            )
        }
        // 关闭按钮只是「别再提示我」，不改变任何登录状态
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "不再提示",
            tint = cs.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .clickable(onClick = onDismiss)
                .padding(2.dp),
        )
    }
}

/** 记住「用户关掉了这个横幅」。写盘失败不影响本次会话的显示。 */
fun dismissAccountPrompt(ctx: Context) {
    runCatching {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DISMISSED, true).apply()
    }
}

/** 登录成功后清掉，避免「退出登录后横幅再也不出现」。 */
fun resetAccountPrompt(ctx: Context) {
    runCatching {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_DISMISSED).apply()
    }
}
