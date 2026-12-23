package cn.edu.sicnu.scnujw.ui.authstatus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import cn.edu.sicnu.scnujw.core.auth.SessionState
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.theme.scnuOk

/**
 * 登录状态摘要卡（「我的」与详情页共用同一套视觉）。
 *
 * 主句说整体健康 → 4 个状态胶囊（三系统 + 图书馆空间）→ 最近验证时间。
 * 不再使用 4dp 分段健康条：胶囊本身带文字，颜色只是辅助，满足无障碍。
 */
@Composable
fun AuthStatusSummaryCard(
    pills: List<AuthPill>,
    headline: String,
    lastVerifiedText: String?,
    modifier: Modifier = Modifier,
    headlineStyle: TextStyle = ScnuType.SectionTitle,
    onClick: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    ScnuDataCard(modifier = modifier, onClick = onClick, footer = footer) {
        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            headline,
            style = headlineStyle,
            color = headlineColor(pills.map { it.state }),
        )
        Spacer(Modifier.height(ScnuSpace.s))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            pills.forEach { pill ->
                ScnuBadge(
                    text = "${pill.name} · ${pill.label}",
                    tone = badgeTone(pill.state),
                )
            }
        }
        if (lastVerifiedText != null) {
            Spacer(Modifier.height(ScnuSpace.s))
            Text(
                lastVerifiedText,
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(ScnuSpace.m))
    }
}

/** 与系统行/图书馆行同一套色：可用=语义绿，需处理=error，未探明=次要色。 */
@Composable
@ReadOnlyComposable
fun stateColor(state: SessionState): Color {
    val cs = MaterialTheme.colorScheme
    return when (state) {
        SessionState.ALIVE -> MaterialTheme.scnuOk
        SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD -> cs.error
        SessionState.UNKNOWN, SessionState.INTERACTIVE -> cs.onSurfaceVariant
    }
}

@Composable
@ReadOnlyComposable
fun headlineColor(states: List<SessionState>): Color {
    val cs = MaterialTheme.colorScheme
    return when {
        states.any {
            it == SessionState.DEAD ||
                it == SessionState.NEED_MFA ||
                it == SessionState.NEED_PASSWORD
        } -> cs.error

        states.isNotEmpty() && states.all { it == SessionState.ALIVE } -> MaterialTheme.scnuOk
        else -> cs.onSurfaceVariant
    }
}

fun badgeTone(state: SessionState): ScnuBadgeTone = when (state) {
    SessionState.ALIVE -> ScnuBadgeTone.Accent
    SessionState.DEAD, SessionState.NEED_MFA, SessionState.NEED_PASSWORD -> ScnuBadgeTone.Error
    SessionState.UNKNOWN, SessionState.INTERACTIVE -> ScnuBadgeTone.Muted
}
