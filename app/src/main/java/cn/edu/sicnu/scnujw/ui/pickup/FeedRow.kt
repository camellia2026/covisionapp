package cn.edu.sicnu.scnujw.ui.pickup

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.pickup.FeedEntry
import cn.edu.sicnu.scnujw.core.pickup.Verdict
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 一条通知记录（2.2.21 从 `NotifyFeedScreen` 提出来）。
 *
 * 两处用它：取件码页里的折叠面板、独立的「消息集成」整页。抽出来是为了两处的
 * 判定徽标配色、字段与截断口径完全一致 —— 不然同一条通知在两个地方长得不一样，
 * 排查时反而要多想一步。
 */
@Composable
internal fun FeedRow(e: FeedEntry, compact: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surfaceContainerHigh)
            .padding(
                horizontal = if (compact) ScnuSpace.s else ScnuSpace.m,
                vertical = if (compact) ScnuSpace.xs else ScnuSpace.s,
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                DateFormat.format("MM-dd HH:mm", e.at).toString(),
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                e.platform ?: e.pkg.ifBlank { "系统" },
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ScnuBadge(text = e.verdict.label, tone = toneOf(e.verdict))
        }
        if (e.title.isNotBlank()) {
            Text(
                e.title,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (e.body.isNotBlank()) {
            Text(
                e.body,
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (e.code.isNotBlank()) {
            Text("解析出：${e.code}", style = ScnuType.Description, color = cs.primary)
        }
        if (e.note.isNotBlank()) {
            Text(e.note, style = ScnuType.Caption, color = cs.onSurfaceVariant)
        }
    }
}

/** 判定 → 徽标色调。命中与监听在线用 Accent，漏掉的用 Error，其余中性。 */
internal fun toneOf(v: Verdict): ScnuBadgeTone = when (v) {
    Verdict.Stored, Verdict.RegexHit, Verdict.AiHit, Verdict.ListenerUp -> ScnuBadgeTone.Accent
    Verdict.AiMiss, Verdict.ListenerDown -> ScnuBadgeTone.Error
    Verdict.NotWhitelisted, Verdict.Disabled, Verdict.Ignored -> ScnuBadgeTone.Neutral
}
