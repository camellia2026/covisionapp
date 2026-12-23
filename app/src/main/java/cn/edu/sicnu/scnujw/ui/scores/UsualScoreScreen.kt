package cn.edu.sicnu.scnujw.ui.scores

import android.content.Context
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.UsualProgress
import cn.edu.sicnu.scnujw.core.jw.UsualRepository
import cn.edu.sicnu.scnujw.core.jw.UsualScoreCourse
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.NETWORK_HINT
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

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

/**
 * 平时成绩失败提示的唯一出口（COPY_TRIM_PLAN §B 成绩行）：
 * 各分支不再手拼网络提示，统一走 [networkHint] + 重试动作；无法归因到具体异常时用公共 [NETWORK_HINT]。
 */
private fun usualScoreError(e: Throwable?): String =
    "平时成绩暂时读不到。" + (e?.let(::networkHint) ?: NETWORK_HINT)

/** 缓存标签（MM-dd HH:mm）→ 新鲜度胶囊入参；解析失败只显示「缓存」不显示时间。 */
private val CachedLabelPattern = Regex("""(\d{2})-(\d{2}) (\d{2}):(\d{2})""")

private fun sourceFreshness(source: String): ScnuFreshness = when {
    source.isBlank() -> ScnuFreshness.Updated
    source == DATA_SOURCE_LIVE -> ScnuFreshness.Live
    else -> ScnuFreshness.Cached
}

private fun sourceMillis(source: String): Long? {
    val m = CachedLabelPattern.find(source) ?: return null
    // 2 月 29 日等日期在非闰年会抛异常：解析失败就只显示「缓存」，不冒崩溃风险
    return runCatching {
        val now = LocalDateTime.now()
        var at = LocalDateTime.of(
            now.year,
            m.groupValues[1].toInt(),
            m.groupValues[2].toInt(),
            m.groupValues[3].toInt(),
            m.groupValues[4].toInt(),
        )
        // 跨年缓存（12 月缓存、1 月查看）按上一年还原
        if (at.isAfter(now)) at = at.minusYears(1)
        at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

class UsualScoreViewModel : ViewModel() {
    /** 已上屏的课程（全部已加载学期）：学期切换只做本地过滤，绝不联网 */
    private var allCourses by mutableStateOf<List<UsualScoreCourse>>(emptyList())

    /** 入学年级：只读缓存（学生信息卡 → 平时成绩页头），用于裁剪学期下拉；null=未知不过滤 */
    private var grade by mutableStateOf<Int?>(null)

    var terms by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** 当前筛选中：-1 = 全部学期（默认） */
    var currentTerm by mutableStateOf("-1")
        private set

    var loaded by mutableStateOf(false)     // 已完成一次上屏（缓存或网络）
        private set
    var source by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** 最近一次联网刷新的结果：供角标「已更新」判定（null=未联网） */
    var lastRefreshOk by mutableStateOf<Boolean?>(null)
        private set

    /** 已加载学期 / 目标学期 / 本次失败学期：界面用它们显示补齐进度 */
    var loadedTerms by mutableStateOf<Set<String>>(emptySet())
        private set
    var targetTerms by mutableStateOf<Set<String>>(emptySet())
        private set
    var failedTerms by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 部分完成时的非阻塞提示（未补齐/有失败） */
    var partialNotice by mutableStateOf<String?>(null)
        private set

    /** 无任何数据时的致命错误分类（登录失效/无网/校园网/服务端） */
    var issue by mutableStateOf<DataIssue?>(null)
        private set

    private var loadJob: Job? = null
    private var loadGen = 0

    /** 学期切换：纯本地过滤，不发起任何网络请求 */
    fun selectTerm(term: String) {
        currentTerm = term
    }

    /** 该学期是否已经加载（-1 = 全部学期视图，始终可用） */
    fun isTermLoaded(term: String): Boolean = term == "-1" || term in loadedTerms

    /** 当前本学期视图：有平时成绩的在前；同组按学期码倒序、课程名 */
    fun visibleCourses(): List<UsualScoreCourse> =
        (if (currentTerm == "-1") allCourses else allCourses.filter { it.term == currentTerm })
            .sortedWith(
                compareBy<UsualScoreCourse> { if (it.empty) 1 else 0 }
                    .thenByDescending { it.term }
                    .thenBy { it.name },
            )

    /**
     * 缓存态优先 + 分学期增量同步：
     *  - 有缓存 = 缓存态：进入页面只读磁盘立刻上屏，不自动联网、不显示刷新条；
     *  - 只有「完全无缓存」的初次加载或角标手动刷新（force=true）才 sync；
     *  - 联网时每个学期独立成败（缺哪个补哪个），先默认学期再逐个历史学期上屏；
     *  - 离页 [cancel] 只丢当前学期，已完成学期保留在分学期文件；再次进入是缓存态，补齐需手动刷新；
     *  - force=true 重拉全部目标学期（已有缓存继续留在屏幕上）。
     */
    fun load(ctx: Context, force: Boolean = false) {
        if (loadJob?.isActive == true) return
        val gen = ++loadGen
        error = null
        partialNotice = null
        issue = null
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                grade = ScoreCache.enrollmentYear(ctx)

                // ★ 不可回退的规则：有缓存 = 缓存态；进入页面不自动联网，只有「完全无缓存」的
                //   初次加载或角标手动刷新（force=true）才允许 sync。别把这里改回无条件 sync：
                //   设备没有校园网时，先出现的会是整页「正在加载平时成绩」，要等所有目标学期
                //   逐个超时后缓存才上屏。缓存态下 refreshing 保持 false，因此不出刷新条，
                //   下拉里也不会出现「还有 N 个学期加载中…」。
                val cached = UsualRepository.readCache(ctx)
                if (cached != null) {
                    applyProgress(cached)
                    loaded = true
                    // 本次没有联网：角标不算「已更新」，也不该残留错误/部分完成提示
                    lastRefreshOk = null
                    issue = null
                    partialNotice = null
                    // 兜底：applyProgress 在 loadedTerms 为空时会给空串，角标会整块消失；
                    // 用缓存时间兜底，保证手动刷新入口始终可见可点
                    if (source.isBlank()) source = ScoreCache.dailyLabel(cached.latestFetchedAt)
                    if (!force) return@launch
                }

                // 只有「无缓存初次加载」或 force=true 才走到这里；force 时缓存已在上面上屏
                refreshing = true
                lastRefreshOk = null
                // 换号保护：启动时记下归属学号，落盘前再比一次；变了就丢弃本次结果
                val owner = ScoreCache.profileCode(ctx)
                val result = UsualRepository.sync(
                    ctx = ctx,
                    force = force,
                    beforeWrite = { owner == null || owner == ScoreCache.profileCode(ctx) },
                ) { progress ->
                    if (gen == loadGen) applyProgress(progress)
                }
                if (gen != loadGen) return@launch
                if (result == null) {
                    // 仍返回 null 的只剩「换号保护触发」与「无缓存且页面结构异常但没抛异常」
                    // （UsualRepository 的 fallback == null && lastError == null 分支）；外部取消是抛
                    // CancellationException，不会走到这里。网络与登录失败都带着 error 返回空页
                    // （否则 AuthExpiredException 会被降级成 SERVER，「去验证」不可达）。这里只兜底，
                    // 避免页面停在加载态。
                    if (allCourses.isEmpty()) {
                        issue = DataIssue.SERVER
                        // 该分支没有可归因的异常（换号保护/页面结构异常），走同一出口
                        error = usualScoreError(null)
                        loaded = true
                    }
                    lastRefreshOk = false
                    return@launch
                }
                applyProgress(result)
                lastRefreshOk = result.complete && result.failedTerms.isEmpty() && result.fromNetwork
                if (allCourses.isEmpty() && result.error != null) {
                    issue = dataIssueOf(result.error)
                    error = usualScoreError(result.error)
                    loaded = true
                }
                val reason = result.error?.let { dataIssueShort(dataIssueOf(it)) }
                // 无数据且已落整页错误面板时不再叠加 partialNotice，否则错误面板上方会多一条
                // 「还有 N 个学期未加载」的重复提示；有数据时仍提示部分学期失败/缺失。
                partialNotice = if (issue != null) null else when {
                    result.pendingTerms > 0 ->
                        "还有 ${result.pendingTerms} 个学期未加载" +
                            (reason?.let { "（$it）" } ?: "")
                    result.failedTerms.isNotEmpty() ->
                        "有 ${result.failedTerms.size} 个学期加载失败" +
                            (reason?.let { "（$it）" } ?: "")
                    else -> null
                }
            } catch (e: Exception) {
                // 协程取消必须原样抛出，不能当成普通失败吞掉
                if (e is CancellationException) throw e
                Log.w("UsualScore", "同步失败: ${e.javaClass.simpleName}: ${e.message}")
                val kind = dataIssueOf(e)
                if (allCourses.isEmpty()) {
                    issue = kind
                    error = usualScoreError(e)
                    loaded = true
                } else {
                    partialNotice = "同步中断：${dataIssueShort(kind)}；已加载的学期已保留"
                }
                lastRefreshOk = false
            } finally {
                if (gen == loadGen) {
                    refreshing = false
                    loadJob = null
                }
            }
        }
    }

    /** 离页/切走「平时成绩」tab：取消当前学期的请求，已完成学期保留 */
    fun cancel() {
        loadGen++
        loadJob?.cancel()
        loadJob = null
        refreshing = false
    }

    private fun applyProgress(p: UsualProgress) {
        allCourses = p.page.courses
        // 下拉只列已加载学期：未加载的学期不显示「暂无平时成绩」，避免误导
        val loadedMap = p.page.termMap.filterKeys { it in p.loadedTerms }
        terms = ScoreParser.filterTerms(loadedMap, grade, p.loadedTerms)
            .toSortedMap(compareByDescending { it })
        loadedTerms = p.loadedTerms
        targetTerms = p.targetTerms
        failedTerms = p.failedTerms
        // 刷新后选中学期可能已不存在：回落到全部学期
        if (currentTerm != "-1" && currentTerm !in terms) currentTerm = "-1"
        loaded = true
        source = when {
            p.loadedTerms.isEmpty() -> ""
            p.pendingTerms == 0 && p.failedTerms.isEmpty() && p.fromNetwork -> "实时"
            else -> ScoreCache.dailyLabel(p.latestFetchedAt)
        }
        if (p.pendingTerms == 0 && p.failedTerms.isEmpty()) error = null
    }
}

/** 一门课在展开集合里的稳定键：同课名跨学期也互不影响 */
private fun courseExpandKey(c: UsualScoreCourse): String = "${c.term}|${c.code}|${c.name}"

@Composable
fun UsualScoreScreen(
    vm: UsualScoreViewModel = viewModel(),
    nav: NavController? = null,
) {
    val ctx = LocalContext.current
    // 每次进入先读磁盘缓存：有缓存就是缓存态（不联网、不出刷新条）；只有完全无缓存才联网首载，
    // 手动刷新走角标（force=true）。
    LaunchedEffect(Unit) { vm.load(ctx) }
    // 切走「平时成绩」tab / 离开页面：取消当前学期请求，已完成的学期保留
    DisposableEffect(Unit) { onDispose { vm.cancel() } }
    var termDialogOpen by remember { mutableStateOf(false) }
    val courses = vm.visibleCourses()
    // 选择弹层候选项：「全部学期」置顶，其余按 5 位学期码倒序（新学年在上）分组
    val termScnuOptions = remember(vm.terms) {
        buildList {
            add(ScnuOption(id = "-1", label = "全部学期"))
            vm.terms.keys.sortedByDescending { it }.forEach { code ->
                val label = vm.terms.getValue(code)
                add(ScnuOption(id = code, label = label, group = termYearGroup(code, label)))
            }
        }
    }
    // 仍在联网补齐的学期数：写进弹层标题，替代原先下拉里的禁用提示行
    val pendingTermCount = (vm.targetTerms - vm.loadedTerms).size
    // 选"全部学期"时各块学期不同，卡片副标题里补学期名
    val multiTerm = courses.map { it.term }.distinct().size > 1
    val listState = rememberLazyListState()
    // 分项默认折叠：只记住用户主动展开的课程块，旋转/重建后保持
    var expanded by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<String>()) }
    // 学期切换是本地过滤：切完回到列表顶部，避免停在上一学期的滚动位置
    LaunchedEffect(vm.currentTerm) { if (courses.isNotEmpty()) listState.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        // ── 学期筛选（本地过滤）+ 数据源/手动刷新（强制全量）同一条工具行 ──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = ScnuGeometry.PageMargin, end = ScnuGeometry.PageMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 学期按钮贴左：容器限宽后长学期名在按钮内省略，右侧数据源角标不会被挤扁
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                ScnuPickerChip(
                    value = if (vm.currentTerm == "-1") "全部"
                    else vm.terms[vm.currentTerm] ?: "全部",
                    label = "学期",
                    onClick = { termDialogOpen = true },
                )
            }
            if (vm.source.isNotBlank()) {
                ScnuFreshnessPill(
                    freshness = sourceFreshness(vm.source),
                    atMillis = sourceMillis(vm.source),
                    refreshing = vm.refreshing,
                    onRefresh = { vm.load(ctx, force = true) },
                )
            }
        }
        ScnuOptionDialog(
            // 只在真正联网补齐时提示：缓存态（refreshing=false）不得出现「加载中」的假象
            title = if (vm.refreshing && pendingTermCount > 0) {
                "选择学期（$pendingTermCount 个学期加载中）"
            } else {
                "选择学期"
            },
            visible = termDialogOpen,
            options = termScnuOptions,
            selected = vm.currentTerm,
            onSelect = { vm.selectTerm(it) },
            onDismissRequest = { termDialogOpen = false },
            emptyText = "没有匹配的学期",
        )

        // 有数据时的逐学期补齐：只加一条提示，不清空列表
        if (vm.refreshing && vm.loaded) {
            val loaded = vm.loadedTerms.size
            val total = vm.targetTerms.size
            ScnuNotice(
                text = if (total > 0 && loaded < total) {
                    "正在补齐历史学期 $loaded/$total"
                } else {
                    "正在刷新平时成绩"
                },
                tone = ScnuNoticeTone.Info,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
            )
        }
        if (!vm.refreshing) {
            ScnuNotice(
                text = vm.partialNotice,
                tone = ScnuNoticeTone.Warning,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
            )
        }

        when {
            vm.issue != null -> {
                val issue = vm.issue ?: DataIssue.SERVER
                val copy = issueCopy(issue, subject = "平时成绩")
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
                    title = "正在加载平时成绩",
                    body = "先显示当前学期，再逐个补齐历史学期。",
                    loading = true,
                )
            }
            courses.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                when {
                    vm.currentTerm != "-1" && !vm.isTermLoaded(vm.currentTerm) -> ScnuStateView(
                        title = "该学期还在加载",
                        body = "正在从教务补齐这个学期的平时成绩。",
                        loading = true,
                    )
                    vm.currentTerm != "-1" -> ScnuStateView(
                        title = "该学期暂无平时成绩",
                        body = "任课教师尚未录入该学期的平时成绩构成项。",
                        actionLabel = "查看全部",
                        onAction = { vm.selectTerm("-1") },
                    )
                    else -> ScnuStateView(
                        title = "本学期暂无平时成绩",
                        actionLabel = "刷新",
                        onAction = { vm.load(ctx, force = true) },
                    )
                }
            }
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = ScnuSpace.xs, bottom = ScnuSpace.l),
            ) {
                // ── 总评墨面置顶：全页唯一大数字 ──
                item(key = "hero") { UsualScoreInkPanel(courses) }
                item(key = "section") {
                    ScnuSectionTitle(
                        title = "课程明细",
                        count = "${courses.size} 门",
                        modifier = Modifier.padding(
                            start = ScnuGeometry.PageMargin,
                            end = ScnuGeometry.PageMargin,
                            top = ScnuSpace.s,
                            bottom = ScnuSpace.xs,
                        ),
                    )
                }
                // 多学期时按学期分组，组标题给出学期名；单学期只留一张组
                val groups = if (multiTerm) {
                    courses.groupBy { it.term }.values.toList()
                } else {
                    listOf(courses)
                }
                groups.forEachIndexed { gi, list ->
                    item(key = "g_$gi-${list.first().term}") {
                        ScnuGroup(pageMargin = true, title = if (multiTerm) list.first().termLabel else null,
                            modifier = Modifier.padding(bottom = ScnuSpace.s),
                        ) {
                            list.forEachIndexed { index, c ->
                                if (index > 0) ScnuDivider()
                                val key = courseExpandKey(c)
                                UsualCourseRow(
                                    c = c,
                                    showTerm = multiTerm,
                                    expanded = key in expanded,
                                    onToggle = {
                                        expanded = if (key in expanded) expanded - key else expanded + key
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 平时成绩总评墨面：课程块各自满分不同，先把每门课折算成百分制再取均分；
 * 没有满分的课程不参与折算（不猜分母）。只做展示换算，不改动任何服务端数据。
 */
@Composable
private fun UsualScoreInkPanel(courses: List<UsualScoreCourse>) {
    val scored = courses.filter { !it.empty }
    val percents = scored.mapNotNull { c ->
        c.fullTotal?.takeIf { it > 0 }?.let { full ->
            (c.total / full * 100).coerceIn(0.0, 100.0)
        }
    }
    val average = percents.takeIf { it.isNotEmpty() }?.average()
    val itemCount = courses.sumOf { it.items.size }

    ScnuInkPanel(
        modifier = Modifier.padding(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xxs,
            bottom = ScnuSpace.xs,
        ),
    ) {
        Text("平均总评", style = ScnuType.Description, color = ScnuInk.Panel.Secondary)
        Spacer(Modifier.height(ScnuSpace.xxs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                average?.let { "%.1f".format(it) } ?: "—",
                style = ScnuType.DataMetric,
                color = ScnuInk.Panel.Accent,
            )
            if (average != null) {
                Text(
                    "分",
                    style = ScnuType.Caption,
                    color = ScnuInk.Panel.Accent,
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        Text(
            "已录入 ${scored.size}/${courses.size} 门  构成项 $itemCount 项",
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
        )
        if (average == null) {
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "课程没有给出满分，暂不折算百分制。",
                style = ScnuType.Description,
                color = ScnuInk.Panel.Secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 单门课程行：头部只回答「总评多少」，分项默认折叠，点头部或底部「分项 N 项」展开。
 * 空块不另设背景：同一张卡面，靠文字层级区分。
 */
@Composable
private fun UsualCourseRow(
    c: UsualScoreCourse,
    showTerm: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val retake = c.source.contains("重新学习") || c.source.contains("重修")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(enabled = !c.empty, role = Role.Button, onClick = onToggle)
                .padding(horizontal = ScnuGeometry.CardInset, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.name,
                        style = ScnuType.RowTitle,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (retake) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge("重修", tone = ScnuBadgeTone.Accent)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(
                        c.category,
                        c.college,
                        if (showTerm) c.termLabel else "",
                        c.teacher,
                    ).filter { it.isNotBlank() }.joinToString("  "),
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!c.empty) {
                Spacer(Modifier.width(ScnuSpace.m))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        fmtScore(c.total),
                        style = ScnuType.DataInline,
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                    c.fullTotal?.let {
                        Text(
                            " / %.0f".format(it),
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
            }
        }
        if (c.empty) {
            Text(
                "本门课程暂无平时成绩",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = ScnuGeometry.CardInset,
                    end = ScnuGeometry.CardInset,
                    bottom = ScnuSpace.s,
                ),
            )
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(horizontal = ScnuGeometry.CardInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (expanded) "收起 ${c.items.size} 项" else "分项 ${c.items.size} 项",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起分项明细" else "展开分项明细",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (expanded) {
                c.items.forEach { item ->
                    ScnuDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScnuGeometry.CardInset, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            item.name,
                            style = ScnuType.RowSummary,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(ScnuSpace.s))
                        Text(
                            fmtScore(item.score),
                            style = ScnuType.RowValue,
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                        item.full?.let {
                            Text(
                                " / %.0f".format(it),
                                style = ScnuType.Caption,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun fmtScore(v: Double?): String = v?.let { "%.1f".format(it) } ?: "-"
