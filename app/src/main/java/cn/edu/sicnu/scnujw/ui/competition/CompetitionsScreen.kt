package cn.edu.sicnu.scnujw.ui.competition

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.competition.dateStatusLabel
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 竞赛指南 · 手机端（route `competitions` 的窄屏分支）。
 *
 * 版式对齐项目组已成熟的「学院竞赛导航仪」网页，但按手机的交互重排为三个工作区：
 *  - **学院**：先选学院（可再选专业），给出 核心 / 重点 / 拓展 三档推荐 + 每条的对口理由；
 *    未选学院时先给全部学院的总览（原「图谱」页，2.1.8 合并到这里）。
 *  - **检索**：全量赛事，支持关键词与级别 / 学科筛选；
 *  - **赛程**：有明确日期的赛事按报名开始日排成一条纵轴。
 *
 * 三个工作区用分段控件切换，切换带淡入 + 轻微横移，不再整块闪变（2.1.3）。
 *
 * 平板不走这里：宽屏用 [CompetitionsTabletScreen] 的 3:7 双栏版式。
 */
@Composable
fun CompetitionsScreen(
    nav: NavController,
    vm: NavigatorViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load(ctx) }

    // 2.2.1：tab 根页不再重复写标题（底栏已有）；工作区切换条本身就在页顶。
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

            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                SectionHeader(vm)
                // 工作区切换是固定头，滚动体必须吃「剩余高度」（weight），
                // 用 fillMaxSize 会先占满整屏再把固定头叠上去，底部被切掉。
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    SectionTransition(vm) { section ->
                        val open: (String) -> Unit = { id -> nav.navigate("competition/$id") }
                        when (section) {
                            NavSection.COLLEGE -> CollegePane(vm, open)
                            NavSection.EXPLORE -> ExplorePane(vm, open)
                            NavSection.TIMELINE -> TimelinePane(vm, open)
                        }
                    }
                }
            }
        }
    }
}


/**
 * 未登录时的整页引导（2.2.19）。
 *
 * 与 `AiScreen.SignedOutChatGuide` 同一形态：自己画一条紧凑顶栏、居中一列、
 * 一个「去登录 / 注册」按钮。竞赛目录是登录后的能力 —— 但它**不是** AI 那种
 * 「没有服务器就完全用不了」：数据全在 assets 里。之所以还要门，是用户的口径
 * （「改为和 AI 助手一样，需要登录之后才能查看」），因为「我的学院」要靠账号绑定
 * 才定位得准，给未登录的人看一份不知道往哪看的目录没有意义。
 *
 * 为什么整页而不是「嵌在列表里的一段」：AI 助手 2.2.17 的教训是
 * 引导嵌在功能界面里时，用户分不清「禁用了」还是「坏了」。
 */
@Composable
fun CompetitionSignedOutGuide(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    ScnuPage(
        title = "竞赛指南",
        largeTitle = false,
        solidBar = true,
        onBack = { nav.navigateUp() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset())
                .padding(horizontal = ScnuSpace.l),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.EmojiEvents,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(ScnuSpace.m))
            Text(
                "登录后即可查看竞赛指南",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "学院推荐、按方向检索、整年赛程三块都在这里。" +
                    "登录 Dreamcamellia 账号后会直接定位到你所在学院与专业，" +
                    "不用每次自己挑。",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuPrimaryButton(
                text = "去登录 / 注册",
                onClick = { nav.navigate("account") },
            )
        }
    }
}

/**
 * 工作区切换栏。
 *
 * 它必须遮住滚上来的内容，但不能像 2.1.2 那样铺一块不透明的页底色 ——
 * 页底的花瓣晕染在顶部本来就有色差，铺实会露出一条横直的接缝（这就是「风格不同」的来源）。
 * 改成竖向渐变：主体用页底色，最后 30% 淡出到透明，内容从淡出处滑过。
 */
@Composable
private fun SectionHeader(vm: NavigatorViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to cs.background,
                        0.7f to cs.background,
                        1f to cs.background.copy(alpha = 0f),
                    ),
                )
            }
            .padding(top = scnuTopInset()),
    ) {
        ScnuSegmented(
            options = NavSection.entries.toList(),
            selected = vm.section,
            onSelect = vm::selectSection,
            label = { it.label },
            modifier = Modifier.padding(
                horizontal = ScnuSpace.m,
                vertical = ScnuSpace.xs,
            ),
        )
    }
}

/** 工作区切换的过渡：淡入 + 16% 宽度的横移，方向跟着页签顺序走。 */
@Composable
internal fun SectionTransition(
    vm: NavigatorViewModel,
    content: @Composable (NavSection) -> Unit,
) {
    val motion = LocalScnuMotion.current
    AnimatedContent(
        targetState = vm.section,
        transitionSpec = {
            if (!motion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val forward = targetState.ordinal > initialState.ordinal
                val enter = fadeIn(tween(ScnuMotion.tabInMillis)) +
                    slideInHorizontally(tween(ScnuMotion.tabInMillis)) { full ->
                        if (forward) full / 16 else -full / 16
                    }
                val exit = fadeOut(tween(ScnuMotion.tabOutMillis)) +
                    slideOutHorizontally(tween(ScnuMotion.tabOutMillis)) { full ->
                        if (forward) -full / 16 else full / 16
                    }
                enter togetherWith exit
            }
        },
        label = "competition-section",
    ) { section -> content(section) }
}

/* ─────────────────────────── 01 学院 ─────────────────────────── */

@Composable
private fun CollegePane(vm: NavigatorViewModel, open: (String) -> Unit) {
    var pickCollege by remember { mutableStateOf(false) }
    var pickMajor by remember { mutableStateOf(false) }
    val college = vm.college
    val majors = vm.majorsOfSelected()
    val focus = vm.majorFocus()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        // 2.2.19：定位到自己学院之后，选择器**收起来**（只有专业那行还留着）。
        //
        // 之前两行常驻，等于每次进页都在问「你要看哪个学院」——
        // 而系统已经知道答案了。要换学院走下面那个交互键。
        item("college-picker") {
            ScnuGroup {
                if (college == null || vm.unlocked) {
                    ScnuRow(
                        title = college?.name ?: "选择我的学院",
                        summary = college?.let { "${it.campus} · ${it.majors.size} 个专业" }
                            ?: "选完就能看到你该打哪些赛事",
                        trailing = { ChevronRight() },
                        onClick = { pickCollege = true },
                    )
                }
                if (college != null && majors.isNotEmpty()) {
                    if (college == null || vm.unlocked) ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ScnuRow(
                        title = vm.major?.name ?: "选择专业（可选）",
                        summary = if (vm.major != null) "看这个专业更偏向哪些赛事" else "细分到专业会给出更精确的推荐",
                        trailing = { ChevronRight() },
                        onClick = { pickMajor = true },
                    )
                }
                // 「看看别的学院 / 回到本院推荐」：只在认出本院的账号上出现。
                // 未登录、或名称对不上时不画 —— 一个点了会跳走的按钮不如没有。
                if (vm.home != null) {
                    ScnuDivider(startIndent = ScnuGeometry.CardInset)
                    ScnuRow(
                        title = if (vm.viewingOther) "回到本院推荐" else "看看别的学院",
                        summary = if (vm.viewingOther) {
                            "回到 ${vm.home!!.college.name}${vm.home!!.major?.let { " · " + it.name } ?: ""}"
                        } else {
                            "换个学院看看它推荐哪些赛事"
                        },
                        trailing = { ChevronRight() },
                        onClick = {
                            // 正在看别的学院 → 回本院；在本院 → 打开学院选择器
                            if (vm.viewingOther) vm.backHome() else { vm.showAllColleges(); pickCollege = true }
                        },
                    )
                }
            }
        }

        // 没选中学院、或用户主动点了「看看别的学院」：把 28 个学院铺出来。
        if (college == null || vm.unlocked) {
            item("empty-hint") {
                ScnuNotice(
                    text = when {
                        vm.viewingOther ->
                            "正在看别的学院。选一个就会切过去，随时能回到本院推荐。"
                        // 已经定位到本院、只是点开了选择器（2.2.20 修）：
                        // 这个分支以前会显示「先选学院」—— 而学院明明已经选好了。
                        college != null ->
                            "当前在 ${college.name}。点下面的学院就能换过去。"
                        else ->
                            "先选学院。同一个竞赛目录，对不同学院意味着完全不同的重点。"
                    },
                    tone = ScnuNoticeTone.Info,
                )
            }
            item("all-colleges-title") {
                ScnuSectionTitle("全部学院", count = "${vm.colleges().size} 个")
            }
            item("college-list") {
                ScnuGroup {
                    vm.colleges().forEachIndexed { i, c ->
                        if (i > 0) ScnuDivider()
                        ScnuRow(
                            title = c.name,
                            summary = "${c.campus} · ${c.majors.size} 个专业 · 推荐 ${c.recommendedCount} 项",
                            trailing = { ChevronRight() },
                            onClick = { vm.selectCollege(c) },
                        )
                    }
                }
            }
            if (college == null) return@LazyColumn
        }

        item("positioning") {
            ScnuNotice(text = college.positioning, tone = ScnuNoticeTone.Info)
        }

        // 选了专业且数据里有它的推荐：这一段排在学院推荐之前，因为它更精确。
        if (focus.isNotEmpty()) {
            item("focus-title") {
                ScnuSectionTitle(
                    title = "${vm.major?.name} 更偏向这些",
                    count = "${focus.size} 项",
                )
            }
            item("focus-list") {
                ScnuGroup {
                    focus.forEachIndexed { i, pick ->
                        if (i > 0) ScnuDivider()
                        CompetitionBlock(
                            competition = pick.competition,
                            tag = pick.competition.level,
                            accent = MaterialTheme.colorScheme.primary,
                            footer = pick.why,
                            onClick = { open(pick.competition.id) },
                        )
                    }
                }
            }
        }

        val recs = vm.recommendations()
        item("rec-title") {
            ScnuSectionTitle("学院推荐", count = "${recs.size} 项")
        }
        if (recs.isEmpty()) {
            item("rec-empty") {
                ScnuNotice(text = "这个学院还没有录入推荐赛事。", tone = ScnuNoticeTone.Warning)
            }
        } else {
            item("rec-list") {
                ScnuGroup {
                    recs.forEachIndexed { i, r ->
                        if (i > 0) ScnuDivider()
                        CompetitionBlock(
                            competition = r.competition,
                            tag = r.fit,
                            accent = fitAccent(r.fit),
                            footer = r.reason.ifBlank { cn.edu.sicnu.scnujw.core.competition.fitDescription(r.fit) },
                            onClick = { open(r.competition.id) },
                        )
                    }
                }
            }
        }

        if (college.notes.isNotBlank()) {
            item("notes") {
                ScnuNotice(text = college.notes, tone = ScnuNoticeTone.Info)
            }
        }
    }

    if (pickCollege) {
        ScnuOptionDialog(
            visible = true,
            title = "选择学院",
            options = vm.colleges().map {
                ScnuOption(
                    id = it.id,
                    label = it.name,
                    subtitle = "${it.campus} · ${it.majors.size} 个专业",
                )
            },
            selected = college?.id,
            onSelect = { id -> vm.selectCollege(vm.colleges().firstOrNull { it.id == id }) },
            onDismissRequest = { pickCollege = false },
        )
    }
    if (pickMajor) {
        ScnuOptionDialog(
            visible = true,
            title = "选择专业",
            options = listOf(ScnuOption(id = "", label = "不细分，看学院整体")) +
                majors.map {
                    ScnuOption(
                        id = it.id,
                        label = it.name,
                        subtitle = it.note.ifBlank { it.level },
                    )
                },
            selected = vm.major?.id ?: "",
            onSelect = { id ->
                vm.selectMajor(if (id.isEmpty()) null else majors.firstOrNull { it.id == id })
            },
            onDismissRequest = { pickMajor = false },
        )
    }
}

/* ─────────────────────────── 02 检索 ─────────────────────────── */

@Composable
private fun ExplorePane(vm: NavigatorViewModel, open: (String) -> Unit) {
    val list = vm.explore()
    Column(Modifier.fillMaxSize()) {
        ScnuTextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            label = "搜索",
            placeholder = "赛事名称、主办方或学科",
            modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScnuSpace.m),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            item {
                ScnuChip(
                    selected = vm.levelFilter == null && vm.subjectFilter == null,
                    onClick = {
                        vm.levelFilter = null
                        vm.subjectFilter = null
                    },
                    label = "全部",
                )
            }
            items(vm.levels(), key = { "lv-$it" }) { lv ->
                ScnuChip(
                    selected = vm.levelFilter == lv,
                    onClick = { vm.levelFilter = if (vm.levelFilter == lv) null else lv },
                    label = lv,
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScnuSpace.m),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            items(vm.subjects(), key = { "sj-$it" }) { s ->
                ScnuChip(
                    selected = vm.subjectFilter == s,
                    onClick = { vm.subjectFilter = if (vm.subjectFilter == s) null else s },
                    label = s,
                )
            }
        }
        Text(
            "共 ${list.size} 项",
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = ScnuSpace.m, end = ScnuSpace.m, top = ScnuSpace.xs),
        )

        if (list.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = "没有匹配的赛事",
                    body = "换个关键词，或清空级别 / 学科筛选。",
                    actionLabel = "清空筛选",
                    onAction = {
                        vm.query = ""
                        vm.levelFilter = null
                        vm.subjectFilter = null
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = ScnuSpace.xs,
                    bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                ),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                items(list, key = { it.id }) { c ->
                    ScnuGroup {
                        ScnuRow(
                            title = c.displayName,
                            summary = buildString {
                                append(c.level)
                                c.subjects.firstOrNull()?.let { append(" · $it") }
                                c.registration?.end?.takeIf { it.isNotBlank() }
                                    ?.let { append(" · 报名至 $it") }
                            },
                            trailing = {
                                if (c.isClause) {
                                    ScnuBadge(text = "条款", tone = ScnuBadgeTone.Neutral)
                                } else {
                                    ChevronRight()
                                }
                            },
                            onClick = { open(c.id) },
                            enabled = !c.isClause,
                        )
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 03 赛程 ─────────────────────────── */

@Composable
private fun TimelinePane(vm: NavigatorViewModel, open: (String) -> Unit) {
    val list = vm.timeline()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        item("hint") {
            ScnuNotice(
                text = "按报名开始日排序，只列出已公布日期的赛事。标「预计」的时间来自通知推算，可能调整。",
                tone = ScnuNoticeTone.Info,
            )
        }
        items(list, key = { "tl-${it.id}" }) { c ->
            val reg = c.registration
            ScnuGroup {
                ScnuRow(
                    title = c.displayName,
                    summary = buildString {
                        append(reg?.start?.ifBlank { "日期未定" } ?: "日期未定")
                        reg?.end?.takeIf { it.isNotBlank() }?.let { append(" → $it") }
                        dateStatusLabel(reg?.status.orEmpty())
                            .takeIf { it.isNotBlank() }?.let { append(" · $it") }
                    },
                    trailing = { ScnuBadge(text = c.level, tone = ScnuBadgeTone.Accent) },
                    onClick = { open(c.id) },
                )
            }
        }
    }
}
