package cn.edu.sicnu.scnujw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import cn.edu.sicnu.scnujw.BuildConfig
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cn.edu.sicnu.scnujw.core.auth.CasSession
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.jw.SchoolProof
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.ui.classtable.ClassTableScreen
import cn.edu.sicnu.scnujw.ui.classtable.RoomOccupancyScreen
import cn.edu.sicnu.scnujw.ui.common.ScnuBottomBar
import cn.edu.sicnu.scnujw.ui.common.ScnuNavItem
import cn.edu.sicnu.scnujw.ui.common.ScnuNavRail
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.dev.DevBrowseScreen
import cn.edu.sicnu.scnujw.ui.exams.ExamsScreen
import cn.edu.sicnu.scnujw.ui.features.FeaturesScreen
import cn.edu.sicnu.scnujw.ui.features.WidgetGalleryScreen
import cn.edu.sicnu.scnujw.ui.home.HomeScreen
import cn.edu.sicnu.scnujw.ui.home.PlazaScreen
import cn.edu.sicnu.scnujw.ui.login.AuthWebViewScreen
import cn.edu.sicnu.scnujw.ui.login.LoginScreen
import cn.edu.sicnu.scnujw.ui.login.MfaWebViewScreen
import cn.edu.sicnu.scnujw.ui.pickup.PickupCodeScreen
import cn.edu.sicnu.scnujw.ui.pickup.PickupPane
import cn.edu.sicnu.scnujw.ui.pickup.pickupPaneOf
import cn.edu.sicnu.scnujw.ui.pickup.pickupTabOf
import cn.edu.sicnu.scnujw.ui.ai.AiConfigScreen
import cn.edu.sicnu.scnujw.ui.ai.AiScreen
import cn.edu.sicnu.scnujw.ui.competition.CompetitionDetailScreen
import cn.edu.sicnu.scnujw.ui.competition.CompetitionSignedOutGuide
import cn.edu.sicnu.scnujw.ui.competition.CompetitionsScreen
import cn.edu.sicnu.scnujw.ui.competition.CompetitionsTabletScreen
import cn.edu.sicnu.scnujw.ui.common.rememberWideLayout
import cn.edu.sicnu.scnujw.ui.home.ServicesScreen
import cn.edu.sicnu.scnujw.ui.plan.PlanScreen
import cn.edu.sicnu.scnujw.ui.wsl.LibicNoticesScreen
import cn.edu.sicnu.scnujw.ui.profile.ProfileScreen
import cn.edu.sicnu.scnujw.ui.roomfree.RoomFreeScreen
import cn.edu.sicnu.scnujw.ui.schedule.ScheduleScreen
import cn.edu.sicnu.scnujw.ui.scores.ScoresScreen
import cn.edu.sicnu.scnujw.ui.settings.EditTabsScreen
import cn.edu.sicnu.scnujw.ui.todo.TodoScreen
import cn.edu.sicnu.scnujw.ui.todo.TodoViewModel
import cn.edu.sicnu.scnujw.ui.shower.ShowerBillsScreen
import cn.edu.sicnu.scnujw.ui.shower.ShowerScreen
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuMotion
import cn.edu.sicnu.scnujw.ui.widget.WidgetRefresh
import cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicHomeScreen
import cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicLoginScreen
import cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicNoticeScreen
import cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicOrdersScreen
import cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicSeatScreen
import com.itos.coui.menu.ProvideCouiMenuBackdrop

/** 底栏固定两端：首页第 1 槽、我的最后 1 槽，不可替换 / 不可拖动。 */
private const val HOME_ROUTE = "home"
private const val PROFILE_ROUTE = "profile"

/**
 * 只在平板左轨出现的页面（2.1.9）：不进手机底栏目录，也不进 `TabPrefs`。
 * 插在「我的」之前，由 [ScnuNavRail] 的 `extraItem` 渲染。
 */
private const val PLAZA_ROUTE = "plaza"


/**
 * 底栏一项的渲染元信息。
 *
 * 标签与图标是本层的渲染事实，route 白名单由 [TabPrefs.catalog] 提供；两边都派生自
 * PAGE_LAYOUTS §1.1 的固定清单（2–4 个汉字标签、不允许副标题 / 计数徽标），不另立第二套语义。
 */
private data class BarTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)

private val HOME_TAB = BarTab(HOME_ROUTE, "首页", Icons.Outlined.Home, Icons.Filled.Home)
private val PROFILE_TAB = BarTab(PROFILE_ROUTE, "我的", Icons.Outlined.Person, Icons.Filled.Person)


/** 认证类页面不进底栏（PAGE_LAYOUTS §1.2）。 */
private val AUTH_ROUTE_PREFIXES = listOf("login", "mfa", "webauth", "auth")

/**
 * 图书馆空间（libic）子页一律隐藏底栏（UI_DESIGN §3.22 / §4：libic 不进 `subTabParent`）。
 *
 * `libic` 本身仍是 PAGE_LAYOUTS §1.1 的 6 个页面级目的地之一：只有它被配置进底栏中间槽时
 * 才作为 tab 根页显示底栏（否则用户没有切 tab 的入口），其余情况整族都不挂底栏、不回落高亮首页。
 * 这些是**目的地 route（含参数占位）**的前缀，不是带实参的跳转串，所以用 [startsWithRoute] 匹配。
 */
private val BAR_HIDDEN_PREFIXES = listOf(
    // 身份码：二级功能页全屏承载官方 H5，底部浮窗会压住条码
    "pickup",
    // 一卡通与付款码：白底条码卡不能被浮窗压住，付款码页也不该有第二个出口
    "wallet",
    // 2.1.0：二级页一律隐藏底栏；competition/{id} 是详情，不属于底栏 tab
    "competition/",
    "libic/login",
    "libic/seat",
    "libic/orders",
    "libic/notice",
    "libic/notices",
    "libic/cas",
)

/** 二级功能页一律不挂底部浮窗：工具页、设置页、研究生子页同一规则。 */

/**
 * tab 根页的「子状态参数」。
 *
 * 有的 tab 根页自带一个顶层切换（`scores?tab=usual`）：参数非空时用户看到的是第二页，
 * 再点这个 tab 应该回到第一页，而不是当作「已经在根页」直接返回。这里把 route → 参数名
 * 记成一张表，避免在 [navigateToTab] 里写 `route != "scores"` 这种字符串比较
 * （2.1.9 前就是这么写的，加第三个带参页时一定会漏）。
 */
private val TAB_SUBSTATE_ARG = mapOf("scores" to "tab")

private fun NavBackStackEntry.isTabSubState(route: String): Boolean {
    val arg = TAB_SUBSTATE_ARG[route] ?: return false
    return !arguments?.getString(arg).isNullOrEmpty()
}


/** 路由是否带查询参数（导航图里带参目的地存的是 `scores?tab={tab}` 形式）。 */
private fun String.matchesRoute(target: String): Boolean =
    this == target || startsWith("$target?")

/**
 * 路由是否落在某条分支里：`x`、`x?…`、`x/{id}…` 都算。
 *
 * 子页目的地 route 是**模式串**（如 `libic/seat/{roomId}?name={name}`），路径段带 `/`，
 * [matchesRoute] 只认 `?`，所以隐藏清单另用这一条。
 */
private fun String.startsWithRoute(target: String): Boolean =
    this == target || startsWith("$target?") || startsWith("$target/")

/**
 * 当前路由若是某个 tab 的根页，返回该 tab 的 route；否则 null。
 *
 * 根页判定必须认查询参数：`scores` 的目的地 route 是 `scores?tab={tab}`，
 * 否则成绩页会被当成普通子页，高亮回退到首页。
 */
private fun tabRootOf(route: String?, middleRoutes: List<String>): String? {
    if (route.isNullOrBlank()) return null
    return (listOf(HOME_ROUTE) + middleRoutes + listOf(PLAZA_ROUTE, PROFILE_ROUTE))
        .firstOrNull { route.matchesRoute(it) }
}

/**
 * 当前页所属的底栏 tab；返回 null = 隐藏底栏。
 *
 * 规则（PAGE_LAYOUTS §1.2 + UI_DESIGN §3.22 / §4）：
 *  - 认证页（login / mfa / webauth / auth）隐藏底栏；
 *  - tab 根页高亮自己；
 *  - 图书馆空间整族（登录 / 座位 / 我的预约 / 通知 / 统一认证，以及未进底栏时的 `libic`
 *    入口页）隐藏底栏，**不**回落到首页高亮；
 *  - 其余子页按入口分组：工具类（`roomfree` / `calendar` / `proof` / `classtable` /
 *    `roomoccupancy` / `elect` / `progress` / `shower` / `shower/bills` / `wsl*` / `zhxg*`）
 *    高亮首页，设置类（`diag` / `devbrowse` / `edit_tabs` / 研究生三页）高亮我的。
 */
private fun tabParentFor(route: String?, middleRoutes: List<String>): String? {
    if (route.isNullOrBlank()) return null
    if (AUTH_ROUTE_PREFIXES.any { route.matchesRoute(it) }) return null

    // 1) tab 根页（含带查询参数的 scores；libic 只有确实在底栏里时才算根页）
    tabRootOf(route, middleRoutes)?.let { return it }
    // 2) 微生活微信绑定是授权流程：隐藏底栏，避免中途切 tab 把回调页丢掉
    if (route.matchesRoute("wsl/bind")) return null
    // 3) 图书馆空间整族不挂底栏（UI_DESIGN §3.22 / §4），也绝不回落成「首页高亮」
    if (route.matchesRoute("libic")) return null
    if (BAR_HIDDEN_PREFIXES.any { route.startsWithRoute(it) }) return null
    // 4) 其余都是二级功能页：不挂底部浮窗，返回入口统一走页头返回
    return null
}

/**
 * 平板左轨是否显示。
 *
 * 与手机底栏的可见性规则**不同**：左轨在二级页也常驻（不参与 tab 高亮），
 * 否则每次进入二级页内容都会整体横移 88dp。只有认证流、微信授权回调
 * （切走会丢回调）与全屏 H5 例外。
 */
private fun railVisible(route: String?): Boolean {
    if (route.isNullOrBlank()) return false
    if (AUTH_ROUTE_PREFIXES.any { route.matchesRoute(it) }) return false
    if (route.startsWithRoute("wsl/bind")) return false
    if (route.startsWithRoute("wsl/hall")) return false
    if (route.startsWithRoute("libic/cas")) return false
    return true
}

/**
 * 组装底栏：首页（固定）+ 中间槽（按 [TabPrefs] 顺序，1–4 个）+ 我的（固定）。
 *
 * [middleRoutes] 正常由 `TabPrefs.load(ctx)` 保证非空且都在目录内；这里仍做一次
 * 「未知丢弃 + 去重」的防御，避免偏好或目录漂移画出不存在的项。
 */
private fun barTabsFor(middleRoutes: List<String>): List<BarTab> {
    // 标签 / 图标只有一份来源：TabPrefs.items。本层不再维护第二份目录，
    // 否则「加一个底栏页」要改两个文件、两处图标还不一定一致（2.1.9 前就是这样）。
    val chosen = middleRoutes.mapNotNull { route ->
        TabPrefs.byRoute(route)?.let { BarTab(it.route, it.label, it.icon, it.selectedIcon) }
    }.distinctBy { it.route }
    return buildList {
        add(HOME_TAB)
        addAll(chosen)
        add(PROFILE_TAB)
    }
}

/**
 * tab 点击语义：切到目标 tab 根页，并保留各 tab 自己的栈与滚动位置（PAGE_LAYOUTS §1.2 /
 * UI_DESIGN §3.24），重复点当前 tab 回到该 tab 根页。
 *
 *  - 已经在目标 tab 根页：什么都不做；
 *  - 身处某个 tab 的子页时再点这个 tab：弹回它的根页；
 *  - 切到别的 tab：`popUpTo(home) { saveState = true }` + `restoreState = true` 把离开的
 *    整段（含 `rememberSaveable` 的滚动位置）存进 nav 的 saved state，回来时原样恢复；
 *    `launchSingleTop` 保证不会叠出第二个同名根页。
 *
 * 锚点只认栈里真实的 home 条目（目的地 route 现在带可选参数 `home?edit={edit}`，不能再按
 * 字符串相等比较）；栈里没有 home（登录流程直接落在 tab 页）时才清到图根，避免把认证页留在下面。
 * 不用 `graph.findStartDestination()`：未登录时图根是 `login`。
 */
private fun NavController.navigateToTab(route: String, middleRoutes: List<String>) {
    val entries = currentBackStack.value
    val top = entries.lastOrNull()
    val atRoot = top?.destination?.route?.matchesRoute(route) == true &&
        !top.isTabSubState(route)
    if (atRoot) return

    // 重复点当前 tab（当前页高亮的就是它，但不在根页）→ 回到该 tab 根页。
    // 子页用弹栈回去（不 saveState：语义就是「回到顶部」，子页栈随本次回退结束）；
    // 若顶端就是该 tab 的目的地、只是参数不是根页（`scores?tab=usual`），换成一条新的根页条目
    // ——这里不能带 restoreState，否则 popUpTo 刚存下的同一段会被立刻恢复回来。
    if (top != null && tabParentFor(top.destination.route, middleRoutes) == route) {
        val rootEntry = entries.lastOrNull { it.destination.route?.matchesRoute(route) == true }
        if (rootEntry === top) {
            popBackStack(top.destination.id, inclusive = true)
            navigate(route) { launchSingleTop = true }
            return
        }
        if (rootEntry != null) {
            popBackStack(rootEntry.destination.id, inclusive = false)
            return
        }
    }

    val homeEntry = entries.lastOrNull { it.destination.route?.matchesRoute(HOME_ROUTE) == true }
    navigate(route) {
        if (homeEntry != null) {
            popUpTo(homeEntry.destination.id) { saveState = true }
        } else {
            popUpTo(graph.id) { inclusive = false; saveState = true }
        }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 回首页：非首页 tab 根页的系统返回语义（PAGE_LAYOUTS §1.2 / UI_DESIGN §3.24）。
 *
 * 栈里有 home 就弹到它（不会叠加第二份首页），并把被弹出的 tab 段存起来（回来后滚动位置还在）；
 * 没有 home（登录成功直接落在 tab 页、或图根就是该 tab）时清到图根再放首页，
 * 保证「首页返回退出」而不是退出前还要穿一层。
 */
private fun NavController.navigateHome() {
    val entries = currentBackStack.value
    val homeEntry = entries.lastOrNull { it.destination.route?.matchesRoute(HOME_ROUTE) == true }
    if (homeEntry != null) {
        popBackStack(homeEntry.destination.id, inclusive = false, saveState = true)
        return
    }
    navigate(HOME_ROUTE) {
        popUpTo(graph.id) { inclusive = false }
        launchSingleTop = true
    }
}

/**
 * 从首页 / 全部功能等「功能入口」打开一个 route。
 *
 * 如果 route 正好是当前底栏的 tab 根页（例如用户把「全部功能」「图书馆」放进了中间槽），
 * 必须走 [navigateToTab] 复用已有根页；直接用 `navigate(route)` 会压出第二个同名根页，
 * 底栏虽然高亮该 tab，但再点它时 `atRoot` 判定为真而直接 return，表现成「底栏失效」。
 *
 * 工具子页（shower / wsl/electricity / roomfree…）以及未进底栏的 libic 仍按普通子页 push，
 * 由 [tabParentFor] 决定底栏显示 / 隐藏。
 */
internal fun NavController.openFeatureRoute(route: String, middleRoutes: List<String>) {
    val isTabRoot = route == HOME_ROUTE || route == PROFILE_ROUTE ||
        tabRootOf(route, middleRoutes) != null
    if (isTabRoot) {
        navigateToTab(route, middleRoutes)
    } else {
        navigate(route)
    }
}

/**
 * 底栏：[首页（固定）] [中间 1–4 项] [我的（固定）]。
 *
 * 中间项只允许页面级目的地（[TabPrefs.catalog]），默认培养计划 / 竞赛指南 / AI 助手；
 * 淋浴、空闲教室等工具页永不进底栏。2.1.9 起不再限定 5 槽，个数由 `TabPrefs` 决定。
 *
 * 根壳只负责三件事：整屏采样源、底栏宿主（必须在源节点之外，否则会采样到自己）、
 * 以及底部占位高度。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold() {
    val ctx = LocalContext.current
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination?.route
    // 当前路由变化时重读偏好：从 edit_tabs 保存后返回，底栏立即采用新顺序（读取很轻）。
    // 研究生闸门（目录剔除 exams）由 TabPrefs.load 内部统一收口，这里不再二次判定。
    val middleRoutes = remember(current, ctx) { TabPrefs.load(ctx) }
    val barTabs = remember(middleRoutes) { barTabsFor(middleRoutes) }
    val tabRoot = remember(current, middleRoutes) { tabRootOf(current, middleRoutes) }
    val selectedTab = remember(current, middleRoutes) { tabParentFor(current, middleRoutes) }

    // 登录态：持久化会话 / CAS TGT / 管理员本地测试模式都算已登录（下游按需换票）。
    // LocalAdminMode 只在本地放行门禁，不建任何会话；需要真实会话的地方仍会各自报「未登录」。
    // 待办状态由整个应用共用一份：首页卡片、待办全功能页、平板右栏 tab 操作的是同一份数据。
    // 挂在 Activity 上（而不是 home 的 NavBackStackEntry），否则打开子页会拿到另一个实例。
    val todoVm: TodoViewModel = androidx.lifecycle.viewmodel.compose.viewModel()

    // AI 助手同一理由（2.2.18）：对话与在途生成必须比「ai 这一个目的地」活得久。
    //
    // 以前 `AiScreen(nav, vm = viewModel())` 解析到的是 `ai` 那条 NavBackStackEntry 的
    // ViewModelStore。底栏切 tab 因为 `saveState = true` 侥幸保住了实例，但**按返回**
    // 离开 AI 页是 `saveState = false` —— `NavControllerViewModel.clear(entry.id)` 把 VM 清掉，
    // `viewModelScope` 跟着取消，`runStreaming` 的轮询抛 CancellationException，
    // 回答就断在半句上，且 `finishTurn`/`persist` 不再执行（连半句都存不下来）。
    // 挂在 Activity 上之后，进出页面、切 tab、按返回都不再打断生成。
    val aiVm: cn.edu.sicnu.scnujw.ui.ai.AiViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel()

    val loggedIn = SessionManager.sid != null || CasSession.hasTgt() || LocalAdminMode.isOn(ctx)

    // 云账号登录态（2.2.19）在**路由的 content lambda 里现读**，不在这一层算（2.2.20 改）。
    //
    // 2.2.19 把它算成一个 `val` 并作为参数传进 `AppNavHost`，被 `NavHost` 的 builder 闭包捕获。
    // 问题有两层：`hasSession()` 不是 Compose 快照态，登录/登出不会让这个值变化引起重组；
    // 而一旦它因别的原因变了，builder 闭包换新实例，`NavHost` 会拿新图 `setGraph`
    // 而**清掉返回栈** —— 与 `ENGINEERING.md` 里 `startDestination` 那条踩坑记录同一机制。
    // 现在跟 `loggedIn` 一样：闸门在每个 content 组合时现读，图不受影响。

    // 起始目的地**只算一次**（2.2.2）。
    //
    // 它的三个来源（`SessionManager.sid`、`CasSession` 的票据字段）都是普通 @Volatile，
    // 不是 Compose 状态；而后台的 `SessionProbe` 会异步写入 sid/TGT。以前直接把
    // `loggedIn` 传给 NavHost，于是「探活成功」那一刻 startDestination 从 login 变成 home，
    // NavHost 重建图并**清空整个返回栈** —— 表现就是「用着用着忽然回到首页」。
    // 首帧定位之后只允许显式导航（登录落地那条路径本来就自己 navigate 到 home）。
    val startDestination = remember { if (loggedIn) HOME_ROUTE else "login" }

    // 登录态一变就重画小部件：登出后必须立刻把桌面卡片刷成「登录后查看」，
    // 不能把上一个人的课表留在桌面上（快照本身按设计保留，靠身份判断挡住）。
    LaunchedEffect(loggedIn) {
        WidgetRefresh.updateAllAsync(ctx)
        WidgetRefresh.reschedule(ctx)
    }

    // 2.2.3：AI 在后台写了本地课程 / 待办之后，界面上的数据要跟着变。
    //
    // 为什么不能靠「下次进页面再读」：`TodoViewModel.load` 是幂等的 one-shot，
    // 课表页的 `loaded` 同理 —— 进程活着的时候不会再读盘一次，学生切回来会看到旧数据。
    // 所以写入方发一次进程内通知，这里转成「重读 + 重画小部件」。
    // 两个监听都只在应用存活期间有效，AppScaffold 离开组合时摘掉。
    DisposableEffect(ctx, todoVm) {
        val onTodo = {
            todoVm.reload(ctx)
            Unit
        }
        val onCourses = {
            WidgetRefresh.updateAllAsync(ctx)
            WidgetRefresh.reschedule(ctx)
            // 2.2.9：本地课变了，提醒的候选也变了
            runCatching { cn.edu.sicnu.scnujw.ui.remind.ReminderEngine.rearm(ctx) }
            Unit
        }
        cn.edu.sicnu.scnujw.core.todo.TodoStore.setListener(onTodo)
        cn.edu.sicnu.scnujw.core.schedule.LocalCourses.setListener(onCourses)
        onDispose {
            cn.edu.sicnu.scnujw.core.todo.TodoStore.setListener(null)
            cn.edu.sicnu.scnujw.core.schedule.LocalCourses.setListener(null)
        }
    }

    // 2.2.4：交互日志的导航埋点。整个 App 只挂这一处 —— 90 多条路由都在这个 NavHost 里，
    // 逐页加会漏、也会散。query 由 InteractionLog.nodeOf 剥掉（有的路由 query 里带 url/sid）。
    LaunchedEffect(current) {
        cn.edu.sicnu.scnujw.core.diag.InteractionLog.enter(current)
    }

    // 登录态变化也记一条：排障时最常见的问题是「什么时候登出的」。
    LaunchedEffect(loggedIn) {
        cn.edu.sicnu.scnujw.core.diag.InteractionLog.action(
            node = "auth",
            op = if (loggedIn) "login" else "logout",
        )
    }

    // 外部入口（桌面小部件「今日课程」）带进来的目标路由：登录态成立后消费一次。
    // key 里必须带 current：冷启动先落在登录页，登录成功回到 home 的那次重组才能把路由补上。
    val pendingRoute = AppIntentRouter.route
    LaunchedEffect(pendingRoute, current) {
        if (pendingRoute != null && loggedIn) {
            AppIntentRouter.consume()
            nav.openFeatureRoute(pendingRoute, middleRoutes)
        }
    }

    // 非首页 tab 根页按返回 → 首页（PAGE_LAYOUTS §1.2）。不能只靠栈结构：登录成功后
    // 直接落在 tab 页时栈里没有 home，系统返回会退出 App 而不是回首页。
    BackHandler(enabled = tabRoot != null && tabRoot != HOME_ROUTE) {
        nav.navigateHome()
    }

    // 长按底栏任一 tab → 编辑底栏（PAGE_LAYOUTS §3.4）。手势与闸门在 ScnuBottomBar / ScnuNavRail
    // 内部（两栏共用 `navLongPress` + `NavLongPressGate`），这里只提供「去哪」。
    val openEditTabs: () -> Unit = remember(nav) {
        {
            // 已经在编辑底栏页时长按不再叠一层
            if (nav.currentDestination?.route?.matchesRoute("edit_tabs") != true) {
                nav.navigate("edit_tabs")
            }
        }
    }

    // 2.1.4 根壳：主导航是真正的 Scaffold.bottomBar（手机）/ 左侧栏（平板）。
    //
    // 三条不能动的约束：
    //  1. 只保留一个 Scaffold、一个 AppNavHost 调用点。拆成 if/else 两处会让 NavHost 被
    //     销毁重建，所有 rememberSaveable 滚动位置与 LaunchedEffect 全部重来（旋转不重建
    //     Activity，这条路径是常态）。
    //  2. 根 Scaffold 的 contentWindowInsets 必须保持默认 systemBars：ScnuPage / ScnuCouiPage
    //     / FeaturesScreen 都以 WindowInsets(0) 为前提，清零后所有顶栏会钻到状态栏下面。
    //  3. 底栏槽为空时 M3 会回落到 insets.bottom，二级页仍能避开系统导航栏。
    val wide = rememberWideLayout()
    val imeOpen = WindowInsets.isImeVisible
    ProvideCouiMenuBackdrop { windowModifier ->
        Box(Modifier.fillMaxSize().then(windowModifier)) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    // 键盘弹出时藏栏：页面里的 imePadding() 已经让开键盘，再留一条 80dp 的栏
                    // 会在输入框与键盘之间多出一段空白。
                    if (!wide && !imeOpen && selectedTab != null) {
                        ScnuBottomBar(
                            items = barTabs.map {
                                ScnuNavItem(it.route, it.label, it.icon, it.selectedIcon)
                            },
                            selectedRoute = selectedTab,
                            onSelect = { route -> nav.navigateToTab(route, middleRoutes) },
                            onLongPress = openEditTabs,
                        )
                    }
                },
            ) { padding ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    if (wide && railVisible(current)) {
                        ScnuNavRail(
                            items = barTabs.map {
                                ScnuNavItem(it.route, it.label, it.icon, it.selectedIcon)
                            },
                            selectedRoute = selectedTab,
                            onSelect = { route -> nav.navigateToTab(route, middleRoutes) },
                            onLongPress = openEditTabs,
                            extraItem = ScnuNavItem(
                                PLAZA_ROUTE,
                                "生活广场",
                                Icons.Outlined.Storefront,
                                Icons.Filled.Storefront,
                            ),
                        )
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .width(0.5.dp)
                                .background(MaterialTheme.colorScheme.outline),
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        // 持久化会话直接进首页；有 CAS TGT 也算已登录（下游按需换票）。
                        // 起始目的地已在上面 remember 住，不再随探活结果变化。
                        AppNavHost(nav, startDestination, todoVm, aiVm)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppNavHost(
    nav: NavHostController,
    startDestination: String,
    todoVm: TodoViewModel,
    aiVm: cn.edu.sicnu.scnujw.ui.ai.AiViewModel,
) {
    val ctx = LocalContext.current
    // 47 个路由不是严格的层级栈，横滑会给错方向暗示：只做淡入 + 极轻放大（§5.7）。
    val motionOn = LocalScnuMotion.current
    val pageEnter: EnterTransition = remember(motionOn) {
        if (motionOn) {
            fadeIn(tween(ScnuMotion.enterMillis, easing = ScnuMotion.enterEasing)) +
                scaleIn(
                    initialScale = 0.985f,
                    animationSpec = tween(ScnuMotion.enterMillis, easing = ScnuMotion.enterEasing),
                )
        } else {
            EnterTransition.None
        }
    }
    val pageExit: ExitTransition = remember(motionOn) {
        if (motionOn) {
            fadeOut(tween(ScnuMotion.exitMillis, easing = ScnuMotion.exitEasing))
        } else {
            ExitTransition.None
        }
    }
    // 判型读 SharedPreferences，不是 Compose 快照态：闸门在每个 content 组合时现读，
    // 避免 AppNavHost 因参数稳定被跳过重组后用到旧的登录意图。
    NavHost(
        navController = nav,
        startDestination = startDestination,
        enterTransition = { pageEnter },
        exitTransition = { pageExit },
        popEnterTransition = { pageEnter },
        popExitTransition = { pageExit },
    ) {
        composable("login") { LoginScreen(nav) }
        composable("mfa?url={url}",
            arguments = listOf(navArgument("url") { type = NavType.StringType })) { entry ->
            MfaWebViewScreen(nav, entry.arguments?.getString("url") ?: "")
        }
        // jwcxk（课表系统）SSO 中转：完成落地 /student/home 后按 ret 返回发起页
        // （ret=roomfree 时空闲教室页会带新会话重新初始化）
        composable("webauth?url={url}&ret={ret}",
            arguments = listOf(
                navArgument("url") { type = NavType.StringType; defaultValue = "" },
                navArgument("ret") { type = NavType.StringType; defaultValue = "home" },
            )) { entry ->
            MfaWebViewScreen(nav, entry.arguments?.getString("url") ?: "",
                donePattern = "student/home",
                returnRoute = entry.arguments?.getString("ret") ?: "home")
        }
        // 统一验证入口：system=zf|jwcxk|zhxg, mode=full|reauth, ret=目标路由
        composable("auth?system={system}&mode={mode}&ret={ret}",
            arguments = listOf(
                navArgument("system") { type = NavType.StringType; defaultValue = "zf" },
                navArgument("mode") { type = NavType.StringType; defaultValue = "full" },
                navArgument("ret") { type = NavType.StringType; defaultValue = "home" },
            )) { entry ->
            AuthWebViewScreen(
                nav,
                entry.arguments?.getString("system") ?: "zf",
                entry.arguments?.getString("mode") ?: "full",
                entry.arguments?.getString("ret") ?: "home",
            )
        }
        // 基础层新增：首页 / 全部功能 / 编辑底栏 / 淋浴账单。后三者先落可编译占位页，
        // 由工作流 A（首页·功能）与 C（淋浴）替换实现；路由与底栏入口先固定下来。
        // 首页带可选参数 edit：2.1.0 起首页不再有编辑态（生活服务搬到「我的 → 生活服务」），
        // 参数只为兼容历史拼串保留，读取后忽略。
        composable(
            "$HOME_ROUTE?edit={edit}",
            arguments = listOf(navArgument("edit") {
                type = NavType.StringType
                defaultValue = "false"
            }),
        ) { _ ->
            HomeScreen(nav, todoVm = todoVm)
        }
        composable("features") { FeaturesScreen(nav) }
        composable("widgets") { WidgetGalleryScreen(nav) }
        composable("edit_tabs") { EditTabsScreen(nav) }
        // 2.2.18：淋浴 / 一卡通 / 住理饮水暂时只对管理员开放。
        //
        // **只藏入口不够** —— 深链（`AppIntentRouter` 的小部件路由）、返回栈恢复、
        // 收藏的旧路由都能绕过入口直接进页，所以路由本身也条件注册。
        // 与 `FeatureCatalog.ADMIN_ONLY_ROUTES` / `ServiceCatalog.ADMIN_ONLY_ROUTES` 同一批。
        val toolsAdmin = cn.edu.sicnu.scnujw.ui.common.AdminGate.visible(ctx)
        if (toolsAdmin) {
            composable("shower/bills") { ShowerBillsScreen(nav) }
        }
        // 课表整页：2.1.0 起首页已内嵌课表，这里保留为「webauth 回跳 / 旧路由 / 外部意图」的落点
        composable("schedule") { ScheduleScreen(nav = nav, onBack = { nav.popBackStack() }) }
        // 待办全功能页：首页「今日待办」双击进入；「全部功能」里也有一个入口
        composable("todo") { TodoScreen(vm = todoVm, onBack = { nav.popBackStack() }) }
        // 生活广场（2.1.9）：平板左轨常驻项，手机端本轮没有入口
        composable("plaza") {
            // 2.2.5：平板右栏的「个人状态」复用首页那两张卡 —— 这里把宿主需要的状态传进去，
            // 广场自己不再建一套 ViewModel（否则两处轮询同一份课表与待办）。
            val homeVm: cn.edu.sicnu.scnujw.ui.home.HomeViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            // 广场不是首页，进入时自己拉一次（HomeViewModel 的 load 幂等，已有数据不重复请求）
            LaunchedEffect(Unit) { homeVm.load(ctx) }
            val now = java.time.LocalDateTime.now()
            PlazaScreen(
                nav = nav,
                todayCard = {
                    cn.edu.sicnu.scnujw.ui.home.TodayScheduleCard(
                        state = homeVm.scheduleState,
                        notice = homeVm.scheduleNotice,
                        refreshing = homeVm.scheduleRefreshing,
                        now = now,
                        onRetry = { homeVm.refresh(ctx) },
                        onOpenWeek = { nav.navigate("schedule") },
                    )
                },
                todoCard = {
                    cn.edu.sicnu.scnujw.ui.todo.TodayTodoCard(
                        vm = todoVm,
                        onOpen = { nav.navigate("todo") },
                    )
                },
            )
        }
        // 生活服务（原首页六张快捷卡）：从「我的 → 生活服务」进入
        composable("services") { ServicesScreen(nav) }
        composable("scores?tab={tab}",
            arguments = listOf(navArgument("tab") {
                type = NavType.StringType; defaultValue = ""
            })) { entry ->
                ScoresScreen(entry.arguments?.getString("tab") ?: "", nav = nav)
            }
        composable("exams") { ExamsScreen(nav = nav) }
        // 调试用的任意 URL 浏览页：release 不注册路由，入口按钮同时受 BuildConfig.DEBUG 限制
        if (BuildConfig.DEBUG) {
            composable("devbrowse?url={url}",
                arguments = listOf(navArgument("url") {
                    type = NavType.StringType; defaultValue = ""
                })) { entry -> DevBrowseScreen(entry.arguments?.getString("url") ?: "", nav) }
        }
        composable("profile") { ProfileScreen(nav) }
        if (toolsAdmin) {
            composable("shower") { ShowerScreen(nav) }
        }
        composable("elect") { cn.edu.sicnu.scnujw.ui.enroll.ElectResultScreen(nav = nav) }
        composable("progress") { cn.edu.sicnu.scnujw.ui.academics.ProgressScreen(nav = nav) }
        composable("roomfree") { RoomFreeScreen(nav = nav) }
        // 2.2.15：全校班级课表只对管理员开放（与 FeatureCatalog 的 ADMIN_ONLY_ROUTES 同一口径）。
        // 只藏入口不够 —— 深链、返回栈恢复、最近的「常用功能」记录都能绕过，所以连路由一起条件注册。
        if (cn.edu.sicnu.scnujw.ui.common.AdminGate.visible(ctx)) {
            composable("classtable") { ClassTableScreen(nav = nav) }
        }
        composable("roomoccupancy") { RoomOccupancyScreen(nav = nav) }
        composable("calendar") { cn.edu.sicnu.scnujw.ui.calendar.AcademicCalendarScreen(nav = nav) }
        // 快递取件（2.2.2 起叫这个名，旧名「身份码」）：
        //  - `pickup`              → 六家平台网格
        //  - `pickup/{platform}`   → 平台子页，参数 `tab=code|identity` 选页签（2.2.6 起默认身份码）
        //  - `pickup?tab=jd` 等旧串仍有效：直接进那一家（首页磁贴、旧外链都还这么发）
        composable("pickup") { PickupCodeScreen(nav = nav) }
        // 2.2.5：取件码汇总（进页只读缓存，不联网；刷新与手动录入都在页内）。
        // 刻意不用 `pickup/codes` —— 那会与下面的 `pickup/{platform}` 抢同一个路径段，
        // 匹配优先级取决于 NavGraph 的评分规则，用一个独立名字最省事。
        composable("pickup_codes") { cn.edu.sicnu.scnujw.ui.pickup.PickupCodesScreen(nav = nav) }
        // 2.2.19：「消息集成」——通知到达时的原始样子，只给管理员排查用。
        // 条件注册的理由同 diag / classtable：藏入口不藏路由等于没藏（深链、返回栈恢复都能绕）。
        // 页面里还有第二道门：`NotifyFeed.record` 自己判开关与 AdminGate，普通用户即使拿到
        // 这条路由也只会看到一页空白，不会有任何数据写盘。
        if (toolsAdmin) {
            composable("pickup_feed") { cn.edu.sicnu.scnujw.ui.pickup.NotifyFeedScreen(nav) }
        }
        composable("pickup?tab={tab}",
            arguments = listOf(navArgument("tab") {
                type = NavType.StringType; defaultValue = ""
            })) { entry ->
            PickupCodeScreen(
                nav = nav,
                platform = pickupTabOf(entry.arguments?.getString("tab")),
            )
        }
        composable("pickup/{platform}?tab={tab}",
            arguments = listOf(
                navArgument("platform") { type = NavType.StringType; defaultValue = "" },
                navArgument("tab") { type = NavType.StringType; defaultValue = "" },
            )) { entry ->
            PickupCodeScreen(
                nav = nav,
                platform = pickupTabOf(entry.arguments?.getString("platform")),
                // 2.2.6：没带 tab 参数时默认身份码（用户指定），带 tab=code 才进取件码。
                initialPane = pickupPaneOf(entry.arguments?.getString("tab")) ?: PickupPane.DEFAULT,
            )
        }
        composable("zhxg") { cn.edu.sicnu.scnujw.ui.zhxg.ZhxgHomeScreen(nav) }
        composable("zhxg_holiday") { cn.edu.sicnu.scnujw.ui.zhxg.HolidayRegisterScreen(nav) }
        // 2.2.4：诊断页只在管理员测试版可达。只藏入口不够 —— 深链与返回栈恢复都能绕过，
        // 所以这里连路由一起条件注册。
        if (cn.edu.sicnu.scnujw.ui.common.AdminGate.visible(ctx)) {
            composable("diag") { cn.edu.sicnu.scnujw.ui.diag.DiagScreen(nav) }
        }
        composable("personalize") { cn.edu.sicnu.scnujw.ui.profile.PersonalizeScreen(nav) }
        // 一卡通：余额 + 当日流水；付款码单独一页，进入才拉码、离页清空。
        // 住理饮水：登录 → 设备查询 → 出水/结束；写操作独立一页，不在首页直接发起。
        // 两者 2.2.18 起与淋浴一起只对管理员开放（`toolsAdmin` 在 shower/bills 那里算）。
        if (toolsAdmin) {
            composable("wallet") { cn.edu.sicnu.scnujw.ui.wallet.VcardScreen(nav) }
            composable("wallet/code") { cn.edu.sicnu.scnujw.ui.wallet.VcardCodeScreen(nav) }
            composable("water") { cn.edu.sicnu.scnujw.ui.zhuli.ZhuliWaterScreen(nav) }
            composable("water/bills") { cn.edu.sicnu.scnujw.ui.zhuli.ZhuliBillsScreen(nav) }
        }
        // 川师微生活：服务大厅是原生列表（目录来自 menu/list），每个入口一条路由；
        // wsl/hall 是整页 WebView 的兜底入口。实现见 core/wsl 与 ui/wsl。
        composable("wsl") { cn.edu.sicnu.scnujw.ui.wsl.WslMenuScreen(nav) }
        composable("wsl/app/{id}", arguments = listOf(navArgument("id") {
            type = NavType.IntType; defaultValue = 0
        })) { entry ->
            cn.edu.sicnu.scnujw.ui.wsl.WslAppScreen(
                entry.arguments?.getInt("id") ?: 0,
                nav,
            )
        }
        composable("wsl/hall") { cn.edu.sicnu.scnujw.ui.wsl.WslH5Screen(nav) }
        // 登录状态详情：从「我的 → 登录状态」主句行进入；设置类子页，底栏高亮「我的」。
        composable("auth_status") { cn.edu.sicnu.scnujw.ui.authstatus.AuthStatusScreen(nav) }
        // 微生活微信绑定：本机短命回调收 code → 换 openid → 加密落盘。
        composable("wsl/bind") { cn.edu.sicnu.scnujw.ui.wsl.WslBindScreen(nav) }
        // 已原生化的大厅入口（逆向产物见工作区 scnu-wsl/apps/*/API.md）
        composable("wsl/electricity") { cn.edu.sicnu.scnujw.ui.wsl.apps.ElectricityScreen(nav) }
        composable("wsl/electricity/bill/{accountId}?name={name}",
            arguments = listOf(
                navArgument("accountId") { type = NavType.IntType; defaultValue = 0 },
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
            )) { entry ->
            cn.edu.sicnu.scnujw.ui.wsl.apps.ElectricityBillScreen(
                accountId = entry.arguments?.getInt("accountId") ?: 0,
                accountName = entry.arguments?.getString("name") ?: "",
                nav = nav,
            )
        }
        composable("wsl/seat") { cn.edu.sicnu.scnujw.ui.wsl.apps.SeatScreen(nav) }
        composable("wsl/seat/orders") { cn.edu.sicnu.scnujw.ui.wsl.apps.SeatOrdersScreen(nav) }
        composable("wsl/seat/room/{roomId}?name={name}&date={date}",
            arguments = listOf(
                navArgument("roomId") { type = NavType.IntType; defaultValue = 0 },
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
            )) { entry ->
            cn.edu.sicnu.scnujw.ui.wsl.apps.SeatRoomScreen(
                roomId = entry.arguments?.getInt("roomId") ?: 0,
                roomName = entry.arguments?.getString("name") ?: "",
                date = entry.arguments?.getString("date") ?: "",
                nav = nav,
            )
        }
        composable("wsl/repair") { cn.edu.sicnu.scnujw.ui.wsl.apps.RepairScreen(nav) }
        composable("wsl/repair/new") { cn.edu.sicnu.scnujw.ui.wsl.apps.RepairNewScreen(nav) }
        composable("wsl/repair/{id}?number={number}&status={status}",
            arguments = listOf(
                navArgument("id") { type = NavType.IntType; defaultValue = 0 },
                navArgument("number") { type = NavType.StringType; defaultValue = "" },
                navArgument("status") { type = NavType.StringType; defaultValue = "" },
            )) { entry ->
            cn.edu.sicnu.scnujw.ui.wsl.apps.RepairDetailScreen(
                id = entry.arguments?.getInt("id") ?: 0,
                number = entry.arguments?.getString("number") ?: "",
                status = entry.arguments?.getString("status") ?: "",
                nav = nav,
            )
        }
        composable("wsl/supervision") { cn.edu.sicnu.scnujw.ui.wsl.apps.SupervisionScreen(nav) }
        composable("wsl/supervision/{id}", arguments = listOf(navArgument("id") {
            type = NavType.IntType; defaultValue = 0
        })) { entry ->
            cn.edu.sicnu.scnujw.ui.wsl.apps.SupervisionDetailScreen(
                id = entry.arguments?.getInt("id") ?: 0,
                nav = nav,
            )
        }
        composable("wsl/supervision/new") { cn.edu.sicnu.scnujw.ui.wsl.apps.SupervisionComposeScreen(nav) }
        // 图书馆空间（libic）：与微生活是两套独立系统（libic 用图书馆本地账号 + ic-cookie），
        // 不挂在 wsl/ 下；`libic` 本身是底栏候选目的地，子页一律隐藏底栏（UI_DESIGN §3.22 / §4）。
        // 图书馆服务（2.2.2）：libic 整族的唯一入口页；首页的图书馆卡与预约条已收走
        composable("library") { cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicServicesScreen(nav) }
        composable("libic") { LibicHomeScreen(nav) }
        // 图书馆通知列表（2.1.0 从首页「服务动态」搬来；详情复用 libic/notice/{id}）
        composable("libic/notices") { LibicNoticesScreen(nav) }
        // 2.1.0 三张新底栏页
        composable("plan") { PlanScreen() }
        // 竞赛指南按屏幕宽度分发：
        //  - 手机 → 原生四工作区（分段控件），窄屏交互更紧凑；
        //  - 平板 / 大屏（长边 ≥ 1024dp）→ 左导航 + 右两列的原生版式。
        // 阈值说明见 core/layout/WindowClass.kt。
        // 2.2.19：未登录只给引导页，不画学院推荐 / 检索 / 赛程。
        // 判据是**云账号**（不是教务 CAS）—— 竞赛目录是登录后的能力。
        //
        // 门放在路由里而不是页面里：`competitions` 是底栏 tab 根页，手机 / 平板
        // 走两条不同的 Composable，塞在页面里要写两遍，迟早漂。
        composable("competitions") {
            if (!CloudSessionStore.hasSession(ctx)) {
                CompetitionSignedOutGuide(nav)
            } else if (rememberWideLayout()) {
                CompetitionsTabletScreen(nav)
            } else {
                CompetitionsScreen(nav)
            }
        }
        // id 用 String：新目录的赛事 id 是 `sicnu-2025-001` 这种字符串，不再是旧的 Int。
        // 旧路由（数字）仍能匹配 —— 字符串参数照样吃下纯数字。
        // 详情单独配「钻进一条」的转场：列表 → 条目的语义是深层推进，
        // 用全局那套淡入 + 放大反而像换了另一页。
        composable(
            "competition/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
            enterTransition = {
                if (!motionOn) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(ScnuMotion.enterMillis, easing = ScnuMotion.enterEasing)) +
                        slideInHorizontally(tween(ScnuMotion.enterMillis, easing = ScnuMotion.enterEasing)) { it / 8 }
                }
            },
            exitTransition = {
                if (!motionOn) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(ScnuMotion.exitMillis, easing = ScnuMotion.exitEasing))
                }
            },
            popEnterTransition = {
                if (!motionOn) {
                    EnterTransition.None
                } else {
                    fadeIn(tween(ScnuMotion.enterMillis, easing = ScnuMotion.enterEasing))
                }
            },
            popExitTransition = {
                if (!motionOn) {
                    ExitTransition.None
                } else {
                    fadeOut(tween(ScnuMotion.exitMillis, easing = ScnuMotion.exitEasing)) +
                        slideOutHorizontally(tween(ScnuMotion.exitMillis, easing = ScnuMotion.exitEasing)) { it / 8 }
                }
            },
        ) { entry ->
            // 2.2.19：详情也要拦 —— 深链、返回栈恢复、收藏的旧路由都能绕开 tab 入口。
            if (!CloudSessionStore.hasSession(ctx)) {
                CompetitionSignedOutGuide(nav)
            } else {
                CompetitionDetailScreen(nav, entry.arguments?.getString("id").orEmpty())
            }
        }
        composable("qqchannel") { cn.edu.sicnu.scnujw.ui.qqchannel.QqChannelScreen(nav) }
        composable("ai") { AiScreen(nav, vm = aiVm) }
        // 2.2.21：学习模式的作答页。题目从聊天页搬到这里 —— 聊天页那张卡是 `LazyColumn`
        // 之外的固定节点，会把消息区（唯一的 `weight(1f)`）压到看不见上文。
        composable(
            "ai_answer?callId={callId}",
            arguments = listOf(navArgument("callId") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            cn.edu.sicnu.scnujw.ui.ai.AiAnswerScreen(
                nav = nav,
                vm = aiVm,
                callId = entry.arguments?.getString("callId").orEmpty(),
            )
        }
        composable("ai_config") { AiConfigScreen(nav) }
        // 2.2.12：AI 服务总入口（官方服务 / 用量 / 相关开关）。具体某一份接口的
        // 编辑仍在 ai_config —— 那页有完整表单，塞进总入口只会让两处都变难用。
        composable("ai_service") { cn.edu.sicnu.scnujw.ui.aiservice.AiServiceScreen(nav) }
        // 2.2.14：记忆与用量统计（从 AI 助手抽屉进）、维护下的记忆页与人设页
        composable("ai_insight") { cn.edu.sicnu.scnujw.ui.ai.AiInsightScreen(nav) }
        composable("ai_memory_page") { cn.edu.sicnu.scnujw.ui.ai.AiMemoryScreen(nav) }
        composable("ai_persona") { cn.edu.sicnu.scnujw.ui.ai.AiPersonaScreen(nav) }
        // 2.2.21：公式渲染验收页。条件注册（同 diag）：公式的毛病几乎全是视觉的，
        // 在聊天里碰运气找一条带公式的回答来验既慢又不可复现。
        if (toolsAdmin) {
            composable("ai_latex_preview") { cn.edu.sicnu.scnujw.ui.ai.LatexPreviewScreen(nav) }
        }
        // 2.2.11：自建后端账号与多设备同步（与教务 CAS 登录态互不影响）
        composable("notifications") { cn.edu.sicnu.scnujw.ui.profile.NotificationScreen(nav) }
        composable("account") { cn.edu.sicnu.scnujw.ui.account.AccountScreen(nav) }
        composable("cloud") { cn.edu.sicnu.scnujw.ui.cloud.CloudScreen(nav) }
        // 写操作页各自一条路由：座位页/订单页发现会话失效时跳登录页，登录成功 popBackStack
        // 回到发起页（发起页 onEnter 会清掉 authRequired 并重新拉数据）。
        // libic/seat 的 roomId/name 只作为路由参数保留；首页入口传 0/空，选房间仍在座位页内完成。
        composable("libic/login") {
            LibicLoginScreen(
                onBack = { nav.popBackStack() },
                onLoggedIn = { nav.popBackStack() },
                onCasMfa = { url -> nav.navigate("libic/cas?url=" + android.net.Uri.encode(url)) },
            )
        }
        composable("libic/cas?url={url}",
            arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "" })) { entry ->
            val raw = entry.arguments?.getString("url").orEmpty()
            cn.edu.sicnu.scnujw.ui.wsl.apps.libic.LibicCasScreen(
                nav = nav,
                startUrl = android.net.Uri.decode(raw),
                // 多因子完成后回图书馆首页，不要让用户停在登录页 / CAS 页
                onDone = { nav.popBackStack("libic", false) },
            )
        }
        composable("libic/seat/{roomId}?name={name}",
            arguments = listOf(
                navArgument("roomId") { type = NavType.IntType; defaultValue = 0 },
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
            )) {
            LibicSeatScreen(
                onBack = { nav.popBackStack() },
                onNeedLogin = { nav.navigate("libic/login") },
                onLoggedOut = { nav.popBackStack() },
                // 预约成功后的「查看我的预约」走我的预约页（UI_DESIGN §3.22）
                onOpenOrders = { nav.navigate("libic/orders") },
            )
        }
        composable("libic/orders") {
            LibicOrdersScreen(
                onBack = { nav.popBackStack() },
                onNeedLogin = { nav.navigate("libic/login") },
            )
        }
        composable("libic/notice/{id}",
            arguments = listOf(navArgument("id") {
                type = NavType.StringType; defaultValue = ""
            })) { entry ->
            LibicNoticeScreen(
                uuid = entry.arguments?.getString("id") ?: "",
                nav = nav,
            )
        }
        composable("proof") { cn.edu.sicnu.scnujw.ui.print.ProofListScreen(nav = nav) }
        composable("proof/{kind}", arguments = listOf(navArgument("kind") {
            type = NavType.StringType; defaultValue = SchoolProof.GRADES.name
        })) { entry ->
            cn.edu.sicnu.scnujw.ui.print.ProofDetailScreen(
                kind = entry.arguments?.getString("kind") ?: SchoolProof.GRADES.name,
                nav = nav,
            )
        }
    }
}
