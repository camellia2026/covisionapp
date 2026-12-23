package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.itos.coui.menu.CouiMenuAnchor
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor

/**
 * 锚定菜单的一项。
 *
 * `children` 非空即二级子菜单 —— COUI `Menu` 只有两级，超过两级不会展开，所以调用方
 * 必须自己把三级结构（如 校区 → 苑区 → 楼栋）压平或改进一级。
 */
data class ScnuMenuEntry(
    val id: String,
    val label: String,
    /** COUI 菜单项没有副标题槽；非空时会拼成「名称 · 副标题」，只在短文案上使用。 */
    val subtitle: String? = null,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val children: List<ScnuMenuEntry> = emptyList(),
)

/**
 * 把 [ScnuAnchorMenu] 的锚点挂在触发控件上。锚点必须在同一节点上创建并挂载，
 * 否则菜单会退化成父布局定位（会飘到屏幕左上角）。
 */
@Composable
fun rememberScnuMenuAnchor(): CouiMenuAnchor = rememberCouiMenuAnchor()

/** 给触发控件加锚点。用法：`Modifier.couiMenuAnchor(anchor)` 已在库内，这里只做语义转发。 */
fun Modifier.scnuMenuAnchor(anchor: CouiMenuAnchor): Modifier = couiMenuAnchor(anchor)

/**
 * 单层 / 两层选择菜单，样式与材质用 COUI 默认（自带模糊材质、轮廓与跟手光）。
 *
 * 与 `ScnuOptionDialog` 的分工：条目少、需要贴着触发控件出现时用菜单；
 * 条目多（>12，需要搜索）或需要副标题时仍用弹窗。
 */
@Composable
fun ScnuAnchorMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    anchor: CouiMenuAnchor,
    items: List<ScnuMenuEntry>,
    onSelect: (String) -> Unit,
    headerText: String? = null,
    offset: DpOffset = DpOffset(0.dp, 4.dp),
    /**
     * 叶子项选中后是否自动关闭。
     *
     * 默认关闭；需要「选中后接着弹下一级」的页面传 false，自己收菜单 —— COUI 的
     * `Menu` 在点击带 `children` 的项时会直接关窗，不保证展开子菜单，所以多级选择
     * 由宿主用两次菜单表达，行为才确定。
     */
    dismissOnSelect: Boolean = true,
) {
    val couiItems = remember(items) { items.map { it.toCouiItem() } }
    Menu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        items = couiItems,
        anchor = anchor,
        offset = offset,
        headerText = headerText,
        onItemClick = { item ->
            if (item.children.isEmpty()) {
                onSelect(item.value)
                if (dismissOnSelect) onDismissRequest()
            }
        },
    )
}

private fun ScnuMenuEntry.toCouiItem(): CouiMenuItem<String> {
    val caption = subtitle?.takeIf { it.isNotBlank() }?.let { "$label · $it" } ?: label
    return CouiMenuItem(
        value = id,
        text = caption,
        // 选中态只给已选项打勾；未选项不画空框，列表才干净。
        checked = if (checked) true else null,
        selected = checked,
        enabled = enabled,
        children = children.map { it.toCouiItem() },
    )
}
