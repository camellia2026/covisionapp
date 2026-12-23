package cn.edu.sicnu.scnujw.ui.exams

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jw.ExamParser
import cn.edu.sicnu.scnujw.core.jw.ExamRow
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.RoomParts
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.withoutBottom
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuGroupCard
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

class ExamsViewModel : ViewModel() {
    var exams by mutableStateOf<List<ExamRow>>(emptyList())
        private set
    var terms by mutableStateOf<Map<String, String>>(emptyMap())
    var currentTerm by mutableStateOf<String?>(null)
    var source by mutableStateOf("")
    var loaded by mutableStateOf(false)     // 已完成一次上屏（缓存 / 网络）
        private set
    var refreshing by mutableStateOf(false) // 正在联网刷新（已有数据时用提示条展示）
        private set

    /** 最近一次联网刷新的结果：供角标「已更新」判定（null=本次未联网） */
    var lastRefreshOk by mutableStateOf<Boolean?>(null)
        private set

    /** 无数据时的致命错误分类（登录失效/无网/校园网/服务端） */
    var issue by mutableStateOf<DataIssue?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** 已有数据时的非阻塞失败提示（切换学期失败等）：列表保持原样，不整页替换成错误面板 */
    var notice by mutableStateOf<String?>(null)
        private set
    /** 最近一次请求的学期（含失败的新学期），「重新加载」按用户选中的学期重试 */
    var pendingTerm by mutableStateOf<String?>(null)
        private set

    private var loadJob: Job? = null
    /** 请求代号：只有最新一次请求能写状态，避免旧请求后完成覆盖新学期的数据 */
    private var loadGen = 0

    /** 是否成功上屏过数据（含空列表）：据此区分「首屏失败」与「切学期失败」 */
    private var hasData by mutableStateOf(false)

    /** 入学年份：只读本地缓存，用于裁剪学期下拉（与成绩/平时成绩同一口径） */
    private var grade: Int? = null

    /** 默认学期（缓存 meta1 或服务端默认视图的 selectedTerm），角标刷新据此决定写不写缓存 */
    private var defaultTerm: String? = null

    fun load(ctx: Context, term: String? = null, force: Boolean = false) {
        // 切换学期/重新加载：取消上一个请求，结果只认最后一次
        loadJob?.cancel()
        val gen = ++loadGen
        pendingTerm = term
        notice = null
        lastRefreshOk = null
        issue = null
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            grade = cn.edu.sicnu.scnujw.core.jw.ScoreCache.enrollmentYear(ctx)
            // 默认视图读 page_exams.json；筛选视图读 page_exams_term_<学期>.json。
            // 两者都先上屏；每个视图各自按「缓存是不是今天」决定是否联网（一天一次）。
            val cached: cn.edu.sicnu.scnujw.core.jw.ScoreCache.CachedPage? =
                if (term == null) {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.readPage(
                        ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.EXAMS
                    )
                } else {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.readExamTerm(ctx, term)
                }
            if (cached != null) {
                if (gen != loadGen) return@launch
                applyHtml(
                    cached.html, cached.meta1, cached.meta2,
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.dailyLabel(cached.fetchedAt),
                    recordDefault = term == null,
                )
                // 缓存先行：当天已拉过就直接用；跨天（或手动 force）再联网一次。
                // 2026-10-29 用户决定：考试安排与其他页统一为「按天刷新」。
                if (!force && !cn.edu.sicnu.scnujw.core.jw.ScoreCache.needDailyRefresh(cached.fetchedAt)) {
                    return@launch
                }
            }
            if (gen != loadGen) return@launch
            refreshing = true
            try {
                val (html, sel, label) = JwClient.queryExams(term)
                if (term == null) {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.writePage(
                        ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.EXAMS, html, sel, label
                    )
                } else {
                    cn.edu.sicnu.scnujw.core.jw.ScoreCache.writeExamTerm(
                        ctx, term, html, label.ifBlank { terms[term] ?: term }
                    )
                }
                if (gen != loadGen) return@launch // 已被更新的请求取代：丢弃过期结果
                applyHtml(html, sel, label, DATA_SOURCE_LIVE, recordDefault = term == null)
                lastRefreshOk = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != loadGen) return@launch
                lastRefreshOk = false
                val kind = dataIssueOf(e)
                // 空/失败不再回落示例数据
                if (hasData) {
                    // 旧数据继续留在屏幕上，只用行内提示说明这次没换成。
                    // 文案按「屏幕上到底是谁的数据」区分：cached != null 说明该学期缓存已上屏，
                    // 本次只是联网刷新失败；cached == null 说明该学期从未加载成功，
                    // 屏幕上仍是别的学期，提示里必须把「想看的」和「正在显示的」都写出来。
                    notice = examTermFailureNotice(
                        wanted = term,
                        cachedShown = cached != null,
                        shown = currentTerm,
                        terms = terms,
                        kind = kind,
                    )
                } else {
                    issue = kind
                    error = "考试安排暂时读不到。" + networkHint(e)
                    loaded = true
                }
            } finally {
                if (gen == loadGen) refreshing = false
            }
        }
    }

    /**
     * 角标手动刷新：当前就在默认学期视图时按默认视图拉取（会写回 page_exams.json）；
     * 用户切到其它学期时只刷新该学期，不覆盖默认视图缓存。
     */
    fun refresh(ctx: Context) {
        val term = currentTerm
        load(ctx, if (term == defaultTerm) null else term, force = true)
    }

    /**
     * 行内提示的「重试」：按用户最近一次选中的学期（pendingTerm）重发。
     * force=true 是刻意的——失败前可能命中过缓存（缓存态本来不会自动联网），
     * 只带 force=false 重试会命中原缓存直接返回，看起来像点了没反应。
     */
    fun retry(ctx: Context) {
        load(ctx, pendingTerm, force = true)
    }

    private fun applyHtml(
        html: String,
        sel: String?,
        label: String?,
        src: String,
        recordDefault: Boolean = false,
    ) {
        val allTerms = ExamParser.termMap(html)
        val s = sel?.takeIf { it.isNotBlank() } ?: allTerms.keys.firstOrNull() ?: "-1"
        val l = label?.takeIf { it.isNotBlank() } ?: allTerms[s].orEmpty()
        val parsed = ExamParser.parse(html, s, l)
        // 与成绩页同一裁剪口径：按入学年份隐藏未入学学期；确实有记录/当前视图的学期一律保留
        // （宁可多显示，不可藏真实数据）。grade 为空时 filterTerms 原样返回。
        val recordTerms = parsed.mapNotNull { row -> row.term.takeIf { it.isNotBlank() } }.toSet() +
            listOfNotNull(s.takeIf { it.isNotBlank() && it != "-1" })
        terms = ScoreParser.filterTerms(allTerms, grade, recordTerms)
        currentTerm = s.ifEmpty { null }
        exams = parsed
        if (recordDefault && s != "-1") defaultTerm = s
        source = src
        loaded = true
        hasData = true
        error = null
    }
}

private val ExamTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Hero 里的日期：带星期，替用户把「还有多久」落到日历直觉上 */
private val ExamDayFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)

/** 列表日期块里的星期：只要「周三」 */
private val ExamWeekFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE", Locale.SIMPLIFIED_CHINESE)

/** 考场三段的字段名列宽：三行「校区/楼栋/房间」的值必须左缘对齐（组件几何常量） */
private val RoomLabelWidth = 36.dp

/** 倒计时展示数据：数字与单位分开，数字走 DataMetric/DataMicro */
private data class CountdownUi(val value: String, val unit: String, val urgent: Boolean)

/**
 * 倒计时：
 *  - 已过结束时刻 → null（显示「已结束」）
 *  - 已开考未结束 → 「进行中」（紧迫色）
 *  - 未开考 → 天 / 小时 / 分钟
 */
private fun countdownUi(e: ExamRow, now: LocalDateTime): CountdownUi? {
    if (!e.endAt.isAfter(now)) return null
    if (!e.startAt.isAfter(now)) return CountdownUi("进行中", "", true)
    val remaining = e.countdownDuration(now)
    if (remaining.isNegative || remaining.isZero) return CountdownUi("进行中", "", true)
    val totalHours = remaining.toHours()
    val totalMinutes = remaining.toMinutes()
    return when {
        totalHours >= 24 -> CountdownUi((totalHours / 24).toString(), "天", false)
        totalHours >= 1 -> CountdownUi(totalHours.toString(), "小时", true)
        totalMinutes >= 1 -> CountdownUi(totalMinutes.toString(), "分钟", true)
        else -> CountdownUi("即将", "开考", true)
    }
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

private enum class ExamTab { Upcoming, Past }

@Composable
fun ExamsScreen(
    vm: ExamsViewModel = viewModel(),
    nav: NavController? = null,
) {
    val ctx = LocalContext.current
    // 其余四页同款守卫：切回 tab 时不重置用户已选学期，也不重发整页请求
    LaunchedEffect(Unit) { if (!vm.loaded) vm.load(ctx) }
    // 回到前台且缓存不是今天时静默复检（页面自己的 load 会判断是否联网）
    ScnuResumeRefresh { if (vm.loaded) vm.load(ctx, vm.pendingTerm) }
    // 每 30 秒推进一次「当前时间」：倒计时数字与「待考/已结束」分组跨过开考/结束时刻会自动翻转
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }
    val now = remember(tick) { LocalDateTime.now() }
    var termDialogOpen by remember { mutableStateOf(false) }
    var tabName by rememberSaveable { mutableStateOf(ExamTab.Upcoming.name) }
    val tab = ExamTab.valueOf(tabName)
    // 选择弹层候选项：学期码倒序（新学年在上），按学年分组
    val termScnuOptions = remember(vm.terms) {
        vm.terms.keys.sortedByDescending { it }.map { code ->
            val label = vm.terms.getValue(code)
            ScnuOption(id = code, label = label, group = termYearGroup(code, label))
        }
    }

    ScnuPage(title = "考试", wideMaxWidth = 1100.dp) { padding ->
        // 底栏是浮层：底部让位放进列表的 contentPadding，内容才会从栏下穿过。
        // 这两页的筛选行是固定的，内容不会从顶栏下穿过；顶部让位仍用布局内边距。
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding.withoutBottom(LocalLayoutDirection.current))
                .padding(top = LocalScnuTopBarInset.current + ScnuSpace.xxs),
        ) {
            // ── 工具行：学期只在这里出现一次；数据源角标兼手动刷新 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = ScnuGeometry.PageMargin, end = ScnuGeometry.PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    ScnuPickerChip(
                        value = compactTermLabel(vm.currentTerm.orEmpty(), vm.terms[vm.currentTerm]),
                        label = "学期",
                        enabled = vm.terms.isNotEmpty(),
                        onClick = { termDialogOpen = true },
                    )
                }
                if (vm.source.isNotBlank()) {
                    ScnuFreshnessPill(
                        freshness = sourceFreshness(vm.source),
                        atMillis = sourceMillis(vm.source),
                        refreshing = vm.refreshing,
                        onRefresh = { vm.refresh(ctx) },
                    )
                }
            }
            ScnuOptionDialog(
                visible = termDialogOpen,
                title = "选择学期",
                options = termScnuOptions,
                selected = vm.currentTerm,
                onSelect = { vm.load(ctx, it) },
                onDismissRequest = { termDialogOpen = false },
                emptyText = "没有匹配的学期",
            )

            // 刷新/切学期失败：旧列表保持可见，行内提示说明这次没换成（与学习进度/选课成绩同款）。
            // 提示右侧给「重试」：按用户最后选中的学期（pendingTerm）重发——切学期失败时下拉里那个
            // 学期仍在，重试入口挨着原因放，不用再去下拉里找一遍。
            ScnuNotice(
                text = vm.notice,
                tone = ScnuNoticeTone.Warning,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
                action = {
                    ScnuPrimaryButton(
                        text = RETRY,
                        onClick = { vm.retry(ctx) },
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )

            when {
                !vm.loaded -> Box(
                    Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = "正在读取考试安排",
                        body = "首次进入需要从教务系统拉取本学期考试。",
                        loading = true,
                    )
                }
                vm.issue != null -> {
                    val issue = vm.issue ?: DataIssue.SERVER
                    val copy = issueCopy(issue, subject = "考试安排")
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        ScnuStateView(
                            title = copy.title,
                            body = copy.body,
                            isError = copy.isError,
                            actionLabel = copy.action,
                            onAction = {
                                if (issue == DataIssue.AUTH_EXPIRED && nav != null) {
                                    nav.navigate("auth?system=zf&mode=reauth&ret=exams")
                                } else {
                                    // 重试用户最近一次选中的学期
                                    vm.load(ctx, vm.pendingTerm ?: vm.currentTerm)
                                }
                            },
                        )
                    }
                }
                vm.exams.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = "本学期暂无考试",
                        body = "教务系统没有返回这个学期的考试。",
                        actionLabel = RETRY,
                        onAction = { vm.refresh(ctx) },
                    )
                }
                else -> {
                    // 分组与「已结束」判定都以结束时刻为准：正在进行的考试属于待考。
                    // 待考按开考时刻升序（下一场永远在最前），已结束按结束时刻倒序（刚考完的在上）。
                    val upcoming = vm.exams
                        .filter { it.endAt.isAfter(now) }
                        .sortedBy { it.startAt }
                    // 第一场升到墨面；列表只放剩下的待考，避免同一场在上屏出现两次
                    val next = upcoming.firstOrNull()
                    val restUpcoming = upcoming.drop(1)
                    val past = vm.exams
                        .filter { !it.endAt.isAfter(now) }
                        .sortedByDescending { it.endAt }
                    val rows = if (tab == ExamTab.Upcoming) restUpcoming else past
                    if (rememberTwoPane()) {
                        // 平板：墨面与页签固定，考试按 380dp 自适应铺两列卡片，不再一长条到底。
                        Column(Modifier.fillMaxWidth().weight(1f)) {
                            NextExamPanel(next, now)
                            ScnuSegmented(
                                options = ExamTab.entries,
                                selected = tab,
                                onSelect = { tabName = it.name },
                                label = { if (it == ExamTab.Upcoming) "待考" else "已结束" },
                                modifier = Modifier.padding(
                                    start = ScnuGeometry.PageMargin,
                                    end = ScnuGeometry.PageMargin,
                                    top = ScnuSpace.xs,
                                    bottom = ScnuSpace.xs,
                                ),
                            )
                            if (rows.isEmpty()) {
                                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    ScnuStateView(
                                        title = if (tab == ExamTab.Upcoming) "没有待考考试" else "没有已结束的考试",
                                        body = if (tab == ExamTab.Upcoming) {
                                            "已结束的考试可切到「已结束」查看。"
                                        } else {
                                            "这学期还没有考完的科目。"
                                        },
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(380.dp),
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    // 卡片自带内边距，网格只留页边距；顶部不再叠 xxs，
                                    // 否则页签与第一行之间会多出一截空白。
                                    contentPadding = PaddingValues(
                                        start = ScnuGeometry.PageMargin,
                                        end = ScnuGeometry.PageMargin,
                                        bottom = ScnuSpace.l,
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                                ) {
                                    items(rows, key = { "${tab.name}-${it.term}-${it.course}-${it.startAt}" }) { e ->
                                        ScnuGroupCard { ExamItemRow(e, now) }
                                    }
                                }
                            }
                        }
                    } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(
                            bottom = ScnuSpace.l + LocalScnuNavBarInset.current,
                        ),
                    ) {
                        item(key = "next") { NextExamPanel(next, now) }
                        item(key = "tabs") {
                            ScnuSegmented(
                                options = ExamTab.entries,
                                selected = tab,
                                onSelect = { tabName = it.name },
                                label = { if (it == ExamTab.Upcoming) "待考" else "已结束" },
                                modifier = Modifier.padding(
                                    start = ScnuGeometry.PageMargin,
                                    end = ScnuGeometry.PageMargin,
                                    top = ScnuSpace.xs,
                                    bottom = ScnuSpace.xs,
                                ),
                            )
                        }
                        if (rows.isEmpty()) {
                            item(key = "empty") {
                                ScnuStateView(
                                    title = if (tab == ExamTab.Upcoming) "没有待考考试" else "没有已结束的考试",
                                    body = if (tab == ExamTab.Upcoming) {
                                        "已结束的考试可切到「已结束」查看。"
                                    } else {
                                        "这学期还没有考完的科目。"
                                    },
                                )
                            }
                        } else {
                            item(key = "list-${tab.name}") {
                                ScnuGroup {
                                    rows.forEachIndexed { index, e ->
                                        if (index > 0) ScnuDivider()
                                        ExamItemRow(e, now)
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

/**
 * 下一场考试墨面：科目 / 日期 / 时间座位 / 考场三段 / 倒计时（DataMetric）。
 *
 * 紧迫（已开考 / 不足 24 小时）用 Error，三天内用 Warning，其余用面板强调色；
 * 只变颜色不做闪烁动画。没有待考时同一面板显示「暂无待考」。
 */
@Composable
private fun NextExamPanel(e: ExamRow?, now: LocalDateTime) {
    ScnuInkPanel(
        modifier = Modifier.padding(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xxs,
            bottom = ScnuSpace.xxs,
        ),
    ) {
        if (e == null) {
            Text("下一场考试", style = ScnuType.Description, color = ScnuInk.Panel.Secondary)
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text("暂无待考", style = ScnuType.SectionTitle, color = ScnuInk.Panel.Text)
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "已结束的考试仍可查看。",
                style = ScnuType.RowSummary,
                color = ScnuInk.Panel.Secondary,
            )
            return@ScnuInkPanel
        }
        val countdown = countdownUi(e, now)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("下一场考试", style = ScnuType.Description, color = ScnuInk.Panel.Secondary)
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    e.course,
                    style = MaterialTheme.typography.titleLarge,
                    color = ScnuInk.Panel.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (countdown != null) {
                Spacer(Modifier.width(ScnuSpace.m))
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            countdown.value,
                            style = if (countdown.unit.isEmpty()) {
                                ScnuType.RowTitle
                            } else {
                                ScnuType.DataMetric
                            },
                            color = countdownColor(countdown),
                            maxLines = 1,
                        )
                        if (countdown.unit.isNotEmpty()) {
                            Text(
                                countdown.unit,
                                style = ScnuType.Caption,
                                color = countdownColor(countdown),
                                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
                            )
                        }
                    }
                    // 「进行中」本身就是状态，不再补「距开考」这种读起来矛盾的说明
                    if (countdown.unit.isNotEmpty()) {
                        Text(
                            "距开考",
                            style = ScnuType.Caption,
                            color = ScnuInk.Panel.Secondary,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            e.date.format(ExamDayFmt),
            style = ScnuType.RowTitle,
            color = ScnuInk.Panel.Text,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            listOf(
                "${e.timeStart.format(ExamTimeFmt)}-${e.timeEnd.format(ExamTimeFmt)}",
                if (e.seat.isNotEmpty()) "座位 ${e.seat}" else "",
            ).filter { it.isNotBlank() }.joinToString("  "),
            style = ScnuType.RowSummary,
            color = ScnuInk.Panel.Secondary,
        )
        Spacer(Modifier.height(ScnuSpace.s))
        RoomLines(e.roomParts, compact = false)
    }
}

/** 墨面里的倒计时颜色：进行中/不足一天 Error，三天内 Warning，其余面板强调色 */
@Composable
private fun countdownColor(countdown: CountdownUi): androidx.compose.ui.graphics.Color {
    val days = countdown.value.toIntOrNull()
    return when {
        countdown.urgent -> ScnuInk.Night.Error
        countdown.unit == "天" && days != null && days <= 3 -> ScnuInk.Night.Warning
        else -> ScnuInk.Panel.Accent
    }
}

/** 打开系统日历的新建日程页；设备无日历应用时 Toast 提示 */
private fun addToCalendar(ctx: Context, e: ExamRow) {
    val zone = ZoneId.systemDefault()
    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, e.course)
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,
            e.startAt.atZone(zone).toInstant().toEpochMilli())
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME,
            e.endAt.atZone(zone).toInstant().toEpochMilli())
    }
    try {
        ctx.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(ctx, "未找到日历应用，无法加入日程", Toast.LENGTH_SHORT).show()
    }
}

/** 一场考试（72dp）：左 56dp 日期块 + 课程/时间/考场 + 右端倒计时徽章与加入日历 */
@Composable
private fun ExamItemRow(e: ExamRow, now: LocalDateTime) {
    val ctx = LocalContext.current
    val countdown = countdownUi(e, now)
    val cs = MaterialTheme.colorScheme
    val past = countdown == null
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ── 左：56dp 竖排日期（MM-dd + 周X） ──
        Column(
            Modifier.width(56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "%02d-%02d".format(e.date.monthValue, e.date.dayOfMonth),
                style = ScnuType.DataInline,
                color = if (past) cs.onSurfaceVariant else cs.onSurface,
                maxLines = 1,
            )
            Text(
                e.date.format(ExamWeekFmt),
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(ScnuSpace.s))
        // ── 中：课程名 + 时间/座位 + 考场一行 ──
        Column(Modifier.weight(1f)) {
            Text(
                e.course,
                style = ScnuType.RowTitle,
                color = if (past) cs.onSurfaceVariant else cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                listOf(
                    "${e.timeStart.format(ExamTimeFmt)}-${e.timeEnd.format(ExamTimeFmt)}",
                    if (e.seat.isNotEmpty()) "座位 ${e.seat}" else "",
                ).filter { it.isNotBlank() }.joinToString("  "),
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                roomLine(e.roomParts),
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        // ── 右：倒计时徽章 + 加入日历 ──
        Column(horizontalAlignment = Alignment.End) {
            if (countdown != null) {
                CountdownBadge(countdown)
            } else {
                ScnuBadge("已结束", tone = ScnuBadgeTone.Muted)
            }
            IconButton(
                onClick = { addToCalendar(ctx, e) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    Icons.Outlined.Event,
                    contentDescription = "加入日历",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 倒计时徽章：数字 + 单位；≤1 天 Error 底、≤3 天 Warning 底、其余 AccentSoft 底。 */
@Composable
private fun CountdownBadge(countdown: CountdownUi) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val days = countdown.value.toIntOrNull()
    val warning = countdown.unit == "天" && days != null && days <= 3
    val (bg, fg) = when {
        countdown.urgent -> cs.errorContainer to cs.error
        warning -> (
            if (dark) ScnuInk.Night.WarningSoft else ScnuInk.Day.WarningSoft
            ) to (if (dark) ScnuInk.Night.Warning else ScnuInk.Day.Warning)
        else -> cs.primaryContainer to cs.primary
    }
    Row(
        Modifier
            .heightIn(min = 22.dp)
            .background(bg, ScnuGeometry.CapsuleShape)
            .padding(horizontal = ScnuSpace.xs, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            countdown.value,
            style = if (countdown.unit.isEmpty()) ScnuType.Caption else ScnuType.DataMicro,
            color = fg,
            maxLines = 1,
        )
        if (countdown.unit.isNotEmpty()) {
            Text(
                countdown.unit,
                style = ScnuType.Caption,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

/** 考场一行：校区 楼栋 房间；全空 = 待定 */
private fun roomLine(room: RoomParts): String {
    val parts = listOf(room.campus, room.building, room.room).filter { it.isNotBlank() }
    return if (parts.isEmpty()) "考场待定" else parts.joinToString(" ")
}

/** 考场三段式：校区 / 楼栋 / 房间分行，字段名左对齐；墨面内自动取面板深色文字 */
@Composable
private fun RoomLines(room: RoomParts, compact: Boolean) {
    val cs = MaterialTheme.colorScheme
    if (room.campus.isEmpty() && room.building.isEmpty() && room.room.isEmpty()) {
        Text("考场待定", style = ScnuType.Caption, color = cs.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else ScnuSpace.xxs)) {
        if (room.campus.isNotEmpty()) RoomLine("校区", room.campus, compact, emphasize = false)
        if (room.building.isNotEmpty()) RoomLine("楼栋", room.building, compact, emphasize = false)
        if (room.room.isNotEmpty()) RoomLine("房间", room.room, compact, emphasize = true)
    }
}

@Composable
private fun RoomLine(label: String, value: String, compact: Boolean, emphasize: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.width(RoomLabelWidth),
        )
        Text(
            value,
            style = if (compact) ScnuType.Caption else ScnuType.RowSummary,
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}


/** 工具条只显示短学期码（26-27-1）；弹窗里仍用完整学期名。 */
private fun compactTermLabel(code: String, full: String?): String {
    val label = full ?: return code
    if (label.contains("全部")) return label
    val digits = code.filter { it.isDigit() }
    if (digits.length == 5) {
        val yy = digits.take(2).toIntOrNull() ?: return label
        val sem = digits.last().digitToIntOrNull() ?: return label
        return "%02d-%02d-%d".format(yy, yy + 1, sem)
    }
    return label
}
