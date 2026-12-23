package cn.edu.sicnu.scnujw.ui.enroll

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.jw.ElectCourseRow
import cn.edu.sicnu.scnujw.core.jw.ElectResultPage
import cn.edu.sicnu.scnujw.core.jw.ElectResultParser
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.fetchElectResultHtml
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuStat
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.fmtCredit
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 我的选课结果（模块6 结果查询）。
 * 在线：GET 首屏直出数据（JwClient.queryElectResults）；失败保留缓存。
 * 课程行点击展开完整字段；行内带 Zxjhdm 时可跳「开课详情」页。
 *
 * nav 为可选参数：由主控接线时传入即可跳 devbrowse；
 * 未接线（null）时按钮只 Toast 提示，不影响本屏其余功能。
 */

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
        if (at.isAfter(now)) at = at.minusYears(1)
        at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

class ElectResultViewModel : ViewModel() {
    var courses by mutableStateOf<List<ElectCourseRow>>(emptyList())
        private set
    var terms by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var sources by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var currentTerm by mutableStateOf<String?>(null)
        private set
    var currentSource by mutableStateOf<String?>(null)
        private set
    var totalCount by mutableStateOf(0)
        private set
    var loaded by mutableStateOf(false)     // 已完成一次加载
        private set
    var loading by mutableStateOf(false)
        private set
    var source by mutableStateOf("")        // 数据来源角标（校园网 / 缓存时间）
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 最近一次联网刷新的结果：供角标「已更新」判定（null=本次未联网） */
    var lastRefreshOk by mutableStateOf<Boolean?>(null)
        private set

    /** 无数据时的致命错误分类（登录失效/无网/校园网/服务端） */
    var issue by mutableStateOf<DataIssue?>(null)
        private set

    /** 有缓存时的降级提示 */
    var notice by mutableStateOf<String?>(null)
        private set

    private var loadJob: Job? = null

    /** 请求代数：连续切换筛选时以最后一次选择为准，旧请求的结果不得覆盖新选择 */
    private var loadGen = 0

    fun load(ctx: Context, term: String? = null, src: String? = null, force: Boolean = false) {
        // 旧实现 if (loading) return 会静默丢弃用户在加载期间的筛选操作，
        // 表现为「切了学期/来源但列表没变」。改为取消旧请求，最后一次选择胜出。
        loadJob?.cancel()
        val gen = ++loadGen
        loading = true
        error = null
        lastRefreshOk = null
        issue = null
        notice = null
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            // 默认视图沿用 page_elect_result.json；学期/来源筛选视图各自一份缓存
            // （键含 term+src，切回看过的组合不再联网）。两者都先上屏，再按天判断是否刷新。
            val cached: cn.edu.sicnu.scnujw.core.jw.ScoreCache.CachedPage? =
                if (term == null && src == null) {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.readPage(
                        ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.ELECT_RESULT
                    )
                } else {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.readElectResultView(ctx, term, src)
                }
            if (cached != null) {
                if (gen != loadGen) return@launch
                val page = ElectResultParser.parse(cached.html)
                val shown = filterBySource(page, src)
                apply(
                    shown, page.selectedTerm, page.selectedSource,
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.dailyLabel(cached.fetchedAt),
                )
                if (!force && !cn.edu.sicnu.scnujw.core.jw.ScoreCache.needDailyRefresh(cached.fetchedAt)) {
                    if (gen == loadGen) loading = false
                    return@launch
                }
            }
            try {
                val html = JwClient.fetchElectResultHtml(term, src)
                if (gen != loadGen) return@launch
                if (term == null && src == null) {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.writePage(
                        ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.ELECT_RESULT, html
                    )
                } else {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.writeElectResultView(ctx, term, src, html)
                }
                val page = ElectResultParser.parse(html)
                // 服务端偶发不回发「来源」筛选（下拉已选中但表仍是全部行，2026-10-27 实测）；
                // 行内本身带来源列，本地兜底按来源过滤，保证筛选可见生效。
                val shown = filterBySource(page, src)
                apply(shown, page.selectedTerm, page.selectedSource, "实时")
                lastRefreshOk = true
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (gen != loadGen) return@launch
                lastRefreshOk = false
                val kind = dataIssueOf(e)
                // 有缓存降级显示缓存并提示，无缓存给可操作状态
                if (cached != null) {
                    if (gen == loadGen) {
                        notice = staleNotice(dataIssueShort(kind))
                        loading = false
                    }
                    return@launch
                }
                issue = kind
                error = "选课结果暂时读不到。" + networkHint(e)
                loaded = true
            } finally {
                if (gen == loadGen) loading = false
            }
        }
    }

    /** 来源兜底过滤：src 为空或「全部来源」时原样返回；行内来源名与下拉映射一致才筛 */
    private fun filterBySource(page: ElectResultPage, src: String?): ElectResultPage {
        if (src == null || src == "-1") return page
        val label = page.sourceMap[src] ?: return page
        val filtered = page.courses.filter { it.source == label }
        return page.copy(courses = filtered, totalCount = filtered.size)
    }

    private fun apply(page: ElectResultPage, term: String?, src: String?, label: String) {
        courses = page.courses
        terms = page.termMap
        sources = page.sourceMap
        currentTerm = term
        currentSource = src
        totalCount = page.totalCount
        source = label
        loaded = true
    }
}

/** 展开态字段表的标签列宽（统一对齐） */
private val DetailLabelWidth = 88.dp

@Composable
fun ElectResultScreen(
    vm: ElectResultViewModel = viewModel(),
    nav: NavController? = null,
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (!vm.loaded) vm.load(ctx) }
    // 回到前台且缓存不是今天时静默复检（页面自己的 load 会判断是否联网）
    ScnuResumeRefresh { if (vm.loaded) vm.load(ctx, vm.currentTerm, vm.currentSource) }

    var termDialogOpen by remember { mutableStateOf(false) }
    var sourceDialogOpen by remember { mutableStateOf(false) }
    // 学期弹层：「全部学期」置顶，其余按 5 位学期码倒序分组（新学年在上）
    val termScnuOptions = remember(vm.terms) {
        buildList {
            add(ScnuOption(id = "-1", label = "全部学期"))
            vm.terms.keys.sortedByDescending { it }.forEach { code ->
                val label = vm.terms.getValue(code)
                add(ScnuOption(id = code, label = label, group = termYearGroup(code, label)))
            }
        }
    }
    // 来源弹层：候选少、无学年层级，只保留「全部来源」哨兵
    val sourceScnuOptions = remember(vm.sources) {
        buildList {
            add(ScnuOption(id = "-1", label = "全部来源"))
            vm.sources.forEach { (code, label) -> add(ScnuOption(id = code, label = label)) }
        }
    }
    val credits = remember(vm.courses) { vm.courses.sumOf { it.credit } }

    // 已展开的课程卡片；rememberSaveable 保证旋转/重建后展开状态还在
    var expanded by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<String>()) }

    ScnuPage(
        title = "我的选课结果",
        wideMaxWidth = 1200.dp,
        onBack = nav?.let { n -> { n.navigateUp() } },
        actions = {
            if (vm.source.isNotBlank()) {
                ScnuFreshnessPill(
                    freshness = sourceFreshness(vm.source),
                    atMillis = sourceMillis(vm.source),
                    refreshing = vm.loading,
                    onRefresh = { vm.load(ctx, vm.currentTerm, vm.currentSource, force = true) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            ScnuNotice(
                text = vm.notice,
                tone = ScnuNoticeTone.Warning,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
            )

            // ── 首屏：两栏数据（门数 / 学分）→ 学期 + 来源筛选 → 列表 ──
            // 整页错误/首载时不出 0 值数字卡：数字只在有数据时出现
            if (vm.loaded && vm.issue == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = ScnuGeometry.PageMargin, end = ScnuGeometry.PageMargin),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                ) {
                    ElectStatCard(
                        value = vm.totalCount.toString(),
                        unit = "门",
                        label = "课程数",
                        modifier = Modifier.weight(1f),
                    )
                    ElectStatCard(
                        value = fmtCredit(credits),
                        unit = "学分",
                        label = "学分合计",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = ScnuGeometry.PageMargin,
                            end = ScnuGeometry.PageMargin,
                            top = ScnuSpace.xs,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScnuPickerChip(
                        value = termLabel(vm.currentTerm, vm.terms),
                        label = "学期",
                        onClick = { termDialogOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPickerChip(
                        value = sourceLabel(vm.currentSource, vm.sources),
                        label = "来源",
                        onClick = { sourceDialogOpen = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                ScnuOptionDialog(
                    visible = termDialogOpen,
                    title = "选择学期",
                    options = termScnuOptions,
                    selected = vm.currentTerm ?: "-1",
                    onSelect = { vm.load(ctx, it, vm.currentSource) },
                    onDismissRequest = { termDialogOpen = false },
                    emptyText = "没有匹配的学期",
                )
                ScnuOptionDialog(
                    visible = sourceDialogOpen,
                    title = "选择来源",
                    options = sourceScnuOptions,
                    selected = vm.currentSource ?: "-1",
                    onSelect = { vm.load(ctx, vm.currentTerm, it) },
                    onDismissRequest = { sourceDialogOpen = false },
                    emptyText = "没有匹配的来源",
                )
            }

            when {
                vm.issue != null -> {
                    val issue = vm.issue ?: DataIssue.SERVER
                    val copy = issueCopy(issue, subject = "选课结果")
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        ScnuStateView(
                            title = copy.title,
                            body = copy.body,
                            isError = copy.isError,
                            actionLabel = copy.action,
                            onAction = {
                                if (issue == DataIssue.AUTH_EXPIRED && nav != null) {
                                    nav.navigate("auth?system=zf&mode=reauth&ret=elect")
                                } else {
                                    vm.load(ctx, vm.currentTerm, vm.currentSource, force = true)
                                }
                            },
                        )
                    }
                }
                !vm.loaded -> Box(
                    Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = "正在加载选课结果",
                        body = "首次进入需要从教务系统拉取本学期选课记录。",
                        loading = true,
                    )
                }
                vm.courses.isEmpty() -> {
                    // 空结果不是错误：筛选下没有记录时，给一个能回到全部记录的动作
                    val filtered = (vm.currentTerm != null && vm.currentTerm != "-1") ||
                        (vm.currentSource != null && vm.currentSource != "-1")
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        ScnuStateView(
                            title = "没有选课记录",
                            body = if (filtered) "当前学期或来源下没有记录。"
                            else "这个学期还没有选课记录。",
                            actionLabel = if (filtered) "查看全部" else "刷新",
                            onAction = {
                                if (filtered) vm.load(ctx, "-1", "-1")
                                else vm.load(ctx, vm.currentTerm, vm.currentSource, force = true)
                            },
                        )
                    }
                }
                else -> LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = ScnuSpace.xs, bottom = ScnuSpace.l),
                ) {
                    item(key = "courses") {
                        ScnuGroup {
                            vm.courses.forEachIndexed { index, c ->
                                if (index > 0) ScnuDivider()
                                val key = courseKey(c)
                                ElectCourseRowItem(
                                    c = c,
                                    expanded = key in expanded,
                                    onToggle = {
                                        expanded = if (key in expanded) expanded - key else expanded + key
                                    },
                                    nav = nav,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 顶部汇总数据卡：ScnuStat 数字 + 单位 + 说明；无描边/阴影 */
@Composable
private fun ElectStatCard(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    ScnuDataCard(modifier = modifier) {
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuStat(
            label = label,
            value = value,
            unit = unit,
            valueStyle = ScnuType.DataValue,
        )
        Spacer(Modifier.height(ScnuSpace.s))
    }
}

/** 展开状态的稳定键：优先执行计划代号（一次开课唯一），缺失时用 代码|课名|来源 */
private fun courseKey(c: ElectCourseRow): String =
    c.zxjhdm?.takeIf { it.isNotBlank() } ?: "${c.code}|${c.name}|${c.source}"

@Composable
private fun ElectCourseRowItem(
    c: ElectCourseRow,
    expanded: Boolean,
    onToggle: () -> Unit,
    nav: NavController?,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        // ── 可点击头部：展开 / 收起 ──
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = ScnuGeometry.CardInset, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    c.name,
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    c.code.ifEmpty { null },
                    c.category.ifEmpty { null },
                    c.college.ifEmpty { null },
                )
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        meta.joinToString("  "),
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (c.status.isNotEmpty()) {
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge(
                    c.status,
                    tone = if (c.reviewed) ScnuBadgeTone.Muted else ScnuBadgeTone.Accent,
                )
            }
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "收起课程详情" else "展开课程详情",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        if (!expanded) {
            // ── 收起态摘要：多段排课 + 教师/校区/人数/学分 ──
            if (c.schedules.isEmpty()) {
                Text(
                    "上课时间地点待定",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.CardInset),
                )
            } else {
                c.schedules.forEach { s ->
                    Text(
                        s,
                        style = ScnuType.RowSummary,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(
                            start = ScnuGeometry.CardInset,
                            end = ScnuGeometry.CardInset,
                            top = ScnuSpace.xxs,
                        ),
                    )
                }
            }

            ScnuDivider()

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.xs,
                        bottom = ScnuSpace.s,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    c.teacher.ifEmpty { "任课教师待定" },
                    style = ScnuType.RowSummary,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (c.campus.isNotEmpty()) {
                    Text(
                        c.campus,
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(ScnuSpace.s))
                }
                c.students?.let {
                    Text(
                        "${it}人",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(ScnuSpace.s))
                }
                Text(
                    "${fmtCredit(c.credit)} 学分",
                    style = ScnuType.RowValue,
                    color = cs.onSurface,
                    maxLines = 1,
                )
            }
        } else {
            // ── 展开态：两列字段表（label 定宽 88dp）+ 完整字段 ──
            ScnuDivider()
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ScnuGeometry.CardInset,
                        end = ScnuGeometry.CardInset,
                        top = ScnuSpace.xs,
                        bottom = ScnuSpace.s,
                    ),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(ScnuGeometry.InnerShape)
                        .background(cs.surfaceVariant)
                        .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
                ) {
                    DetailRow("课程来源", c.source.ifEmpty { "—" })
                    DetailRow("开课学院", c.college.ifEmpty { "—" })
                    DetailRow("课程类别", c.category.ifEmpty { "—" })
                    DetailRow("课程代码", c.code.ifEmpty { "—" })
                    ScheduleRow(c.schedules)
                    DetailRow("上课校区", c.campus.ifEmpty { "—" })
                    DetailRow("上课教师", c.teacher.ifEmpty { "待定" })
                    DetailRow("总学分", "${fmtCredit(c.credit)} 学分")
                    DetailRow("选课人数", c.students?.let { "$it 人" } ?: "—")
                    DetailRow("状态", c.status.ifEmpty { "—" })
                }

                val zxjhdm = c.zxjhdm?.takeIf { it.isNotBlank() }
                // 开课详情走 DevBrowseScreen（任意 URL WebView），仅 debug 构建开放
                if (zxjhdm != null && BuildConfig.DEBUG) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuPrimaryButton(
                        text = "开课详情",
                        onClick = {
                            if (nav != null) {
                                val detailUrl =
                                    "Common/wpExecutePlanDetails.aspx?Zxjhdm=$zxjhdm"
                                nav.navigate(
                                    "devbrowse?url=" + URLEncoder.encode(detailUrl, "UTF-8")
                                )
                            } else {
                                Toast.makeText(ctx, "暂时无法打开详情",
                                    Toast.LENGTH_SHORT).show()
                            }
                        },
                        variant = ScnuButtonVariant.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** 展开态的单行字段：左标签定宽 88dp，右值可换行 */
@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(DetailLabelWidth),
        )
        Text(
            value,
            style = ScnuType.RowSummary,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 上课时间地点：已拆段，每段独立一行；空 = 尚未排课 */
@Composable
private fun ScheduleRow(schedules: List<String>) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            "上课时间地点",
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(DetailLabelWidth),
        )
        Column(Modifier.weight(1f)) {
            if (schedules.isEmpty()) {
                Text(
                    "待定",
                    style = ScnuType.RowSummary,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                schedules.forEach {
                    Text(
                        it,
                        style = ScnuType.RowSummary,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun termLabel(code: String?, terms: Map<String, String>): String = when {
    code == null -> "全部"
    code == "-1" -> "全部"
    else -> terms[code] ?: code
}

private fun sourceLabel(code: String?, sources: Map<String, String>): String = when {
    code == null -> "全部"
    code == "-1" -> "全部"
    else -> sources[code] ?: code
}
