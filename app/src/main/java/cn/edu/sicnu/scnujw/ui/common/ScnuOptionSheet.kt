package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 选择器弹层的一项。
 *
 * @param id 选中判定与回调用的稳定标识，不上屏（允许与 label 不同，例如学期码）。
 * @param label 主行文字。
 * @param subtitle 次行说明（教室楼层、学期起止等）；为 null 时不占第二行。
 * @param group 分组小标题；为空该项归入上一组。分组按传入顺序排列，不做二次排序。
 */
data class ScnuOption(
    val id: String,
    val label: String,
    val subtitle: String? = null,
    val group: String? = null,
)

/**
 * 单选列表弹层：教室、教学楼、学期、账单月份、服务分类等「从一组候选里选一个」的统一入口。
 *
 * 容器已换成 COUI 底部卡（[ScnuOptionDialog] 内部即 `CouiDialog`，placement 默认 Bottom）：
 * 圆角、24dp 内距、底部留白与进出场都由库管理，这里不再持有 `ModalBottomSheet` 的 sheetState。
 *
 * 搜索、分组、选中勾与过滤规则只有 [ScnuOptionDialog] 一份，本函数保留旧签名只为调用点不动；
 * 新代码直接用 [ScnuOptionDialog]。
 */
@Composable
fun ScnuOptionSheet(
    title: String,
    options: List<ScnuOption>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    searchable: Boolean = options.size > 12,
    searchPlaceholder: String = "搜索",
    emptyText: String = "没有匹配项",
    modifier: Modifier = Modifier,
) {
    // 旧入口只在可见时进入组合，因此固定 visible = true，关闭走 onDismiss 卸载。
    ScnuOptionDialog(
        visible = true,
        title = title,
        options = options,
        selected = selectedId,
        onSelect = onSelect,
        onDismissRequest = onDismiss,
        searchable = searchable,
        emptyText = emptyText,
        searchPlaceholder = searchPlaceholder,
        modifier = modifier,
    )
}

/**
 * 列表展示行：分组小标题与选项交替出现。
 * [key] 由下标拼出，重复 id 也不会让列表抛重复 key。
 *
 * 弹窗（[ScnuOptionDialog]）按它铺行；internal 只在 `ui.common` 内与单测使用，不对外暴露。
 */
internal sealed interface SheetRow {
    val key: String

    data class Header(override val key: String, val title: String) : SheetRow
    data class Option(override val key: String, val option: ScnuOption) : SheetRow
}

/**
 * 查询词匹配：命中主行、次行或分组名（分组名也是屏上可见文字）。
 *
 * internal：[ScnuOptionDialog] 与单测共用；弹窗仍先判空查询走全量。
 */
internal fun ScnuOption.matches(query: String): Boolean =
    label.contains(query, ignoreCase = true) ||
        subtitle?.contains(query, ignoreCase = true) == true ||
        group?.contains(query, ignoreCase = true) == true

/**
 * 按选项顺序铺开展示行：group 非空且与前一行不同时插入小标题。
 * 过滤保留原顺序，因此搜索结果里的分组边界与原列表一致。
 *
 * internal：弹窗（[ScnuOptionDialog]）与单测共用，行为不变。
 */
internal fun buildOptionRows(options: List<ScnuOption>): List<SheetRow> {
    val rows = ArrayList<SheetRow>(options.size + 4)
    var lastGroup: String? = null
    options.forEachIndexed { index, option ->
        val group = option.group?.takeIf { it.isNotBlank() }
        if (group != null && group != lastGroup) {
            rows += SheetRow.Header(key = "h:$index", title = group)
        }
        lastGroup = group
        rows += SheetRow.Option(key = "o:$index:${option.id}", option = option)
    }
    return rows
}
