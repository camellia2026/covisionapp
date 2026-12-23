package cn.edu.sicnu.scnujw.ui.scores

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.RetakeHiddenStore
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.withoutBottom
import cn.edu.sicnu.scnujw.ui.common.CourseDetailSheet
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.HIDE_LOCAL
import cn.edu.sicnu.scnujw.ui.common.RESTORE_HIDDEN
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPaneHeading
import cn.edu.sicnu.scnujw.ui.common.ScnuSideListRow
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.fmtCredit
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 学期下拉里「全部学期」的哨兵值（与教务下拉的 -1 一致） */
private const val ALL_TERMS = "-1"

/** 学期名里的学年段（2025-2026学年度第二学期） */
private val TermYearPattern = Regex("""(\d{4})\s*[-–—]\s*(\d{4})""")

/** 选择弹层的学年分组标题：优先取学期名，其次 5 位学期码前两位（25262 → 2025） */
private fun termYearGroup(code: String, label: String): String? {
    TermYearPattern.find(label)?.let { m ->
        return "${m.groupValues[1]}-${m.groupValues[2]}学年"
    }
    val yy = if (code.length == 5) code.take(2).toIntOrNull() else null
    return yy?.let { "${2000 + it}-${2001 + it}学年" }
}

class ScoresViewModel : ViewModel() {
    var rows by mutableStateOf<List<ScoreRow>>(emptyList())
        private set
    var source by mutableStateOf("")
    var loaded by mutableStateOf(false)     // 已完成一次上屏（缓存或网络）
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** 最近一次联网刷新的结果：null=本次不是联网刷新，true/false=成功/失败（供角标「已更新」判定） */
    var lastRefreshOk by mutableStateOf<Boolean?>(null)
        private set

    /** 无缓存时的致命错误分类（登录失效/无网/校园网/服务端）；有缓存时只给 notice */
    var issue by mutableStateOf<DataIssue?>(null)
        private set
    /** 有缓存时的降级提示：刷新失败原因 + 显示的是上次缓存 */
    var notice by mutableStateOf<String?>(null)
        private set

    /** 入学年份（学号前四位与年级取较早者）：只读缓存，用于裁剪学期下拉；null=未知不过滤 */
    var grade by mutableStateOf<Int?>(null)
        private set

    /** 用户在「只看需重修」里手动删掉的课程（本机隐藏，不动教务数据） */
    var hiddenRetake by mutableStateOf<Set<String>>(emptySet())
        private set

    fun hideRetake(ctx: Context, key: String) {
        RetakeHiddenStore.hide(ctx, key)
        hiddenRetake = RetakeHiddenStore.read(ctx)
    }

    fun restoreHiddenRetake(ctx: Context) {
        RetakeHiddenStore.restoreAll(ctx)
        hiddenRetake = emptySet()
    }

    /**
     * 缓存优先：有缓存立即上屏；自动联网只在「无缓存」或「缓存不是今天」时发生，
     * 同一天内进入页面不再自动打网络（force=true 为手动刷新，始终拉取）。
     */
    fun load(ctx: Context, force: Boolean = false) {
        error = null
        issue = null
        notice = null
        viewModelScope.launch(Dispatchers.IO) {
            // 入学年份只读本地缓存，不新增网络请求
            grade = ScoreCache.enrollmentYear(ctx)
            hiddenRetake = RetakeHiddenStore.read(ctx)
            val cached = ScoreCache.readElectScores(ctx)
            if (cached != null) {
                apply(cached.data, ScoreCache.dailyLabel(cached.fetchedAt))
                if (!force && !ScoreCache.needDailyRefresh(cached.fetchedAt)) return@launch
            }
            refreshing = true
            lastRefreshOk = null
            try {
                val html = JwClient.queryAllElectScores().html()
                val parsed = ScoreParser.parse(html).first
                val total = ScoreParser.totalCount(html)
                when {
                    // 分页/回发不完整（如只拿到第一页 10 条）：不写缓存，明确报错，绝不顶掉全量
                    parsed.isNotEmpty() && total != null && parsed.size < total -> {
                        error = "成绩分页不完整（${parsed.size}/$total 条），本次结果未保存。请稍后重试。"
                        lastRefreshOk = false
                        if (cached == null) issue = DataIssue.SERVER
                        else notice = staleNotice("成绩分页不完整")
                    }
                    parsed.isNotEmpty() -> {
                        ScoreCache.writeElectScores(ctx, parsed)
                        apply(parsed, DATA_SOURCE_LIVE)
                        lastRefreshOk = true
                    }
                    // 表在但无行，或新生页只有学期下拉没有成绩表 = 正常空态（大一上常见）
                    ScoreParser.hasScorePage(html) -> {
                        if (cached == null) {
                            apply(emptyList(), DATA_SOURCE_LIVE)
                            lastRefreshOk = true
                        } else {
                            // 教务这次返回空表但屏幕仍保留旧缓存：不对外宣称「已更新」
                            lastRefreshOk = false
                            notice = staleNotice("教务没有返回成绩记录")
                        }
                    }
                    // 页面骨架都不存在 = 结构异常/半渲染，不能伪装成「没有查到成绩记录」
                    else -> {
                        // 诊断事件：只写页面路径与结论，HTML 由 JwClient 的 http 记录负责
                        cn.edu.sicnu.scnujw.core.diag.Diag.recordEvent(
                            "parse",
                            "选课成绩页结构异常：找不到成绩表（${JwClient.ELECT_SCORE}）",
                        )
                        error = "成绩读取失败，请稍后重试。"
                        lastRefreshOk = false
                        if (cached == null) issue = DataIssue.SERVER
                        else notice = staleNotice("教务页面结构异常")
                    }
                }
            } catch (e: Exception) {
                // 协程取消必须原样抛出，不能当成普通失败吞掉
                if (e is CancellationException) throw e
                // 有缓存则降级显示缓存；无缓存时区分登录失效/无网/校园网/服务端
                val kind = dataIssueOf(e)
                if (cached == null) {
                    issue = kind
                    error = "成绩暂时读不到。" + networkHint(e)
                } else {
                    notice = staleNotice(dataIssueShort(kind))
                }
                lastRefreshOk = false
            } finally {
                refreshing = false
            }
        }
    }

    private fun apply(r: List<ScoreRow>, src: String) {
        rows = r; source = src; loaded = true
    }
}

/** 成绩页子页：同 Screen 内切换；initialTab="usual" 从"我的"直达平时成绩 */
private enum class ScoreTab(val label: String) { ELECT("成绩"), USUAL("平时成绩") }

@Composable
fun ScoresScreen(
    initialTab: String = "",
    vm: ScoresViewModel = viewModel(),
    nav: NavController? = null,
) {
    var tabName by rememberSaveable {
        mutableStateOf(if (initialTab == "usual") ScoreTab.USUAL.name else ScoreTab.ELECT.name)
    }
    // 筛选状态提到 Screen 层：切到「平时成绩」再切回来时不丢失（子页离开组合会丢弃内部 rememberSaveable）
    var selectedTerm by rememberSaveable { mutableStateOf(ALL_TERMS) }
    var onlyRetake by rememberSaveable { mutableStateOf(false) }
    val tab = ScoreTab.valueOf(tabName)

    ScnuPage(title = "成绩", wideMaxWidth = 1100.dp) { padding ->
        // 底栏是浮层：底部让位放进列表的 contentPadding，内容才会从栏下穿过。
        // 这两页的筛选行是固定的，内容不会从顶栏下穿过；顶部让位仍用布局内边距。
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding.withoutBottom(LocalLayoutDirection.current))
                .padding(top = LocalScnuTopBarInset.current + ScnuSpace.xxs),
        ) {
            // ── 子页切换；手动刷新并入数据源角标 ──
            ScnuSegmented(
                options = ScoreTab.entries,
                selected = tab,
                onSelect = { tabName = it.name },
                label = { it.label },
                modifier = Modifier.padding(
                    start = ScnuGeometry.PageMargin,
                    end = ScnuGeometry.PageMargin,
                    top = ScnuSpace.xs,
                    bottom = ScnuSpace.xs,
                ),
            )
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (tab == ScoreTab.USUAL) {
                    UsualScoreScreen(nav = nav)
                } else {
                    ElectScorePage(
                        vm = vm,
                        selectedTerm = selectedTerm,
                        onlyRetake = onlyRetake,
                        onSelectTerm = { selectedTerm = it },
                        onToggleRetake = { onlyRetake = it },
                        nav = nav,
                    )
                }
            }
        }
    }
}

@Composable
private fun ElectScorePage(
    vm: ScoresViewModel,
    selectedTerm: String,
    onlyRetake: Boolean,
    onSelectTerm: (String) -> Unit,
    onToggleRetake: (Boolean) -> Unit,
    nav: NavController? = null,
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (!vm.loaded) vm.load(ctx) }
    // 回到前台且缓存不是今天时静默复检（页面自己的 load 会判断是否联网）
    ScnuResumeRefresh { if (vm.loaded) vm.load(ctx) }

    // ── 筛选：学期（默认全部）+ 只看需重修（状态在 ScoresScreen 层，切 tab 不丢）──
    var termDialogOpen by remember { mutableStateOf(false) }

    // 学期选项来自已上屏的记录；这些学期都有真实成绩，作为 recordTerms 传入后
    // 即使入学年份更大也绝不隐藏有记录的学期（宁可多显示，不可藏真实数据）
    val termOptions = remember(vm.rows, vm.grade) {
        val labels = vm.rows.filter { it.term.isNotBlank() }
            .associate { it.term to it.termLabel }
        ScoreParser.filterTerms(labels, vm.grade, labels.keys).toList()
            .sortedByDescending { it.first }
    }
    // 刷新后原选中学期可能已不存在：回落到全部学期
    LaunchedEffect(termOptions) {
        if (selectedTerm != ALL_TERMS && termOptions.none { it.first == selectedTerm }) {
            onSelectTerm(ALL_TERMS)
        }
    }
    val activeTerm = if (selectedTerm != ALL_TERMS && termOptions.any { it.first == selectedTerm }) {
        selectedTerm
    } else ALL_TERMS

    // 选择弹层的候选项：「全部学期」固定置顶，其余按学期分组（学年小标题）
    val termScnuOptions = remember(termOptions) {
        buildList {
            add(ScnuOption(id = ALL_TERMS, label = "全部学期"))
            termOptions.forEach { (code, label) ->
                add(ScnuOption(id = code, label = label, group = termYearGroup(code, label)))
            }
        }
    }

    // 需重修列表：用户手动隐藏（本机移除）的不再出现；key 与隐藏集合一致
    val retakeRows = remember(vm.rows, vm.hiddenRetake) {
        ScoreParser.needRetakeRows(vm.rows)
            .filterNot { it.code.ifBlank { it.name } in vm.hiddenRetake }
    }
    val filtered = remember(vm.rows, activeTerm, onlyRetake, retakeRows) {
        when {
            onlyRetake -> retakeRows          // 需重修忽略学期分组，平铺
            activeTerm == ALL_TERMS -> vm.rows
            else -> vm.rows.filter { it.term == activeTerm }
        }
    }
    // 学期分组只在普通视图使用（需重修视图按课程代码去重后平铺）
    val grouped = remember(filtered, onlyRetake) {
        if (onlyRetake) emptyMap()
        else filtered.groupBy { it.term }.toSortedMap(compareByDescending { it })
    }
    // GPA 汇总卡跟随学期筛选：全部=summary(全部)，指定学期=termSummary；无行不显示
    val card: GpaCard? = remember(filtered, activeTerm, onlyRetake) {
        if (onlyRetake || filtered.isEmpty()) {
            null
        } else {
            val s = ScoreParser.summary(filtered)
            GpaCard(
                gpa = if (activeTerm == ALL_TERMS) s.gpa else ScoreParser.termSummary(filtered),
                credits = s.credits,
                count = s.count,
                retakeCount = s.retakeCount,
                termScoped = activeTerm != ALL_TERMS,
            )
        }
    }
    // 点击成绩行 → 执行计划详情
    var detailRow by remember { mutableStateOf<ScoreRow?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(activeTerm, onlyRetake) {
        if (filtered.isNotEmpty()) listState.scrollToItem(0)
    }

    // 平板：左栏学期导航（P1-lite 主从），右栏 GPA + 成绩行。
    val twoPane = rememberTwoPane()
    val termCounts = remember(vm.rows) { vm.rows.groupingBy { it.term }.eachCount() }

    // 右侧正文（GPA 墨面 + 筛选行 + 状态 / 列表）。抽成 lambda 而不是直接写在 split 的
    // right 里，是为了手机端能**整宽**画它 —— 见下面 if (twoPane) 处的注释。
    val body: @Composable ColumnScope.() -> Unit = {
        // ── GPA 墨面：全页唯一的大数字 ──
        if (card != null) {
            GpaInkPanel(card, vm.source, vm.refreshing, vm.lastRefreshOk == true) {
                vm.load(ctx, force = true)
            }
        }
        // ── 工具行：学期与重修同一条，学期只出现一次 ──
        if (!twoPane && vm.loaded && vm.rows.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = ScnuGeometry.PageMargin, end = ScnuGeometry.PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 学期按钮贴左：容器限宽后长学期名在按钮内省略，「恢复已隐藏」/重修 chip 不会被挤扁
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    ScnuPickerChip(
                        value = if (activeTerm == ALL_TERMS) "全部"
                        else (termOptions.firstOrNull { it.first == activeTerm }?.second
                            ?: "全部"),
                        label = "学期",
                        onClick = { termDialogOpen = true },
                    )
                }
                if (vm.hiddenRetake.isNotEmpty()) {
                    ScnuPrimaryButton(
                        text = RESTORE_HIDDEN,
                        onClick = { vm.restoreHiddenRetake(ctx) },
                        variant = ScnuButtonVariant.Text,
                    )
                }
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuChip(
                    selected = onlyRetake,
                    onClick = { onToggleRetake(!onlyRetake) },
                    label = "重修",
                )
            }
            ScnuOptionDialog(
                visible = termDialogOpen,
                title = "选择学期",
                options = termScnuOptions,
                selected = activeTerm,
                onSelect = { onSelectTerm(it) },
                onDismissRequest = { termDialogOpen = false },
                emptyText = "没有匹配的学期",
            )
        }

        // 刷新失败但仍有缓存：降级提示，不把页面变成错误页
        ScnuNotice(
            text = vm.notice,
            tone = ScnuNoticeTone.Warning,
            modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
        )

        when {
            vm.issue != null -> {
                val issue = vm.issue ?: DataIssue.SERVER
                val copy = issueCopy(issue, subject = "成绩")
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = copy.title,
                        body = copy.body,
                        isError = copy.isError,
                        actionLabel = copy.action,
                        onAction = {
                            if (issue == DataIssue.AUTH_EXPIRED && nav != null) {
                                nav.navigate("auth?system=zf&mode=reauth&ret=profile")
                            } else {
                                vm.load(ctx, force = true)
                            }
                        },
                    )
                }
            }
            !vm.loaded -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = "正在加载成绩",
                    body = "首次进入需要从教务系统拉取全部学期记录。",
                    loading = true,
                )
            }
            vm.rows.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = "本学期暂无成绩",
                    actionLabel = "刷新",
                    onAction = { vm.load(ctx, force = true) },
                )
            }
            filtered.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                // 数据页空态：标题 + 正文 + 一个动作，不写「下一步」提示行（§3.2）
                if (onlyRetake) {
                    ScnuStateView(
                        title = "没有需要重修的课程",
                        body = "所有课程都已通过，或没有未通过的记录。",
                        actionLabel = "查看全部",
                        onAction = { onToggleRetake(false) },
                    )
                } else {
                    ScnuStateView(
                        title = "该学期没有成绩记录",
                        body = "这个学期还没有录入成绩。",
                        actionLabel = "查看全部",
                        onAction = { onSelectTerm(ALL_TERMS) },
                    )
                }
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = listState,
                contentPadding = PaddingValues(
                    top = ScnuSpace.xxs,
                    bottom = ScnuSpace.l + LocalScnuNavBarInset.current,
                ),
            ) {
                if (onlyRetake) {
                    // 需重修视图：按课程代码去重后平铺，每门课一行；右滑隐藏（本机移除）
                    item(key = "retake") {
                        ScnuGroup(pageMargin = true) {
                            retakeRows.forEachIndexed { index, r ->
                                if (index > 0) ScnuDivider()
                                // 稳定的 key：隐藏一行后其余行的滑动状态不会串到新行上
                                key("${r.term}|${r.code}|${r.name}") {
                                    SwipeToHideRetake(
                                        onHide = { vm.hideRetake(ctx, r.code.ifBlank { r.name }) },
                                    ) {
                                        // 平铺后没有学期分组标题，行内补学期名
                                        ScoreItemRow(r, showTerm = true) { detailRow = r }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    grouped.forEach { (_, list) ->
                        item(key = "g_${list.first().term}") {
                            val termGpa = remember(list) { ScoreParser.termSummary(list) }
                            ScnuGroup(pageMargin = true, title = list.first().termLabel,
                                headerAction = {
                                    Text(
                                        buildString {
                                            append("${list.size} 门")
                                            if (termGpa != null) append("  学期绩点 ${"%.2f".format(termGpa)}")
                                        },
                                        style = ScnuType.Caption,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                },
                            ) {
                                list.forEachIndexed { index, r ->
                                    if (index > 0) ScnuDivider()
                                    ScoreItemRow(r) { detailRow = r }
                                }
                            }
                        }
                    }
                    item(key = "footer") {
                        Text(
                            "共 ${filtered.size} 门",
                            style = ScnuType.Description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = ScnuGeometry.PageMargin,
                                top = ScnuSpace.s,
                                bottom = ScnuSpace.xs,
                            ),
                        )
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (twoPane) {
            ScnuResizableSplit(
                id = "scores",
                // 学期名不长，左栏用比例而不是固定 248dp：1024 宽的平板上按比例更省地方，
                // 2560 宽时也不会留下 248dp 之外的一条空白。
                defaultFraction = 0.22f,
                minFraction = 0.16f,
                maxFraction = 0.38f,
                // 2.2.22 修：手机端以前也走这里。ScnuResizableSplit 恒按比例切两栏，
                // 而那时左栏内容是空的 —— 空盒子照样吃掉 22% 宽度，再加中间 16dp 拖拽热区，
                // 右侧内容只剩约 78% 且整块右移，表现就是「屏幕显示不全」。
                // 其他分栏页（PlazaScreen / HomeScreen / ProfileScreen）都是 if (twoPane) 包住的。
                left = {
                    ScoreTermPane(
                        terms = termOptions,
                        counts = termCounts,
                        total = vm.rows.size,
                        active = activeTerm,
                        onlyRetake = onlyRetake,
                        hiddenCount = vm.hiddenRetake.size,
                        onSelect = onSelectTerm,
                        onToggleRetake = onToggleRetake,
                        onRestore = { vm.restoreHiddenRetake(ctx) },
                        modifier = Modifier.fillMaxSize(),
                    )
                },
                right = { Column(Modifier.fillMaxSize()) { body() } },
            )
        } else {
            Column(Modifier.fillMaxSize()) { body() }
        }

        detailRow?.let { r ->
            CourseDetailSheet(
                courseName = r.name,
                term = r.term,
                courseCode = r.code,
                onDismiss = { detailRow = null },
            )
        }
    }
}

/**
 * 平板左栏：学期导航 + 筛选。
 *
 * 学期名在 248dp 里放不下全称，拆成「学年 / 学期」两行；「全部学期」常驻在最上面，
 * 与手机端下拉里第一项一致。右键（`onToggleRetake`）放在同一栏，右栏只留数据。
 */
@Composable
private fun ScoreTermPane(
    terms: List<Pair<String, String>>,
    counts: Map<String, Int>,
    total: Int,
    active: String,
    onlyRetake: Boolean,
    hiddenCount: Int,
    onSelect: (String) -> Unit,
    onToggleRetake: (Boolean) -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        ScnuPaneHeading(
            title = "学期",
            count = if (terms.isEmpty()) null else "${terms.size} 个",
        )
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = ScnuSpace.l),
        ) {
            item(key = "all") {
                ScnuSideListRow(
                    title = "全部学期",
                    selected = active == ALL_TERMS,
                    trailing = "$total 门",
                    onClick = { onSelect(ALL_TERMS) },
                )
            }
            items(terms.size, key = { terms[it].first }) { i ->
                val (code, label) = terms[i]
                ScnuSideListRow(
                    title = termYearLine(label),
                    subtitle = termSeasonLine(label),
                    selected = active == code,
                    trailing = "${counts[code] ?: 0} 门",
                    onClick = { onSelect(code) },
                )
            }
            item(key = "filter-title") {
                Spacer(Modifier.height(ScnuSpace.s))
                ScnuPaneHeading(title = "筛选")
            }
            item(key = "retake") {
                ScnuSideListRow(
                    title = "只看需重修",
                    selected = onlyRetake,
                    onClick = { onToggleRetake(!onlyRetake) },
                )
            }
            if (hiddenCount > 0) {
                item(key = "restore") {
                    ScnuSideListRow(
                        title = "恢复已隐藏",
                        selected = false,
                        trailing = "$hiddenCount",
                        onClick = onRestore,
                    )
                }
            }
        }
    }
}

/** 学年行：「2025-2026学年度第二学期」→「2025-2026」。 */
private fun termYearLine(label: String): String =
    TermYearPattern.find(label)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" } ?: label

/** 学期行：识别不出「第X学期」时返回空串（副标题不占位）。 */
private fun termSeasonLine(label: String): String = when {
    label.contains("第一学期") -> "第一学期"
    label.contains("第二学期") -> "第二学期"
    label.contains("第三学期") -> "第三学期"
    else -> ""
}

/** GPA 卡展示数据：gpa=null 表示该范围没有可加权绩点（显示「—」） */
private data class GpaCard(
    val gpa: Double?,
    val credits: Double,
    val count: Int,
    val retakeCount: Int,
    val termScoped: Boolean,
)

/** GPA 墨面：全页唯一大数字；右侧数据源可点刷新。 */
@Composable
private fun GpaInkPanel(
    card: GpaCard,
    source: String,
    refreshing: Boolean,
    refreshOk: Boolean,
    onRefresh: () -> Unit,
) {
    ScnuInkPanel(
        modifier = Modifier.padding(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xs,
        ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (card.termScoped) "学期绩点" else "平均绩点",
                style = ScnuType.Description,
                color = ScnuInk.Panel.Secondary,
            )
            Spacer(Modifier.weight(1f))
            InkSourceAction(source, refreshing, refreshOk, onRefresh)
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            card.gpa?.let { "%.2f".format(it) } ?: "—",
            style = ScnuType.DataDisplay,
            color = ScnuInk.Panel.Accent,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            buildString {
                append("已获 ${fmtCredit(card.credits)} 学分  ${card.count} 门")
                if (card.retakeCount > 0) append("  重修按最高成绩计")
            },
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 墨面内的数据源行：圆点 + 文案 + 刷新图标；点它 = 强制刷新。 */
@Composable
private fun InkSourceAction(
    source: String,
    refreshing: Boolean,
    success: Boolean,
    onRefresh: () -> Unit,
) {
    if (source.isBlank()) return
    var justUpdated by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing, success) {
        if (!refreshing && success) {
            justUpdated = true
            delay(1_800)
            justUpdated = false
        }
    }
    val label = when {
        refreshing -> "更新中…"
        justUpdated -> "已更新"
        else -> source
    }
    val dot = if (source == DATA_SOURCE_LIVE) ScnuInk.Panel.Accent else ScnuInk.Panel.Secondary
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .clickable(enabled = !refreshing, role = Role.Button, onClick = onRefresh)
            .padding(horizontal = ScnuSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(ScnuSpace.xxs))
        Text(label, style = ScnuType.Caption, color = ScnuInk.Panel.Secondary, maxLines = 1)
        Spacer(Modifier.width(ScnuSpace.xxs))
        Icon(
            Icons.Filled.Refresh,
            contentDescription = "更新数据",
            tint = ScnuInk.Panel.Secondary,
            modifier = Modifier.size(12.dp),
        )
    }
}

/**
 * 需重修行：右滑露出隐藏滑块，松手即从本机隐藏（云端数据不动）。
 * 只改本地「只看需重修」视图，不改教务数据；隐藏后可用筛选行的「恢复已隐藏」找回。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToHideRetake(onHide: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val state = rememberSwipeToDismissBoxState(
        // 滑动手势的语义是「本机隐藏」，不是删除教务成绩；标签与读屏文案同批改，勿回退为「删除」
        confirmValueChange = { v ->
            if (v == SwipeToDismissBoxValue.StartToEnd) {
                onHide()
                true
            } else false
        },
    )
    // LazyColumn 会按 key 恢复被隐藏行的 dismiss 状态；恢复显示后必须回到未滑动位置
    LaunchedEffect(Unit) {
        if (state.currentValue != SwipeToDismissBoxValue.Settled) {
            state.snapTo(SwipeToDismissBoxValue.Settled)
        }
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromEndToStart = false,
        backgroundContent = {
            Row(
                Modifier
                    .fillMaxSize()
                    .background(cs.errorContainer)
                    .padding(horizontal = ScnuGeometry.PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Delete, contentDescription = HIDE_LOCAL, tint = cs.error)
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(HIDE_LOCAL, style = ScnuType.Label, color = cs.error)
            }
        },
    ) { content() }
}

/** 成绩行（64dp）：课名 + 学分/类别/学期；尾部成绩与绩点。挂科行整行 ErrorSoft。 */
@Composable
private fun ScoreItemRow(r: ScoreRow, showTerm: Boolean = false, onClick: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val failed = r.failed
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (failed) Modifier.background(cs.errorContainer) else Modifier),
    ) {
        if (failed) {
            // 唯一允许的左侧色条：它是错误状态，不是装饰
            Box(Modifier.width(3.dp).fillMaxHeight().background(cs.error))
        }
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 64.dp)
                .padding(
                    start = if (failed) 13.dp else ScnuGeometry.CardInset,
                    end = ScnuGeometry.CardInset,
                    top = 10.dp,
                    bottom = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        r.name,
                        style = ScnuType.RowTitle,
                        color = if (failed) cs.error else cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (r.retake) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge("重修", tone = ScnuBadgeTone.Accent)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(
                        // 平铺视图（需重修）没有学期分组标题，行内补学期名
                        if (showTerm) r.termLabel else "",
                        categoryShort(r.category),
                        "${fmtCredit(r.credit)} 学分",
                        r.teacher,
                    ).filter { it.isNotBlank() }.joinToString("  "),
                    style = ScnuType.RowSummary,
                    color = if (failed) cs.error else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(ScnuSpace.m))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    r.scoreText,
                    style = ScnuType.DataValue,
                    color = if (failed) cs.error else cs.onSurface,
                    maxLines = 1,
                )
                r.gpa?.let {
                    Text(
                        "绩点 %.1f".format(it),
                        style = ScnuType.Caption,
                        color = if (failed) cs.error else cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 课程分类短名："自主发展课程-必修课"→"自主发展必修"，元信息行不溢出 */
private fun categoryShort(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return t
    val head = t.substringBefore('-').removeSuffix("课程")
    val tail = t.substringAfter('-', "").removeSuffix("课")
    return if (tail.isEmpty()) head else "$head$tail"
}
