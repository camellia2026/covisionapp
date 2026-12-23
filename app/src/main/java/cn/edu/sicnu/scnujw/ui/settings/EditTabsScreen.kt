package cn.edu.sicnu.scnujw.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme

/** 槽位高度（组件几何常量）：图标 + 标签 + 「固定」标记，不随字号无限撑高。 */
private val SlotHeight = 72.dp

/** 有图标行的分隔线缩进：卡内 16 + 图标 24 + 图标后 16 = 56dp。 */
private val IconRowIndent = 56.dp

/** 拖拽中的抬升：本页唯一允许的静止外阴影例外（§3.5）。 */
private val DragShadow = 12.dp
private const val DragScale = 1.02f

/**
 * 编辑底栏 `edit_tabs`。
 *
 * 2.1.9 起底栏不再固定 5 槽：中间槽 1–4 个，首页与我的各占一端且固定。
 *
 * 结构：页头 → 槽位预览（首页 / 中间槽 / 我的）→ 目录勾选 → 计数 → 底部「恢复默认」。
 * 交互：
 *  - 目录项**勾选即加入**（追加到末尾，满 [TabPrefs.MAX_SLOTS] 时提示上限），
 *    **取消即移除**（只剩 [TabPrefs.MIN_SLOTS] 个时提示下限）；不再是「3 槽互换」；
 *  - 中间槽长按拖拽排序（也提供左移 / 右移的无障碍动作）；
 *  - 恢复默认立即落盘（与 [TabPrefs.reset] 同语义）；其余增删 / 拖动仍点「保存」才写
 *    `tab_prefs_v1`（偏好读写只走 [TabPrefs]）；
 *  - 未保存返回先确认。
 */
@Composable
fun EditTabsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val catalog = remember(ctx) { TabPrefs.itemsFor(ctx) }

    var slots by remember { mutableStateOf(TabPrefs.load(ctx)) }
    // 已落盘的快照：只用于判断「有未保存改动」；恢复默认会写盘，须与它同步（见 reset）。
    var saved by remember { mutableStateOf(slots) }
    // 拖拽态：只有被拖动的槽读 dragOffset，其余槽保持原位。
    var draggingRoute by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    var confirmExit by remember { mutableStateOf(false) }
    // 触到上下限时的一次性提示；点掉即消失，不写进页面正文。
    var limitHint by remember { mutableStateOf<String?>(null) }
    val dirty = slots != saved

    fun requestBack() {
        if (dirty) confirmExit = true else nav.navigateUp()
    }

    fun save() {
        TabPrefs.save(ctx, slots)
        saved = slots
        nav.navigateUp()
    }

    /** 恢复默认：直接落盘（默认序同样经过研究生闸门），与 [TabPrefs.reset] 同一语义。 */
    fun reset() {
        slots = TabPrefs.reset(ctx)
        saved = slots
        limitHint = null
    }

    fun move(from: Int, to: Int) {
        if (from !in slots.indices || to !in slots.indices || from == to) return
        slots = slots.toMutableList().also { list ->
            val item = list.removeAt(from)
            list.add(to, item)
        }
    }

    /**
     * 勾选 / 取消目录项。增减本身由 [TabPrefs.toggle] 决定（纯函数、可单测），
     * 这里只负责把「触到上下限」翻译成一句提示。
     */
    fun toggle(route: String) {
        val next = TabPrefs.toggle(slots, route)
        limitHint = when {
            next == slots && route in slots -> "至少保留 ${TabPrefs.MIN_SLOTS} 个"
            next == slots -> "最多 ${TabPrefs.MAX_SLOTS} 个"
            else -> null
        }
        slots = next
    }

    /** 拖拽位移：越过半个槽宽就把被拖项与相邻槽交换，并把位移扣除阈值保持视觉连续。 */
    fun dragBy(route: String, delta: Float, threshold: Float) {
        dragOffset += delta
        val index = slots.indexOf(route)
        if (index < 0) return
        if (dragOffset > threshold && index < slots.lastIndex) {
            move(index, index + 1)
            dragOffset -= threshold
        } else if (dragOffset < -threshold && index > 0) {
            move(index, index - 1)
            dragOffset += threshold
        }
    }

    BackHandler(enabled = dirty && !confirmExit) { confirmExit = true }

    ScnuPage(
        title = "编辑底栏",
        wideMaxWidth = 880.dp,
        onBack = { requestBack() },
        actions = {
            TopTextAction("保存") { save() }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                .padding(top = scnuTopInset() + ScnuSpace.xs, bottom = ScnuSpace.xl),
        ) {
            SlotPreview(
                slots = slots,
                draggingRoute = draggingRoute,
                dragOffset = dragOffset,
                onMove = { from, to -> move(from, to) },
                onDragStart = { route ->
                    draggingRoute = route
                    dragOffset = 0f
                },
                onDrag = { route, delta, threshold -> dragBy(route, delta, threshold) },
                onDragEnd = {
                    draggingRoute = null
                    dragOffset = 0f
                },
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                "长按拖动排序",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(ScnuSpace.m))
            ScnuGroup(title = "可选页面") {
                catalog.forEachIndexed { index, item ->
                    if (index > 0) ScnuDivider(startIndent = IconRowIndent)
                    val used = item.route in slots
                    ScnuRow(
                        title = item.label,
                        icon = item.icon,
                        iconTint = if (used) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        trailing = {
                            if (used) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = "已选中",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onClick = { toggle(item.route) },
                        modifier = Modifier.semantics {
                            stateDescription = if (used) "已选" else "未选"
                        },
                    )
                }
            }
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                "已选 ${slots.size} 个（${TabPrefs.MIN_SLOTS}–${TabPrefs.MAX_SLOTS}）",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            limitHint?.let { hint ->
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    hint,
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(ScnuSpace.m))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ScnuPrimaryButton(
                    text = "恢复默认",
                    onClick = { reset() },
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
    }

    ScnuDialog(
        visible = confirmExit,
        onDismissRequest = { confirmExit = false },
        title = "放弃未保存的修改？",
        message = "底栏顺序只在本页预览，返回后不会保存。",
        confirmText = "放弃修改",
        onConfirm = {
            confirmExit = false
            nav.navigateUp()
        },
        dismissText = "继续编辑",
        destructive = true,
    )
}

/* ─────────────────────────── 槽位预览 ─────────────────────────── */

/**
 * 底栏预览：首页 / 中间槽 / 我的，槽宽随中间槽个数变化。
 *
 * 2.1.9 前这里写死 `(maxWidth - 4 * gap) / 5`；中间槽可增删后必须按实际个数算，
 * 否则删到 1 个时每个槽会分成五等份里的一格，右侧空出一大片。
 */
@Composable
private fun SlotPreview(
    slots: List<String>,
    draggingRoute: String?,
    dragOffset: Float,
    onMove: (Int, Int) -> Unit,
    onDragStart: (String) -> Unit,
    onDrag: (route: String, delta: Float, threshold: Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = ScnuSpace.xs
        // 首尾固定两项 + 中间 slots.size 项
        val cellCount = slots.size + 2
        val slotWidthPx = with(LocalDensity.current) {
            ((maxWidth - spacing * (cellCount - 1)) / cellCount).toPx()
        }
        ScnuGroup {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(ScnuSpace.s),
                horizontalArrangement = Arrangement.spacedBy(spacing),
            ) {
                FixedSlot(
                    label = "首页",
                    icon = Icons.Filled.Home,
                    modifier = Modifier.weight(1f),
                )
                slots.forEachIndexed { index, route ->
                    // key 让槽位在交换后仍按 route 复用同一个组合节点：
                    // 手势节点不会被搬去别的槽，拖动到相邻位后可以继续拖。
                    key(route) {
                        val item = TabPrefs.byRoute(route)
                        val dragging = draggingRoute == route
                        MiddleSlot(
                            label = item?.label ?: route,
                            icon = item?.icon,
                            dragging = dragging,
                            dragOffset = if (dragging) dragOffset else 0f,
                            canMoveLeft = index > 0,
                            canMoveRight = index < slots.lastIndex,
                            onMoveLeft = { onMove(index, index - 1) },
                            onMoveRight = { onMove(index, index + 1) },
                            gesture = Modifier.pointerInput(route, slotWidthPx) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { onDragStart(route) },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        onDrag(route, amount.x, slotWidthPx / 2f)
                                    },
                                    onDragEnd = { onDragEnd() },
                                    onDragCancel = { onDragEnd() },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                FixedSlot(
                    label = "我的",
                    icon = Icons.Filled.Person,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 固定槽（首页 / 我的）：不可点、不可拖，只标「固定」。 */
@Composable
private fun FixedSlot(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .height(SlotHeight)
            .clip(ScnuGeometry.CapsuleShape)
            .background(cs.surfaceVariant)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label，固定，不可移动"
            }
            .padding(ScnuSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            label,
            style = ScnuType.Label,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            "固定",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 已加入底栏的一项：只负责拖动排序与无障碍「左移 / 右移」，没有「选中」概念
 * （2.1.9 起增删在下方目录里勾选，不再先选槽再替换）。
 * 拖拽中 12dp 阴影 + 1.02 缩放。
 */
@Composable
private fun MiddleSlot(
    label: String,
    icon: ImageVector?,
    dragging: Boolean,
    dragOffset: Float,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    gesture: Modifier,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shape = ScnuGeometry.CapsuleShape
    Box(
        modifier
            .height(SlotHeight)
            .graphicsLayer {
                translationX = dragOffset
                val scale = if (dragging) DragScale else 1f
                scaleX = scale
                scaleY = scale
            }
            .zIndex(if (dragging) 1f else 0f)
            // 始终保留同一个 shadow 节点，只改高度：拖拽开始/结束不能改变
            // modifier 链的结构，否则 pointerInput 节点会被重建、手势中途取消。
            .shadow(if (dragging) DragShadow else 0.dp, shape)
            .clip(shape)
            .background(cs.surfaceVariant)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                customActions = buildList {
                    if (canMoveLeft) {
                        add(CustomAccessibilityAction("左移") {
                            onMoveLeft()
                            true
                        })
                    }
                    if (canMoveRight) {
                        add(CustomAccessibilityAction("右移") {
                            onMoveRight()
                            true
                        })
                    }
                }
            }
            .then(gesture),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
            }
            Text(
                label,
                style = ScnuType.Label,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ─────────────────────────── 顶栏文字动作 ─────────────────────────── */

/** 顶栏文字动作：40dp 高胶囊、14sp Accent。 */
@Composable
private fun TopTextAction(text: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = ScnuType.RowValue, color = cs.primary, maxLines = 1)
    }
}
