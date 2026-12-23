package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.theme.CouiTheme
import androidx.compose.ui.zIndex
import cn.edu.sicnu.scnujw.ui.theme.NumLarge
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpacing
import cn.edu.sicnu.scnujw.ui.theme.ScnuTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 首页 / 信息流 / 摘要类页面的共享壳（UI_DESIGN §2.7、PAGE_LAYOUTS §2.7）。
 *
 * 这里是 2026-11 重设计中「新增共享组件」的可编译最小实现：
 * 只统一页头、卡片壳、间距与状态徽章外观，不承载业务状态；页面各自持有 `CardState`。
 * 圆角只取 `MaterialTheme.shapes`（6/8/12/16），间距只取 [ScnuSpacing]，颜色只取
 * `MaterialTheme.colorScheme` 与令牌 alpha——组件内不出现硬编码颜色。
 */

/**
 * 页头 + 可滚动内容 + 可选底部主操作。
 *
 * - tab 页不传 [onBack]；功能子页传 `nav::navigateUp`（与 [ScnuScreenHeader] 同一约定）。
 * - [scrollable] 默认 true：信息流 / 摘要页整页纵向滚动；需要固定筛选栏或网格的页面
 *   传 false 并在 `content` 里自己放滚动容器。
 * - [bottomAction] 固定在安全区上方，和内容之间用 0.5dp 分层线隔开（不画阴影）。
 */
@Composable
fun ScnuPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomAction: (@Composable () -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize()) {
        ScnuScreenHeader(
            title = title,
            subtitle = subtitle,
            onBack = onBack,
            actions = actions,
        )
        val body = if (scrollable) {
            Modifier.verticalScroll(rememberScrollState())
        } else {
            Modifier
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(body)
                .padding(horizontal = ScnuSpacing.l, vertical = ScnuSpacing.m),
            verticalArrangement = Arrangement.spacedBy(ScnuSpacing.m),
            content = content,
        )
        if (bottomAction != null) {
            HorizontalDivider(
                color = cs.outline.copy(alpha = ScnuTokens.OutlineAlpha),
                thickness = ScnuTokens.Hairline,
            )
            Box(Modifier.fillMaxWidth().padding(ScnuSpacing.l)) { bottomAction() }
        }
    }
}

/**
 * 摘要卡：标题行（图标 / 标题 / 徽标 / 动作）+ 内容 + 可选底部动作。
 *
 * 大卡 / 汇总卡外观：`surface` + 1dp outline（**满不透明**）+ `shapes.large`
 * （UI_DESIGN §3.4：0.6 alpha 只给列表卡与分组容器，大卡用满色描边）。
 */
@Composable
fun ScnuSummaryCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    badge: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = CouiPageDefaults.themeColors().card.copy(alpha = if (dark) 0.90f else 0.94f),
        shape = CouiPageDefaults.shape,
        shadowElevation = 8.dp,
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    cs.onSurface.copy(alpha = if (dark) 0.16f else 0.08f),
                    Color.Transparent,
                ),
            ),
        ),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    // 标题行最小高度（组件几何常量，与页头 52dp 同档）
                    .heightIn(min = 52.dp)
                    .padding(start = ScnuSpacing.l, end = ScnuSpacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(ScnuSpacing.s))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpacing.s),
                ) {
                    badge?.invoke()
                    action?.invoke()
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpacing.l)
                    .padding(bottom = ScnuSpacing.m),
                content = content,
            )
            if (footer != null) {
                ScnuCardDivider()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuSpacing.l, vertical = ScnuSpacing.s),
                ) { footer() }
            }
        }
    }
}

/**
 * 单指标 Hero：一个大数字 + 标签 + 可选次要指标。每页最多一个（UI_DESIGN §2.7）。
 *
 * 数字走 [NumLarge]（Metric 42）；Hero 56 只留给 GPA，这里不取，避免同屏两个主角。
 * 外观同大卡：`surface` + 1dp 满色 outline + `shapes.large`（§3.4）。
 */
@Composable
fun ScnuStatHero(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    secondary: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = cs.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(ScnuTokens.CardBorder, cs.outline),
    ) {
        Column(Modifier.fillMaxWidth().padding(ScnuSpacing.l)) {
            Text(
                value,
                style = NumLarge,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ScnuSpacing.xs))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondary.isNullOrBlank()) {
                Spacer(Modifier.height(ScnuSpacing.xs))
                Text(
                    secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 快捷卡：真实状态徽标 + 主 / 次操作，卡片本身可点进详情。
 * 状态只从调用方传入（`Live` / `Cached` / `Error` 的结论由页面决定），组件不造数据。
 */
@Composable
fun ScnuQuickCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    stateLabel: String? = null,
    stateTone: ScnuBadgeTone = ScnuBadgeTone.Neutral,
    onClick: (() -> Unit)? = null,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val clickModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Surface(
        modifier = modifier.fillMaxWidth().then(clickModifier),
        color = cs.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(ScnuTokens.CardBorder, cs.outline),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    // 标题行最小高度（组件几何常量，与页头 52dp 同档）
                    .heightIn(min = 52.dp)
                    .padding(start = ScnuSpacing.l, end = ScnuSpacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(ScnuSpacing.s))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!stateLabel.isNullOrBlank()) {
                    ScnuStatusBadge(stateLabel, tone = stateTone)
                }
            }
            if (content != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuSpacing.l),
                    content = content,
                )
            }
            if ((primaryLabel != null && onPrimary != null) ||
                (secondaryLabel != null && onSecondary != null)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ScnuSpacing.l, vertical = ScnuSpacing.m),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (primaryLabel != null && onPrimary != null) {
                        OutlinedButton(
                            onClick = onPrimary,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(ScnuTokens.CardBorder, cs.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = cs.onSurface,
                            ),
                        ) {
                            Text(primaryLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (secondaryLabel != null && onSecondary != null) {
                        TextButton(
                            onClick = onSecondary,
                            shape = MaterialTheme.shapes.small,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = cs.onSurfaceVariant,
                            ),
                        ) {
                            Text(secondaryLabel, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            } else {
                // 无操作行的卡片补底部内距，内容不贴边
                Spacer(Modifier.height(ScnuSpacing.m))
            }
        }
    }
}

/** 内联预览的一行：主行（对象/状态）+ 可选尾注。 */
data class ScnuPreviewRow(val title: String, val meta: String? = null)

/** 预览最多 3 行：超出部分由「查看全部」承接，不在首页堆长列表。 */
private const val MaxPreviewRows = 3

/**
 * 内联预览：最多 3 行 + 「查看全部」文字入口。整体嵌在摘要卡内容区，不再是 56dp 导航行。
 */
@Composable
fun ScnuInlinePreview(
    rows: List<ScnuPreviewRow>,
    modifier: Modifier = Modifier,
    onViewAll: (() -> Unit)? = null,
    viewAllLabel: String = "查看全部",
    emptyText: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        if (rows.isEmpty()) {
            if (!emptyText.isNullOrBlank()) {
                Text(
                    emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            rows.take(MaxPreviewRows).forEach { row ->
                // 预览行高（组件几何常量）：内联内容行，不是 56dp 导航行
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        row.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!row.meta.isNullOrBlank()) {
                        Spacer(Modifier.width(ScnuSpacing.s))
                        Text(
                            row.meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (onViewAll != null) {
            TextButton(
                onClick = onViewAll,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(
                    viewAllLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                )
            }
        }
    }
}

/* ─────────────────────────── 编辑列表（拖拽 + 显隐） ─────────────────────────── */

/** 编辑行默认高度（PAGE_LAYOUTS §3.3：全部功能行 56dp）；也是拖拽步长测量前的兜底值。 */
val ScnuEditRowHeight = 56.dp

/** 拖拽把手尺寸（组件几何常量）：40dp 触控面 + 20dp 图标，不撑高 56dp 行。 */
private val ScnuEditHandleSize = 40.dp
private val ScnuEditHandleIcon = 20.dp

/** 拖拽期间的抬升（UI_DESIGN §2.5 唯一阴影例外）：仅拖拽中允许 8dp 阴影 + 0.96 缩放。 */
private val ScnuEditDragShadow = 8.dp
private const val ScnuEditDragScale = 0.96f

/** 编辑列表一行的只读状态，交给内容槽位决定图标 / 文字样式。 */
class ScnuEditItemState internal constructor(
    val id: String,
    val index: Int,
    val hidden: Boolean,
    val dragging: Boolean,
)

/**
 * 可拖拽排序 + 可隐藏的编辑列表（PAGE_LAYOUTS §2.7、§3.2–§3.3）。
 *
 * 这是「全部功能」与「首页快捷卡」两处编辑态的唯一实现：
 *  - 拖拽：长按主内容区或拖拽把手后跟随手指，越过相邻项半高即换位；[liveReorder] 时逐帧换位
 *    （「全部功能」行），否则松手一次性落到目标位（首页快捷卡，卡片高度不一，拖动中不挤压其他卡）；
 *    [dragAnywhere] 时手势挂到整项外层，卡片本体任意位置长按即可拖动；
 *  - 隐藏：行尾眼睛按钮调 [onToggleHidden]；隐藏项仍留在列表里并标「已隐藏」，
 *    调用方用 [isHidden] 决定样式，[hideEnabled] 兜住「至少保留 1 项可见」之类的约束；
 *  - 无障碍：拖拽把手上挂「上移 / 下移」自定义动作；[showMoveButtons] 时同一动作再给两个可见按钮。
 *
 * 几何与现有列表一致：56dp 行（[headerMinHeight]）、24dp 图标列、分隔线缩进由调用方传
 * [divider]（`startIndent = 52.dp`）；首页卡片传自己的行高与间距。
 *
 * 外观约束：只用 `MaterialTheme.colorScheme` 与既有圆角；唯一阴影是拖拽中的 8dp + 0.96
 * （UI_DESIGN §2.5），静止项阴影归零。拖动层的实底只在拖拽期间出现，静止时保持原列表底色。
 *
 * [onMove] 收到的是重排后的完整列表（而不是 from/to）：调用方直接替换自己的顺序状态即可，
 * 拖拽与无障碍动作共用这一条路径。持久化仍由调用方在 [onDragEnd] / 页面保存时完成。
 *
 * 浏览态 / 编辑态切换（首页快捷卡）：两种状态复用同一个实例，只切换可见参数即可——浏览态
 * [showHandle] = false、[headerMinHeight] = 0.dp、[leading] 留空、[itemVisible] 过滤隐藏项；
 * 长按卡片本体时 [onDragStart] 通知页面进入编辑态，拖拽期间手势不被重建（pointerInput 的
 * key 不含随编辑态变化的几何参数，步长从 [rememberUpdatedState] 读最新值）。
 *
 * @param items 稳定 id 列表（route / 卡片 id）；顺序即展示顺序，隐藏项也在其中。
 * @param onMove 重排后的完整顺序；拖拽中间态与无障碍动作都走这里。
 * @param itemSpacing 项间距；同时参与拖拽步长换算。
 * @param headerPadding 行内边距（首页卡片与列表卡的内距约定不同）。
 * @param headerMinHeight 行 / 卡片标题行最小高度；也是测量前的拖拽步长兜底。
 * @param itemShape 拖拽阴影 / 裁剪用的圆角，由调用方与所在容器对齐。
 * @param handleLeading 拖拽把手放行首（首页卡片）还是行尾（列表行）。
 * @param showHandle 是否显示拖拽把手；false 时整行只剩主内容与按钮（浏览态）。
 * @param showMoveButtons 是否在把手之外再显示「上移 / 下移」按钮。
 * @param dragAnywhere 手势挂整项外层（卡片本体任意位置长按拖动），内部标签行 / 把手不再重复挂。
 * @param isHidden 是否隐藏；隐藏项仍渲染并标「已隐藏」。
 * @param hideEnabled 可见项能否被隐藏（默认都允许）；已隐藏项始终可恢复。
 * @param onToggleHidden 眼睛按钮回调；为 null 时不出按钮（只排序的列表）。
 * @param itemVisible 该项是否参与本轮渲染（同一实例切换浏览 / 编辑态时过滤隐藏项）；
 *   false 的项不占布局高度，但仍保留在 [items] 里参与重排。
 * @param itemLabel 读屏用的短名称（如「淋浴卡」「图书馆」）。
 * @param liveReorder true = 逐帧换位；false = 松手一次落位。
 * @param onDragStart 拖拽真正开始（长按成立）时回调；首页在这里把页面切进编辑态。
 * @param onDragEnd 拖拽结束 / 取消时回调（调用方在这里落盘，§1.4 拖拽中间态不写）。
 * @param divider 项之间的分隔线槽位；null 不画（首页卡片）。
 * @param leading 标题行主内容（列表行 = 图标 + 名称；首页卡片 = 卡片标题），占满剩余宽度。
 * @param body 标题行下方的主体（首页卡片）；null 时只渲染标题行。
 */
@Composable
fun ScnuEditList(
    items: List<String>,
    onMove: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    itemSpacing: Dp = 0.dp,
    headerPadding: PaddingValues = PaddingValues(start = ScnuSpacing.l, end = ScnuSpacing.xs),
    headerMinHeight: Dp = ScnuEditRowHeight,
    itemShape: Shape = MaterialTheme.shapes.medium,
    handleLeading: Boolean = false,
    showHandle: Boolean = true,
    showMoveButtons: Boolean = false,
    dragAnywhere: Boolean = false,
    isHidden: (String) -> Boolean = { false },
    hideEnabled: (String) -> Boolean = { true },
    onToggleHidden: ((String) -> Unit)? = null,
    itemVisible: (String) -> Boolean = { true },
    itemLabel: (String) -> String = { it },
    liveReorder: Boolean = false,
    onDragStart: (() -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    divider: (@Composable () -> Unit)? = null,
    leading: @Composable (ScnuEditItemState) -> Unit,
    body: (@Composable (ScnuEditItemState) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gapPx = with(density) { itemSpacing.toPx() }
    val fallbackStepPx = with(density) { headerMinHeight.toPx() }

    val heights = remember { mutableStateMapOf<String, Int>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    // 拖拽期间的位次镜像：items 参数要等下一次重组才更新，逐帧判定不能读旧参数。
    var dragOrder by remember { mutableStateOf<List<String>>(emptyList()) }

    // 手势协程只启动一次：列表与回调都通过 rememberUpdatedState 取最新值。
    val latestItems by rememberUpdatedState(items)
    val latestMove by rememberUpdatedState(onMove)
    val latestDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    // 步长兜底与间距也取最新值：浏览 / 编辑态切换会改 headerMinHeight（0dp ↔ 48dp），
    // 若把它们放进 pointerInput 的 key，长按后切换编辑态会把正在进行的拖拽取消掉。
    val latestGapPx by rememberUpdatedState(gapPx)
    val latestFallbackStepPx by rememberUpdatedState(fallbackStepPx)

    /** 第 [index] 项的拖拽步长：实测高度 + 项间距；未测量时用行高兜底。 */
    fun stepPx(order: List<String>, index: Int): Float {
        val measured = order.getOrNull(index)?.let { heights[it] }?.toFloat() ?: 0f
        return (if (measured > 0f) measured else latestFallbackStepPx) + latestGapPx
    }

    /** 结束拖拽：非 live 模式在这里一次算目标位并落位，然后清状态、通知调用方落盘。 */
    fun finishDrag() {
        val id = draggingId
        if (id != null && !liveReorder) {
            val order = dragOrder
            val from = order.indexOf(id)
            if (from >= 0) {
                var target = from
                var remaining = dragOffsetPx
                while (remaining > 0f && target < order.lastIndex) {
                    val step = stepPx(order, target)
                    if (remaining < step / 2f) break
                    remaining -= step
                    target++
                }
                while (remaining < 0f && target > 0) {
                    val step = stepPx(order, target)
                    if (-remaining < step / 2f) break
                    remaining += step
                    target--
                }
                if (target != from) latestMove(order.move(from, target))
            }
        }
        draggingId = null
        dragOffsetPx = 0f
        dragOrder = emptyList()
        latestDragEnd?.invoke()
    }

    // key 只取 id 与 liveReorder：编辑态切换只改几何参数，不能重启进行中的手势协程。
    fun dragModifier(id: String): Modifier =
        Modifier.pointerInput(id, liveReorder) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragOrder = latestItems
                    draggingId = id
                    dragOffsetPx = 0f
                    // 浏览态长按：先让页面切进编辑态，再继续这次拖拽（列表项不重建）。
                    latestOnDragStart?.invoke()
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    if (draggingId == id) {
                        dragOffsetPx += dragAmount.y
                        if (liveReorder) {
                            var from = dragOrder.indexOf(id)
                            if (from >= 0) {
                                var moved = false
                                while (from < dragOrder.lastIndex) {
                                    val step = stepPx(dragOrder, from + 1)
                                    if (dragOffsetPx <= step / 2f) break
                                    dragOrder = dragOrder.move(from, from + 1)
                                    dragOffsetPx -= step
                                    from++
                                    moved = true
                                }
                                while (from > 0) {
                                    val step = stepPx(dragOrder, from - 1)
                                    if (dragOffsetPx >= -step / 2f) break
                                    dragOrder = dragOrder.move(from, from - 1)
                                    dragOffsetPx += step
                                    from--
                                    moved = true
                                }
                                if (moved) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestMove(dragOrder)
                                }
                            }
                        }
                    }
                },
                onDragEnd = { finishDrag() },
                onDragCancel = { finishDrag() },
            )
        }

    val dividerSlot = divider
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(itemSpacing)) {
        // 分隔线跟着「实际渲染出来的项」走：浏览态过滤掉的隐藏项不占位、不画线。
        var rendered = 0
        items.forEachIndexed { index, id ->
            if (!itemVisible(id)) return@forEachIndexed
            if (rendered > 0 && dividerSlot != null) dividerSlot()
            rendered++
            key(id) {
                val hidden = isHidden(id)
                val dragging = draggingId == id
                val label = itemLabel(id)
                val state = ScnuEditItemState(id = id, index = index, hidden = hidden, dragging = dragging)
                val canMoveUp = index > 0
                val canMoveDown = index < items.lastIndex

                Column(
                    Modifier
                        .fillMaxWidth()
                        // 拖拽中的项浮到其他项之上（§2.5 唯一阴影例外）；节点常驻，避免手势中途重建。
                        .zIndex(if (dragging) 2f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dragOffsetPx else 0f
                            val scale = if (dragging) ScnuEditDragScale else 1f
                            scaleX = scale
                            scaleY = scale
                        }
                        .shadow(if (dragging) ScnuEditDragShadow else 0.dp, itemShape)
                        // 拖动层需要实底，否则阴影透出下面的行；静止时透明，保持原列表底色。
                        .background(if (dragging) cs.surface else Color.Transparent)
                        .onGloballyPositioned { heights[id] = it.size.height }
                        // 整项长按拖拽：手势挂在外层后，内部标签行 / 把手不再重复挂，避免双重手势。
                        .then(if (dragAnywhere) dragModifier(id) else Modifier),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = headerMinHeight)
                            .padding(headerPadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (handleLeading && showHandle) {
                            ScnuEditDragHandle(
                                label = label,
                                hidden = hidden,
                                canMoveUp = canMoveUp,
                                canMoveDown = canMoveDown,
                                onMoveUp = { if (canMoveUp) latestMove(items.move(index, index - 1)) },
                                onMoveDown = { if (canMoveDown) latestMove(items.move(index, index + 1)) },
                                modifier = if (dragAnywhere) Modifier else dragModifier(id),
                            )
                        }
                        // 长按主内容区或把手都能拖动；上移 / 下移 / 显隐按钮不参与拖拽手势。
                        Box(
                            Modifier
                                .weight(1f)
                                .then(if (dragAnywhere) Modifier else dragModifier(id)),
                        ) { leading(state) }
                        if (hidden) {
                            ScnuStatusBadge("已隐藏", tone = ScnuBadgeTone.Muted)
                            Spacer(Modifier.width(ScnuSpacing.xs))
                        }
                        if (showMoveButtons) {
                            IconButton(
                                onClick = { if (canMoveUp) latestMove(items.move(index, index - 1)) },
                                enabled = canMoveUp,
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "上移$label",
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { if (canMoveDown) latestMove(items.move(index, index + 1)) },
                                enabled = canMoveDown,
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "下移$label",
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                        val toggleHidden = onToggleHidden
                        if (toggleHidden != null) {
                            IconButton(
                                onClick = { toggleHidden(id) },
                                // 已隐藏项随时可恢复；可见项是否可隐藏由调用方约束（至少留 1 项）。
                                enabled = hidden || hideEnabled(id),
                            ) {
                                Icon(
                                    if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (hidden) "显示$label" else "隐藏$label",
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                        if (!handleLeading && showHandle) {
                            ScnuEditDragHandle(
                                label = label,
                                hidden = hidden,
                                canMoveUp = canMoveUp,
                                canMoveDown = canMoveDown,
                                onMoveUp = { if (canMoveUp) latestMove(items.move(index, index - 1)) },
                                onMoveDown = { if (canMoveDown) latestMove(items.move(index, index + 1)) },
                                modifier = if (dragAnywhere) Modifier else dragModifier(id),
                            )
                        }
                    }
                    body?.invoke(state)
                }
            }
        }
    }
}

/**
 * 拖拽把手：读屏把它当行的拖动语义节点，提供「上移 / 下移」自定义动作。
 * 触屏拖动由调用方传入的 [modifier]（长按手势）承担，和主内容区共用同一个拖拽实现。
 */
@Composable
private fun ScnuEditDragHandle(
    label: String,
    hidden: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .size(ScnuEditHandleSize)
            .semantics {
                contentDescription = if (hidden) {
                    "$label，已隐藏，可拖动排序"
                } else {
                    "$label，可拖动排序"
                }
                customActions = buildList {
                    if (canMoveUp) {
                        add(CustomAccessibilityAction("上移") { onMoveUp(); true })
                    }
                    if (canMoveDown) {
                        add(CustomAccessibilityAction("下移") { onMoveDown(); true })
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.DragHandle,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(ScnuEditHandleIcon),
        )
    }
}

/**
 * 骨架条高度（组件几何常量，不是通用间距）：占位块比正文行高略矮，避免首屏比真实内容更高。
 * 不使用 4/8/12/16 档位以外的漂移值做布局间距。
 */
private val SkeletonBarHeight = 16.dp

/**
 * 骨架屏：静态占位块（不做 shimmer——首页/列表首屏只占位，动画会与旧值上屏抢注意力）。
 * 读屏统一报 [LOADING_FIRST]（首屏加载唯一写法，COPY_TRIM_PLAN §C），不逐块朗读。
 */
@Composable
fun ScnuSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 3,
) {
    val cs = MaterialTheme.colorScheme
    val count = rows.coerceAtLeast(1)
    Column(
        modifier.fillMaxWidth().semantics { contentDescription = LOADING_FIRST },
        verticalArrangement = Arrangement.spacedBy(ScnuSpacing.s),
    ) {
        repeat(count) { index ->
            // 最后一行略短：骨架看起来像真实段落，不像色块
            val fraction = if (index == count - 1 && count > 1) 0.6f else 1f
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(SkeletonBarHeight)
                    .clip(MaterialTheme.shapes.small)
                    .background(cs.surfaceVariant),
            )
        }
    }
}

/** 数据新鲜度档位：实时 / 更新于 HH:mm / 缓存 MM-dd HH:mm（UI_DESIGN §3.5）。 */
enum class ScnuFreshness { Live, Updated, Cached }

/**
 * 新鲜度角标：外观复用 [ScnuSourceBadge]（surface + BadgeShape + outline@0.6），
 * 文案由这里统一，避免各页各写一套「实时 / 缓存」；只读 [atMillis]，不发起刷新。
 * 可刷新的页面仍用 `ScnuRefreshableSourceBadge`。
 */
@Composable
fun ScnuFreshnessBadge(
    freshness: ScnuFreshness,
    modifier: Modifier = Modifier,
    atMillis: Long? = null,
) {
    val label = when (freshness) {
        ScnuFreshness.Live -> "实时"
        ScnuFreshness.Updated -> atMillis?.let { "更新于 ${formatClock(it, "HH:mm")}" } ?: "已更新"
        ScnuFreshness.Cached -> atMillis?.let { "缓存 ${formatClock(it, "MM-dd HH:mm")}" } ?: "缓存"
    }
    ScnuSourceBadge(text = label, modifier = modifier)
}

private fun formatClock(atMillis: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date(atMillis))
