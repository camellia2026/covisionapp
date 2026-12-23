package cn.edu.sicnu.scnujw.ui.common

import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.ui.theme.ScnuEffect
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.CouiContourStyle
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiDarkTheme

/**
 * 数据面：白卡 / Card 底、24dp 圆角、可选 header 与 footer；无描边/阴影。
 *
 * [onDoubleClick]（2.1.9 起）与 [onClick] 的关系：
 *  - 只给 [onDoubleClick]：**单击不做事**，双击才触发。用 combinedClickable 的
 *    onClick 传空 lambda 实现，单击没有「等双击超时」的迟滞感（Compose 在
 *    onDoubleClick 存在时会等 300ms 才交付单击，但因为我们单击本来就不做事，用户感觉不到）。
 *  - 两个都给：单击与双击都能触发，单击会延迟约 300ms 才生效。
 *  - 都不给：不可点。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ScnuDataCard(
    modifier: Modifier = Modifier,
    header: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.CardShape)
            .background(cs.surface)
            .then(
                when {
                    onDoubleClick != null -> Modifier
                        .couiButtonFeedback(dark, source, true)
                        .combinedClickable(
                            interactionSource = source,
                            indication = null,
                            role = Role.Button,
                            onDoubleClick = onDoubleClick,
                            // 单击不做事：给空 lambda，避免 combinedClickable 把双击吞掉
                            onClick = { onClick?.invoke() },
                        )
                    onClick != null -> Modifier
                        .couiButtonFeedback(dark, source, true)
                        .clickable(
                            interactionSource = source,
                            indication = null,
                            role = Role.Button,
                            onClick = onClick,
                        )
                    else -> Modifier
                },
            ),
    ) {
        if (header != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.xs,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                content = header,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScnuGeometry.CardInset)
                .padding(bottom = ScnuGeometry.CardInset),
            content = content,
        )
        if (footer != null) {
            ScnuDivider(startIndent = ScnuGeometry.CardInset)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
            ) { footer() }
        }
    }
}

private val InkPanelScheme = darkColorScheme(
    primary = ScnuInk.Panel.Accent,
    onPrimary = ScnuInk.Panel.Deep,
    primaryContainer = ScnuInk.Panel.Base,
    onPrimaryContainer = ScnuInk.Panel.Text,
    background = ScnuInk.Panel.Base,
    onBackground = ScnuInk.Panel.Text,
    surface = ScnuInk.Panel.Base,
    onSurface = ScnuInk.Panel.Text,
    surfaceVariant = ScnuInk.Panel.Base,
    onSurfaceVariant = ScnuInk.Panel.Secondary,
    outline = ScnuInk.Panel.Hairline,
    outlineVariant = ScnuInk.Panel.Hairline,
    error = ScnuInk.Night.Error,
    onError = ScnuInk.Panel.Deep,
    errorContainer = ScnuInk.Night.ErrorSoft,
    onErrorContainer = ScnuInk.Night.Error,
)

/**
 * 墨面板的裁剪形状。轮廓半径必须与它同源：两份数字一旦不同，光晕就会偏出边（§4.3）。
 */
private val InkPanelShape: CouiShape = ScnuGeometry.CardShape as CouiShape

// 校徽压印：132dp 约为卡片高度的一半；右侧留 24dp 与内容右内距对齐，保证完整圆形不被 24dp 圆角裁到；下移 8dp 避开顶栏动作。
private val EmblemSize = 132.dp
private val EmblemInset = 24.dp
private val EmblemOffsetY = 8.dp

/**
 * 始终深色的墨面：GPA / 下一场考试 / 学生证 / 电费 / 淋浴 / 登录页。
 * 每页最多一块；内部提供局部深色主题，COUI 控件也跟着变深。
 *
 * 这是 L2 面板里唯一允许发光的卡片：顶缘一圈轮廓光 + 内晕，靠光而不是阴影立起来。
 *
 * @param emblem 所有绿色墨面卡默认启用校徽压印；右侧有必须完整显示的倒计时/操作时可传 false。
 *   只改变卡面渐变与右侧完整压印，不改内容布局。
 */
@Composable
fun ScnuInkPanel(
    modifier: Modifier = Modifier,
    emblem: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalCouiDarkTheme provides true) {
        MaterialTheme(
            colorScheme = InkPanelScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
        ) {
            val contourEnabled = LocalCouiContourGlowEnabled.current
            // 只挡总开关；API 33 以下由 ScnuEffect 自己返回 null。
            val edge = remember(contourEnabled) {
                ScnuEffect.contour(style = CouiContourStyle.Menu, enabled = contourEnabled)
            }
            val edgePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
            val panelBrush = if (emblem) {
                Brush.linearGradient(colors = listOf(ScnuInk.Panel.Base, ScnuInk.Panel.Deep))
            } else {
                SolidColor(ScnuInk.Panel.Base)
            }
            Box(
                modifier
                    .fillMaxWidth()
                    .clip(InkPanelShape)
                    .background(panelBrush)
                    // 底色之后的第二层：斜向高光退到 0.6，把主角让给轮廓光；两者都在内容之前。
                    .drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ScnuInk.Panel.Glow.copy(alpha = ScnuInk.Panel.Glow.alpha * 0.6f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width, 0f),
                                radius = size.width.coerceAtLeast(1f),
                            ),
                        )
                        val glow = edge
                        if (glow != null && size.width > 0f && size.height > 0f) {
                            // 透明叠加：shader 只输出光，不重铺底色，否则会和 Panel.Base 叠灰。
                            edgePaint.shader = glow.shader(
                                size = size,
                                density = density,
                                radiusPx = InkPanelShape.radius.toPx(),
                                cornerWeight = InkPanelShape.cornerWeight,
                                surfaceColor = Color.Transparent,
                                innerGlowAlpha = ScnuEffect.panelEdgeInnerGlow(),
                                lineAlpha = ScnuEffect.panelEdgeLineAlpha(),
                                effectAlpha = 0.8f,
                            )
                            drawIntoCanvas {
                                it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, edgePaint)
                            }
                        }
                    },
            ) {
                if (emblem) {
                    Image(
                        painter = painterResource(R.drawable.sicnu_emblem_stamp),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(ScnuInk.Panel.Accent),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .offset(x = -EmblemInset, y = EmblemOffsetY)
                            .size(EmblemSize)
                            .alpha(ScnuInk.Panel.EmblemAlpha),
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuSpace.l, vertical = ScnuSpace.l),
                    content = content,
                )
            }
        }
    }
}

/** 数据块：标签 + 数字 + 单位；数字样式由调用方指定。 */
@Composable
fun ScnuStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueStyle: TextStyle = ScnuType.DataValue,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier) {
        Text(label, style = ScnuType.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = valueStyle, color = valueColor, maxLines = 1)
            if (!unit.isNullOrBlank()) {
                Spacer(Modifier.width(ScnuSpace.xxs))
                Text(
                    unit,
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
    }
}

/** 今日课程时间轴的一条。 */
data class ScnuTimelineEntry(
    val id: Any,
    val time: String,
    val endTime: String? = null,
    val title: String,
    val subtitle: String,
    val current: Boolean = false,
)

/**
 * 首页今日时间轴：时间列 + 轨道 + 课程行；当前行 AccentSoft。
 *
 * 2.1.9 起支持「只有双击才响应」：传 [onEntryDoubleClick] 且不传 [onEntryClick] 时，
 * 单击不做事、双击才触发（首页今日课程卡就是这种语义）。教室占用 / 课表日视图仍用单击。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ScnuTimeline(
    entries: List<ScnuTimelineEntry>,
    modifier: Modifier = Modifier,
    onEntryClick: ((ScnuTimelineEntry) -> Unit)? = null,
    onEntryDoubleClick: ((ScnuTimelineEntry) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        entries.forEach { entry ->
            val source = remember(entry.id) { MutableInteractionSource() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(ScnuGeometry.InnerShape)
                    .background(if (entry.current) cs.primaryContainer else Color.Transparent)
                    .then(
                        if (onEntryDoubleClick != null) {
                            Modifier.combinedClickable(
                                interactionSource = source,
                                indication = null,
                                role = Role.Button,
                                onDoubleClick = { onEntryDoubleClick(entry) },
                                onClick = { onEntryClick?.invoke(entry) },
                            )
                        } else if (onEntryClick != null) {
                            Modifier.clickable(
                                interactionSource = source,
                                indication = null,
                                role = Role.Button,
                                onClick = { onEntryClick(entry) },
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(52.dp)) {
                    Text(
                        entry.time,
                        style = ScnuType.DataMicro,
                        color = if (entry.current) cs.primary else cs.onSurface,
                        maxLines = 1,
                    )
                    if (!entry.endTime.isNullOrBlank()) {
                        Text(
                            entry.endTime,
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                TimelineRail(current = entry.current, modifier = Modifier.height(56.dp))
                Spacer(Modifier.width(ScnuSpace.xs))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = ScnuType.RowTitle,
                        color = if (entry.current) cs.primary else cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.subtitle,
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineRail(current: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .width(12.dp)
            .drawBehind {
                val x = size.width / 2f
                drawLine(
                    color = cs.outline,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 2.dp.toPx(),
                )
                drawCircle(
                    color = if (current) cs.primary else cs.onSurfaceVariant,
                    radius = (if (current) 5.dp else 3.dp).toPx(),
                    center = Offset(x, size.height / 2f),
                )
            },
    )
}

/** 课表课程块：8 色实底 + 白字；当前课加 2dp 白环。 */
@Composable
fun ScnuCourseBlock(
    name: String,
    room: String?,
    color: Color,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier
            .clip(ScnuGeometry.CourseShape)
            .background(color)
            .then(
                if (current) {
                    Modifier.border(2.dp, ScnuInk.CourseInk, ScnuGeometry.CourseShape)
                } else {
                    Modifier
                },
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Text(
                name,
                style = ScnuType.Label,
                color = ScnuInk.CourseInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!room.isNullOrBlank()) {
                Text(
                    room,
                    style = ScnuType.Caption,
                    color = ScnuInk.CourseInkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (current) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(ScnuInk.CourseInk),
            )
        }
    }
}
