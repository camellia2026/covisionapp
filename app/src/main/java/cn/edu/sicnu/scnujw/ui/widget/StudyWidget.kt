package cn.edu.sicnu.scnujw.ui.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.core.widget.WidgetDay
import cn.edu.sicnu.scnujw.core.widget.WidgetDayState
import cn.edu.sicnu.scnujw.core.widget.WidgetLesson
import cn.edu.sicnu.scnujw.core.widget.WidgetPalette
import cn.edu.sicnu.scnujw.core.widget.loadWidgetDay
import cn.edu.sicnu.scnujw.core.widget.widgetPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 桌面小部件「今日课程」（4×2）。
 *
 * 单向列表：页头（第x周 周x + N 节）+ 今日全部课程，页内上下滚动。
 * 结构参考首页 `TodayScheduleCard` / `ScnuTimeline`：时间列 + 竖轴 + 当前/下一节高亮。
 *
 * 卡面：光色用半透明玻璃（surface 底色带 alpha + 顶部高光 + 左上内晕 + 1dp 描边）；
 * 深色直接用实色 surface，与 App 内卡片同一套底色，不再叠高光/内晕/描边。
 * 真正的模糊在小部件里做不到（RemoteViews 没有 RenderEffect，也采不到桌面壁纸），
 * 光色那四层是「凝光」的可落地近似，参数取自 COUI 轮廓（内晕 0.10、描边 0.55）。
 */
class StudyWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val day = withContext(Dispatchers.IO) { loadWidgetDay(context) }
        val palette = withContext(Dispatchers.IO) { widgetPalette(context) }
        provideContent { StudyCard(day, palette) }
    }
}

@Composable
private fun StudyCard(day: WidgetDay, palette: WidgetPalette) {
    val context = LocalContext.current
    Box(modifier = GlanceModifier.fillMaxSize()) {
        CourseGlassBackground(palette)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(start = 12.dp, top = 9.dp, bottom = 8.dp, end = 10.dp)
                .clickable(openSchedule(context)),
            verticalAlignment = Alignment.Vertical.Top,
        ) {
            CourseHeader(day, palette)
            if (day.state == WidgetDayState.READY) {
                // 4×2 在不同 ROM 上高度差很大（110–170dp）；用 weight 吃掉剩余高度，
                // 矮卡片靠滚动看全，高卡片多露几节，不会出现列表被挤成 0 高。
                LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    items(day.lessons) { lesson -> CourseRow(lesson, palette) }
                }
            } else {
                CourseEmpty(
                    state = day.state,
                    palette = palette,
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            }
        }
    }
}

/* ───────────────────────────── 页头 ───────────────────────────── */

@Composable
private fun CourseHeader(day: WidgetDay, palette: WidgetPalette) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = day.headerLabel,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = ColorProvider(palette.onSurface),
            ),
        )
        if (day.countLabel.isNotEmpty()) {
            // 节数胶囊：与首页 ScnuBadge 同语言（primaryContainer 底 + primary 字）
            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(palette.accentSoft))
                    .cornerRadius(8.dp)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = day.countLabel,
                    maxLines = 1,
                    style = TextStyle(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = ColorProvider(palette.primary),
                    ),
                )
            }
        }
    }
}

/* ───────────────────────────── 今日课程 ───────────────────────────── */

/**
 * 紧凑版首页时间轴：时间列 + 竖轴 + 当前/下一节高亮。
 * 结构与首页 `ScnuTimeline` 一致，只是把 16sp/52dp 压到 12sp/44dp 以适配 4×2。
 */
@Composable
private fun CourseRow(lesson: WidgetLesson, palette: WidgetPalette) {
    val subtitle = listOf(lesson.room, lesson.periodLabel)
        .filter { it.isNotBlank() }
        .joinToString("  ")
    val accent = if (lesson.active) palette.primary else palette.onSurface
    var row = GlanceModifier.fillMaxWidth().padding(bottom = 2.dp)
    if (lesson.active) {
        row = row
            .background(ColorProvider(palette.accentSoft))
            .cornerRadius(10.dp)
    }
    Row(
        modifier = row.padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        // 时间列：开始钟点在上、结束钟点在下
        Column(modifier = GlanceModifier.width(44.dp)) {
            Text(
                text = lesson.startLabel,
                maxLines = 1,
                style = TextStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = ColorProvider(accent),
                ),
            )
            lesson.endLabel?.let { end ->
                Text(
                    text = end,
                    maxLines = 1,
                    style = TextStyle(fontSize = 9.sp, color = ColorProvider(palette.onSurfaceVariant)),
                )
            }
        }

        TimelineRail(active = lesson.active, palette = palette)
        Spacer(modifier = GlanceModifier.width(6.dp))

        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = lesson.name,
                maxLines = 1,
                style = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = ColorProvider(accent),
                ),
            )
            Text(
                text = subtitle,
                maxLines = 1,
                style = TextStyle(fontSize = 9.sp, color = ColorProvider(palette.onSurfaceVariant)),
            )
        }
    }
}

@Composable
private fun TimelineRail(active: Boolean, palette: WidgetPalette) {
    Box(
        modifier = GlanceModifier.width(8.dp).height(30.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .width(2.dp)
                .fillMaxHeight()
                .background(ColorProvider(palette.outline)),
        ) {}
        Box(
            modifier = GlanceModifier
                .size(if (active) 5.dp else 3.dp)
                .cornerRadius(if (active) 2.5.dp else 1.5.dp)
                .background(
                    ColorProvider(if (active) palette.primary else palette.onSurfaceVariant),
                ),
        ) {}
    }
}

@Composable
private fun CourseEmpty(
    state: WidgetDayState,
    palette: WidgetPalette,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val (title, hint) = when (state) {
        WidgetDayState.NOT_LOGGED_IN -> context.getString(R.string.widget_state_login) to
            context.getString(R.string.widget_state_login_hint)
        WidgetDayState.NO_SNAPSHOT -> context.getString(R.string.widget_state_no_snapshot) to
            context.getString(R.string.widget_state_no_snapshot_hint)
        WidgetDayState.NO_LESSONS -> context.getString(R.string.widget_state_free) to
            context.getString(R.string.widget_state_free_hint)
        WidgetDayState.READY -> "" to ""
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
            Text(
                text = title,
                maxLines = 1,
                style = TextStyle(fontSize = 11.sp, color = ColorProvider(palette.onSurface)),
            )
            Text(
                text = hint,
                maxLines = 1,
                style = TextStyle(fontSize = 9.sp, color = ColorProvider(palette.onSurfaceVariant)),
            )
        }
    }
}
