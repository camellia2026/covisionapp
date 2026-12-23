package cn.edu.sicnu.scnujw.ui.classtable

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import java.time.LocalDate

/**
 * 全校班级课表页（`design/class_table_plan.md` §7）。
 *
 * 单路由 + 内部状态：班级列表 → 周课表用 `selectedClass` 切换，不新增导航目的地；
 * 系统返回 / 页头返回先回列表。底栏由 [cn.edu.sicnu.scnujw.ui.AppScaffold] 映射到 profile。
 * 教室占用已拆成独立页（route `roomoccupancy`），本页不再有分段控件。
 *
 * 版式（网格原型）：页头（52dp TopAppBar）→ 学期工具条 → 降级提示 → pane；
 * 降级提示**只有一处**（页面级），pane 自己不再各挂一条。
 */
@Composable
fun ClassTableScreen(
    nav: NavController? = null,
    vm: ClassTableViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        if (!vm.initialized) vm.loadInitial(ctx)
    }
    // 公共数据按天/周复检；TTL 未到不联网
    ScnuResumeRefresh { vm.onClassResume(ctx) }

    BackHandler(enabled = vm.selectedClass != null) {
        vm.clearSelectedClass()
    }

    val todayDow = LocalDate.now().dayOfWeek.value
    val onVerifyAuth: () -> Unit = {
        nav?.navigate("auth?system=jwcxk&mode=reauth&ret=classtable")
        Unit
    }

    ScnuPage(
        title = "全校班级课表",
        subtitle = subtitleOf(vm),
        onBack = {
            if (vm.selectedClass != null) vm.clearSelectedClass()
            else nav?.popBackStack()
        },
        largeTitle = false,
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset(), bottom = LocalScnuNavBarInset.current),
        ) {
            // 学期 + 数据源角标一行（与教室占用页同一信息结构）：
            // 页头只留标题与当前上下文，学期这种「全局筛选」放工具条
            ClassTableToolbar(
                vm = vm,
                ctx = ctx,
                source = vm.classSource,
                refreshing = vm.classRefreshing,
                onRefresh = { vm.refreshClass(ctx) },
            )

            // 页面级降级提示：classNotice 已经按当前 pane（列表 / 课表）切换文案
            ClassTableNoticeRow(
                text = vm.classNotice,
                showAuthAction = vm.classIssue == DataIssue.AUTH_EXPIRED,
                onVerifyAuth = onVerifyAuth,
            )

            when {
                vm.selectedClass != null -> ClassWeekPane(
                    vm = vm,
                    todayDow = todayDow,
                    onVerifyAuth = onVerifyAuth,
                )

                else -> {
                    if (vm.listIssue != null && vm.classes.isEmpty() && vm.listLoaded) {
                        val issue = vm.listIssue ?: DataIssue.SERVER
                        ClassTableIssuePanel(
                            issue = issue,
                            subject = "全校班级课表",
                            onVerifyAuth = onVerifyAuth,
                            onRetry = { vm.loadInitial(ctx, force = true) },
                        )
                    } else {
                        ClassListPane(
                            classes = vm.classes,
                            loaded = vm.listLoaded,
                            semesterId = vm.selectedSemesterId,
                            onSelect = { vm.selectClass(ctx, it) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 页头副标题：只说「现在在看什么」——班级；没有上下文时留空。
 * 学期是全局筛选，放在工具条，不在副标题里重复。
 * 班级名本身已含学院 + 年级 + 班号，所以不再重复年级 / 学院。
 */
private fun subtitleOf(vm: ClassTableViewModel): String? {
    val cls = vm.selectedClass ?: return null
    val campus = if (cls.isMicroMajor) "微专业" else cls.campusName
    return listOf(cls.nameZh, campus).filter { it.isNotBlank() }.joinToString(" ")
}
