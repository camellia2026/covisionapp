package cn.edu.sicnu.scnujw.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.endMinutesOf
import cn.edu.sicnu.scnujw.core.jwcxk.startMinutesOf
import cn.edu.sicnu.scnujw.ui.common.slotTextOf
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay
import java.time.LocalTime

/** 今日条的一行状态：头部（今日课程数）+ 焦点课（正在上课 / 下一节）。 */
internal data class TodayPlan(
    val lessons: List<CourseSession>,
    /** 正在上的那节优先，其次下一节；今天已上完（或时间无法判断）时为 null。 */
    val focus: CourseSession?,
    /** focus 是否正在上课（决定徽章文案与强调口径）。 */
    val inProgress: Boolean,
)

/**
 * 今日条：只回答「今天几节课、下一节在哪」。
 *
 * 与周网格的关系是**摘要**，不是第二张网格：最多一行焦点课，不重复列出全天课表。
 * 时间比较用钟点（缺钟点时回退 [UnitTimeTable] 的节次时刻），不依赖服务器周次。
 */
internal fun todayPlan(
    sessions: List<CourseSession>,
    week: Int,
    todayDow: Int,
    nowMinute: Int,
): TodayPlan? {
    val lessons = sessions
        .filter { it.dayOfWeek == todayDow && it.activeOn(week) }
        .sortedWith(compareBy({ it.startPeriod }, { it.name }))
    if (lessons.isEmpty()) return null

    val inProgress = lessons.firstOrNull { s ->
        val start = startMinutesOf(s)
        val end = endMinutesOf(s)
        start != null && end != null && nowMinute >= start && nowMinute < end
    }
    if (inProgress != null) {
        return TodayPlan(lessons = lessons, focus = inProgress, inProgress = true)
    }

    val next = lessons.firstOrNull { s ->
        val start = startMinutesOf(s)
        start != null && start > nowMinute
    }
    // 钟点全都解析不出来时退回第一节课：宁可写成「下一节」，也不要把还有课的今天说成已上完
    val fallback = if (lessons.none { startMinutesOf(it) != null }) lessons.first() else null
    return TodayPlan(lessons = lessons, focus = next ?: fallback, inProgress = false)
}

/**
 * 今日条（§5.4）：页头与周网格之间的一条 AccentSoft 圆角条。
 * 左侧圆点 + 焦点课；整条可点，进课程详情。
 * 只有查看当前周且有当天课程时才渲染（无数据不占位）。
 */
@Composable
fun ScheduleTodayStrip(
    sessions: List<CourseSession>,
    week: Int,
    todayDow: Int,
    currentWeek: Int,
    onCourseClick: (CourseSession) -> Unit,
) {
    if (week != currentWeek) return
    val nowMinute = rememberMinuteOfDay()
    val plan = remember(sessions, week, todayDow, nowMinute) {
        todayPlan(sessions, week, todayDow, nowMinute)
    } ?: return

    val cs = MaterialTheme.colorScheme
    val focus = plan.focus
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = ScnuSpace.xs,
                bottom = ScnuSpace.xxs,
            )
            .clip(ScnuGeometry.InnerShape)
            .background(cs.primaryContainer)
            .then(
                if (focus != null) {
                    Modifier
                        .couiButtonFeedback(dark, source, true, list = true)
                        .clickable(
                            interactionSource = source,
                            indication = null,
                            role = Role.Button,
                            onClick = { onCourseClick(focus) },
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(cs.primary),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Column(Modifier.weight(1f)) {
            if (focus == null) {
                Text(
                    "今天的课已上完",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "今日 ${plan.lessons.size} 节",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Text(
                    focus.name,
                    style = ScnuType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(if (plan.inProgress) "正在上课" else "下一节")
                    val slot = slotTextOf(focus)
                    if (slot.isNotBlank()) append(" $slot")
                    if (focus.room.isNotBlank()) append(" ${focus.room}")
                }
                Text(
                    meta,
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 每分钟推进一次「现在几点」：跨节次/下课时今日条自动换焦点，不需要用户操作。 */
@Composable
private fun rememberMinuteOfDay(): Int {
    var minute by remember { mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute }) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            val now = LocalTime.now()
            minute = now.hour * 60 + now.minute
        }
    }
    return minute
}
