package cn.edu.sicnu.scnujw.ui.common

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 手机主导航：标准 Material 3 底部标签栏。
 *
 * 2.1.4 起不再使用悬浮胶囊（COUI 浮动材质 + 自绘按压），改为常规商业软件的栏形态：
 *  - 不透明纸面 + 0.5dp 顶缘分隔线，内容由根壳的 `Scaffold.bottomBar` 让开；
 *  - 选中态交给 `NavigationBarItem` 的指示胶囊，不再自绘；
 *  - 系统导航栏 inset 由 `NavigationBar` 自己消费，这里**不能**再叠 `navigationBarsPadding()`。
 *
 * 长按任一 tab 仍然进入 `edit_tabs`：手势挂在 Initial 通道只观察、不消费，
 * 内部 selectable 的点击与无障碍语义保持原样；抬手后补发的那次点击由 [NavLongPressGate] 挡掉。
 */
@Composable
fun ScnuBottomBar(
    items: List<ScnuNavItem>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val gate = remember { NavLongPressGate() }
    Column(modifier.fillMaxWidth().background(cs.surface)) {
        HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
        NavigationBar(
            containerColor = cs.surface,
            tonalElevation = 0.dp,
        ) {
            items.forEach { item ->
                val selected = item.route == selectedRoute
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        // 长按抬手后 selectable 会补发一次 click，用时间窗吞掉
                        if (!gate.shouldIgnoreClick()) onSelect(item.route)
                    },
                    icon = {
                        Icon(
                            if (selected) item.selectedIcon else item.icon,
                            contentDescription = null,
                        )
                    },
                    label = {
                        Text(
                            item.label,
                            style = ScnuType.NavLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = cs.primary,
                        selectedTextColor = cs.primary,
                        indicatorColor = cs.secondaryContainer,
                        unselectedIconColor = cs.onSurfaceVariant,
                        unselectedTextColor = cs.onSurfaceVariant,
                    ),
                    modifier = Modifier.navLongPress(gate, onLongPress),
                )
            }
        }
    }
}

/** 长按抬手后内部 selectable 会补发一次点击，用时间窗挡掉。 */
internal class NavLongPressGate {
    private var armedAtMillis = 0L

    fun arm() {
        armedAtMillis = SystemClock.uptimeMillis()
    }

    fun keepArmed() {
        if (armedAtMillis != 0L) armedAtMillis = SystemClock.uptimeMillis()
    }

    fun shouldIgnoreClick(): Boolean {
        if (armedAtMillis == 0L) return false
        val fresh = SystemClock.uptimeMillis() - armedAtMillis <= LONG_PRESS_CLICK_GUARD_MS
        armedAtMillis = 0L
        return fresh
    }

    private companion object {
        const val LONG_PRESS_CLICK_GUARD_MS = 500L
    }
}

private suspend fun AwaitPointerEventScope.awaitUp(down: PointerInputChange, pass: PointerEventPass) {
    var up = false
    while (!up) {
        val event = awaitPointerEvent(pass)
        val change = event.changes.firstOrNull { it.id == down.id }
        up = change == null || !change.pressed
    }
}

/** 长按在 Initial 通道观察，不拦截子项的点击与滚动。 */
internal fun Modifier.navLongPress(gate: NavLongPressGate, onLongPress: () -> Unit): Modifier =
    pointerInput(gate, onLongPress) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val releasedBeforeTimeout = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                awaitUp(down, PointerEventPass.Initial)
            }
            if (releasedBeforeTimeout != null) return@awaitEachGesture

            gate.arm()
            onLongPress()
            awaitUp(down, PointerEventPass.Initial)
            gate.keepArmed()
        }
    }
