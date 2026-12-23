package cn.edu.sicnu.scnujw.ui.plan

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.auth.LocalAdminMode
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.LearnProgress
import cn.edu.sicnu.scnujw.core.jw.ProgressParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.ScoreParser
import cn.edu.sicnu.scnujw.core.jw.ScoreRow
import cn.edu.sicnu.scnujw.core.jw.StudentInfo
import cn.edu.sicnu.scnujw.core.jw.StudentInfoParser
import cn.edu.sicnu.scnujw.core.plan.CreditRollup
import cn.edu.sicnu.scnujw.core.plan.CreditTotals
import cn.edu.sicnu.scnujw.core.plan.CourseProgress
import cn.edu.sicnu.scnujw.core.plan.CourseStatus
import cn.edu.sicnu.scnujw.core.plan.CurriculumCourse
import cn.edu.sicnu.scnujw.core.plan.CurriculumRepository
import cn.edu.sicnu.scnujw.core.plan.CurriculumScheme
import cn.edu.sicnu.scnujw.core.plan.GpaCalc
import cn.edu.sicnu.scnujw.core.plan.JwPlanBridge
import cn.edu.sicnu.scnujw.core.plan.ModuleRollup
import cn.edu.sicnu.scnujw.core.plan.PlanModuleInfo
import cn.edu.sicnu.scnujw.core.plan.PlanCourseDetail
import cn.edu.sicnu.scnujw.core.plan.PlanProgressStore
import cn.edu.sicnu.scnujw.core.plan.SemesterSection
import cn.edu.sicnu.scnujw.core.plan.SemesterStats
import cn.edu.sicnu.scnujw.core.plan.courseDetailOf
import cn.edu.sicnu.scnujw.core.plan.sectionsOf
import cn.edu.sicnu.scnujw.core.net.networkHint
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LOCAL
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 培养计划页状态（route `plan`）。
 *
 * 数据来源分三层，越靠前越权威：
 *  1. **教务**：学习进度页（模块最低学分 / 已获学分 / 逐课成绩）+ 成绩页（绩点）；
 *  2. **本机手录**：只在这门课教务里没有记录时生效，落 `plan_progress_v1:<学号>`；
 *  3. **内置方案**：`assets/curriculum/xxjs_2025.json`，离线兜底。
 *
 * 读取顺序与 `ProgressScreen` / `ScoresScreen` 一致：缓存先上屏，再按「不是今天」联网刷新一次。
 * 教务只打一个请求（学习进度），成绩读缓存；缓存缺失时再补一次，失败不影响页面。
 */
class PlanViewModel : ViewModel() {

    var scheme by mutableStateOf<CurriculumScheme?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 页面显示的进度（教务 + 手录合并后的结果）。 */
    var progress by mutableStateOf<Map<String, CourseProgress>>(emptyMap())
        private set

    /** 有教务记录的课程 id：这些行只读。 */
    var fromJw by mutableStateOf<Set<String>>(emptySet())
        private set

    var modules by mutableStateOf<List<ModuleRollup>>(emptyList())
        private set
    var totals by mutableStateOf(
        CreditTotals(required = 0.0, earned = 0.0, inProgress = 0.0, remaining = 0.0, completedCount = 0, courseCount = 0),
    )
        private set
    var semesterStats by mutableStateOf<List<SemesterStats>>(emptyList())
        private set
    var gpa by mutableStateOf(0.0)
        private set

    /** 绩点是不是教务处口径（有成绩缓存才是）。 */
    var gpaIsOfficial by mutableStateOf(false)
        private set

    /** 是否读到了「学习进度」页（模块最低学分与已获学分合计的来源）。 */
    var learnedOfficial by mutableStateOf(false)
        private set

    /**
     * 最近一次读到的学习进度（2.2.4 起保留）。
     *
     * 之前只留一个 `learnedOfficial` 布尔值：模块子页要显示教务写作的模块说明
     * （`CreditCategory.note`）时，整份 `LearnProgress` 已经丢了。
     * 这里不再重读磁盘 —— 那份数据在本轮加载时就在手上，留着比再解析一次页面便宜也更准。
     */
    private var learned: LearnProgress? = null

    /** 数据来源标签：实时 / 缓存 MM-dd HH:mm / 本机。 */
    var source by mutableStateOf("")
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** 有缓存但本次刷新失败、或方案对不上账号时的非阻塞说明。 */
    var notice by mutableStateOf<String?>(null)
        private set

    /** 无缓存且彻底读不到时的可操作状态。 */
    var issue by mutableStateOf<DataIssue?>(null)
        private set

    /** 方案与账号对不上时的说明（例如专业未收录）。 */
    var schemeNote by mutableStateOf<String?>(null)
        private set

    /** 当前学期（入学年份推算；null = 不知道）。 */
    var currentSemester by mutableStateOf<Int?>(null)
        private set

    /** 展开的学期段；默认只展开当前学期。 */
    var expandedSemesters by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** 教务成绩记录的原始行（详情页列修读记录用）。 */
    var scoreRows by mutableStateOf<List<ScoreRow>>(emptyList())
        private set

    /** 用户手动折叠/展开后，不再自动改展开项。 */
    private var semesterTouched = false

    /** 录成绩弹窗。 */
    var editingGrade by mutableStateOf<CurriculumCourse?>(null)
        private set
    var gradeInput by mutableStateOf("")

    /** 状态选择弹窗（点行本身时用）。 */
    var statusSheetFor by mutableStateOf<CurriculumCourse?>(null)

    /** 本机手录部分（只存用户改过的课，不混教务数据）。 */
    private var manual: Map<String, CourseProgress> = emptyMap()
    private var owner: String? = null

    /** 首次进入只加载一次；页面与详情共用。 */
    private var loadStarted = false
    private var loadJob: Job? = null

    /* ─────────────────────────── 加载 ─────────────────────────── */

    /** 幂等入口：页面与详情谁先到都可以调用，只真正加载一次。 */
    fun ensureLoaded(ctx: Context) {
        if (loadStarted) return
        loadStarted = true
        load(ctx)
    }

    fun load(ctx: Context, force: Boolean = false) {
        if (appContext == null) appContext = ctx.applicationContext
        if (!force && loadJob?.isActive == true) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { readLocal(ctx) }
            applySnapshot(snapshot, snapshot.sourceLabel)
            loading = false
            error = null

            if (snapshot.canUseNetwork && (force || snapshot.needsRefresh)) {
                refresh(ctx)
            }
        }
    }

    private class Snapshot(
        val builtin: CurriculumScheme?,
        val info: StudentInfo?,
        val learned: LearnProgress?,
        val scores: List<ScoreRow>,
        val manual: Map<String, CourseProgress>,
        val owner: String?,
        val enrollmentYear: Int?,
        val fetchedAt: Long?,
        val sourceLabel: String,
        val canUseNetwork: Boolean,
        val needsRefresh: Boolean,
    )

    private fun readLocal(ctx: Context): Snapshot {
        val builtin = runCatching { CurriculumRepository.load(ctx) }.getOrNull()
        val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
        val info = runCatching {
            ScoreCache.readPage(ctx, ScoreCache.Keys.STUDENT_INFO)
                ?.let { StudentInfoParser.parse(it.html) }
        }.getOrNull()
        val page = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS) }.getOrNull()
        val learned = page?.let { p ->
            runCatching { ProgressParser.parse(p.html) }
                .getOrNull()
                ?.takeIf { it.categories.isNotEmpty() }
        }
        val scores = runCatching { ScoreCache.readElectScores(ctx)?.data }.getOrNull().orEmpty()
        val manual = runCatching { PlanProgressStore.load(ctx, owner = owner) }.getOrNull().orEmpty()
        val year = runCatching { ScoreCache.enrollmentYear(ctx) }.getOrNull()
        return Snapshot(
            builtin = builtin,
            info = info,
            learned = learned,
            scores = scores,
            manual = manual,
            owner = owner,
            enrollmentYear = year,
            fetchedAt = page?.fetchedAt,
            sourceLabel = page?.let { ScoreCache.dailyLabel(it.fetchedAt) } ?: DATA_SOURCE_LOCAL,
            canUseNetwork = !LocalAdminMode.isOn(ctx),
            needsRefresh = page == null || ScoreCache.needDailyRefresh(page.fetchedAt),
        )
    }

    /** 联网刷新：只打学习进度一个请求；成绩缓存缺失时再补一次（失败不影响主流程）。 */
    private suspend fun refresh(ctx: Context) {
        refreshing = true
        notice = null
        issue = null
        try {
            val html = JwClient.fetchLearnProgress()
            val online = ProgressParser.parse(html)
            if (online.categories.isEmpty()) {
                throw IllegalStateException("学习进度页没有可识别的学分模块")
            }
            withContext(Dispatchers.IO) { ScoreCache.writePage(ctx, ScoreCache.Keys.PROGRESS, html) }
            ensureScores(ctx)
            val snapshot = withContext(Dispatchers.IO) { readLocal(ctx) }
            applySnapshot(snapshot, DATA_SOURCE_LIVE)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            android.util.Log.w("Plan", "培养计划在线加载失败: ${e.javaClass.simpleName}: ${e.message}")
            val cached = withContext(Dispatchers.IO) {
                runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS) }.getOrNull()
            }
            if (cached == null) {
                // 有内置方案就不会白屏：保留「本机」态，只给一条可重试提示
                notice = "培养计划暂时读不到教务数据。" + networkHint(e)
            } else {
                notice = staleNotice(dataIssueShort(dataIssueOf(e)))
            }
        } finally {
            refreshing = false
        }
    }

    /** 成绩缓存缺失时补拉一次；失败吞掉，GPA 退回方案参考值。 */
    private suspend fun ensureScores(ctx: Context) {
        val cached = withContext(Dispatchers.IO) { runCatching { ScoreCache.readElectScores(ctx) }.getOrNull() }
        if (cached != null && !ScoreCache.needDailyRefresh(cached.fetchedAt)) return
        try {
            val html = JwClient.queryAllElectScores().html()
            val rows = ScoreParser.parse(html).first
            if (rows.isNotEmpty()) {
                withContext(Dispatchers.IO) { ScoreCache.writeElectScores(ctx, rows) }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // 成绩补拉失败不影响培养计划主流程
        }
    }

    /* ─────────────────────────── 组装 ─────────────────────────── */

    private fun applySnapshot(s: Snapshot, sourceLabel: String) {
        val learned = s.learned

        // 选方案：先看内置方案是否覆盖这个账号的课；覆盖不上才用学习进度合成。
        val useBuiltin = s.builtin != null &&
            (learned == null || JwPlanBridge.coverage(s.builtin, learned) >= COVERAGE_THRESHOLD)
        val selectedScheme: CurriculumScheme? = when {
            useBuiltin -> s.builtin
            learned != null -> JwPlanBridge.schemeFrom(
                schemeId = "jw-" + (s.info?.sno ?: s.owner ?: "local"),
                learn = learned,
                info = s.info,
            ) ?: s.builtin
            else -> s.builtin
        }
        val chosen = if (useBuiltin && selectedScheme != null && learned != null) {
            JwPlanBridge.includeUnmatchedProgressCourses(selectedScheme, learned)
        } else {
            selectedScheme
        }

        if (chosen == null) {
            error = "内置培养方案读取失败，且没有可用的教务数据。"
            scheme = null
            return
        }

        // 方案换了（课程 id 对不上）就只保留仍存在的课程
        val known = chosen.courses.map { it.id }.toSet()
        val nextManual = s.manual.filterKeys { it in known }
        manual = nextManual
        owner = s.owner
        // 拿不到学号年份时用方案的年级兜底（离线 / 管理员模式）
        val currentSemester = JwPlanBridge.currentSemesterOf(s.enrollmentYear)
            ?: JwPlanBridge.currentSemesterOf(chosen.grade.takeIf { it > 0 })

        val merged = JwPlanBridge.progressFrom(chosen, learned, s.scores, currentSemester, nextManual)
        scheme = chosen
        progress = merged.courses
        fromJw = merged.fromJw
        scoreRows = s.scores
        learnedOfficial = learned != null
        this.learned = learned
        this.currentSemester = currentSemester
        rebuildAggregates(chosen, learned, s.scores, merged.courses)

        source = sourceLabel
        schemeNote = when {
            learned == null && s.builtin != null ->
                if (s.scores.isNotEmpty()) {
                    "还没有读到学习进度页，学分合计按培养方案逐课累加；成绩已从教务处读取。"
                } else {
                    "还没有读到你的教务数据，先按内置方案与本机记录展示。"
                }
            !useBuiltin -> "本机没有收录你所在专业的方案，课程与学分按教务学习进度生成。"
            else -> null
        }

        // 默认只展开当前学期；拿不到入学年份时退回「第一个还没修完的学期」。
        if (!semesterTouched) {
            val target = currentSemester
                ?: sections.firstOrNull { it.stats.courseCount > 0 && it.stats.completedCount < it.stats.courseCount }
                    ?.semester
            expandedSemesters = setOfNotNull(target)
        }
    }

    private fun rebuildAggregates(
        scheme: CurriculumScheme,
        learned: LearnProgress?,
        scores: List<ScoreRow>,
        courses: Map<String, CourseProgress>,
    ) {
        modules = JwPlanBridge.modulesFrom(scheme, learned, courses)
        totals = JwPlanBridge.totalsFrom(scheme, courses, learned)
        semesterStats = CreditRollup.semesterStats(scheme, courses)
        val official = JwPlanBridge.gpaFrom(scores)
        gpaIsOfficial = official != null
        gpa = official ?: GpaCalc.calc(scheme, courses).gpa
    }

    /** 总览段占用的 item 数（总览卡 + 可选刷新提示），供列表定位用。 */
    val overviewItemCount: Int
        get() = 1 + (if (!notice.isNullOrBlank()) 1 else 0)

    /** 学业列表：固定 1..8 段 + 非空的灵活安排。 */
    val sections: List<SemesterSection>
        get() {
            val s = scheme ?: return emptyList()
            return sectionsOf(s, semesterStats.associateBy { it.semester }, currentSemester)
        }

    /** 折叠/展开一个学期。用户动过之后，数据刷新不再自动改展开项。 */
    fun toggleSemester(semester: Int) {
        semesterTouched = true
        expandedSemesters = if (semester in expandedSemesters) {
            expandedSemesters - semester
        } else {
            expandedSemesters + semester
        }
    }

    /** 课程详情（同一份合并数据）。 */
    fun detailOf(courseId: String): PlanCourseDetail? {
        val s = scheme ?: return null
        return courseDetailOf(s, progress, fromJw, scoreRows, courseId, currentSemester)
    }

    /** 这一行的状态是否由教务决定（决定是否可以手改）。 */
    fun isReadOnly(course: CurriculumCourse): Boolean = course.id in fromJw

    /* ─────────────────────────── 模块子页（2.2.4） ─────────────────────────── */

    /** 模块汇总；模块码对不上（缓存过期等）时返回 null，界面据此不打开子页。 */
    fun moduleOf(code: String): ModuleRollup? = modules.firstOrNull { it.code == code }

    /** 模块下的课程，排序与学业列表同一套（学分降序 → 课程号）。 */
    fun moduleCourses(code: String): List<CurriculumCourse> =
        scheme?.let { PlanModuleInfo.coursesOf(it, code) }.orEmpty()

    /**
     * 模块的教务说明原文；没有就 null。
     *
     * 只认教务页写的那段备注，**不编造**模块介绍 —— 方案文件里没有这个字段。
     */
    fun moduleNote(code: String): String? {
        val s = scheme ?: return null
        return PlanModuleInfo.noteOf(s.modules, learned?.categories.orEmpty(), code)
    }

    /* ─────────────────────────── 手录 ─────────────────────────── */

    /** 点状态胶囊：未修 → 在修 → 已通过（并打开录分）→ 未修。教务记录行不动。 */
    fun cycleStatus(course: CurriculumCourse) {
        if (isReadOnly(course)) return
        when (progress[course.id]?.status ?: CourseStatus.PENDING) {
            CourseStatus.PENDING -> setStatus(course, CourseStatus.IN_PROGRESS)
            CourseStatus.IN_PROGRESS -> {
                setStatus(course, CourseStatus.COMPLETED)
                beginGrade(course)
            }
            CourseStatus.COMPLETED -> setStatus(course, CourseStatus.PENDING)
        }
    }

    fun setStatus(course: CurriculumCourse, status: CourseStatus) {
        if (isReadOnly(course)) return
        val next = manual + (course.id to CourseProgress(
            status = status,
            // 打回「未修」时成绩失去意义，一并清掉，避免汇总里留下一门没修却带分的课
            grade = if (status == CourseStatus.COMPLETED) manual[course.id]?.grade else null,
        ))
        commitManual(next)
        statusSheetFor = null
    }

    fun beginGrade(course: CurriculumCourse) {
        if (isReadOnly(course)) return
        editingGrade = course
        gradeInput = manual[course.id]?.grade?.let { fmtGrade(it) }.orEmpty()
    }

    fun commitGrade() {
        val course = editingGrade ?: return
        val parsed = gradeInput.trim().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 100.0)
        commitManual(manual + (course.id to CourseProgress(status = CourseStatus.COMPLETED, grade = parsed)))
        editingGrade = null
        gradeInput = ""
    }

    fun cancelGrade() {
        editingGrade = null
        gradeInput = ""
    }

    /** 写盘 + 用当前缓存重算（不联网）。 */
    private fun commitManual(next: Map<String, CourseProgress>) {
        manual = next
        val ctx = appContext ?: return
        PlanProgressStore.save(ctx, next, owner = owner)

        val s = scheme ?: return
        val learnedPage = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.PROGRESS) }.getOrNull()
        val learned = learnedPage?.let { runCatching { ProgressParser.parse(it.html) }.getOrNull() }
        val scores = runCatching { ScoreCache.readElectScores(ctx)?.data }.getOrNull().orEmpty()
        val merged = JwPlanBridge.progressFrom(s, learned, scores, currentSemester, next)
        progress = merged.courses
        fromJw = merged.fromJw
        scoreRows = scores
        learnedOfficial = learned != null
        this.learned = learned
        rebuildAggregates(s, learned, scores, merged.courses)
    }

    private fun fmtGrade(v: Double): String =
        if (v == kotlin.math.floor(v)) v.toInt().toString() else "%.1f".format(v)

    /* ─────────────────────────── Context 的处理 ─────────────────────────── */

    /**
     * 页面传进来的 Activity Context 不能存进 ViewModel（会漏 Activity），
     * 只留一次 `applicationContext`，保存/加载都用它。由 [load] 首次调用时 attach。
     */
    private var appContext: Context? = null

    private companion object {
        /** 内置方案的课程代码覆盖率下限：低于它说明账号不是这个专业的。 */
        const val COVERAGE_THRESHOLD = 0.6

    }
}
