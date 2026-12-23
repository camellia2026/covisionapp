package cn.edu.sicnu.scnujw.ui.schedule

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.ui.common.CourseDetailSheet
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.ScheduleWeekGrid
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.WeekNavigator
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.pinchToZoom
import cn.edu.sicnu.scnujw.ui.common.rememberTodayDow
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 个人课表正文（不含 `ScnuPage` 外壳）。
 *
 * 2.1.0 起课表并入首页：首页把它当 LazyColumn 里的一段渲染，高度由 [gridHeight] 给定
 * （`ScheduleWeekGrid` 自己双向滚动，扔进外层滚动列表必须给确定高度，否则手势会打架）。
 * `schedule` 路由仍保留一个 `ScnuPage("课表") { SchedulePane(...) }` 的壳，供 `webauth` 回跳与旧路由转发。
 *
 * 数据拉取在本组件内完成：ViewModel 随宿主页的 NavBackStackEntry 走，
 * 首页上的实例与旧路由上的实例互不影响，`loaded` 标记会自动去重。
 */
@Composable
fun SchedulePane(
    vm: ScheduleViewModel = viewModel(),
    nav: NavController? = null,
    /** 周网格的固定高度；null = 撑满父容器（旧路由的整页壳用）。 */
    gridHeight: androidx.compose.ui.unit.Dp? = null,
    /** 承载壳的修饰符；平板右栏需要 `fillMaxHeight()` 才能让内部 `weight(1f)` 生效。 */
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
) {
    val ctx = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) { if (!vm.loaded) vm.load(ctx) }
    // 2.2.3：AI 或详情弹层改了本地课程之后重读（不重读就一直是旧课表）
    val localRevision = cn.edu.sicnu.scnujw.core.schedule.LocalCourses.revision
    LaunchedEffect(localRevision) { if (vm.loaded) vm.load(ctx) }
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            // 只有「还没有任何课表且上次失败」时才在回前台重试，避免每次 resume 都联网
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                vm.schedule == null && vm.error != null
            ) {
                vm.load(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val schedule = vm.schedule
    val todayDow = rememberTodayDow()
    // 周/日视图与缩放只属于个人课表：班级/教室课表仍走默认基线。
    var mode by rememberSaveable { mutableStateOf(ScheduleMode.WEEK) }
    var day by rememberSaveable { mutableIntStateOf(todayDow) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    // 点课程块 → 执行计划详情
    var detailSession by remember { mutableStateOf<CourseSession?>(null) }
    var semesterSheet by rememberSaveable { mutableStateOf(false) }
    val semesterName = schedule?.semesterLabel?.takeIf { it.isNotBlank() }
    val adminMode = LocalAdminMode.isOn(ctx)

    Column(modifier.fillMaxWidth()) {
        // 2.2.1：两端共用一行工具条 —— 学期 / 周次 / 按周按日。
        // 手机原来是三行（学期一行、周次一行、按周按日一行），光工具条就吃掉近 140dp，
        // 课表本身只剩小半屏，用户反馈「展示范围太小」。窄屏把「本周」与学期文字收成图标。
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < COMPACT_TOOLBAR_WIDTH
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScnuPickerChip(
                    // 定位到学期之后只露「学期」两个字：完整学期名在弹层里，
                    // 往届学期写成「往届」，一眼能看出现在看的不是本学期。
                    value = when {
                        compact -> ""
                        vm.isCurrentSemester -> "学期"
                        else -> "往届"
                    },
                    iconOnly = compact,
                    onClick = {
                        semesterSheet = true
                        vm.loadSemesters(ctx)
                    },
                    enabled = !adminMode,
                )
                Spacer(Modifier.width(ScnuSpace.xxs))
                WeekNavigator(
                    week = vm.selectedWeek,
                    currentWeek = vm.currentWeek,
                    onPrev = vm::prevWeek,
                    onNext = vm::nextWeek,
                    onThisWeek = { if (vm.isCurrentSemester) vm.thisWeek() else vm.selectCurrentSemester(ctx) },
                    modifier = Modifier.weight(1f),
                    showThisWeek = vm.isCurrentSemester && !compact,
                    maxWeek = vm.maxWeek,
                    onPickWeek = vm::pickWeek,
                    // 窄屏把「本周」文字收走后，周次菜单第一行就是这个入口（2.2.2）
                    pinnedThisWeek = vm.isCurrentSemester,
                )
                Spacer(Modifier.width(ScnuSpace.xxs))
                ScnuSegmented(
                    options = ScheduleMode.entries.toList(),
                    selected = mode,
                    onSelect = { next ->
                        mode = next
                        if (next == ScheduleMode.DAY && vm.selectedWeek == vm.currentWeek) day = todayDow
                    },
                    label = { if (it == ScheduleMode.WEEK) "按周" else "按日" },
                    // 分段控件的文字是两字，「按周」比「按日」窄一像素都不该差 —— 给固定宽度。
                    modifier = Modifier.width(if (compact) 108.dp else 124.dp),
                )
            }
        }

        if (mode == ScheduleMode.DAY) {
            ScnuSegmented(
                options = (1..7).toList(),
                selected = day,
                onSelect = { day = it },
                label = { "周${SCHEDULE_DAY_NAMES[it - 1]}" },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
            )
        }

        ScnuNotice(
            vm.notice,
            modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
            tone = ScnuNoticeTone.Warning,
        )

        // 今日条（§5.4）：周导航之后、周网格之前；焦点课（正在上课 / 下一节）用 AccentSoft 强调。
        // 只在查看当前周且今天有课时出现，翻到别的周不占位；日视图自己就是按天列表，不重复。
        if (mode == ScheduleMode.WEEK && vm.isCurrentSemester) {
            schedule?.let { s ->
                ScheduleTodayStrip(
                    sessions = s.sessions,
                    week = vm.selectedWeek,
                    todayDow = todayDow,
                    currentWeek = vm.currentWeek,
                    onCourseClick = { detailSession = it },
                )
            }
        }

        val bodyModifier = if (gridHeight != null) {
            Modifier.fillMaxWidth().height(gridHeight)
        } else {
            Modifier.fillMaxWidth().weight(1f)
        }

        when {
            // 管理员本地测试模式不连教务：直接给出说明，不去发注定失败的请求。
            adminMode && schedule == null -> {
                Box(bodyModifier, contentAlignment = Alignment.Center) {
                    AdminScheduleHint()
                }
            }

            schedule == null && vm.error != null -> {
                val issue = vm.issue ?: DataIssue.SERVER
                val copy = issueCopy(issue, subject = "课表")
                Box(bodyModifier, contentAlignment = Alignment.Center) {
                    ScnuStateView(
                        title = copy.title,
                        body = copy.body,
                        isError = copy.isError,
                        actionLabel = if (issue == DataIssue.AUTH_EXPIRED) "去验证" else copy.action,
                        onAction = {
                            if (issue == DataIssue.AUTH_EXPIRED && nav != null) {
                                nav.navigate("auth?system=jwcxk&mode=reauth&ret=home")
                            } else {
                                vm.load(ctx, force = true)
                            }
                        },
                        secondaryLabel = if (issue == DataIssue.AUTH_EXPIRED) "重新加载" else "补一次课表登录",
                        onSecondaryAction = {
                            if (issue == DataIssue.AUTH_EXPIRED) {
                                vm.load(ctx, force = true)
                            } else {
                                nav?.navigate(
                                    "webauth?url=" + android.net.Uri.encode(
                                        "https://jwcxk.sicnu.edu.cn/student/sso/login"
                                    )
                                )
                            }
                        },
                    )
                }
            }

            schedule == null -> Box(bodyModifier, contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = "正在读取课表",
                    body = "正在从教务系统获取本学期课程。",
                    loading = true,
                )
            }

            schedule.sessions.isEmpty() -> Box(bodyModifier, contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = "本学期暂无课表",
                    actionLabel = "重新加载",
                    onAction = { vm.load(ctx, force = true) },
                )
            }

            else -> {
                if (mode == ScheduleMode.DAY) {
                    ScheduleDayList(
                        sessions = schedule.sessions,
                        week = vm.selectedWeek,
                        currentWeek = if (vm.isCurrentSemester) vm.currentWeek else 0,
                        day = day,
                        todayDow = todayDow,
                        onCourseClick = { detailSession = it },
                        modifier = bodyModifier,
                    )
                } else {
                    Box(
                        bodyModifier.pinchToZoom { delta ->
                            zoom = (zoom * delta).coerceIn(MIN_SCHEDULE_ZOOM, MAX_SCHEDULE_ZOOM)
                        },
                    ) {
                        ScheduleWeekGrid(
                            sessions = schedule.sessions,
                            week = vm.selectedWeek,
                            currentWeek = vm.currentWeek,
                            todayDow = todayDow,
                            onCourseClick = { detailSession = it },
                            zoom = zoom,
                            focusDay = if (vm.isCurrentSemester && vm.selectedWeek == vm.currentWeek) todayDow else null,
                            // 平板：日宽撑满剩下的宽度，不让 7 天右侧空一块
                            fillWidth = rememberTwoPane(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "左右滑动查看整周 · 双指缩放",
                            style = ScnuType.Description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        // 2.2.1：数据新鲜度从工具条挪到这一行，工具条只留三项，
                        // 手机才放得下「学期 + 周次 + 按周/按日」一行。
                        if (vm.source.isNotBlank()) {
                            ScnuFreshnessPill(
                                freshness = if (vm.refreshing || vm.source == DATA_SOURCE_LIVE) {
                                    ScnuFreshness.Live
                                } else {
                                    ScnuFreshness.Cached
                                },
                                onRefresh = { vm.load(ctx, force = true) },
                                refreshing = vm.refreshing,
                            )
                        }
                    }
                }
            }
        }
    }

    if (semesterSheet) {
        ScnuOptionDialog(
            visible = true,
            title = "学期",
            options = vm.semesterOptions.map { option ->
                ScnuOption(
                    id = option.id,
                    label = option.name,
                    subtitle = if (option.id == vm.currentSemesterId) "当前学期" else null,
                )
            },
            selected = vm.selectedSemesterId,
            onSelect = { vm.selectSemester(ctx, it) },
            onDismissRequest = { semesterSheet = false },
            emptyText = when {
                vm.semesterLoading -> "正在读取学期…"
                !vm.semesterError.isNullOrBlank() -> vm.semesterError.orEmpty()
                else -> "没有可选学期"
            },
        )
    }

    detailSession?.let { s ->
        // 2.2.3：本地课程在教务里不存在，走执行计划查询只会得到「没找到」，
        // 所以这里按 local 标记分流到自己的弹层。
        val local = if (s.local) {
            cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore.read(ctx).firstOrNull { it.id == s.lessonId }
        } else {
            null
        }
        if (local != null) {
            LocalCourseSheet(
                course = local,
                onDismiss = { detailSession = null },
                onDeleted = { vm.reload(ctx) },
            )
        } else {
            CourseDetailSheet(
                courseName = s.name,
                term = null,        // 课表对应选课结果页默认（当前）学期
                courseCode = "",
                onDismiss = { detailSession = null },
            )
        }
    }
}

/**
 * 管理员本地测试模式下的课表占位。
 *
 * 不伪造课表数据：只说明「本模式不连教务」，并给出唯一的真实出路（走统一认证登录）。
 */
@Composable
private fun AdminScheduleHint() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.CalendarMonth,
            contentDescription = null,
            tint = cs.onSurfaceVariant,
            modifier = Modifier.size(32.dp),
        )
        Text(
            "课表需要教务登录",
            style = ScnuType.RowTitle,
            color = cs.onSurface,
            modifier = Modifier.padding(top = ScnuSpace.xs),
        )
        Text(
            "当前是管理员本地测试模式，不连接教务系统。要用课表请走「登录」进入统一身份认证。",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = ScnuSpace.xxs),
        )
    }
}

/** 个人课表的两种视图；班级/教室课表不暴露这个开关。 */
enum class ScheduleMode { WEEK, DAY }

private val SCHEDULE_DAY_NAMES = listOf("一", "二", "三", "四", "五", "六", "日")

private const val MIN_SCHEDULE_ZOOM = 0.8f
private const val MAX_SCHEDULE_ZOOM = 1.5f

/** 窄于这个宽度时，工具条收起「本周」与学期文字，换成纯图标。 */
private val COMPACT_TOOLBAR_WIDTH = 420.dp
