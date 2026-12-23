package cn.edu.sicnu.scnujw.ui.home

import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.LocalScnuTopBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshness
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuSkeletonBlock
import cn.edu.sicnu.scnujw.ui.common.ScnuStaggeredEnter
import cn.edu.sicnu.scnujw.ui.common.ScnuTimeline
import cn.edu.sicnu.scnujw.ui.common.ScnuTimelineEntry
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.schedule.SchedulePane
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.schedule.ScheduleViewModel
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import cn.edu.sicnu.scnujw.ui.todo.TodoViewModel
import cn.edu.sicnu.scnujw.ui.todo.TodayTodoCard
import cn.edu.sicnu.scnujw.ui.todo.TodoPane
import cn.edu.sicnu.scnujw.ui.todo.TodayTodoSummaryCard
import cn.edu.sicnu.scnujw.ui.todo.TodoSection
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 首页（2.1.8 起）：手机 = 今日两卡 → 下滑整页课表；平板 = 左摘要 + 右课表。
 *
 * 版面理由：
 *  - 手机首屏只留「今日课程」与「今日待办」两张卡 —— 首页回答的是「今天要做什么」，
 *    课表是一张需要整屏对照的表，挤成 440dp 的小窗反而看不清。
 *  - 课表在手机上是**第二页**：独立 item 撑满整屏高度，滚到底就是一整屏课表，
 *    再往上是今日两卡；不引入 Pager —— 课表网格自己要吃横向 + 纵向滚动，
 *    套一层纵向翻页会和它的手势打架。
 *  - 平板两栏：左摘要（问候 / 今日课程 / 待办 / 图书馆）吃三成，右栏课表吃七成；
 *    分隔线可拖动、双击复位（比例存在 `scnu_prefs`）。
 *
 * 结构约束：
 *  - 顶栏 / 底栏都是浮层，让位高度并进 LazyColumn 的 contentPadding；
 *  - 手机端的课表块有确定高度（整屏），否则外层滚动会和网格抢手势；
 *  - 下拉刷新同时刷新今日课程、待办日期与课表。
 */
@Composable
fun HomeScreen(
    nav: NavController,
    vm: HomeViewModel = viewModel(),
    scheduleVm: ScheduleViewModel = viewModel(),
    /** 由 `AppScaffold` 传 Activity 级实例：首页卡片与待办子页操作同一份数据。 */
    todoVm: TodoViewModel,
) {
    val ctx = LocalContext.current
    // 2.2.13：未登录 Dreamcamellia 账号时，首屏顶部一条轻提示。
    // 关闭后不再出现，直到用户登录过再退出（见 AccountPrompt 的说明）。
    //
    // 2.2.13 打磨：以「云账号登录态」为 key 重算。原来的 `remember { ... }` 没有 key，
    // 从账号页登录成功返回后不会重新判断，横幅会一直挂在那里 —— 用户会觉得「登了也没变」。
    //
    // 2.2.17：套一层 `remember`。这一行在组合体里，下拉刷新、30 秒重组都会
    // 重新走一遍 Keystore 解密 + JSON 解析。键取课表**是否已有数据**而不是整个状态：
    // 后者每次刷新都换对象，等于没省；前者只在「首次读到 / 换账号清空」时变，
    // 正好是登录态可能翻转的两个时刻。
    val loaded = vm.scheduleState is CardState.Data<*>
    val cloudLoggedIn = remember(loaded) {
        runCatching { CloudSessionStore.load(ctx).session != null }.getOrDefault(false)
    }
    var promptVisible by remember(cloudLoggedIn) {
        mutableStateOf(shouldShowAccountPrompt(ctx))
    }
    // 登录态翻转时允许首页重新拉一次课表（见 HomeViewModel.onAuthChanged 的说明）。
    LaunchedEffect(cloudLoggedIn) { vm.onAuthChanged(ctx, cloudLoggedIn) }
    val promptSlot: (@Composable () -> Unit)? = if (promptVisible) {
        {
            AccountPromptRow(
                onOpen = { nav.navigate("account") },
                onDismiss = {
                    dismissAccountPrompt(ctx)
                    promptVisible = false
                },
                // 不再自己加左右 padding：外层 LazyColumn 的 contentPadding 已有 16dp，
                // 两处叠加会让横幅比其它卡片多缩进一倍（2.2.13 修）。
            )
        }
    } else {
        null
    }
    LaunchedEffect(Unit) { vm.load(ctx) }
    // 2.2.3：本地课程变了（AI 加课 / 详情弹层删课）就重排首页「今日课程」
    val localRevision = cn.edu.sicnu.scnujw.core.schedule.LocalCourses.revision
    LaunchedEffect(localRevision) { vm.reloadSchedule(ctx) }
    // 从其他页返回：今日课程按自然日复检（磁盘快照命中就不联网），待办跨零点推进到今天
    ScnuResumeRefresh {
        vm.onResume(ctx)
        todoVm.refreshDay(ctx)
    }

    // 课程状态里的「还有多久」每 30 秒推进一次（跨过上课/下课时刻会自动翻转）
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }
    val now = remember(tick) { LocalDateTime.now() }

    // 2.2.2：首页不再挂图书馆预约条，也不再占一张图书馆快捷卡 ——
    // 空位 / 座位预约 / 我的预约 / 通知都收进「图书馆服务」子页（route `library`）。
    // 首页只保留「今日要做什么」（课程 + 待办 + 快捷服务），不再是一条需要登录才出数据的横幅。
    val reservationSlot: (@Composable () -> Unit)? = null

    val listState = rememberLazyListState()

    val twoPane = rememberTwoPane()

    // 平板右栏的两种用途：课表 / 待办。rememberSaveable 保住旋转与进出二级页后的选择。
    var paneTab by rememberSaveable { mutableStateOf(HomePaneTab.SCHEDULE) }
    var todoSection by rememberSaveable(stateSaver = TodoSection.Saver) { mutableStateOf(TodoSection.TODAY) }
    // 被切走的那一栏要保住自己的滚动位置与周/日/缩放 —— SchedulePane 内部都是
    // rememberSaveable，SaveableStateHolder 足以在切回时原样恢复（2.1.9）。
    val paneStateHolder = rememberSaveableStateHolder()

    ScnuPage(
        // 2.2.1：底栏已经写着「首页」，这条顶栏没有返回也没有动作 —— 整条不画，
        // 首屏从状态栏下开始。首页自己的「下午好 + 日期」就是视觉标题。
        title = null,
        largeTitle = false,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = vm.refreshing,
            onRefresh = {
                vm.refresh(ctx)
                scheduleVm.load(ctx, force = true)
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    PaddingValues(
                        start = padding.calculateStartPadding(LocalLayoutDirection.current),
                        top = padding.calculateTopPadding(),
                        end = padding.calculateEndPadding(LocalLayoutDirection.current),
                        bottom = 0.dp,
                    ),
                ),
        ) {
            if (twoPane) {
                // 平板：左摘要 + 右常驻本周课表。默认 2.8:7.2 —— 课表是这一页的主内容，
                // 摘要（问候 / 今日课程 / 待办 / 图书馆）只是指路。
                // 中间分隔线可拖动（双击复位），比例存在 scnu_prefs 里跨会话记忆。
                ScnuResizableSplit(
                    id = "home",
                    // 2.2.1：用户要求 2.8:7.2。左栏要放下「今日待办」的具体任务，
                    // 比只有进度摘要时多占一点宽才不至于把课程名挤断。
                    defaultFraction = 0.28f,
                    minFraction = 0.20f,
                    maxFraction = 0.45f,
                    legacyDefaults = listOf(0.30f, 0.20f),
                    // 顶栏让位由两栏共用的容器统一加一次，右栏课表才不会钻到标题下面
                    modifier = Modifier.padding(top = LocalScnuTopBarInset.current),
                    left = {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = ScnuGeometry.PageMargin,
                                end = ScnuSpace.s,
                                top = ScnuSpace.s,
                                bottom = ScnuSpace.xl,
                            ),
                            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
                        ) {
                            homeSummaryItems(
                                vm = vm,
                                todoVm = todoVm,
                                now = now,
                                onRetry = { vm.loadSchedule(ctx, force = true) },
                                onOpenWeek = {
                                    paneTab = HomePaneTab.SCHEDULE
                                    scheduleVm.selectCurrentSemester(ctx)
                                },
                                onOpenTodo = { paneTab = HomePaneTab.TODO },
                                todoSummary = true,
                                reservation = reservationSlot,
                                accountPrompt = promptSlot,
                            )
                        }
                    },
                    right = {
                        // 2.1.9：右栏先是一条 tab，再是内容。课表与待办在平板上是
                        // 「同一块屏幕的两种用途」—— 课表要横着看，待办要竖着勾。
                        Column(Modifier.fillMaxSize()) {
                            ScnuSegmented(
                                options = HomePaneTab.entries,
                                selected = paneTab,
                                onSelect = { paneTab = it },
                                label = { it.label },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = ScnuSpace.m,
                                        end = ScnuSpace.m,
                                        top = 0.dp,
                                        bottom = ScnuSpace.xxs,
                                    ),
                            )
                            paneStateHolder.SaveableStateProvider(paneTab) {
                                when (paneTab) {
                                    HomePaneTab.SCHEDULE -> key(scheduleVm) {
                                        SchedulePane(
                                            vm = scheduleVm,
                                            nav = nav,
                                            gridHeight = null,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    HomePaneTab.TODO -> TodoPane(
                                        vm = todoVm,
                                        section = todoSection,
                                        showSectionNav = true,
                                        onSectionChange = { todoSection = it },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    },
                )
            } else {
                // 手机：首屏只有「今日两卡」，课表是独立子页 —— 底部常驻一条上拉提示，
                // 上滑或点一下都进 `schedule`。不把课表塞进同一个滚动列表：
                // 课表网格自身吃手势，和纵向滚动抢事件，而且它需要整屏高度才有用。
                Column(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(
                            start = ScnuGeometry.PageMargin,
                            end = ScnuGeometry.PageMargin,
                            // 顶栏是浮层：栏高算进滚动内容上内边距，首项仍露出、滚动时从栏下穿过。
                            top = LocalScnuTopBarInset.current + ScnuSpace.s,
                            bottom = ScnuSpace.l,
                        ),
                        verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
                    ) {
                        homeSummaryItems(
                            vm = vm,
                            todoVm = todoVm,
                            now = now,
                            onRetry = { vm.loadSchedule(ctx, force = true) },
                            onOpenWeek = { nav.navigate("schedule") },
                            onOpenTodo = { nav.navigate("todo") },
                            todoSummary = false,
                            reservation = reservationSlot,
                            accountPrompt = promptSlot,
                        )
                    }
                    SchedulePullUpDock(onOpen = { nav.navigate("schedule") })
                }
            }
        }
    }
}

/**
 * 首页底部的「上滑查看课程表」提示条。
 *
 * 它是**入口**，不是装饰：课表被拆成独立子页后，首页必须留下一个看得见的出口，
 * 否则用户会以为课表没了。
 *
 * 手势实现用 `clickable` + `draggable` 的组合，而不是自己写 `awaitEachGesture`：
 * 自己写的版本在真机上会被 `PullToRefreshBox` 的嵌套滚动先吃掉纵向事件，拖动收不到
 * （2.1.8 实测点按能进、上滑不动）。前者只认「按下抬起且没位移」，后者只认「越过
 * touchSlop 的纵向拖动」，两者天然互斥，不会互相抢事件。
 */
@Composable
private fun SchedulePullUpDock(onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val navInset = LocalScnuNavBarInset.current
    val threshold = with(LocalDensity.current) { PULL_OPEN_DP.toPx() }
    var lift by remember { mutableFloatStateOf(0f) }
    val dragTotal = remember { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = navInset)
            .clip(shape)
            .background(cs.surface)
            .graphicsLayer { translationY = lift }
            .clickable(onClick = onOpen)
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    dragTotal.floatValue += delta
                    // 只在向上拖时跟手；向下拖不移动，避免把提示条拽出容器
                    lift = dragTotal.floatValue.coerceIn(-threshold, 0f)
                },
                onDragStopped = {
                    if (dragTotal.floatValue <= -threshold) onOpen()
                    dragTotal.floatValue = 0f
                    lift = 0f
                },
            )
            .padding(vertical = ScnuSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(cs.outline),
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.KeyboardArrowUp,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Text("上滑查看课程表", style = ScnuType.RowSummary, color = cs.primary)
        }
    }
}

/** 上滑／点击进入课表所需的位移（dp）：太小会把普通滚动误判成上拉。 */
private val PULL_OPEN_DP = 40.dp

/**
 * 首页摘要段（问候 / 今日课程 / 今日待办 / 图书馆预约）：手机与平板左栏共用。
 *
 * 顺序即手机上的阅读顺序：先「今天有什么课」，再「今天还要做什么」，最后才是环境信息。
 */
private fun LazyListScope.homeSummaryItems(
    vm: HomeViewModel,
    todoVm: TodoViewModel,
    now: java.time.LocalDateTime,
    onRetry: () -> Unit,
    onOpenWeek: () -> Unit,
    onOpenTodo: () -> Unit,
    todoSummary: Boolean,
    reservation: (@Composable () -> Unit)?,
    accountPrompt: (@Composable () -> Unit)? = null,
) {
    item(key = "home-greeting") {
        HomeGreeting(vm = vm, now = now)
    }
    item(key = "home-today") {
        // 2.2.6：**有数据才包入场动画**。
        //
        // `ScnuStaggeredEnter` 的首帧是 `visible = false`（入场动画需要），在 `LazyColumn` 里
        // 意味着这一项第一帧占 0 高度 —— 冷启动看起来就是「白一下」（另一层白在窗口主题里，
        // 见 res/values/themes.xml）。没数据时直接渲染卡片自己的骨架，首帧就有结构。
        ScnuEnterWhenReady(ready = vm.scheduleState !is CardState.Loading, index = 0) {
            TodayScheduleCard(
                state = vm.scheduleState,
                notice = vm.scheduleNotice,
                refreshing = vm.scheduleRefreshing,
                now = now,
                onRetry = onRetry,
                onOpenWeek = onOpenWeek,
            )
        }
    }
    item(key = "home-todo") {
        ScnuEnterWhenReady(ready = todoVm.loaded, index = 1) {
            // 平板左栏只放只读摘要（右栏已经有可编辑的待办 tab）；手机放可勾选的简版。
            if (todoSummary) {
                TodayTodoSummaryCard(vm = todoVm, onOpen = onOpenTodo)
            } else {
                TodayTodoCard(vm = todoVm, onOpen = onOpenTodo)
            }
        }
    }
    // 2.2.13 打磨：登录提示挪到「今日待办」下面。
    // 放在最上面会压住首屏的问候与两卡，观感像是「进来先被要登录」；
    // 放在今天的待办之后，用户先看到自己要做的事，再看这条邀请。
    if (accountPrompt != null) {
        item(key = "home-account-prompt") { accountPrompt() }
    }
    if (reservation != null) {
        item(key = "home-libic-reservation") {
            ScnuStaggeredEnter(index = 2) { reservation() }
        }
    }
}

/**
 * 「首帧就在画骨架时，不播入场」的包装（2.2.6 引入，2.2.7 修正判定时机）。
 *
 * 背景：[ScnuStaggeredEnter] 为了跑完整动画，第一帧 `visible = false`；放进 `LazyColumn`
 * 的 item 里，那一帧就是 0 高度 —— 首页两张卡的骨架本该在这一帧出现，被它挡掉就成冷启动白屏。
 *
 * 2.2.6 的写法是「**按当前** `ready` 切分支」，那是错的：`ready` 由 false 变 true 时，
 * 子树从 `content()` 换成 `ScnuStaggeredEnter { content() }`，后者是一个**新实例**
 * （新的 saveable 位置键、`visible` 初值 false），于是骨架先消失一帧再淡入 ——
 * 白屏只是从「数据到达之前」挪到了「数据到达那一刻」。
 *
 * 正确判据是**首帧**：首帧画过骨架的，这一份内容此后一律直接换上，不再播入场；
 * 只有首帧就已就绪（热缓存 / 快路径）时才值得播一次。
 *
 * 判据必须是 `rememberSaveable`：`LazyColumn` 会回收屏外 item，用 `remember` 的话
 * 滚走再滚回来这个标志会按当时的 `ready` 重算成 false，卡片就又播一次入场 ——
 * `ScnuStaggeredEnter` 自己用 `rememberSaveable` 正是为了这个。
 */
@Composable
private fun ScnuEnterWhenReady(
    ready: Boolean,
    index: Int,
    content: @Composable () -> Unit,
) {
    val skeletonFirst = rememberSaveable { !ready }
    if (skeletonFirst) content() else ScnuStaggeredEnter(index = index) { content() }
}

/* ─────────────────────────── 问候 / 日期 ─────────────────────────── */

@Composable
private fun HomeGreeting(vm: HomeViewModel, now: LocalDateTime) {
    val cs = MaterialTheme.colorScheme
    val greeting = when {
        now.hour < 6 -> "夜深了"
        now.hour < 12 -> "早上好"
        now.hour < 18 -> "下午好"
        else -> "晚上好"
    }
    val data = (vm.scheduleState as? CardState.Data<HomeSchedule>)?.value
    val parts = buildList {
        add("${now.monthValue}月${now.dayOfMonth}日 ${WEEKDAYS[now.dayOfWeek.value - 1]}")
        if (data != null && data.today.week in 1..30) add("第${data.today.week}周")
        if (data != null && data.semester.isNotBlank()) add(data.semester)
    }
    Column(Modifier.fillMaxWidth().padding(top = ScnuSpace.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = greeting,
                style = ScnuType.PageTitleExpanded.copy(fontSize = 28.sp, lineHeight = 34.sp),
                color = cs.onBackground,
            )
            // 管理员本地测试模式：页头标一下，免得把它当成正常安装包。
            // 2.2.13 打磨：跟着 [BuildConfig.SHOW_LOCAL_ADMIN_ENTRY] 走 —— 入口默认不显示，
            // 徽标也就没有出现的理由；release 包恒 false。
            if (BuildConfig.SHOW_LOCAL_ADMIN_ENTRY && LocalAdminMode.isOn(LocalContext.current)) {
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge("本地测试", tone = ScnuBadgeTone.Error)
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            text = parts.joinToString("  "),
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ─────────────────────────── 今日时间轴 ─────────────────────────── */

@Composable
internal fun TodayScheduleCard(
    state: CardState<HomeSchedule>,
    notice: String?,
    refreshing: Boolean,
    now: LocalDateTime,
    onRetry: () -> Unit,
    onOpenWeek: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val data = state as? CardState.Data<HomeSchedule>
    // 2.2.1 的自动口径（21:00 之后且今天的课都已上完）只决定「默认显示哪一页」。
    // 2.2.4 起卡内可左右滑：学生手动翻到的页优先，自动值没变就不许把他拽回去。
    val autoTomorrow = data?.value?.showsTomorrow(now) == true
    val dayKey = data?.value?.today?.date ?: now.toLocalDate()
    var page by rememberSaveable { mutableStateOf(HomeCardPage.TODAY) }
    // 上一次算出的自然日：跨零点必须回今日，否则昨晚停在「明日」的卡第二天早上还说明天
    var lastKey by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(autoTomorrow, dayKey) {
        page = HomeCardPage.pageOf(autoTomorrow, dayKey, lastKey, page)
        lastKey = dayKey
    }
    val tomorrowPage = page == HomeCardPage.TOMORROW
    val day = data?.value?.let { if (tomorrowPage) it.tomorrow else it.today }
    val thresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    Column {
        ScnuDataCard(
            // 2.2.17：改成单击就进课表。
            //
            // 2.1.9 当时定的是双击，理由是「单击留给看一眼就走，避免误触」。但真机上
            // 双击是一个**几乎没有视觉线索**的手势：卡上不写、也没人教，学生只会单击一次
            // 然后以为卡片是死的。用户反馈的正是这一点。
            // 现在单击进课表，与下面「今日待办」卡一致 —— 两张卡同一套手感。
            onClick = onOpenWeek,
            header = {
                Text(
                    if (tomorrowPage) "明日课程" else "今日课程",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                if (day != null) {
                    ScnuBadge(
                        text = "${day.courses.size} 节",
                        tone = ScnuBadgeTone.Accent,
                    )
                    // 明日那页补日期：只说「明日课程」不够，学生要能一眼确认是哪天
                    if (tomorrowPage) {
                        Spacer(Modifier.width(ScnuSpace.xxs))
                        Text(
                            "${day.date.monthValue}月${day.date.dayOfMonth}日 ${WEEKDAYS[day.date.dayOfWeek.value - 1]}",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (data != null) {
                    ScnuFreshnessPill(
                        freshness = when {
                            refreshing -> ScnuFreshness.Live
                            data.stale -> ScnuFreshness.Cached
                            else -> ScnuFreshness.Updated
                        },
                        atMillis = data.fetchedAt,
                        onRefresh = onRetry,
                        refreshing = refreshing,
                    )
                }
                Spacer(Modifier.width(ScnuSpace.xs))
                PageDots(
                    current = page,
                    onSelect = { page = it },
                )
            },
        ) {
            when (state) {
                // 2.2.6：整张卡的骨架，不是三根细线。
                // 三根线的总高只有真实卡的三分之一，冷启动时内容会整体往上跳一下；
                // 这里按真实卡的常见形状给：时间轴 3 行（时间列 + 两行文字），每行 40dp。
                CardState.Loading -> Column(
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                ) {
                    repeat(3) { i ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .width(40.dp)
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(cs.surfaceVariant),
                            )
                            Spacer(Modifier.width(ScnuSpace.s))
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                            ) {
                                ScnuSkeletonBlock(height = 14.dp, fraction = if (i == 1) 0.62f else 0.8f)
                                ScnuSkeletonBlock(height = 10.dp, fraction = 0.4f)
                            }
                        }
                    }
                }

                is CardState.Error<*> -> Column {
                    ScnuNotice(text = state.message, tone = ScnuNoticeTone.Error)
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuPrimaryButton(
                        text = "重试",
                        onClick = onRetry,
                        variant = ScnuButtonVariant.Text,
                    )
                }

                CardState.LoggedOut -> Text(
                    text = "登录后查看今日课程",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )

                CardState.NotBound -> Text(
                    text = "还没有绑定课表账号",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )

                is CardState.Data<HomeSchedule> -> CourseCardPages(
                    schedule = state.value,
                    tomorrow = tomorrowPage,
                    now = now,
                    thresholdPx = thresholdPx,
                    onSwipe = { forward -> page = HomeCardPage.swipe(page, forward) },
                    onOpenWeek = onOpenWeek,
                )
            }
        }
        if (notice != null) {
            Spacer(Modifier.height(ScnuSpace.xs))
            ScnuNotice(text = notice, tone = ScnuNoticeTone.Warning)
        }
    }
}

/* ─────────────────────────── 今日 / 明日两页 ─────────────────────────── */

/**
 * 课程卡的两页：今日与明日。横向拖动翻页，切页走交叉淡入淡出。
 *
 * 为什么不用 `HorizontalPager`：这张卡是 `LazyColumn` 的一个 item，高度不受约束；Pager 需要确定的
 * 测量约束，在无界高度里要么塌成 0，要么按两页中较高的一页把另一页也撑高。
 * 这里换 `AnimatedContent`，两页各自按内容量高；手势用 `detectHorizontalDragGestures`，
 * 它只在横向位移超过 touch slop 后才接管，纵向滚动仍交给父列表。
 */
@Composable
private fun CourseCardPages(
    schedule: HomeSchedule,
    tomorrow: Boolean,
    now: LocalDateTime,
    thresholdPx: Float,
    onSwipe: (forward: Boolean) -> Unit,
    onOpenWeek: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    AnimatedContent(
        targetState = tomorrow,
        transitionSpec = {
            // 向前（今日 → 明日）时明日从右侧进、今日向左出；向后反之
            val direction = if (targetState) 1 else -1
            (
                slideInHorizontally(animationSpec = tween(ScnuMotion.enterMillis)) {
                    it / 5 * direction
                } + fadeIn(animationSpec = tween(ScnuMotion.enterMillis))
                ) togetherWith (
                slideOutHorizontally(animationSpec = tween(ScnuMotion.exitMillis)) {
                    -it / 5 * direction
                } + fadeOut(animationSpec = tween(ScnuMotion.exitMillis))
                )
        },
        label = "home-course-page",
    ) { isTomorrow ->
        val page = if (isTomorrow) schedule.tomorrow else schedule.today
        Column(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dx = 0f },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            dx += delta
                        },
                        onDragEnd = {
                            val total = dx
                            dx = 0f
                            when {
                                total <= -thresholdPx -> onSwipe(true)
                                total >= thresholdPx -> onSwipe(false)
                            }
                        },
                    )
                },
        ) {
            if (page.courses.isEmpty()) {
                // 「今天/明天没课」与「课表没数据」分开说
                Text(
                    text = if (isTomorrow) "明天没有课" else "今天没有课",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )
            } else {
                // 明天的课不能因「当前时刻还没结束」而误高亮成今天的下一节。
                val active = if (isTomorrow) -1 else page.activeIndex(now)
                ScnuTimeline(
                    entries = page.courses.mapIndexed { index, course ->
                        ScnuTimelineEntry(
                            id = index,
                            time = course.startAt?.let(::clockLabel)
                                ?: "第${course.startPeriod}节",
                            endTime = course.endAt?.let(::clockLabel),
                            title = course.name,
                            subtitle = listOf(
                                course.room.ifBlank { "教室待定" },
                                course.periodLabel,
                            ).joinToString("  "),
                            current = index == active,
                        )
                    },
                    // 时间轴的行与整张卡同一语义：单击就进课表（2.2.17 由双击改）
                    onEntryClick = { onOpenWeek() },
                )
            }
        }
    }
}

/**
 * 页指示点：两枚 6dp 圆点，当前页实心。
 *
 * 除了指示还兼作入口 —— 不想滑动的人可以直接点，比摸手势更容易发现。
 * 用 `Role.Tab` + `selected` 语义，读屏能念出「第 1 页，共 2 页」。
 */
@Composable
private fun PageDots(current: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(HomeCardPage.PAGES) { index ->
            val isCurrent = index == current
            Box(
                Modifier
                    .size(width = if (isCurrent) 10.dp else 6.dp, height = 6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (isCurrent) cs.primary else cs.outlineVariant)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .semantics {
                        selected = isCurrent
                        contentDescription =
                            if (index == HomeCardPage.TODAY) "今日课程" else "明日课程"
                    },
            )
        }
    }
}

/* ─────────────────────────── 工具 ─────────────────────────── */

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun clockLabel(value: LocalDateTime): String =
    "%02d:%02d".format(value.hour, value.minute)

/** 平板首页右栏的两种用途。 */
internal enum class HomePaneTab(val label: String) {
    SCHEDULE("课程表"),
    TODO("今日待办"),
}
