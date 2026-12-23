package cn.edu.sicnu.scnujw.ui.plan

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.sicnu.scnujw.core.plan.CourseProgress
import cn.edu.sicnu.scnujw.core.plan.CourseStatus
import cn.edu.sicnu.scnujw.core.plan.CreditRollup
import cn.edu.sicnu.scnujw.core.plan.CurriculumCourse
import cn.edu.sicnu.scnujw.core.plan.CurriculumScheme
import cn.edu.sicnu.scnujw.core.plan.ModuleRollup
import cn.edu.sicnu.scnujw.core.plan.SemesterSection
import cn.edu.sicnu.scnujw.core.plan.fmtCredits
import cn.edu.sicnu.scnujw.core.plan.isKeyCourse
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LOCAL
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuFreshnessPill
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuInputDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.freshnessOf
import cn.edu.sicnu.scnujw.ui.common.millisOf
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuResumeRefresh
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

/**
 * 培养计划（route `plan`）—— 底栏中间槽。
 *
 * 2.1.4 起「按学期」改为「学业列表」：固定 8 个学期 + 灵活安排，默认只展开当前学期，
 * 课程按学分排序，学分 > 3 的重点课单独标出。点课程进详情（手机全屏 / 平板右栏）。
 *
 * 三路数据在 [PlanViewModel] 里汇合：教务（学习进度 + 成绩）> 本机手录 > 内置方案。
 * 这一层只负责渲染，不判断数据从哪来 —— 来源只体现为顶栏角标与总览卡底部的说明。
 */
@Composable
fun PlanScreen(vm: PlanViewModel = viewModel()) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.ensureLoaded(ctx) }
    ScnuResumeRefresh { vm.load(ctx) }
    val twoPane = rememberTwoPane()

    // 目的地内状态：不新增路由。旋转/进程恢复都由 rememberSaveable 兜住，
    // 也不会出现「plan 不在栈上取不到 ViewModel」的问题。
    var selectedCourseId by rememberSaveable { mutableStateOf<String?>(null) }
    // 2.2.4：模块学分从纯看板升级成可点子页。同「目的地内状态」，不新增路由。
    var selectedModuleCode by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDetail = selectedCourseId?.let { vm.detailOf(it) }
    val selectedModule = selectedModuleCode?.let { vm.moduleOf(it) }
    val showingPhoneDetail = !twoPane && selectedDetail != null
    val showingPhoneModule = !twoPane && selectedDetail == null && selectedModule != null

    // 返回优先级：模块里的课程详情 → 模块子页 → 培养计划首页
    BackHandler(enabled = showingPhoneDetail || showingPhoneModule) {
        if (selectedDetail != null) selectedCourseId = null else selectedModuleCode = null
    }

    if (showingPhoneDetail) {
        PlanCourseDetailPage(
            vm = vm,
            detail = selectedDetail!!,
            onBack = { selectedCourseId = null },
        )
    } else if (showingPhoneModule) {
        PlanModulePage(
            vm = vm,
            module = selectedModule!!,
            onBack = { selectedModuleCode = null },
            onOpenCourse = { selectedCourseId = it },
        )
    } else {
        ScnuPage(
            // 2.2.1：底栏已有「培养计划」，整条顶栏不画；数据新鲜度移进总览卡卡头。
            title = null,
            largeTitle = false,
        ) { padding ->
            val scheme = vm.scheme
            when {
                vm.loading -> Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) { ScnuStateView(title = "正在读取培养计划", loading = true) }

                scheme == null -> Box(
                    Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    ScnuStateView(
                        title = "培养计划读取失败",
                        body = vm.error ?: "内置数据损坏，请重装应用。",
                        isError = true,
                        actionLabel = "重试",
                        onAction = { vm.load(ctx, force = true) },
                    )
                }

                twoPane -> PlanWideBody(
                    vm = vm,
                    scheme = scheme,
                    padding = padding,
                    selected = selectedDetail,
                    selectedModule = selectedModule,
                    onOpenCourse = { selectedCourseId = it },
                    onCloseCourse = { selectedCourseId = null },
                    onOpenModule = { code ->
                        selectedCourseId = null
                        selectedModuleCode = code
                    },
                    onCloseModule = { selectedModuleCode = null },
                )

                else -> PlanPhoneBody(
                    vm = vm,
                    scheme = scheme,
                    padding = padding,
                    onOpenCourse = { selectedCourseId = it },
                    onOpenModule = { selectedModuleCode = it },
                )
            }
        }
    }

    // 录成绩：百分制，可留空（只标记已通过）
    vm.editingGrade?.let { course ->
        ScnuInputDialog(
            visible = true,
            onDismissRequest = { vm.cancelGrade() },
            title = "录入成绩 · ${course.name}",
            message = "百分制 0–100；留空表示只标记「已通过」。",
            value = vm.gradeInput,
            onValueChange = { vm.gradeInput = it },
            placeholder = "例如 87.5",
            confirmText = "保存",
            onConfirm = { vm.commitGrade() },
        )
    }

    // 状态选择：点行尾胶囊时弹出
    vm.statusSheetFor?.let { course ->
        ScnuOptionDialog(
            visible = true,
            title = "「${course.name}」的学习状态",
            options = CourseStatus.entries.map {
                ScnuOption(id = it.name, label = statusLabel(it, vm.progress[course.id]))
            },
            selected = (vm.progress[course.id]?.status ?: CourseStatus.PENDING).name,
            onSelect = { id ->
                val status = runCatching { CourseStatus.valueOf(id) }.getOrNull()
                if (status != null) vm.setStatus(course, status)
            },
            onDismissRequest = { vm.statusSheetFor = null },
        )
    }
}

/* ─────────────────────────── 手机版 ─────────────────────────── */

@Composable
private fun PlanPhoneBody(
    vm: PlanViewModel,
    scheme: CurriculumScheme,
    padding: PaddingValues,
    onOpenCourse: (String) -> Unit,
    onOpenModule: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val baseIndex = vm.overviewItemCount + 1 // 总览（含提示）+ 学业列表标题
    ScrollToCurrentSemester(vm = vm, listState = listState, baseIndex = baseIndex)

    // 固定头 + 滚动体一律走 weight(1f)：滚动体用 fillMaxSize 会先吃掉整屏再把固定头加上去。
    Column(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = ScnuSpace.m,
                end = ScnuSpace.m,
                top = scnuTopInset() + ScnuSpace.m,
                bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
        ) {
            overviewItems(vm, scheme)
            academicListItems(
                vm = vm,
                onOpenCourse = onOpenCourse,
                onJumpToCurrent = {
                    val target = vm.sections.indexOfFirst { it.isCurrent }
                    if (target >= 0) {
                        scope.launch { listState.animateScrollToItem(baseIndex + target) }
                    }
                },
            )
            moduleItems(vm, onOpenModule)
            planFooterNote(vm)
        }
    }
}

/** 当前学期变化（登录后从 null 变成 3 之类）时滚到对应段；首次加载停在总览。 */
@Composable
private fun ScrollToCurrentSemester(
    vm: PlanViewModel,
    listState: LazyListState,
    baseIndex: Int,
) {
    var lastTarget by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(vm.currentSemester, vm.sections.size) {
        val target = vm.currentSemester ?: return@LaunchedEffect
        if (lastTarget != null && lastTarget != target) {
            val index = vm.sections.indexOfFirst { it.isCurrent }
            if (index >= 0) listState.animateScrollToItem(baseIndex + index)
        }
        lastTarget = target
    }
}

/* ─────────────────────────── 平板版 ─────────────────────────── */

@Composable
private fun PlanWideBody(
    vm: PlanViewModel,
    scheme: CurriculumScheme,
    padding: PaddingValues,
    selected: cn.edu.sicnu.scnujw.core.plan.PlanCourseDetail?,
    selectedModule: ModuleRollup?,
    onOpenCourse: (String) -> Unit,
    onCloseCourse: () -> Unit,
    onOpenModule: (String) -> Unit,
    onCloseModule: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuResizableSplit(
        id = "plan",
        defaultFraction = 0.52f,
        minFraction = 0.30f,
        maxFraction = 0.68f,
        modifier = Modifier
            .padding(padding)
            // 两栏共用一次顶栏让位；栏内不再各调 scnuTopInset()
            .padding(top = scnuTopInset()),
        // 3:7：模块学分总览在左（三成），学业列表在右（七成）。
        // 学业列表是本页主角 —— 8 段课程要一眼扫完，学分总览只是参考。
        left = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.s,
                    top = ScnuSpace.s,
                    bottom = ScnuSpace.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
            ) {
                overviewItems(vm, scheme)
                moduleItems(vm, onOpenModule)
                item(key = "wide-hint") {
                    Text(
                        "点课程或模块查看详情；分隔线可拖动，双击复位。",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        },
        right = {
            if (selected != null) {
                PlanCourseDetailBody(
                    vm = vm,
                    detail = selected,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.xl,
                    ),
                    onClose = onCloseCourse,
                )
            } else if (selectedModule != null) {
                // 平板：模块详情与课程详情共用右栏，互斥（同一时刻只有一个 selected*）
                PlanModuleBody(
                    vm = vm,
                    module = selectedModule,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.xl,
                    ),
                    onClose = onCloseModule,
                    onOpenCourse = onOpenCourse,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.l),
                ) {
                    academicListItems(vm = vm, onOpenCourse = onOpenCourse, onJumpToCurrent = null)
                    planFooterNote(vm)
                }
            }
        },
    )
}

/* ─────────────────────────── 内容段 ─────────────────────────── */

/** 总览卡 + 非阻塞说明。item 数由 [PlanViewModel.overviewItemCount] 同步。 */
private fun LazyListScope.overviewItems(vm: PlanViewModel, scheme: CurriculumScheme) {
    item(key = "plan-overview") { PlanOverviewCard(vm = vm, scheme = scheme) }
    vm.notice?.takeIf { it.isNotBlank() }?.let { note ->
        item(key = "plan-notice") { ScnuNotice(text = note, tone = ScnuNoticeTone.Warning) }
    }
}

/** 学业列表：固定 8 段 + 灵活安排，每段一张可折叠卡。 */
private fun LazyListScope.academicListItems(
    vm: PlanViewModel,
    onOpenCourse: (String) -> Unit,
    onJumpToCurrent: (() -> Unit)?,
) {
    item(key = "academic-title") {
        ScnuSectionTitle(
            title = "学业列表",
            count = "${vm.sections.size} 段",
            trailing = if (onJumpToCurrent != null && vm.currentSemester != null) {
                {
                    ScnuPrimaryButton(
                        text = "定位本学期",
                        onClick = onJumpToCurrent,
                        variant = ScnuButtonVariant.Text,
                    )
                }
            } else {
                null
            },
            modifier = Modifier.padding(top = ScnuSpace.xs),
        )
    }
    vm.sections.forEach { section ->
        item(key = "section-${section.semester}") {
            SemesterCard(vm = vm, section = section, onOpenCourse = onOpenCourse)
        }
    }
}

private fun LazyListScope.moduleItems(vm: PlanViewModel, onOpenModule: (String) -> Unit) {
    item(key = "plan-modules-title") {
        ScnuSectionTitle("模块学分", count = "${vm.modules.size} 个")
    }
    item(key = "plan-modules") {
        ScnuGroup {
            vm.modules.forEachIndexed { index, m ->
                if (index > 0) ScnuDivider()
                // 2.2.4：模块从纯看板变成入口，点进模块介绍子页
                ModuleBlock(m, onClick = { onOpenModule(m.code) })
            }
        }
    }
}

private fun LazyListScope.planFooterNote(vm: PlanViewModel) {
    vm.schemeNote?.takeIf { it.isNotBlank() }?.let { note ->
        item(key = "plan-footer-note") {
            ScnuNotice(text = note, tone = ScnuNoticeTone.Info)
        }
    }
}

/* ─────────────────────────── 组件 ─────────────────────────── */

@Composable
private fun PlanOverviewCard(vm: PlanViewModel, scheme: CurriculumScheme) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val totals = vm.totals
    ScnuDataCard(header = {
        Text(scheme.major, style = ScnuType.RowTitle, color = cs.onSurface)
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            listOfNotNull(
                scheme.grade.takeIf { it > 0 }?.let { "$it 级" },
                scheme.college.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // 顶栏不再承担数据新鲜度：卡头右端接住它，右栏窄的时候先压这句再压副标题。
        if (vm.source.isNotBlank()) {
            Spacer(Modifier.width(ScnuSpace.xs))
            ScnuFreshnessPill(
                freshness = freshnessOf(vm.source),
                atMillis = millisOf(vm.source),
                refreshing = vm.refreshing,
                onRefresh = { vm.load(ctx, force = true) },
                text = DATA_SOURCE_LOCAL.takeIf { vm.source == DATA_SOURCE_LOCAL },
            )
        }
    }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                fmt(totals.earned),
                style = ScnuType.PageTitleExpanded.copy(fontWeight = FontWeight.SemiBold),
                color = cs.primary,
            )
            Text(
                " / ${fmt(totals.required)} 学分",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        ProgressBar(
            ratio = if (totals.required > 0) (totals.earned / totals.required).toFloat() else 0f,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ScnuSpace.s))
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.l)) {
            StatCell("在修", fmt(totals.inProgress), cs.onSurfaceVariant)
            StatCell("还差", fmt(totals.remaining), if (totals.remaining > 0) cs.error else cs.tertiary)
            StatCell("已修门数", "${totals.completedCount}/${totals.courseCount}", cs.onSurfaceVariant)
            StatCell(
                if (vm.gpaIsOfficial) "教务 GPA" else "参考 GPA",
                if (vm.gpa > 0) "%.2f".format(vm.gpa) else "—",
                cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(ScnuSpace.s))
        Text(
            buildString {
                append(
                    when {
                        vm.gpaIsOfficial && vm.learnedOfficial -> "来自教务处学习进度与成绩"
                        vm.gpaIsOfficial -> "来自教务处成绩"
                        vm.learnedOfficial -> "来自教务处学习进度"
                        else -> "本机方案 + 手动记录"
                    },
                )
                if ((vm.gpaIsOfficial || vm.learnedOfficial) &&
                    vm.source.isNotBlank() && vm.source != "实时"
                ) {
                    append(" · ")
                    append(vm.source)
                }
            },
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}

/** 一个学期段：头部常驻（含进度条），展开后是课程行。 */
@Composable
private fun SemesterCard(
    vm: PlanViewModel,
    section: SemesterSection,
    onOpenCourse: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val expanded = section.semester in vm.expandedSemesters
    val stats = section.stats
    ScnuGroup {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { vm.toggleSemester(section.semester) }
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(section.label, style = ScnuType.RowTitle, color = cs.onSurface)
                    if (section.isCurrent) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge("本学期", tone = ScnuBadgeTone.Accent)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${stats.completedCount}/${stats.courseCount} 门",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 条与右侧「已获 X / Y 学分」必须同一个口径（2.2.4）：
                    // 按门数算时，零学分课程只进分母，学分手满时条还差一截。
                    ProgressBar(
                        ratio = stats.creditRatio,
                        modifier = Modifier.weight(1f),
                        height = 3.dp,
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Text(
                        "已获 ${fmt(stats.earnedCredits)} / ${fmt(stats.credits)} 学分",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                ScnuDivider()
                if (section.courses.isEmpty()) {
                    Text(
                        "这一学期没有课程",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuSpace.m),
                    )
                } else {
                    section.courses.forEachIndexed { index, course ->
                        if (index > 0) ScnuDivider(startIndent = ScnuSpace.m)
                        PlanCourseRow(
                            course = course,
                            progress = vm.progress[course.id],
                            readOnly = vm.isReadOnly(course),
                            onRowClick = { onOpenCourse(course.id) },
                            onChipClick = { vm.cycleStatus(course) },
                        )
                    }
                }
            }
        }
    }
}

/** 课程行：模块色条 + 徽标 + 成绩；学分 > 3 整行淡底标重点。 */
@Composable
private fun PlanCourseRow(
    course: CurriculumCourse,
    progress: CourseProgress?,
    readOnly: Boolean,
    onRowClick: () -> Unit,
    onChipClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val status = progress?.status ?: CourseStatus.PENDING
    val important = isKeyCourse(course)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (important) cs.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
            .clickable(onClick = onRowClick)
            .padding(
                start = ScnuGeometry.CardInset,
                end = ScnuGeometry.CardInset,
                top = ScnuSpace.s,
                bottom = ScnuSpace.s,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(moduleColor(CreditRollup.moduleColorIndex(course.categoryCode))),
        )
        Spacer(Modifier.width(ScnuSpace.s))
        Column(Modifier.weight(1f)) {
            Text(
                course.name,
                style = ScnuType.RowTitle,
                color = when (status) {
                    CourseStatus.COMPLETED -> cs.onSurface
                    CourseStatus.IN_PROGRESS -> cs.primary
                    CourseStatus.PENDING -> cs.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (course.isCore || course.isExam) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (course.isCore) ScnuBadge("核心", tone = ScnuBadgeTone.Accent)
                    if (course.isCore && course.isExam) Spacer(Modifier.width(ScnuSpace.xxs))
                    if (course.isExam) ScnuBadge("考试")
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    append(course.id)
                    append(" · ${fmtCredits(course.credits)} 学分")
                    if (course.totalHours > 0) append(" · ${course.totalHours} 学时")
                    progress?.grade?.let { append(" · 成绩 ${fmt(it)}") }
                },
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(ScnuSpace.xs))
        if (readOnly) {
            ScnuBadge(
                text = statusLabel(status, progress),
                tone = if (status == CourseStatus.COMPLETED) ScnuBadgeTone.Accent else ScnuBadgeTone.Neutral,
            )
        } else {
            ScnuChip(
                // 只有「已通过」用强调色：当前学期的课默认都是「在修」，
                // 全部染成主色会让整屏变红，反而看不出哪门已经修完。
                selected = status == CourseStatus.COMPLETED,
                onClick = onChipClick,
                label = statusLabel(status, progress),
            )
        }
    }
}

/**
 * 一个模块：色条 + 短标签 + 已获/要求 + 进度条。
 *
 * 2.2.4 起整块可点，进模块介绍子页（课程清单 + 教务写的模块说明）。
 * 用 `onClickLabel` 把「点它会去哪」写清楚，读屏不会只说「按钮」。
 */
@Composable
private fun ModuleBlock(m: ModuleRollup, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val color = moduleColor(m.colorIndex)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "查看模块说明", onClick = onClick)
            .padding(ScnuSpace.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
            Spacer(Modifier.width(ScnuSpace.xs))
            Text(m.shortLabel, style = ScnuType.RowTitle, color = cs.onSurface)
            Spacer(Modifier.weight(1f))
            Text(
                "${fmt(m.earned)} / ${fmt(m.required)}",
                style = ScnuType.RowValue,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(ScnuSpace.xxs))
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        ProgressBar(
            ratio = if (m.required > 0) (m.earned / m.required).toFloat() else 0f,
            color = color,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            buildString {
                append(m.name)
                append(" · ${m.completedCount}/${m.courseCount} 门")
                if (m.remaining > 0) append(" · 还差 ${fmt(m.remaining)} 学分") else append(" · 已达标")
            },
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
        )
    }
}

private fun statusLabel(status: CourseStatus, progress: CourseProgress?): String = when (status) {
    // 未修但带分 = 修了没过（教务记录会保留分数，手录打回「未修」时分数已清掉）
    CourseStatus.PENDING -> progress?.grade?.let { "未通过 %.0f".format(it) } ?: "未修"
    CourseStatus.IN_PROGRESS -> "在修"
    CourseStatus.COMPLETED -> progress?.grade?.let { "%.0f 分".format(it) } ?: "已通过"
}

@Composable
private fun StatCell(label: String, value: String, valueColor: Color) {
    Column {
        Text(value, style = ScnuType.RowValue, color = valueColor)
        Text(label, style = ScnuType.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ProgressBar(
    ratio: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 6.dp,
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(ratio.coerceIn(0f, 1f))
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(color),
        )
    }
}

/** 6 档固定色相：与主题无关，只要求彼此可分、深浅两套主题下都不刺眼。 */
internal fun moduleColor(index: Int): Color {
    val palette = listOf(
        Color(0xFF3F7FA0),
        Color(0xFF5E8C61),
        Color(0xFF9A6A3F),
        Color(0xFF8C5B7A),
        Color(0xFF6B6FA8),
        Color(0xFFA35F5F),
    )
    return palette[index.coerceIn(0, palette.lastIndex)]
}

/** 158.0 → "158"、158.5 → "158.5"：学分不显示无意义的小数位。 */
internal fun fmt(v: Double): String =
    if (v == kotlin.math.floor(v)) v.toInt().toString() else "%.1f".format(v)
