package cn.edu.sicnu.scnujw.ui.competition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.fitDescription
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 竞赛指南的共用件：手机与平板两套版式都从这里取卡片与配色。
 *
 * 抽出来的理由很实际：同一张赛事卡在手机上是列表行、在平板上是网格卡片，
 * 两边各写一份的话，「对口理由」的排版和适配度配色迟早会漂。
 */

/** 赛事元信息一行：级别 · 首个学科 · 报名截止。 */
fun metaLine(c: NavCompetition): String = buildString {
    append(c.level)
    c.subjects.firstOrNull()?.let { append(" · $it") }
    c.registration?.end?.takeIf { it.isNotBlank() }?.let { append(" · 报名至 $it") }
}

/** 适配度 → 主题色：核心用主色，重点用次色，拓展用中性。 */
@Composable
fun fitAccent(fit: String): Color {
    val cs = MaterialTheme.colorScheme
    return when (fit) {
        "核心" -> cs.primary
        "重点" -> cs.secondary
        else -> cs.onSurfaceVariant
    }
}

@Composable
fun ChevronRight() {
    Text("›", style = ScnuType.RowTitle, color = MaterialTheme.colorScheme.outline)
}

/**
 * 赛事块（列表形态）：级别/适配度标签 + 名称 + 一行元信息 + 可选的「为什么对口」。
 *
 * `footer` 是这套数据的核心价值（学院为什么推荐它），单独占底部两行小字，
 * 不挤进 summary —— 挤进去每一行都会变成三行，列表就扫不动了。
 */
@Composable
fun CompetitionBlock(
    competition: NavCompetition,
    tag: String,
    accent: Color,
    footer: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(ScnuSpace.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(16.dp).background(accent))
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(tag, style = ScnuType.Label, color = accent, maxLines = 1)
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                competition.displayName,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ChevronRight()
        }
        Spacer(Modifier.height(2.dp))
        Text(
            metaLine(competition),
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (footer.isNotBlank()) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                footer,
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 赛事卡（网格形态）：把同一套信息装进 24dp 卡里，供平板的两列网格使用。
 *
 * 与 [CompetitionBlock] 的差别只有外壳与行宽：网格卡不需要箭头的呼吸位，
 * 名称允许折两行。
 */
@Composable
fun CompetitionCard(
    competition: NavCompetition,
    tag: String,
    accent: Color,
    footer: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDataCard(onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(16.dp).background(accent))
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(tag, style = ScnuType.Label, color = accent, maxLines = 1)
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                competition.displayName,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                metaLine(competition),
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val text = footer.ifBlank { fitDescription(tag) }
            if (text.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    text,
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
