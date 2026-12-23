package cn.edu.sicnu.scnujw.ui.classtable

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.jwcxk.AdminClass
import cn.edu.sicnu.scnujw.ui.common.CLEAR_SEARCH
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSearchField
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 班级列表：搜索 + 年级 / 校区 chip + 学院下拉 + 按年级分组列表。
 *
 * 全部筛选都在本地做（筛选不发请求、不显示加载态）；`campus=null` 的微专业班
 * 在「全部」时置末尾单列，选具体校区时隐藏，选「微专业」时只显示该组。
 *
 * 版式：搜索框 44dp → 两行 chip → 学院 picker + 计数 → 年级小节 + 班级 Group。
 */
@Composable
fun ClassListPane(
    classes: List<AdminClass>,
    loaded: Boolean,
    semesterId: String,
    onSelect: (AdminClass) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var grade by rememberSaveable { mutableStateOf<String?>(null) }
    var campus by rememberSaveable { mutableStateOf<String?>(null) }
    var department by rememberSaveable { mutableStateOf<String?>(null) }

    // 切学期后筛选条件不应把新列表筛空
    LaunchedEffect(semesterId) {
        query = ""
        grade = null
        campus = null
        department = null
    }

    val gradeOptions = remember(classes) {
        classes.map { it.grade }.filter { it.isNotBlank() }.distinct().sortedDescending()
    }
    val departmentOptions = remember(classes) {
        classes.map { it.departmentName }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val hasMicro = remember(classes) { classes.any { it.isMicroMajor } }
    val campusOptions = remember(classes) {
        val present = classes.filterNot { it.isMicroMajor }
            .map { it.campusName }
            .filter { it.isNotBlank() }
            .toSet()
        val fixed = listOf("成龙校区", "狮子山校区", "遂宁校区")
        fixed.filter { it in present } + (present - fixed.toSet()).sorted()
    }

    val q = query.trim()
    val filtered = remember(classes, grade, campus, department, q) {
        classes.filter { c ->
            (grade == null || c.grade == grade) &&
                (department == null || c.departmentName == department) &&
                when (campus) {
                    null -> true
                    MICRO_GROUP -> c.isMicroMajor
                    else -> !c.isMicroMajor && c.campusName == campus
                } &&
                (q.isEmpty() || c.nameZh.contains(q, ignoreCase = true) ||
                    c.code.contains(q, ignoreCase = true))
        }
    }

    val normal = remember(filtered) { filtered.filterNot { it.isMicroMajor } }
    val micro = remember(filtered) { filtered.filter { it.isMicroMajor } }
    val byGrade = remember(normal) {
        normal.groupBy { it.grade }.toSortedMap(compareByDescending { it })
    }

    Column(Modifier.fillMaxSize()) {
        ScnuSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索班级名或班号",
            modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
        )

        // 两行 chip：年级（分组轴）在上，校区（第二轴）在下；chip 自身就是 48dp 触控盒
        ChipRow {
            ScnuChip(
                selected = grade == null,
                onClick = { grade = null },
                label = "全部年级",
            )
            gradeOptions.forEach { g ->
                ScnuChip(
                    selected = grade == g,
                    onClick = { grade = g },
                    // chip 文案与分组标题同一口径（「2026级」），单独一个「2026」会被读成年份
                    label = "${g}级",
                )
            }
        }
        ChipRow {
            ScnuChip(
                selected = campus == null,
                onClick = { campus = null },
                label = "全部校区",
            )
            campusOptions.forEach { name ->
                ScnuChip(
                    selected = campus == name,
                    onClick = { campus = name },
                    label = name,
                )
            }
            if (hasMicro) {
                ScnuChip(
                    selected = campus == MICRO_GROUP,
                    onClick = { campus = MICRO_GROUP },
                    label = MICRO_GROUP,
                )
            }
        }

        // 第三层筛选：学院（选项太多，不做 chip）+ 结果计数
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = ScnuSpace.m, end = ScnuSpace.m, top = ScnuSpace.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DepartmentPicker(
                departments = departmentOptions,
                selected = department,
                onSelect = { department = it },
            )
            Spacer(Modifier.weight(1f))
            if (loaded && classes.isNotEmpty()) {
                Text(
                    "共 ${filtered.size} 个班",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        when {
            !loaded -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "正在读取班级列表",
                    body = "正在从教务系统获取本学期班级。",
                    loading = true,
                )
            }

            classes.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "本学期暂无班级数据",
                    body = "本学期还没有班级记录",
                )
            }

            filtered.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "没有符合条件的班级",
                    body = "试试清除搜索或筛选",
                    actionLabel = CLEAR_SEARCH,
                    onAction = {
                        query = ""
                        grade = null
                        campus = null
                        department = null
                    },
                )
            }

            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                byGrade.forEach { (g, list) ->
                    item(key = "grade-${g.ifBlank { "unknown" }}") {
                        Column(Modifier.fillMaxWidth()) {
                            ScnuSectionTitle(
                                title = "${g.ifBlank { "未知" }}级",
                                count = "${list.size} 个班",
                                modifier = Modifier.padding(
                                    start = ScnuSpace.m,
                                    end = ScnuSpace.m,
                                    top = ScnuSpace.m,
                                    bottom = 0.dp,
                                ),
                            )
                            ScnuGroup {
                                list.forEachIndexed { index, c ->
                                    if (index > 0) ScnuDivider()
                                    ClassListRow(c) { onSelect(c) }
                                }
                            }
                        }
                    }
                }
                if (micro.isNotEmpty()) {
                    item(key = "group-micro") {
                        Column(Modifier.fillMaxWidth()) {
                            ScnuSectionTitle(
                                title = "微专业 / 无校区",
                                count = "${micro.size} 个班",
                                modifier = Modifier.padding(
                                    start = ScnuSpace.m,
                                    end = ScnuSpace.m,
                                    top = ScnuSpace.m,
                                    bottom = 0.dp,
                                ),
                            )
                            ScnuGroup {
                                micro.forEachIndexed { index, c ->
                                    if (index > 0) ScnuDivider()
                                    ClassListRow(c) { onSelect(c) }
                                }
                            }
                        }
                    }
                }
                item(key = "bottom-space") { Spacer(Modifier.height(ScnuSpace.xl)) }
            }
        }
    }
}

private const val MICRO_GROUP = "微专业"

/** 筛选 chip 行：同样的左右 16dp、8dp 间距、可横滚；两行共用这个骨架 */
@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = ScnuSpace.m),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 班级行：班名 16 + 学院 / 人数 13 + 校区徽章 + 箭头；行距与其余分组页一致。 */
@Composable
private fun ClassListRow(c: AdminClass, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val meta = listOf(
        c.departmentName,
        if (c.stdCount > 0) "${c.stdCount} 人" else "",
    ).filter { it.isNotBlank() }.joinToString(" ")
    ScnuRow(
        title = c.nameZh,
        summary = meta,
        onClick = onClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScnuBadge(
                    text = if (c.isMicroMajor) MICRO_GROUP else c.campusName.ifBlank { "无校区" },
                    tone = ScnuBadgeTone.Neutral,
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    // 不用 outline：它在纸面底色上低于 3:1，箭头会看不见
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

@Composable
private fun DepartmentPicker(
    departments: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ScnuPickerChip(
        label = "学院",
        value = selected ?: "全部",
        onClick = { open = true },
    )
    if (open) {
        ScnuOptionDialog(
            visible = true,
            title = "选择学院",
            // 「全部学院」是默认项：空 id 代表不筛选
            options = listOf(ScnuOption(id = "", label = "全部学院")) +
                departments.map { ScnuOption(id = it, label = it) },
            selected = selected ?: "",
            onSelect = { id -> onSelect(id.ifEmpty { null }) },
            onDismissRequest = { open = false },
        )
    }
}
