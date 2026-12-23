package cn.edu.sicnu.scnujw.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.wsl.libic.MyReservation
import cn.edu.sicnu.scnujw.core.wsl.libic.isOngoingAt
import cn.edu.sicnu.scnujw.core.wsl.libic.parseLibicDateTime
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val STRIP_TIME = DateTimeFormatter.ofPattern("HH:mm")
private val STRIP_DATE = DateTimeFormatter.ofPattern("MM-dd")
private const val MAX_ROWS = 2

/**
 * 今日课程下方的图书馆预约条。
 *
 * **2.2.2 起首页不再调用它**（图书馆整族收进「图书馆服务」子页 `library`）。
 * 文件保留是因为它同时是「预约怎么显示」的参考实现（时间格式化、进行中判定、
 * 最多 2 行 + `+N`），日后若要在首页恢复一条预约提醒可以直接接回来；
 * 留着不会被打进 release 的额外体积 —— R8 会把没有调用点的函数裁掉。
 *
 * 若确定不再恢复，删除时同时清掉 `MyReservation` 的 import 与 `STRIP_*` 常量。
 *
 * 只负责渲染「待开始 / 今日进行中」的有效预约；是否出现由 [HomeScreen] 判断——
 * 无预约、未登录、登录过期、预约还没读回来时整条不渲染（不再显示「暂无预约」空卡）。
 * 数据来自 [cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusRepository] 的同一份快照，
 * 与首页图书馆卡合并请求，不额外打接口。
 */
@Composable
fun HomeReservationStrip(
    items: List<MyReservation>,
    now: LocalDateTime,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    ScnuDataCard(
        modifier = modifier,
        onClick = onOpen,
        header = {
            Text("图书馆预约", style = ScnuType.RowTitle, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            ScnuBadge("${items.size} 条", tone = ScnuBadgeTone.Accent)
        },
    ) {
        Spacer(Modifier.height(ScnuSpace.xxs))
        items.take(MAX_ROWS).forEachIndexed { index, item ->
            if (index > 0) ScnuDivider(startIndent = 0.dp)
            ReservationStripRow(item = item, now = now)
        }
        if (items.size > MAX_ROWS) {
            Text(
                "+${items.size - MAX_ROWS} 条",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = ScnuSpace.xs),
            )
        }
    }
}

@Composable
private fun ReservationStripRow(item: MyReservation, now: LocalDateTime) {
    val cs = MaterialTheme.colorScheme
    val ongoing = item.isOngoingAt(now)
    Row(
        Modifier.fillMaxWidth().padding(vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                listOf(item.roomName, item.deviceName)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" · "),
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                timeText(item, now.toLocalDate()),
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            if (ongoing) "进行中" else "待开始",
            style = ScnuType.Label,
            color = if (ongoing) cs.primary else cs.onSurfaceVariant,
        )
    }
}

/** 今天只写钟点；跨天补 MM-dd，避免把明天的预约误读成今天。 */
private fun timeText(item: MyReservation, today: LocalDate): String {
    val start = parseLibicDateTime(item.startTime)
    val end = parseLibicDateTime(item.endTime)
    val startText = start?.format(STRIP_TIME) ?: item.startTime
    val endText = end?.format(STRIP_TIME) ?: item.endTime
    val window = if (endText.isBlank()) startText else "$startText-$endText"
    val date = start?.toLocalDate()
    return if (date == null || date == today) window else "${date.format(STRIP_DATE)} $window"
}
