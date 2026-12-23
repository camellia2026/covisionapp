package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.menu.CouiMenuAnchor
import com.itos.coui.theme.CouiTheme

/**
 * 周次导航（个人课表 / 班级课表 / 教室占用共用）：
 * 胶囊轨道里 `‹ 第 N 周 ›`，右侧「本周」文字动作。
 *
 * [showThisWeek] 为 false 时隐藏「本周」（历史学期）。
 * 行为与旧版一致：左/右各退一周、点「本周」回到当前教学周。
 *
 * [onPickWeek] 非空时「第 N 周」变成可点盒子并展开周次菜单，[maxWeek] 是菜单上限；
 * 为空时保持纯文本——班级课表 / 教室占用没有这份状态，不能被带出可点外观。
 *
 * [pinnedThisWeek]（2.2.2）：窄屏上「本周」文字动作收起来之后，回到本周的唯一入口是
 * 周次菜单的第一行（[THIS_WEEK_MENU_ID]）。不在本周时才出现 —— 已经在本周还列一条
 * 「回到本周」只占位置。班级课表 / 教室占用没有「当前周」语义，永远不传。
 */
@Composable
fun WeekNavigator(
    week: Int,
    currentWeek: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onThisWeek: () -> Unit,
    modifier: Modifier = Modifier,
    showThisWeek: Boolean = true,
    maxWeek: Int = 30,
    onPickWeek: ((Int) -> Unit)? = null,
    pinnedThisWeek: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val pick = onPickWeek
    // 锚点与挂载它的盒子同在这个组合里创建；不可切换周次时只创建不使用（无副作用）。
    val anchor = rememberScnuMenuAnchor()
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .height(48.dp)
                    .clip(ScnuGeometry.CapsuleShape)
                    .background(cs.surfaceVariant),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WeekArrowButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    label = "上一周",
                    onClick = onPrev,
                )
                if (pick == null) {
                    Box(
                        Modifier.padding(horizontal = ScnuSpace.xxs),
                        contentAlignment = Alignment.Center,
                    ) {
                        WeekLabelText(week)
                    }
                } else {
                    WeekPickerLabel(
                        week = week,
                        anchor = anchor,
                        onClick = { menuOpen = true },
                    )
                }
                WeekArrowButton(
                    icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    label = "下一周",
                    onClick = onNext,
                )
            }
            if (showThisWeek) {
                Spacer(Modifier.weight(1f))
                ThisWeekAction(onClick = onThisWeek)
            }
        }
        if (pick != null) {
            // 菜单贴着「第 N 周」盒子展开，比整页弹层更近；周数上限只用于列表，不改数据源
            ScnuAnchorMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                anchor = anchor,
                headerText = "切换周次",
                items = weekMenuEntries(week, maxWeek, currentWeek, pinnedThisWeek),
                onSelect = { id ->
                    if (id == THIS_WEEK_MENU_ID) onThisWeek()
                    else id.toIntOrNull()?.let { onPickWeek?.invoke(it) }
                },
            )
        }
    }
}

/** 「回到本周」那一行的 id。数字 id 是周次，任何非数字 id 都不会和被选的周次冲突。 */
const val THIS_WEEK_MENU_ID = "this-week"

/**
 * 周次菜单的条目：`pinned` 且不在本周时，第一行是「回到本周」。
 *
 * 抽成纯函数是为了单测能锁住两条规则（已经在本周就不列、不在本周就排第一），
 * 而不用起一个 Compose 测试。
 */
fun weekMenuEntries(
    week: Int,
    maxWeek: Int,
    currentWeek: Int,
    pinned: Boolean,
): List<ScnuMenuEntry> {
    val weeks = (1..maxWeek).map { ScnuMenuEntry(id = it.toString(), label = "第 $it 周", checked = it == week) }
    if (!pinned || week == currentWeek) return weeks
    return listOf(ScnuMenuEntry(id = THIS_WEEK_MENU_ID, label = "回到本周")) + weeks
}

/** `第 N 周` 三段文字：数字走 DataInline，前后缀走 Label，共处一条基线。 */
@Composable
private fun WeekLabelText(week: Int) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "第",
            style = ScnuType.Label,
            color = cs.onSurfaceVariant,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            "$week",
            style = ScnuType.DataInline,
            color = cs.onSurface,
            modifier = Modifier.alignByBaseline().padding(horizontal = 1.dp),
        )
        Text(
            "周",
            style = ScnuType.Label,
            color = cs.onSurfaceVariant,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/**
 * 可切换周次的「第 N 周」：48dp 胶囊按压盒 + 尾随下拉箭头。
 * 按压反馈与 [ThisWeekAction] 同一套写法，点开菜单后由 [ScnuAnchorMenu] 承接选择。
 */
@Composable
private fun WeekPickerLabel(
    week: Int,
    anchor: CouiMenuAnchor,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(48.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .scnuMenuAnchor(anchor)
            .couiButtonFeedback(CouiTheme.isDark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.xxs),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeekLabelText(week)
            // 箭头是装饰：可点性由整块盒子承担，读屏不重复播报
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 文字动作：48dp 触控区、胶囊按压反馈；颜色取 Accent，不再用描边按钮。 */
@Composable
private fun ThisWeekAction(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(CouiTheme.isDark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text("本周", style = ScnuType.Button, color = cs.primary, maxLines = 1)
    }
}

@Composable
private fun WeekArrowButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .couiButtonFeedback(CouiTheme.isDark, source, true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
