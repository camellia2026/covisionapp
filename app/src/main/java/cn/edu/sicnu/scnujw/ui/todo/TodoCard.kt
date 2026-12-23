package cn.edu.sicnu.scnujw.ui.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.sicnu.scnujw.core.todo.TodoItem
import cn.edu.sicnu.scnujw.core.todo.TodoRules
import cn.edu.sicnu.scnujw.core.todo.TodoRoutines
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuSkeletonBlock
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 首页「今日待办」卡（手机）。
 *
 * 参考「每日待办」桌面端的今日清单：**输入即加**、勾完沉底、清空只看完成的。
 * 这里刻意不做优先级 / 标签 / 提醒 —— 这套待办只服务「今天还有什么没做」，
 * 多一层结构就要多一次输入，首页卡片就没有「顺手记一条」的价值了。
 * 完整功能（周 / 月 / 项目 / 长期任务 / 统计）在独立的 `todo` 子页里，双击这张卡进入。
 *
 * 交互取舍：
 *  - 单击圆圈翻转完成态，单击文字不做事（避免误触把刚写的划掉）；
 *  - **单击或双击卡头/空白处都进待办子页**（2.2.0 修正：2.1.9 把单击设成不做事，
 *    用户反馈「点了没有反应」；卡内输入框、勾选圈与删除按钮各自消费自己的点击）；
 *  - 每行右侧常驻删除按钮：没有删除的待办会越攒越多，最后没人再用；
 *    第一次点变成红色实心，再点才真删 —— 单列列表上误触删除没有撤销，要留一步。
 *  - 回车 = 添加，且不收起键盘 —— 连写三条不用反复点「添加」。
 */
@Composable
fun TodayTodoCard(
    vm: TodoViewModel,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { vm.load(ctx) }

    val view = vm.todayView()
    val items = view.items
    val remaining = view.remaining
    val doneCount = view.done

    ScnuDataCard(
        modifier = modifier,
        // 只给 onClick（2.2.17 去掉了同时挂的双击）。
        //
        // 2.2.0 的写法是两个都给，本意是「怎么点都能进」，但 `combinedClickable`
        // 在存在 `onDoubleClick` 时会先等 300ms 双击超时再交付单击 —— 每次点卡头
        // 都要钝一下。既然两个回调做的是同一件事，留一个就够了。
        onClick = onOpen,
        header = {
            Text("今日待办", style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.width(ScnuSpace.xs))
            if (vm.loaded) {
                ScnuBadge(
                    text = if (items.isEmpty()) "空" else "$remaining 项待完成",
                    tone = if (remaining == 0 && items.isNotEmpty()) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
                )
            }
            Spacer(Modifier.weight(1f))
            if (vm.loaded && doneCount > 0) {
                Text(
                    "清空已完成",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { vm.clearDone(ctx, vm.today) }
                        .padding(horizontal = ScnuSpace.xs, vertical = ScnuSpace.xxs),
                )
            }
        },
    ) {
        // 2.2.6：还没读到盘时先给骨架。之前直接用空文档渲染，第一帧会闪一句
        // 「今天还没有待办」的假空态。输入框可以照常显示 —— 打字本身不依赖已读到的数据。
        TodoInput(
            value = vm.draft,
            onValueChange = { vm.draft = it },
            placeholder = "加一条今天要做的事",
            onAdd = { vm.add(ctx) },
            enabled = vm.loaded,
        )
        if (!vm.loaded) {
            Column(Modifier.padding(top = ScnuSpace.s), verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                ScnuSkeletonBlock(height = 16.dp)
                ScnuSkeletonBlock(height = 16.dp, fraction = 0.7f)
                Spacer(Modifier.height(ScnuSpace.xxs))
            }
        } else if (items.isEmpty()) {
            Text(
                "今天还没有待办。写下一条，它会留在这一页。",
                style = ScnuType.Body,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = ScnuSpace.s, bottom = ScnuSpace.xxs),
            )
        } else {
            Spacer(Modifier.height(ScnuSpace.s))
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 34.dp)
                            .height(ScnuGeometry.Hairline)
                            .background(cs.outline.copy(alpha = 0.4f)),
                    )
                }
                TodoItemRow(
                    item = item,
                    onToggle = { vm.toggleItem(ctx, item) },
                    onDelete = { vm.remove(ctx, item.id) },
                )
            }
        }
    }
}

/**
 * 平板首页左栏的「今日待办」摘要（2.1.9，2.2.1 加任务）。
 *
 * 平板右栏已经有一个完整的「待办」tab，左栏不重复摆出整份清单；但 2.1.9 只画一条进度条，
 * 用户看不到「还剩哪几件」，还得点进去才知道 —— 2.2.1 起补上**最多 3 条未完成**，
 * 圈可以直接勾（和首页手机卡同一套 [TodoItemRow]），点卡头仍把右栏切到待办。
 */
@Composable
fun TodayTodoSummaryCard(
    vm: TodoViewModel,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { vm.load(ctx) }

    val view = vm.todayView()
    val remaining = view.remaining
    // 左栏只摆前三件未完成：再多就要挤压「今日课程」卡，而且这些行和右栏待办 tab 是同一份数据。
    val pending = view.items.filter { !it.done }.take(TODO_PREVIEW_MAX)

    ScnuDataCard(
        modifier = modifier,
        onClick = onOpen,
        header = {
            Text("今日待办", style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.width(ScnuSpace.xs))
            if (vm.loaded) {
                ScnuBadge(
                    text = if (view.total == 0) "空" else "${view.done}/${view.total}",
                    tone = if (remaining == 0 && view.total > 0) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
                )
            }
        },
    ) {
        // 进度条：只用一条 3dp 的横线，避免在左栏塞一个圆环（三成宽的栏里会显得很挤）
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = ScnuSpace.xs)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(cs.surfaceVariant),
        ) {
            if (view.ratio > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(view.ratio)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (remaining == 0) cs.primary else cs.secondary),
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        if (!vm.loaded) {
            // 同手机卡：读到盘之前给骨架，不抢先说「今天还没有待办」。
            Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                ScnuSkeletonBlock(height = 16.dp)
                ScnuSkeletonBlock(height = 16.dp, fraction = 0.72f)
            }
        } else if (pending.isEmpty()) {
            Text(
                text = if (view.total == 0) "今天还没有待办" else "今天的待办都完成了",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            pending.forEach { item ->
                TodoItemRow(
                    item = item,
                    onToggle = { vm.toggleItem(ctx, item) },
                    onDelete = { vm.remove(ctx, item.id) },
                )
            }
            if (remaining > pending.size) {
                Text(
                    "还有 ${remaining - pending.size} 项",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 平板左栏摘要里最多列几件未完成。 */
private const val TODO_PREVIEW_MAX = 3

/** 输入行：圆角输入框 + 添加按钮；回车即添加。 */
@Composable
internal fun TodoInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    /** 必填：漏传会让「点添加只清空草稿、不新增」，是查不出来的沉默失败。 */
    onAdd: () -> Unit,
    /**
     * 是否可输入（2.2.7）。
     *
     * 必须在「还没读到盘」时为 false：那时 [TodoViewModel.doc] 还是空文档，
     * 添加会写进 `todo_v1:local`，而真数据在 `todo_v1:<学号>`；读盘回来一覆盖，
     * 学生刚敲的那条就**静默消失**了（连报错都没有，只是「点了没反应」）。
     */
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val canAdd = enabled && TodoRules.normalize(value).isNotEmpty()
    val submit = onAdd

    Row(
        Modifier.fillMaxWidth().padding(top = ScnuSpace.xs, bottom = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 40.dp)
                .clip(ScnuGeometry.FieldShape)
                // 禁用时底色再沉一档：「不可输入」要看得出来，不能只是点了没反应
                .background(if (enabled) cs.surfaceVariant else cs.surfaceVariant.copy(alpha = 0.55f))
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    style = ScnuType.Body,
                    color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = { if (it.length <= TodoRules.MAX_TEXT) onValueChange(it) },
                // readOnly 而不是整块不画：文字仍在（草稿不该被清），只是不接受输入
                readOnly = !enabled,
                singleLine = true,
                textStyle = ScnuType.Body.copy(
                    color = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.5f),
                    lineHeight = 20.sp,
                ),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        Box(
            Modifier
                .heightIn(min = 40.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .background(if (canAdd) cs.primary else cs.primary.copy(alpha = 0.30f))
                .clickable(enabled = canAdd) { submit() }
                .padding(horizontal = ScnuSpace.m),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "添加",
                style = ScnuType.Button,
                color = cs.onPrimary,
                maxLines = 1,
            )
        }
    }
}

/**
 * 一条待办的显示行：圆圈 + 文字 +（来源标签）+ 两段式删除。
 *
 * 来源标签只在有来源时出现（长期任务 / 项目名），手工添加的条目不占这 30dp。
 */
@Composable
internal fun TodoItemRow(
    item: TodoItem,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    showOrigin: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    var armed by remember(item.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 圆圈：未完成空心描边，完成实底 + 对勾。外层 34dp 是触控区。
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (item.done) cs.primary else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (item.done) cs.primary else cs.outline,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (item.done) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = cs.onPrimary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.text,
                style = ScnuType.Body,
                color = if (item.done) cs.onSurfaceVariant else cs.onSurface,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val label = sourceLabel(item, showOrigin)
            if (label != null) {
                Text(
                    label,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { if (armed) onDelete() else armed = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = if (armed) "确认删除" else "删除",
                tint = if (armed) cs.error else cs.outline,
                modifier = Modifier.size(if (armed) 18.dp else 15.dp),
            )
        }
    }
}

/** 行下方的来源说明：`长期任务 · 每周三` / 项目名 / 顺延的原计划日。 */
internal fun sourceLabel(item: TodoItem, showOrigin: Boolean): String? {
    val parts = buildList {
        item.source?.takeIf { it.isNotBlank() }?.let { add(it) }
        if (showOrigin && item.originDate != null && item.originDate != item.date) {
            add("原计划 ${item.originDate}")
        }
    }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

/** 长期任务的重复标签（列表右侧那一小段）。 */
internal fun routineLabel(routine: cn.edu.sicnu.scnujw.core.todo.TodoRoutine): String =
    TodoRoutines.label(routine.repeat)
