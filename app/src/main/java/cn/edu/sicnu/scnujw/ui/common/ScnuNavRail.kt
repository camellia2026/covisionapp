package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/** 平板左轨宽度：放下 24dp 图标 + 4 字标签，又不至于把内容挤窄。 */
val ScnuNavRailWidth = 88.dp

/**
 * 平板主导航：左侧常驻导航栏。
 *
 * 与手机底栏共用同一份 [ScnuNavItem]（顺序来自 `TabPrefs`），只是竖排。
 * 背景取页面底色而不是 `surface`：根壳的系统栏 padding 会在上下留出同色区域，
 * 用 `surface` 会在状态栏 / 手势条处露出两条异色接缝。
 *
 * 左轨在二级页也保留（不高亮任何项），避免进出二级页时内容整体横移 88dp。
 *
 * [extraItem]（2.1.9 起）：只存在于平板左轨、不进手机底栏的页面 —— 目前是「生活广场」。
 * 它插在最后一项（我的）**之前**，并在它上方画一条 0.5dp 分隔线，视觉上归成第二组。
 */
@Composable
fun ScnuNavRail(
    items: List<ScnuNavItem>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    extraItem: ScnuNavItem? = null,
) {
    if (items.isEmpty()) return
    val gate = remember { NavLongPressGate() }
    Column(
        modifier
            .width(ScnuNavRailWidth)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        // 我的固定压在最后：extraItem 要插在它前面
        val head = if (extraItem != null) items.dropLast(1) else items
        head.forEach { item ->
            RailItem(
                item = item,
                selected = item.route == selectedRoute,
                gate = gate,
                onSelect = onSelect,
                onLongPress = onLongPress,
            )
        }
        if (extraItem != null) {
            RailDivider()
            RailItem(
                item = extraItem,
                selected = extraItem.route == selectedRoute,
                gate = gate,
                onSelect = onSelect,
                onLongPress = onLongPress,
            )
            items.lastOrNull()?.let { item ->
                RailItem(
                    item = item,
                    selected = item.route == selectedRoute,
                    gate = gate,
                    onSelect = onSelect,
                    onLongPress = onLongPress,
                )
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** 左轨分组线：16dp 缩进，避免从边到边画满。 */
@Composable
private fun RailDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(0.5.dp)
            .background(MaterialTheme.colorScheme.outline),
    )
}

@Composable
private fun RailItem(
    item: ScnuNavItem,
    selected: Boolean,
    gate: NavLongPressGate,
    onSelect: (String) -> Unit,
    onLongPress: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val source = remember(item.route) { MutableInteractionSource() }
    val tint = if (selected) cs.primary else cs.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .selectable(
                selected = selected,
                interactionSource = source,
                indication = null,
                role = Role.Tab,
                onClick = { if (!gate.shouldIgnoreClick()) onSelect(item.route) },
            )
            .navLongPress(gate, onLongPress)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Box(
            Modifier
                .width(56.dp)
                .height(32.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .background(if (selected) cs.secondaryContainer else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (selected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            item.label,
            style = ScnuType.NavLabel,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
