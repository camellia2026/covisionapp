package cn.edu.sicnu.scnujw.ui.academics

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jw.CreditCategory
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.LearnCourse
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ProgressParser
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInkPanel
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.creditProgressLine
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.fmtCredit
import cn.edu.sicnu.scnujw.ui.common.freshnessOf
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.millisOf
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuInk
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch


class ProgressViewModel : ViewModel() {
    var progress by mutableStateOf<LearnProgress?>(null)
        private set
    var source by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var loaded by mutableStateOf(false)   // 已完成一次加载
        private set
    var refreshing by mutableStateOf(false) // 正在联网刷新（已有数据时用提示条展示）
        private set

    /** 最近一次联网刷新的结果：供角标「已更新」判定（null=本次未联网） */
    var lastRefreshOk by mutableStateOf<Boolean?>(null)
        private set

    /** 无缓存时的致命错误分类（登录失效/无网/校园网/服务端） */
    var issue by mutableStateOf<DataIssue?>(null)
        private set

    /** 有缓存时的降级提示 */
    var notice by mutableStateOf<String?>(null)
        private set

    /** 缓存优先：当天缓存直接用；跨天自动刷新；失败保留旧缓存，无缓存时给可操作状态 */
    fun load(ctx: Context, force: Boolean = false) {
        issue = null
        notice = null
        viewModelScope.launch(Dispatchers.IO) {
            var cached: cn.edu.sicnu.scnujw.core.jw.ScoreCache.CachedPage? = null
            cached = cn.edu.sicnu.scnujw.core.jw.ScoreCache.readPage(
                ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.PROGRESS
            )
            if (cached != null) {
                val p = ProgressParser.parse(cached.html)
                // 空分类也是合法空态（新生/培养方案未下发）：同样要上屏，
                // 否则当天再进入会卡在「正在读取学习进度」且没有刷新入口（2026-10-29 修）。
                applyResult(p, cn.edu.sicnu.scnujw.core.jw.ScoreCache.dailyLabel(cached.fetchedAt))
                if (!force && !cn.edu.sicnu.scnujw.core.jw.ScoreCache.needDailyRefresh(cached.fetchedAt)) {
                    return@launch
                }
            }
            refreshing = true
            lastRefreshOk = null
            try {
                val html = JwClient.fetchLearnProgress()
                val online = ProgressParser.parse(html)
                // 结构完整但没有任何模块 = 新生/培养方案未下发，按正常空态处理；
                // 连页面骨架都没有才是结构异常。
                if (online.categories.isEmpty() && !ProgressParser.hasProgressPage(html)) {
                    // 诊断事件：只写页面路径与结论，HTML 由 JwClient 的 http 记录负责
                    cn.edu.sicnu.scnujw.core.diag.Diag.recordEvent(
                        "parse",
                        "学习进度页结构异常：找不到学分模块（${JwClient.LEARN_PROGRESS}）",
                    )
                    throw IllegalStateException("学习进度页结构异常（找不到学分模块）")
                }
                cn.edu.sicnu.scnujw.core.jw.ScoreCache.writePage(
                    ctx, cn.edu.sicnu.scnujw.core.jw.ScoreCache.Keys.PROGRESS, html
                )
                applyResult(online, "实时")
                lastRefreshOk = true
            } catch (e: Exception) {
                android.util.Log.w("Progress", "在线加载失败: ${e.javaClass.simpleName}: ${e.message}")
                val kind = dataIssueOf(e)
                // 有缓存降级显示缓存并给非阻塞提示；无缓存才落错误面板
                if (cached == null) {
                    issue = kind
                    error = "学习进度暂时读不到。" + networkHint(e)
                    loaded = true
                } else {
                    notice = staleNotice(dataIssueShort(kind))
                }
                lastRefreshOk = false
            } finally {
                refreshing = false
            }
        }
    }

    private fun applyResult(p: LearnProgress, src: String) {
        progress = p
        source = src
        loaded = true
        error = null
    }
}

@Composable
fun ProgressScreen(
    vm: ProgressViewModel = viewModel(),
    nav: NavController? = null,
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (!vm.loaded && vm.error == null) vm.load(ctx) }
    // 回到前台且缓存不是今天时静默复检（页面自己的 load 会判断是否联网）
    ScnuResumeRefresh { if (vm.loaded) vm.load(ctx) }
    val p = vm.progress

    // 已展开的分类名集合；rememberSaveable 保证旋转/重建后展开状态还在
    var expanded by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<String>()) }

    ScnuPage(
        title = "学习进度",
        wideMaxWidth = 1100.dp,
        onBack = nav?.let { n -> { n.navigateUp() } },
        actions = {
            // 数据源角标兼手动刷新：没有来源时不出
            if (vm.source.isNotBlank()) {
                ScnuFreshnessPill(
                    freshness = freshnessOf(vm.source),
                    atMillis = millisOf(vm.source),
                    refreshing = vm.refreshing,
                    onRefresh = { vm.load(ctx, force = true) },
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

            when {
                vm.issue != null -> {
                    val issue = vm.issue ?: DataIssue.SERVER
                    val copy = issueCopy(issue, subject = "学习进度")
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        ScnuStateView(
                            title = copy.title,
                            body = copy.body,
                            isError = copy.isError,
                            actionLabel = copy.action,
                            onAction = {
                                if (issue == DataIssue.AUTH_EXPIRED && nav != null) {
                                    nav.navigate("auth?system=zf&mode=reauth&ret=progress")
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
                        title = "正在读取学习进度",
                        loading = true,
                    )
                }
                p == null || p.categories.isEmpty() -> Box(
                    Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = "本学期暂无学习进度",
                        actionLabel = RETRY,
                        onAction = { vm.load(ctx, force = true) },
                    )
                }
                // 2.2.5：平板从「400dp 自适应网格」改成主从两栏 —— 分类列表在左、
                // 选中分类的课程清单在右。网格的展开/收起在宽屏上是反直觉的（右列也会跟着变高变矮），
                // 而且与成绩 / 培养计划 / 空闲教室的宽屏形态不一致。
                rememberTwoPane() -> Box(Modifier.fillMaxWidth().weight(1f)) {
                    ProgressTwoPane(p, expanded, onPick = { name ->
                        expanded = if (name in expanded) emptySet() else setOf(name)
                    })
                }
                else -> LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = ScnuSpace.l),
                ) {
                    item(key = "total") { TotalProgressInkPanel(p) }
                    item(key = "section") {
                        ScnuSectionTitle(
                            title = "分类学分",
                            count = "${p.categories.size} 类",
                            modifier = Modifier.padding(
                                start = ScnuGeometry.PageMargin,
                                end = ScnuGeometry.PageMargin,
                                top = ScnuSpace.s,
                                bottom = ScnuSpace.xs,
                            ),
                        )
                    }
                    itemsIndexed(p.categories, key = { i, c -> "$i-${c.name}" }) { _, c ->
                        CategoryGroup(
                            c = c,
                            expanded = c.name in expanded,
                            onToggle = {
                                expanded = if (c.name in expanded) expanded - c.name
                                else expanded + c.name
                            },
                            modifier = Modifier.padding(bottom = ScnuSpace.s),
                        )
                    }
                }
            }
        }
    }
}

/* ─────────────────────────── 总进度墨面 ─────────────────────────── */

/** 总进度墨面：完成率 DataMetric + 10dp 进度条 + 已修/未修门数；未达标用中性色 */
@Composable
private fun TotalProgressInkPanel(p: LearnProgress, pageMargin: Boolean = true) {
    val ratio = p.totalRatio.coerceIn(0f, 1f)
    val percent = (ratio * 100).roundToInt()
    val remain = (p.totalRequired - p.totalEarned).coerceAtLeast(0.0)
    val graded = p.categories.sumOf { c -> c.courses.count { it.score != "×" } }
    val ungraded = p.categories.sumOf { c -> c.courses.count { it.score == "×" } }

    ScnuInkPanel(
        modifier = Modifier.padding(
            start = if (pageMargin) ScnuGeometry.PageMargin else 0.dp,
            end = if (pageMargin) ScnuGeometry.PageMargin else 0.dp,
            top = ScnuSpace.xxs,
            bottom = ScnuSpace.xs,
        ),
    ) {
        // 2.2.5：百分比 + 学分 + 门数三块同屏。之前是两个数字竖着叠、下面再叠一行小字，
        // 宽屏上左半边全是空白；现在大数字在左，右侧两列小字各答一个问题。
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("总学分进度", style = ScnuType.Description, color = ScnuInk.Panel.Secondary)
                Spacer(Modifier.height(ScnuSpace.xxs))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "$percent",
                        style = ScnuType.DataMetric,
                        color = ScnuInk.Panel.Accent,
                    )
                    Text(
                        "%",
                        style = ScnuType.RowTitle,
                        color = ScnuInk.Panel.Accent,
                        modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    creditProgressLine(fmtCredit(p.totalEarned), fmtCredit(p.totalRequired)),
                    style = ScnuType.RowSummary,
                    color = ScnuInk.Panel.Secondary,
                )
                Spacer(Modifier.height(2.dp))
                // 分组口径与分类卡一致：有成绩 = 已修，成绩标「×」= 未修
                Text(
                    "已修 $graded 门 · 未修 $ungraded 门",
                    style = ScnuType.RowSummary,
                    color = ScnuInk.Panel.Secondary,
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.s))
        ProgressTrack(
            ratio = ratio,
            highlight = true,
            trackColor = ScnuInk.Panel.Hairline,
            fillColor = ScnuInk.Panel.Accent,
        )
        Spacer(Modifier.height(ScnuSpace.s))
        Text(
            if (remain > 0) "还差 ${fmtCredit(remain)} 学分达到最低要求"
            else "已满足最低学分要求",
            style = ScnuType.Description,
            // 未达标用中性色，已达标才用强调色
            color = if (remain > 0) ScnuInk.Panel.Secondary else ScnuInk.Panel.Accent,
        )
    }
}

/* ─────────────────────────── 分类组 ─────────────────────────── */

/**
 * 单个学分模块：默认收起，只显示 已修/应修 + 完成率 + 备注；
 * 点击头部展开该类课程清单（已修在前、未修在后；行内容为课名/学分/成绩/学期）。
 */
@Composable
private fun CategoryGroup(
    c: CreditCategory,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    // 单列时由 ScnuGroup 自带页边距；网格里页边距已经由 contentPadding 给，
    // 再各加 16dp 会让两列之间空出 44dp，卡面也被挤窄。
    pageMargin: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    ScnuGroup(pageMargin = pageMargin, modifier = modifier) {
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    creditProgressLine(fmtCredit(c.earned), fmtCredit(c.required)),
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
                // 2.2.5：收起态不再挤第三行门数（64dp 里三层小字太密）；展开后由
                // CourseList 的两组组头分别给出「已修 N 门 / 未修 M 门」，信息并没有丢。
            }
            Spacer(Modifier.width(ScnuSpace.s))
            val percent = c.ratio?.let { "${(it * 100).roundToInt()}%" }
            Text(
                percent ?: "—",
                style = ScnuType.DataInline,
                color = if (c.finished) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "收起课程清单" else "展开课程清单",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        c.ratio?.let { r ->
            // 达标才用强调色，其余用中性色，避免整页强调色泛滥
            ProgressTrack(
                ratio = r,
                highlight = c.finished,
                modifier = Modifier.padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
            )
        }
        if (c.note.isNotEmpty()) {
            Text(
                c.note,
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    start = ScnuGeometry.CardInset,
                    end = ScnuGeometry.CardInset,
                    top = ScnuSpace.xs,
                ),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuDivider()
            CourseList(c)
        }
    }
}

/**
 * 展开后的课程明细：按成绩分两组——已修（成绩非 ×）在前，
 * 未修（× 行，中性色降级）在后。行数多时限制高度并在卡片内部滚动。
 */
@Composable
private fun CourseList(c: CreditCategory) {
    if (c.courses.isEmpty()) {
        Text(
            "暂无课程明细",
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(ScnuGeometry.CardInset),
        )
        return
    }
    // Parser 约定：成绩 "×" 表示未修/未出成绩，其余（数字 / 优）视为已修
    val graded = c.courses.filter { it.score != "×" }
    val ungraded = c.courses.filter { it.score == "×" }
    // heightIn + verticalScroll：课程多时固定最大高度，卡片内部滚动，不撑爆外层列表
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp)
            .couiVerticalScroll(rememberScrollState()),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.xs),
        ) {
            CourseGroup(label = "已修", courses = graded)
            CourseGroup(label = "未修", courses = ungraded, muted = true)
        }
    }
}

/**
 * 一组课程 + 组头；组内无课程时整组（含组头）不渲染。
 * 组头门数走 DataMicro；[muted] 用中性色降级，不用整块 alpha。
 */
@Composable
private fun CourseGroup(
    label: String,
    courses: List<LearnCourse>,
    muted: Boolean = false,
) {
    if (courses.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    if (muted) Spacer(Modifier.height(ScnuSpace.s))

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(
            label,
            style = ScnuType.Caption,
            color = if (muted) cs.onSurfaceVariant else cs.onSurface,
            modifier = Modifier.padding(bottom = 3.dp),
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            "${courses.size}",
            style = ScnuType.DataMicro,
            color = if (muted) cs.onSurfaceVariant else cs.onSurface,
        )
        Text(
            "门",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            "小计 ${fmtCredit(courses.sumOf { it.credit ?: 0.0 })} 学分",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp),
        )
    }
    Spacer(Modifier.height(2.dp))

    Column(Modifier.fillMaxWidth()) {
        courses.forEachIndexed { i, course ->
            if (i > 0) ScnuDivider()
            CourseRow(course, muted)
        }
    }
}

/** 单门课程行：课名 + 学分 + 成绩；有学期/属性时补一行小字（细竖线分隔） */
@Composable
private fun CourseRow(course: LearnCourse, muted: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val textColor = if (muted) cs.onSurfaceVariant else cs.onSurface
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                course.name,
                modifier = Modifier.weight(1f),
                style = ScnuType.RowSummary,
                color = textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(ScnuSpace.s))
            Text(
                course.credit?.let { "${fmtCredit(it)} 学分" } ?: "—",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(
                course.score ?: "—",
                style = ScnuType.RowValue,
                fontWeight = FontWeight.SemiBold,
                color = if (muted) cs.onSurfaceVariant else scoreColor(course.score),
                maxLines = 1,
            )
        }
        // 学期为页面原样标记（如"第二学年一"）；属性取自课程名"（属性：X）"
        val meta = listOfNotNull(
            course.term?.let { "学期 $it" },
            course.category?.let { "属性 $it" },
        )
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                meta.forEachIndexed { i, part ->
                    if (i > 0) MetaBar()
                    Text(
                        part,
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 1dp 细竖线：替代中点连接符，分隔两段同级信息 */
@Composable
private fun MetaBar() {
    Box(
        Modifier
            .padding(horizontal = 6.dp)
            .width(1.dp)
            .height(10.dp)
            .background(MaterialTheme.colorScheme.outline),
    )
}

/**
 * 成绩颜色：只分「已修 / 未修」两级——已修用正文色，未修与未通过（含标「×」）用中性色。
 * 本页是学分达成视图，不用 error 红（§4.5「未达标用中性色，不用 error」）。
 */
@Composable
private fun scoreColor(score: String?): Color {
    val scheme = MaterialTheme.colorScheme
    if (score == null || score == "×") return scheme.onSurfaceVariant
    val n = score.toDoubleOrNull()
    return if (n != null && n < 60) scheme.onSurfaceVariant else scheme.onSurface
}

/* ─────────────────────────── 平板：主从两栏（2.2.5） ─────────────────────────── */

/**
 * 平板版学习进度：左分类列表 / 右选中分类的课程清单。
 *
 * 为什么换掉 2.1.x 的 `LazyVerticalGrid(Adaptive(400.dp))`：网格里每张卡各自展开/收起，
 * 一列变高会把同一行的另一张卡也撑出空白，宽屏上读起来像错行；而且其余学业页
 * （成绩 / 培养计划 / 空闲教室）在平板上都是主从，只有这一页是网格。
 *
 * 右侧「未选中」时给一句提示，不自动选第一类 —— 打开就知道总共有几类、各占多少，
 * 比默认落进某一类的课程清单更有用。
 */
@Composable
private fun ProgressTwoPane(
    p: LearnProgress,
    selected: Set<String>,
    onPick: (String) -> Unit,
) {
    val current = p.categories.firstOrNull { it.name in selected }
    ScnuResizableSplit(
        id = "progress",
        defaultFraction = 0.34f,
        minFraction = 0.24f,
        maxFraction = 0.55f,
        modifier = Modifier.fillMaxSize(),
        left = {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = ScnuGeometry.PageMargin,
                    end = ScnuSpace.s,
                    top = ScnuSpace.xxs,
                    bottom = ScnuSpace.l,
                ),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                item(key = "total") { TotalProgressInkPanel(p, pageMargin = false) }
                item(key = "section") {
                    ScnuSectionTitle(
                        title = "分类学分",
                        count = "${p.categories.size} 类",
                        modifier = Modifier.padding(top = ScnuSpace.s, bottom = ScnuSpace.xxs),
                    )
                }
                items(p.categories, key = { c -> c.name }) { c ->
                    CategorySideRow(c = c, selected = c.name in selected, onClick = { onPick(c.name) })
                }
            }
        },
        right = {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = ScnuSpace.s,
                    end = ScnuGeometry.PageMargin,
                    top = ScnuSpace.xxs,
                    bottom = ScnuSpace.l,
                ),
            ) {
                if (current == null) {
                    item("hint") {
                        ScnuStateView(
                            title = "选择左侧的一个模块",
                            body = "课程清单会显示在这里。",
                        )
                    }
                } else {
                    item("header") {
                        ScnuSectionTitle(
                            title = current.name,
                            count = current.ratio?.let { "${(it * 100).roundToInt()}%" },
                        )
                    }
                    item("detail") {
                        CategoryDetail(c = current)
                    }
                }
            }
        },
    )
}

/** 左栏的一行：名称 + 学分进度 + 百分比；选中铺 `secondaryContainer`（与 `ScnuSideListRow` 同口径）。 */
@Composable
private fun CategorySideRow(c: CreditCategory, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(ScnuGeometry.FieldShape)
            .background(if (selected) cs.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                c.name,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                c.ratio?.let { "${(it * 100).roundToInt()}%" } ?: "—",
                style = ScnuType.DataInline,
                color = if (c.finished) cs.primary else cs.onSurfaceVariant,
            )
        }
        Text(
            creditProgressLine(fmtCredit(c.earned), fmtCredit(c.required)),
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
        )
    }
}

/** 右栏的分类详情：进度条 + 备注 + 课程清单（不再是可折叠卡，直接铺开）。 */
@Composable
private fun CategoryDetail(c: CreditCategory) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = ScnuSpace.xs)) {
        c.ratio?.let { r ->
            ProgressTrack(ratio = r, highlight = c.finished)
            Spacer(Modifier.height(ScnuSpace.s))
        }
        if (c.note.isNotEmpty()) {
            Text(c.note, style = ScnuType.Description, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(ScnuSpace.s))
        }
        ScnuGroup {
            CourseList(c)
        }
    }
}

/**
 * 统一进度条（2.2.5）：10dp → 12dp，并把「轨道 + 填充」这段几何收成一个组件。
 *
 * 之前总进度墨面里手写一份 10dp、分类卡里手写一份 6dp，两处各写一次颜色与圆角 ——
 * 改一档高度要改两处，而且很容易只改到其中一处。
 */
@Composable
private fun ProgressTrack(
    ratio: Float,
    highlight: Boolean,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    fillColor: Color = if (highlight) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(ScnuGeometry.ProgressTrackHeight)
            .clip(ScnuGeometry.CapsuleShape)
            .background(trackColor),
    ) {
        Box(
            Modifier
                .fillMaxWidth(ratio.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(ScnuGeometry.CapsuleShape)
                .background(fillColor),
        )
    }
}
