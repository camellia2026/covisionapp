package cn.edu.sicnu.scnujw.ui.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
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
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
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
 * 桌面小部件「今日课程 · 2×2」。
 *
 * 标题（第x周 周x + 节数）固定，下面列出今日课程，可视两节、课内上下滑动；
 * 版式与示例页的 2×2 卡片一致（课名 + 时间/教室/节次两行）。
 * 卡面与 4×2 共用 [CourseGlassBackground]；点整卡进课表。
 */
class StudyWidget2x2 : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val day = withContext(Dispatchers.IO) { loadWidgetDay(context) }
        val palette = withContext(Dispatchers.IO) { widgetPalette(context) }
        provideContent { SmallCard(day, palette) }
    }
}

@Composable
private fun SmallCard(day: WidgetDay, palette: WidgetPalette) {
    val context = LocalContext.current
    Box(modifier = GlanceModifier.fillMaxSize()) {
        CourseGlassBackground(palette)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 7.dp)
                .clickable(openSchedule(context)),
            // 2 格卡片的实际高度随 ROM 波动（110–200dp）：内容整体居中，
            // 列表最多两行，卡片矮时按剩余高度收缩，避免第二节被底边裁掉。
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            SmallHeader(day, palette)
            if (day.state != WidgetDayState.READY) {
                SmallEmpty(
                    title = emptyTitle(context, day.state),
                    hint = emptyHint(context, day.state),
                    palette = palette,
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            } else {
                // 标题（约 17dp）+ 上下内边距（14dp）之外全给列表：最多两行（116dp），
                // 最少一行（58dp）。LocalSize 在 Exact 模式下就是卡片的实际尺寸。
                val cardHeight = LocalSize.current.height
                val listHeight = if (cardHeight.isSpecified) {
                    (cardHeight - 34.dp).coerceIn(58.dp, 116.dp)
                } else {
                    116.dp
                }
                // LazyColumn 自身不吃 height()，必须用固定高度的 Box 约束它。
                Box(modifier = GlanceModifier.fillMaxWidth().height(listHeight)) {
                    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                        items(day.lessons) { lesson -> SmallLessonRow(lesson, palette) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallHeader(day: WidgetDay, palette: WidgetPalette) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = day.headerLabel,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = ColorProvider(palette.onSurface),
            ),
        )
        if (day.countLabel.isNotEmpty()) {
            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(palette.accentSoft))
                    .cornerRadius(6.dp)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = day.countLabel,
                    maxLines = 1,
                    style = TextStyle(
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Medium,
                        color = ColorProvider(palette.primary),
                    ),
                )
            }
        }
    }
}

@Composable
private fun SmallLessonRow(lesson: WidgetLesson, palette: WidgetPalette) {
    val accent = if (lesson.active) palette.primary else palette.onSurface
    // 固定 58dp 行高（含 3dp 间距）：150dp 卡片的列表区约 117dp，正好两行；
    // 不再让字体行高决定条数，避免「有时两节、有时四节」的比例漂移。
    // 注意：这里不能再叠 fillMaxHeight()——Glance 的尺寸修饰符后者覆盖前者，
    // 会把固定高度冲成 match_parent，行高又退回内容高度。
    var row = GlanceModifier.fillMaxWidth().height(58.dp).padding(bottom = 3.dp)
    if (lesson.active) {
        row = row
            .background(ColorProvider(palette.accentSoft))
            .cornerRadius(8.dp)
    }
    Row(
        modifier = row,
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Column(modifier = GlanceModifier.defaultWeight().padding(horizontal = 5.dp)) {
            // 课名占满整行；时间/教室/节次压到下一行，2×2 宽度才放得下长课名。
            Text(
                text = lesson.name,
                maxLines = 1,
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = ColorProvider(accent),
                ),
            )
            Text(
                text = listOf(lesson.startLabel, lesson.room, lesson.periodLabel)
                    .filter { it.isNotBlank() }
                    .joinToString("  "),
                maxLines = 1,
                style = TextStyle(fontSize = 8.sp, color = ColorProvider(palette.onSurfaceVariant)),
            )
        }
    }
}

@Composable
private fun SmallEmpty(
    title: String,
    hint: String,
    palette: WidgetPalette,
    modifier: GlanceModifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.Horizontal.CenterHorizontally) {
            Text(
                text = title,
                maxLines = 1,
                style = TextStyle(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = ColorProvider(palette.onSurface),
                ),
            )
            Text(
                text = hint,
                maxLines = 1,
                style = TextStyle(fontSize = 8.sp, color = ColorProvider(palette.onSurfaceVariant)),
            )
        }
    }
}

private fun emptyTitle(context: Context, state: WidgetDayState): String = when (state) {
    WidgetDayState.NOT_LOGGED_IN -> context.getString(R.string.widget_state_login)
    WidgetDayState.NO_SNAPSHOT -> context.getString(R.string.widget_state_no_snapshot)
    WidgetDayState.NO_LESSONS -> context.getString(R.string.widget_state_free)
    WidgetDayState.READY -> ""
}

private fun emptyHint(context: Context, state: WidgetDayState): String = when (state) {
    WidgetDayState.NOT_LOGGED_IN -> context.getString(R.string.widget_state_login_hint)
    WidgetDayState.NO_SNAPSHOT -> context.getString(R.string.widget_state_no_snapshot_hint)
    WidgetDayState.NO_LESSONS -> context.getString(R.string.widget_state_free_hint)
    WidgetDayState.READY -> ""
}
