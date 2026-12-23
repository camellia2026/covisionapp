package cn.edu.sicnu.scnujw.ui.competition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.competition.NavCollege
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.fitDescription
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 竞赛指南 · 平板（route `competitions` 在宽屏下的分支）。
 *
 * 2.1.8 版式（用户确认）：**3:7 双栏**，左栏是「工作区气泡 + 竖向上下文列表」，右栏是内容。
 *  - 工作区只剩三个：学院 / 检索 / 赛程。原「图谱」已删除 —— 它和「学院」未选学院时的
 *    全部学院清单是同一份数据，留两个入口只会让人不知道该点哪个；那份总览现在就在学院页里。
 *  - 四个工作区从「整行列表」改成**气泡**：原来一个工作区占 44dp 行高，三个就是 132dp，
 *    左栏三成宽本来就窄，纵向空间更不该被导航吃掉。
 *  - 下面原本用横向 chip 行装的筛选项（校区 / 级别 / 学科 / 月份）改成**竖向列表**：
 *    横向 chip 行在窄栏里看不全，用户得盲滑才知道还有多少项。
 *  - 右栏「赛程」用桌面参考实现的四种可视化（日历 / 甘特 / 时间线 / 表格），
 *    平板屏幕够大，不再只给一条竖排列表。见 [TimelinePaneWide]。
 *
 * 分栏比例可拖动、双击复位（`ScnuResizableSplit`，比例存 `scnu_prefs`）。
 */
@Composable
fun CompetitionsTabletScreen(
    nav: NavController,
    vm: NavigatorViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load(ctx) }

    // 2.2.1：tab 根页不再重复写标题（左轨已有「竞赛指南」）。
    ScnuPage(title = null, largeTitle = false) { padding ->
        when {
            vm.loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { ScnuStateView(title = "正在读取竞赛目录", loading = true) }

            vm.catalog == null -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ScnuStateView(
                    title = "竞赛目录读取失败",
                    body = vm.error ?: "内置数据损坏，请重装应用。",
                    isError = true,
                    actionLabel = "重试",
                    onAction = { vm.load(ctx, force = true) },
                )
            }

            else -> {
                val open: (String) -> Unit = { id -> nav.navigate("competition/$id") }
                ScnuResizableSplit(
                    id = "competitions",
                    // 2.2.13：1.8 : 8.2，可拖 12%–35%
                    defaultFraction = 0.18f,
                    minFraction = 0.12f,
                    maxFraction = 0.35f,
                    // 旧默认（1.6:8.4 / 2:8 / 3:7）视为「没调过」，自动迁到新默认
                    legacyDefaults = listOf(0.16f, 0.20f, 0.30f),
                    modifier = Modifier
                        .padding(padding)
                        .padding(top = scnuTopInset()),
                    left = { CompetitionRail(vm) },
                    right = {
                        SectionTransition(vm) { section ->
                            when (section) {
                                NavSection.COLLEGE -> CollegePaneWide(vm, open)
                                NavSection.EXPLORE -> ExplorePaneWide(vm, open)
                                // 左栏的「报名开始月份」筛选只有在这里生效：以前它写进 monthFilter 却没人读，
                                // 点了像没反应。月度筛选只影响时间线/表格/甘特的列表，日历仍看全量。
                                NavSection.TIMELINE -> TimelinePaneWide(vm.timelineOfMonth(), open)
                            }
                        }
                    },
                )
            }
        }
    }
}

/** 卡片最小宽度：低于这个值「为什么对口」会被挤成一行一两个字。 */
private val CardMinWidth = 300.dp

/* ─────────────────────────── 左栏 ─────────────────────────── */

@Composable
private fun CompetitionRail(vm: NavigatorViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
    ) {
        item(key = "rail-sections") {
            // 气泡：三个工作区横向排，装不下就换行（最窄 240dp 的左栏也只会换一行）
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
            ) {
                NavSection.entries.forEach { section ->
                    ScnuChip(
                        selected = vm.section == section,
                        onClick = { vm.selectSection(section) },
                        label = section.label,
                    )
                }
            }
        }
        item(key = "rail-divider") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = ScnuSpace.xs)
                    .height(ScnuGeometry.Hairline)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            )
        }
        when (vm.section) {
            NavSection.COLLEGE -> collegeRail(vm)
            NavSection.EXPLORE -> exploreRail(vm)
            NavSection.TIMELINE -> timelineRail(vm)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.collegeRail(vm: NavigatorViewModel) {
    val campuses = vm.campuses()
    if (campuses.isNotEmpty()) {
        item(key = "rail-campus-title") { RailCaption("校区") }
        item(key = "rail-campus-all") {
            RailListItem(
                label = "全部校区",
                selected = vm.campusFilter == null,
                onClick = { vm.campusFilter = null },
            )
        }
        items(campuses, key = { "rail-campus-${it}" }) { c ->
            RailListItem(
                label = c,
                selected = vm.campusFilter == c,
                onClick = { vm.campusFilter = if (vm.campusFilter == c) null else c },
            )
        }
        item(key = "rail-college-gap") { Spacer(Modifier.height(ScnuSpace.s)) }
    }
    item(key = "rail-college-title") {
        RailCaption("学院", trailing = "${vm.colleges().size} 个")
    }
    items(vm.colleges(), key = { "rail-col-${it.id}" }) { c ->
        RailCollegeItem(
            college = c,
            selected = vm.college?.id == c.id,
            onClick = { vm.selectCollege(c) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.exploreRail(vm: NavigatorViewModel) {
    item(key = "rail-level-title") { RailCaption("目录等级") }
    item(key = "rail-level-all") {
        RailListItem(
            label = "全部等级",
            selected = vm.levelFilter == null,
            onClick = { vm.levelFilter = null },
        )
    }
    items(vm.levels(), key = { "lv-$it" }) { lv ->
        RailListItem(
            label = lv,
            selected = vm.levelFilter == lv,
            onClick = { vm.levelFilter = if (vm.levelFilter == lv) null else lv },
        )
    }
    item(key = "rail-subject-gap") { Spacer(Modifier.height(ScnuSpace.s)) }
    item(key = "rail-subject-title") { RailCaption("学科") }
    item(key = "rail-subject-all") {
        RailListItem(
            label = "全部学科",
            selected = vm.subjectFilter == null,
            onClick = { vm.subjectFilter = null },
        )
    }
    items(vm.subjects(), key = { "sj-$it" }) { s ->
        RailListItem(
            label = s,
            selected = vm.subjectFilter == s,
            onClick = { vm.subjectFilter = if (vm.subjectFilter == s) null else s },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.timelineRail(vm: NavigatorViewModel) {
    item(key = "rail-month-title") { RailCaption("报名开始月份") }
    item(key = "rail-month-all") {
        RailListItem(
            label = "本学年",
            selected = vm.monthFilter == null,
            onClick = { vm.monthFilter = null },
        )
    }
    val months = vm.timelineMonths()
    items(months, key = { "mo-$it" }) { m ->
        RailListItem(
            label = monthLabel(m),
            selected = vm.monthFilter == m,
            onClick = { vm.monthFilter = if (vm.monthFilter == m) null else m },
        )
    }
    item(key = "rail-month-hint") {
        Text(
            "按报名开始日排序，只列出已公布日期的赛事。标「预计」的时间来自通知推算。",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = ScnuSpace.s),
        )
    }
}

@Composable
private fun RailCaption(text: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = ScnuSpace.xs, bottom = ScnuSpace.xxs)) {
        Text(
            text,
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (trailing != null) {
            Text(
                trailing,
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 左栏的一行筛选项：左侧 3dp 竖条表示选中，行高 40dp（气泡那种 48dp 只留给工作区）。 */
@Composable
private fun RailListItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clickable(onClick = onClick)
            .padding(vertical = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .background(if (selected) cs.primary else cs.primary.copy(alpha = 0f)),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            label,
            style = ScnuType.RowSummary,
            color = if (selected) cs.primary else cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RailCollegeItem(college: NavCollege, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(22.dp)
                .background(if (selected) cs.primary else cs.primary.copy(alpha = 0f)),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Column(Modifier.weight(1f)) {
            Text(
                college.name,
                style = ScnuType.RowSummary,
                color = if (selected) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${college.campus} · ${college.majors.size} 专业 · 推荐 ${college.recommendedCount} 项",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ─────────────────────────── 右栏：学院 ─────────────────────────── */

@Composable
private fun CollegePaneWide(vm: NavigatorViewModel, open: (String) -> Unit) {
    val college = vm.college
    val focus = vm.majorFocus()
    val recs = vm.recommendations()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(CardMinWidth),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        if (college == null) {
            // 未选学院 = 原来的「图谱」总览：全部学院按卡片铺开，点一张就进它的推荐。
            // 与左栏列表的分工：左栏是「我知道我要找哪个学院」的快速定位，
            // 这里是「我还不确定」时的浏览 —— 每张卡带定位语和推荐数，先看再点。
            item(key = "all-title", span = { GridItemSpan(maxLineSpan) }) {
                ScnuSectionTitle(
                    title = "全部学院",
                    count = "${vm.colleges().size} 个",
                )
            }
            item(key = "all-hint", span = { GridItemSpan(maxLineSpan) }) {
                ScnuNotice(
                    text = "点任一张卡片，这里会换成该学院的 核心 / 重点 / 拓展 三档推荐，并说明为什么对口。" +
                        "校区与学院也可以在左栏筛选。",
                    tone = ScnuNoticeTone.Info,
                )
            }
            items(vm.colleges(), key = { "c-${it.id}" }) { c ->
                CollegeOverviewCard(c) {
                    vm.selectCollege(c)
                    vm.selectSection(NavSection.COLLEGE)
                }
            }
            return@LazyVerticalGrid
        }

        item(key = "college-head", span = { GridItemSpan(maxLineSpan) }) {
            CollegeHead(vm, college)
        }
        if (college.positioning.isNotBlank()) {
            item(key = "positioning", span = { GridItemSpan(maxLineSpan) }) {
                ScnuNotice(text = college.positioning, tone = ScnuNoticeTone.Info)
            }
        }

        if (focus.isNotEmpty()) {
            item(key = "focus-title", span = { GridItemSpan(maxLineSpan) }) {
                ScnuSectionTitle(
                    title = "${vm.major?.name} 更偏向这些",
                    count = "${focus.size} 项",
                )
            }
            items(focus, key = { "focus-${it.competition.id}" }) { pick ->
                CompetitionCard(
                    competition = pick.competition,
                    tag = pick.competition.level,
                    accent = MaterialTheme.colorScheme.primary,
                    footer = pick.why,
                    onClick = { open(pick.competition.id) },
                )
            }
        }

        item(key = "rec-title", span = { GridItemSpan(maxLineSpan) }) {
            ScnuSectionTitle("学院推荐", count = "${recs.size} 项")
        }
        if (recs.isEmpty()) {
            item(key = "rec-empty", span = { GridItemSpan(maxLineSpan) }) {
                ScnuNotice(text = "这个学院还没有录入推荐赛事。", tone = ScnuNoticeTone.Warning)
            }
        } else {
            items(recs, key = { "rec-${it.competition.id}" }) { r ->
                CompetitionCard(
                    competition = r.competition,
                    tag = r.fit,
                    accent = fitAccent(r.fit),
                    footer = r.reason.ifBlank { fitDescription(r.fit) },
                    onClick = { open(r.competition.id) },
                )
            }
        }

        if (college.notes.isNotBlank()) {
            item(key = "notes", span = { GridItemSpan(maxLineSpan) }) {
                ScnuNotice(text = college.notes, tone = ScnuNoticeTone.Info)
            }
        }
    }
}

/** 全部学院的总览卡：学院名 + 校区 + 规模 + 一句定位。 */
@Composable
private fun CollegeOverviewCard(c: NavCollege, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ScnuDataCard(onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.name,
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ScnuBadge(text = c.campus, tone = ScnuBadgeTone.Neutral)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "${c.majors.size} 个专业 · 推荐 ${c.recommendedCount} 项",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
            if (c.positioning.isNotBlank()) {
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    c.positioning,
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CollegeHead(vm: NavigatorViewModel, college: NavCollege) {
    val cs = MaterialTheme.colorScheme
    val majors = vm.majorsOfSelected()
    ScnuDataCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(college.name, style = ScnuType.SectionTitle, color = cs.onSurface)
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge(text = college.campus, tone = ScnuBadgeTone.Neutral)
            }
            Spacer(Modifier.height(ScnuSpace.xxs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${college.majors.size} 个专业 · 推荐 ${college.recommendedCount} 项",
                    style = ScnuType.Description,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                // 2.2.19：与手机端同一套交互键。平板上左栏本来就是常驻的学院清单，
                // 所以这里的键只做「回到本院推荐」——「看看别的学院」是左栏每天都在做的事。
                val home = vm.home
                if (home != null && vm.viewingOther) {
                    ScnuPrimaryButton(
                        text = "回到本院推荐",
                        onClick = { vm.backHome() },
                        variant = ScnuButtonVariant.Text,
                    )
                }
            }
            if (majors.isNotEmpty()) {
                Spacer(Modifier.height(ScnuSpace.s))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    ScnuChip(
                        selected = vm.major == null,
                        onClick = { vm.selectMajor(null) },
                        label = "学院整体",
                    )
                    majors.forEach { m ->
                        ScnuChip(
                            selected = vm.major?.id == m.id,
                            onClick = { vm.selectMajor(if (vm.major?.id == m.id) null else m) },
                            label = m.name,
                        )
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 右栏：检索 ─────────────────────────── */

@Composable
private fun ExplorePaneWide(vm: NavigatorViewModel, open: (String) -> Unit) {
    val list = vm.explore()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CardMinWidth),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                ScnuTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    label = "搜索",
                    placeholder = "赛事名称、主办方或学科",
                )
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    "共 ${list.size} 项 · 级别与学科在左栏筛选",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (list.isEmpty()) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                ScnuStateView(
                    title = "没有匹配的赛事",
                    body = "换个关键词，或清空左栏的级别 / 学科筛选。",
                    actionLabel = "清空筛选",
                    onAction = {
                        vm.query = ""
                        vm.levelFilter = null
                        vm.subjectFilter = null
                    },
                )
            }
        } else {
            items(list, key = { "x-${it.id}" }) { c ->
                if (c.isClause) {
                    ScnuDataCard {
                        Column {
                            Text(c.displayName, style = ScnuType.RowTitle, color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "获奖认定条款 · ${c.level}",
                                style = ScnuType.Description,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    CompetitionCard(
                        competition = c,
                        tag = c.level,
                        accent = fitAccent("核心"),
                        footer = c.summary,
                        onClick = { open(c.id) },
                    )
                }
            }
        }
    }
}

private fun monthLabel(month: String): String {
    if (month.length < 7) return month
    val y = month.substring(0, 4)
    val m = month.substring(5, 7).toIntOrNull()?.toString() ?: month.substring(5, 7)
    return "$y 年 $m 月"
}
