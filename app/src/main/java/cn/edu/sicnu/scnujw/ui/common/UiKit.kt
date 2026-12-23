package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.theme.CouiTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.BadgeShape
import cn.edu.sicnu.scnujw.ui.theme.NumMicro
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpacing
import cn.edu.sicnu.scnujw.ui.theme.ScnuTokens
import kotlinx.coroutines.delay
import kotlin.math.abs

/* ─────────────────────────── 页头 ─────────────────────────── */

/**
 * 全 App 唯一页头骨架：可选返回箭头 + titleMedium 标题（可带副标题）+ 右侧动作槽，
 * 底部 0.5dp outline 分隔线，底色与页面一致（不再用 primaryContainer 满幅色带）。
 * 顶栏 tab 页不传 onBack；功能子页传 onBack。
 */
@Composable
fun ScnuScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = if (onBack != null) 4.dp else ScnuSpacing.l, end = ScnuSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = cs.onSurface,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ScnuSpacing.s),
                content = actions,
            )
        }
        HorizontalDivider(
            color = cs.outline.copy(alpha = ScnuTokens.OutlineAlpha),
            thickness = ScnuTokens.Hairline,
        )
    }
}

/* ─────────────────────────── 加载 / 空 / 错误 ─────────────────────────── */

/**
 * 页面内刷新提示条（已有数据时的刷新态）。
 * 设计规范：加载态说明「正在做什么 + 大概多久」，且不能遮挡页面内容。
 */
@Composable
fun ScnuRefreshBar(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
            color = cs.primary,
        )
        Spacer(Modifier.width(ScnuSpacing.s))
        Text(text, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
    }
}

enum class ScnuNoticeTone { Info, Warning, Error }

/**
 * 行内提示：异常降级到上次缓存 / 部分学期加载失败时使用。
 * 淡入 + 展开，消失时淡出 + 收起；与刷新条同一套字号和行高，避免页面跳动。
 */
@Composable
fun ScnuInlineNotice(
    text: String?,
    modifier: Modifier = Modifier,
    tone: ScnuNoticeTone = ScnuNoticeTone.Warning,
) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = !text.isNullOrBlank(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        val (bg, fg) = when (tone) {
            ScnuNoticeTone.Error -> cs.errorContainer to cs.onErrorContainer
            ScnuNoticeTone.Warning ->
                cs.primary.copy(alpha = ScnuTokens.AccentIndicatorAlpha) to cs.onSurface
            ScnuNoticeTone.Info -> cs.surfaceVariant to cs.onSurfaceVariant
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScnuSpacing.l, vertical = ScnuSpacing.xs)
                .clip(MaterialTheme.shapes.small)
                .background(bg)
                .padding(horizontal = ScnuSpacing.m, vertical = ScnuSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Info,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(ScnuSpacing.s))
            Text(
                text ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
        }
    }
}

/**
 * 统一状态面板（加载 / 空 / 错误）。
 * 文案模板固定三段：title = 发生了什么；body = 为什么；hint = 下一步。
 * 错误标题取 error 色；主按钮是「金描边 + onSurface 字」（浅色墨绿 / 深色骨白）。
 */
@Composable
fun ScnuStatePanel(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    hint: String? = null,
    loading: Boolean = false,
    isError: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth().padding(horizontal = ScnuSpacing.xxl, vertical = ScnuSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = cs.primary,
                )
                Spacer(Modifier.height(ScnuSpacing.m))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isError) cs.error else cs.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!body.isNullOrBlank()) {
                Spacer(Modifier.height(ScnuSpacing.s))
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.height(ScnuSpacing.xs))
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant.copy(alpha = ScnuTokens.MutedAlpha),
                    textAlign = TextAlign.Center,
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(ScnuSpacing.l))
                PanelButton(actionLabel, isPrimary = true, onClick = onAction)
            }
            if (secondaryLabel != null && onSecondaryAction != null) {
                Spacer(Modifier.height(ScnuSpacing.s))
                PanelButton(secondaryLabel, isPrimary = false, onClick = onSecondaryAction)
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, isPrimary: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            ScnuTokens.CardBorder,
            if (isPrimary) cs.primary else cs.outline.copy(alpha = ScnuTokens.OutlineAlpha),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (isPrimary) cs.onSurface else cs.onSurfaceVariant,
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * 附注两行：主句 + 小字号附注。
 * 一句话超 14 字且「原因 + 动作」挤在一起时拆成两行（COPY_TRIM_PLAN §D 附注结构）：
 * 主句保持短、可整行读完；原因说明降级为附注，maxLines=2 + ellipsis 优雅截断，
 * 不再让 40 字长句把窄条横幅顶爆。
 */
@Composable
fun LabeledNote(
    main: String,
    note: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Text(
            main,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurface,
        )
        if (note.isNotBlank()) {
            Spacer(Modifier.height(ScnuSpacing.xs))
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ─────────────────────────── 角标 / 元信息 / 徽章 ─────────────────────────── */

/**
 * 数据来源角标：BadgeShape + 1dp outline，全 App 只保留这一种外观。
 * 传入 [onClick] 时角标本身就是手动刷新入口（右侧 12dp 刷新符号提示可点），
 * 不再另设右上角刷新按钮。
 *
 * 深色品牌面上（GPA 卡）通过 [containerColor]/[contentColor]/[borderColor]/[iconTint]
 * 换成骨白/品牌深色，外观与可点语义保持一致；[enabled] 只禁用点击，不改变尺寸，
 * 避免刷新中角标从 48dp 塌成一行文字、把页头顶得上下跳。
 */
@Composable
fun ScnuSourceBadge(
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = ScnuTokens.OutlineAlpha),
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    if (text.isBlank()) return
    if (onClick == null) {
        Box(modifier) {
            SourceBadgeContent(text, false, containerColor, contentColor, borderColor, iconTint)
        }
    } else {
        // 视觉仍保持小角标；点击区做满 48dp，避免小目标点不中
        Box(
            modifier
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(vertical = ScnuSpacing.s),
            contentAlignment = Alignment.Center,
        ) { SourceBadgeContent(text, true, containerColor, contentColor, borderColor, iconTint) }
    }
}

@Composable
private fun SourceBadgeContent(
    text: String,
    showRefresh: Boolean,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    iconTint: Color,
) {
    Surface(
        color = containerColor,
        shape = BadgeShape,
        border = BorderStroke(ScnuTokens.CardBorder, borderColor),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                // 角标恒为单行：数据源文案（含日期）在窄动作槽里也不能换行把页头顶高
                maxLines = 1,
            )
            if (showRefresh) {
                Spacer(Modifier.width(ScnuSpacing.xs))
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "更新数据",
                    tint = iconTint,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/** 角标刷新的本地状态：只有「用户主动点角标」的那次刷新成功，才闪一次「已更新」。 */
class SourceRefreshState {
    var requested by mutableStateOf(false)
    var wasRefreshing by mutableStateOf(false)
    var justUpdated by mutableStateOf(false)
}

@Composable
fun rememberSourceRefreshState(): SourceRefreshState = remember { SourceRefreshState() }

/**
 * 角标文案：刷新中「更新中…」→ 成功后短暂「已更新」→ 回到页面给的 source。
 *
 * [success] 必须是 ViewModel 对这次联网结果的明确判定（网络成功 true、失败 false）；
 * 不要用 source 文本反推——上一次成功留下的「实时」会让失败误判成「已更新」。
 * 自动加载（进入页面/跨天刷新）不会闪「已更新」：只有 [state] 里记录了用户点按才闪。
 * 「已更新」只是本次运行的瞬时反馈，不落盘：下次进入仍按各页默认缓存策略显示。
 */
@Composable
fun sourceLabel(
    source: String,
    refreshing: Boolean,
    success: Boolean,
    state: SourceRefreshState,
): String {
    LaunchedEffect(refreshing, success) {
        if (state.requested && state.wasRefreshing && !refreshing) {
            if (success) {
                state.justUpdated = true
                // 被下一次刷新/切换取消时也要复位，否则「已更新」会永久卡在角标上
                try {
                    delay(1_800)
                } finally {
                    state.justUpdated = false
                }
            }
            state.requested = false
        }
        state.wasRefreshing = refreshing
    }
    return when {
        refreshing -> "更新中…"
        state.justUpdated -> "已更新"
        else -> source
    }
}

/** 可点角标 + 刷新中/已更新文案：点它 = 强制刷新当前页 */
@Composable
fun ScnuRefreshableSourceBadge(
    source: String,
    refreshing: Boolean,
    success: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = ScnuTokens.OutlineAlpha),
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    // 首屏还没有任何来源（整页加载面板在展示）时不渲染角标，避免两处重复「更新中…」
    if (source.isBlank()) return
    val state = rememberSourceRefreshState()
    // 双击保护：VM 的 refreshing 要到协程里才置位，中间一两帧仍可点；本地先锁 2 秒
    var pending by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) { if (!refreshing) pending = false }
    LaunchedEffect(pending) {
        if (pending) {
            delay(2_000)
            pending = false
        }
    }
    ScnuSourceBadge(
        text = sourceLabel(source, refreshing, success, state),
        modifier = modifier,
        onClick = {
            if (!pending) {
                pending = true
                state.requested = true
                state.justUpdated = false
                onRefresh()
            }
        },
        // 刷新中仍保留同一个 48dp 盒子与刷新图形，只禁用点击
        enabled = !refreshing && !pending,
        containerColor = containerColor,
        contentColor = contentColor,
        borderColor = borderColor,
        iconTint = iconTint,
    )
}

enum class ScnuBadgeTone { Accent, Error, Muted, Neutral }

/** 状态徽章：accent = 金 20% 底 + 金字；error = errorContainer；muted/neutral = 描边 */
@Composable
fun ScnuStatusBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: ScnuBadgeTone = ScnuBadgeTone.Neutral,
) {
    val cs = MaterialTheme.colorScheme
    val background = when (tone) {
        ScnuBadgeTone.Accent -> cs.primary.copy(alpha = ScnuTokens.AccentBadgeAlpha)
        ScnuBadgeTone.Error -> cs.errorContainer
        ScnuBadgeTone.Muted -> Color.Transparent
        ScnuBadgeTone.Neutral -> cs.surface
    }
    val content = when (tone) {
        ScnuBadgeTone.Accent -> cs.primary
        ScnuBadgeTone.Error -> cs.error
        ScnuBadgeTone.Muted, ScnuBadgeTone.Neutral -> cs.onSurfaceVariant
    }
    val border = when (tone) {
        ScnuBadgeTone.Accent -> cs.primary.copy(alpha = ScnuTokens.SelectedBorderAlpha)
        ScnuBadgeTone.Error -> cs.error.copy(alpha = ScnuTokens.SelectedBorderAlpha)
        ScnuBadgeTone.Muted, ScnuBadgeTone.Neutral ->
            cs.outline.copy(alpha = ScnuTokens.OutlineAlpha)
    }
    Surface(
        modifier = modifier,
        color = background,
        shape = BadgeShape,
        border = BorderStroke(ScnuTokens.CardBorder, border),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 元信息一行：段与段之间用 1dp 竖线（不用中点连接符「A · B」——那是模板腔）。
 * style 默认 labelSmall；考试页可传 labelMedium。
 */
@Composable
fun ScnuMetaLine(
    parts: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    val visible = parts.filter { it.isNotBlank() }
    if (visible.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        visible.forEachIndexed { index, text ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(horizontal = 7.dp)
                        .width(1.dp)
                        .height(9.dp)
                        .background(cs.outline.copy(alpha = ScnuTokens.OutlineStrongAlpha)),
                )
            }
            Text(
                text,
                style = style,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** 筛选 chip：选中 = 金 16% 底 + 金字 + 金描边，与底栏/分段控件同一套语言 */
@Composable
fun ScnuFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    ScnuFilterChip(selected = selected, onClick = onClick, modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * 同一套外观的 label 插槽版本：字符串版委托到这里，
 * 保证自定义 label 不会悄悄换一套颜色 / 描边 / 容器样式。
 */
@Composable
fun ScnuFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        // COUI 胶囊几何：不再用 8dp 圆角 + 1dp 描边，选中态用强调色实底。
        shape = CouiCapsuleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = cs.onSurfaceVariant,
            selectedContainerColor = cs.primary,
            selectedLabelColor = cs.onPrimary,
        ),
        border = null,
    )
}

/* ─────────────────────────── 连续节次轨道 ─────────────────────────── */

/** 轨道上的一格：key 是请求参数里的 value，label 是格内文字，group 是上午 / 中午 / 下午 / 晚上等分组键。 */
data class ScnuUnitTick(val key: String, val label: String, val group: String)

/**
 * 把列表切成「相邻且 group 相同」的连续段；渲染与命中测试共用这一份分组，
 * 避免格宽计算和实际画出来的格子对不上。
 */
internal fun <T> groupTicks(ticks: List<T>, group: (T) -> String): List<List<T>> {
    val groups = mutableListOf<MutableList<T>>()
    var lastKey: String? = null
    for (tick in ticks) {
        val key = group(tick)
        if (groups.isEmpty() || key != lastKey) {
            groups.add(mutableListOf(tick))
            lastKey = key
        } else {
            groups.last().add(tick)
        }
    }
    return groups
}

/**
 * 连续节次轴：一条 48dp 高的轨道，组内等宽、组间留 4dp 空隙
 * （空隙本身就是上午 / 中午 / 下午 / 晚上的分组编码，不另画线）。
 *
 * 与 [ScnuFilterChip] 的分工：chip 是离散多选；节次 1..15 是连续序轴，
 * 用轨道才能一眼看出区间，也才能在一个控件里同时做点选与滑动多选。
 *
 * 手势：点按切换单格；横向超过 touchSlop 后接管为拖选（锚点状态取反，整段涂抹，可回退）；
 * 纵向超过 touchSlop 则立即返回且不消费，把滚动留给外层弹层。
 */
@Composable
fun ScnuUnitTrack(
    ticks: List<ScnuUnitTick>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ticks.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var widthPx by remember { mutableFloatStateOf(0f) }
    // key 只用 ticks（调用方按 units 记忆），选中集合与回调靠 rememberUpdatedState 读取：
    // 每点一下都换 key 会重启手势协程，拖到一半就被打断。
    val ticksState by rememberUpdatedState(ticks)
    val selectedState by rememberUpdatedState(selected)
    val emit by rememberUpdatedState(onChange)
    val groups = groupTicks(ticks) { it.group }
    val shape = MaterialTheme.shapes.small

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(cs.surface)
            .border(ScnuTokens.CardBorder, cs.outline.copy(alpha = ScnuTokens.OutlineAlpha), shape)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics { contentDescription = "节次，共 ${ticks.size} 节" }
            .pointerInput(ticks) {
                val gapPx = ScnuSpacing.xs.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (ticksState.isEmpty() || widthPx <= 0f) return@awaitEachGesture
                    val anchor = indexAt(down.position.x, widthPx, ticksState, gapPx)
                    val before = selectedState
                    val paint = ticksState[anchor].key !in before
                    var last = anchor
                    var mode = 0 // 0=未定 1=滚动 2=拖选
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            ?: return@awaitEachGesture
                        if (!change.pressed) break
                        val delta = change.position - down.position
                        if (mode == 0) {
                            if (abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) {
                                mode = 2
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                emit(applyRange(before, ticksState, anchor, anchor, paint))
                            } else if (abs(delta.y) > viewConfiguration.touchSlop) {
                                return@awaitEachGesture
                            }
                        } else if (mode == 2) {
                            change.consume()
                            val index = indexAt(change.position.x, widthPx, ticksState, gapPx)
                            if (index != last) {
                                last = index
                                emit(applyRange(before, ticksState, anchor, index, paint))
                            }
                        }
                    }
                    if (mode == 0) emit(toggleOne(before, ticksState, anchor))
                }
            },
    ) {
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            groups.forEachIndexed { groupIndex, group ->
                if (groupIndex > 0) Spacer(Modifier.width(ScnuSpacing.xs))
                Row(
                    Modifier
                        .weight(group.size.toFloat())
                        .fillMaxHeight()
                        .drawWithContent {
                            drawContent()
                            // 分隔线画在格子上层、且不占布局宽度：命中测试才能继续用「等宽格」公式
                            if (group.size > 1) {
                                val step = size.width / group.size
                                val half = 16.dp.toPx()
                                val centerY = size.height / 2f
                                for (i in 1 until group.size) {
                                    val x = step * i
                                    drawLine(
                                        color = cs.outline,
                                        start = Offset(x, centerY - half),
                                        end = Offset(x, centerY + half),
                                        strokeWidth = ScnuTokens.Hairline.toPx(),
                                    )
                                }
                            }
                        },
                ) {
                    group.forEach { tick ->
                        UnitTickCell(
                            tick = tick,
                            selected = tick.key in selected,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onToggle = { emit(toggleKey(selectedState, tick.key)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnitTickCell(
    tick: ScnuUnitTick,
    selected: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .then(
                if (selected) Modifier.background(cs.primary.copy(alpha = ScnuTokens.AccentIndicatorAlpha))
                else Modifier,
            )
            .semantics {
                role = Role.Checkbox
                this.selected = selected
                onClick(label = if (selected) "取消第${tick.label}节" else "选择第${tick.label}节") {
                    onToggle()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tick.label,
            style = NumMicro,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) cs.onSurface else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 点按：翻转单格，其它已选项保持。 */
private fun toggleOne(before: Set<String>, ticks: List<ScnuUnitTick>, index: Int): Set<String> =
    toggleKey(before, ticks[index].key)

private fun toggleKey(before: Set<String>, key: String): Set<String> =
    if (key in before) before - key else before + key

/** 拖选：区间 [anchor..index] 全部写成 paint，区间外保持 [before]（可回退，不吃掉既有选择）。 */
private fun applyRange(
    before: Set<String>,
    ticks: List<ScnuUnitTick>,
    anchor: Int,
    index: Int,
    paint: Boolean,
): Set<String> {
    val lo = minOf(anchor, index)
    val hi = maxOf(anchor, index)
    val keys = ticks.subList(lo, hi + 1).map { it.key }.toSet()
    return if (paint) before + keys else before - keys
}

/**
 * 把触点 x 映射到节次下标：分组空隙由 [groupTicks] 现算，
 * 与绘制共用同一份分组；越界钳到首 / 末格，落在空隙里取相邻格。
 */
private fun indexAt(
    x: Float,
    width: Float,
    ticks: List<ScnuUnitTick>,
    gapPx: Float,
): Int {
    if (ticks.isEmpty() || width <= 0f) return 0
    val groups = groupTicks(ticks) { it.group }
    val cell = ((width - gapPx * (groups.size - 1)) / ticks.size).coerceAtLeast(0.01f)
    var left = 0f
    var base = 0
    for (group in groups) {
        for (i in group.indices) {
            if (x < left + cell) return (base + i).coerceIn(0, ticks.lastIndex)
            left += cell
        }
        base += group.size
        left += gapPx
    }
    return ticks.lastIndex
}

/**
 * 页内「下拉 / 选择」入口：`类别：值` + 18dp 箭头，TextButton 容器（48dp 触控区）。
 *
 * 两种用法：
 *  - 页头动作槽传 `label = null`（那里只写值，类别由页面标题交代）；
 *  - 页内筛选**必须**带类别名 —— 「全部」这类值单独出现时没有主语。
 * 班级列表的学院、教室占用的教学楼 / 教室、班级课表的学期都走这一个组件，
 * 不再各自拼 TextButton / OutlinedButton / 字号。
 */
@Composable
fun ScnuPickerButton(
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = ScnuSpacing.s),
    ) {
        Text(
            text = if (label.isNullOrBlank()) value else "$label：$value",
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            Icons.Filled.ArrowDropDown,
            contentDescription = contentDescription,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 页内小节标题：标题 `titleSmall` + 右侧可选计数（`labelSmall` / 次要色）或动作槽。
 * 班级分组（「2024级 · 12 个班」）、未排课（「未排课 · 3 门」）共用；
 * 小节不用卡片包裹，靠它自己的上间距与列表卡区分层级。
 */
@Composable
fun ScnuSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = cs.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!count.isNullOrBlank()) {
            Spacer(Modifier.width(ScnuSpacing.s))
            Text(
                count,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

/* ─────────────────────────── 分组容器 ─────────────────────────── */

/**
 * 分组卡统一外观：surface + 1dp outline@0.6 + shapes.large（§3.4 分组容器）。
 * 「我的」各小节、打印证明清单共用同一壳：同一视觉语言只在这里维护一份。
 */
@Composable
fun ScnuGroupCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    // 凝光卡片：24dp 平滑圆角 + 半透明 card 槽位色 + 顶部轮廓高光，不再用 1dp 实描边。
    val dark = CouiTheme.isDark
    val card = CouiPageDefaults.themeColors().card.copy(alpha = if (dark) 0.90f else 0.94f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = card,
        shape = CouiPageDefaults.shape,
        shadowElevation = 6.dp,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.16f else 0.08f),
                    Color.Transparent,
                ),
            ),
        ),
    ) {
        Column { content() }
    }
}

/**
 * 卡内分层线：0.5dp outline@0.6。
 * [startIndent] 用来与上方内容对齐：有图标列（24dp + 12dp 间距 + 16dp 内距）传 52dp，纯文本行传内距本身。
 */
@Composable
fun ScnuCardDivider(startIndent: Dp = 0.dp) {
    HorizontalDivider(
        modifier = if (startIndent > 0.dp) Modifier.padding(start = startIndent) else Modifier,
        thickness = ScnuTokens.Hairline,
        color = MaterialTheme.colorScheme.outline.copy(alpha = ScnuTokens.OutlineAlpha),
    )
}

/* ─────────────────────────── 数字格式 ─────────────────────────── */

/** 学分统一写法：39.5 → "39.5"，41.0 → "41"，缺省 "—"；全 App 只此一份 */
fun fmtCredit(v: Double?): String = v?.let {
    if (it % 1.0 == 0.0) "%.0f".format(it) else "%.1f".format(it)
} ?: "—"
