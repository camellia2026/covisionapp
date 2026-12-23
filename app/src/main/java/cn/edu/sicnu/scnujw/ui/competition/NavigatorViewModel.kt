package cn.edu.sicnu.scnujw.ui.competition

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.competition.HomeCollege
import cn.edu.sicnu.scnujw.core.competition.HomeSelection
import cn.edu.sicnu.scnujw.core.competition.NavCollege
import cn.edu.sicnu.scnujw.core.competition.NavCompetition
import cn.edu.sicnu.scnujw.core.competition.NavMajor
import cn.edu.sicnu.scnujw.core.competition.NavigatorCatalog
import cn.edu.sicnu.scnujw.core.competition.NavigatorRepository
import cn.edu.sicnu.scnujw.core.competition.fitRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 竞赛指南（手机端）的状态：学院优先，其次才是赛事。
 *
 * 与原 `CompetitionsViewModel` 的差别是**入口模型的改变**：
 *  - 旧版是「280 条平铺目录 + 关键词搜索」，用户得先知道自己要搜什么；
 *  - 新版以「我在哪个学院 / 哪个专业」为起点，直接给出**核心 / 重点 / 拓展**三档推荐，
 *    每条都带我为什么对口。
 *
 * 全量检索仍然保留（`explore` 页签），但降为第二入口 —— 这是原网页的设计，
 * 也是它对「新生 / 转专业学生」更友好的地方。
 *
 * 数据全在内存（206 项赛事 + 28 学院，纯本地），过滤与排序都不需要协程。
 */
class NavigatorViewModel : ViewModel() {

    var catalog by mutableStateOf<NavigatorCatalog?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 手机端的四个工作区，与网页侧栏一一对应。 */
    var section by mutableStateOf(NavSection.COLLEGE)
        private set

    /** 已选学院；空 = 显示全部。 */
    var college by mutableStateOf<NavCollege?>(null)
        private set
    /** 已选专业（仅在该学院内生效）；空 = 只看学院整体。 */
    var major by mutableStateOf<NavMajor?>(null)
        private set

    /** 竞赛检索页签的筛选。 */
    var query by mutableStateOf("")
    var levelFilter by mutableStateOf<String?>(null)
    var subjectFilter by mutableStateOf<String?>(null)

    /** 学院列表的校区筛选；空 = 全部校区。 */
    var campusFilter by mutableStateOf<String?>(null)

    /**
     * 本机账号属于哪个学院 / 专业（2.2.19）。null = 认不出来（未登录、没绑定、名称对不上）。
     *
     * 它只在**第一次**加载成功后算一次，之后不再重算：换账号会让 VM 重建，
     * 而同一账号在页面生命周期里「我是谁」不会变。
     */
    var home by mutableStateOf<HomeSelection?>(null)
        private set

    /**
     * 用户主动离开本院了吗（2.2.19）。
     *
     * `home != null && college?.id != home.college.id`。界面上用它决定那个交互键写
     * 「看看别的学院」还是「回到本院推荐」。
     */
    val viewingOther: Boolean
        get() = home?.let { college != null && college?.id != it.college.id } == true

    /** 是否已经点了「看看别的学院」：把学院选择器从锁定态放进常驻位置。 */
    var unlocked by mutableStateOf(false)
        private set

    private var loadedOnce = false

    /** [persistChoice] 需要一个 Context，而它被 UI 的点击回调直接调用（那里拿不到）。 */
    private var ctxRef: Context? = null

    fun load(ctx: Context, force: Boolean = false) {
        ctxRef = ctx.applicationContext
        if (loadedOnce && !force) return
        loading = true
        error = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    readPrefs(ctx)
                    val cat = NavigatorRepository.load(ctx)
                    // 默认定位与目录解析同一次做完（都是 IO）：HomeCollege 要读三份本机缓存。
                    cat to runCatching { HomeCollege.resolve(ctx, cat.colleges) }.getOrNull()
                }
            }
            result.onSuccess { (cat, resolved) ->
                catalog = cat
                loadedOnce = true
                applyHome(cat, resolved)
            }.onFailure {
                error = it.message
            }
            loading = false
        }
    }

    /**
     * 把默认定位落到 [college] / [major] 上。
     *
     * 三条规则：
     *  - 用户上次手动选过（[savedCollegeId] 非空且能在目录里找到）→ 尊重他的选择；
     *    这时 [unlocked] 也置真 —— 否则进来就显示「看看别的学院」，而他明明已经在别处。
     *  - 否则用 [HomeCollege] 的结果。
     *  - 都拿不到 → 保持今天的行为（空选 = 显示全部学院清单）。
     */
    private fun applyHome(cat: NavigatorCatalog, resolved: HomeSelection?) {
        home = resolved
        // 默认走本院（或什么都不预选）。
        if (resolved != null) {
            college = resolved.college
            major = resolved.major
            unlocked = false
            return
        }
        // 只有**认不出本院**时才用上次手动选的那个（2.2.20 改）。
        //
        // 2.2.19 是反过来的：`saved` 永远压过 `resolved`，而且把 `unlocked` 置真。
        // 两个后果：
        //  - 用户绑定学号之后本院变了，他仍被固定在旧学院；
        //  - `unlocked = true` 会把 28 个学院的完整清单铺在推荐上面，
        //    于是「定位到本院后把选择器收起来」对这类用户完全不生效。
        //
        // 现在的语义：认得出本院 → 用本院（选择器收起）；
        // 认不出 → 尊重上次的手动选择；两者都没有 → 列出全部学院。
        val saved = savedCollegeId
        if (saved != null) {
            val found = cat.colleges.firstOrNull { it.id == saved }
            if (found != null) {
                college = found
                major = found.majors.firstOrNull { it.id == savedMajorId }
                // 已经在别处了，不需要再把清单铺开
                unlocked = false
            }
        }
    }

    /**
     * 「看看别的学院」：解锁选择器，但**不换**当前学院（用户从这里开始挑）。
     *
     * **不写 prefs**（2.2.20 修）。点开选择器不等于选了一个 ——
     * 2.2.19 这里 `persistChoice(college?.id, ...)` 把**当前的**学院当成“用户的选择”存下去，
     * 于是用户以后绑了学号、本院变了，他仍被那一次的「点开」固定回去。
     */
    fun showAllColleges() {
        unlocked = true
    }

    /** 「回到本院推荐」：回到 [home]，并记住这次选择。 */
    fun backHome() {
        val h = home ?: return
        college = h.college
        major = h.major
        unlocked = false
        persistChoice(h.college.id, h.major?.id)
    }

    fun selectSection(next: NavSection) {
        section = next
    }

    /** 选定学院：同时清掉专业与筛选，避免「换了学院还带着上一个学院的专业」。 */
    fun selectCollege(next: NavCollege?) {
        college = next
        major = null
        // 选完就把选择器收回去 —— 留着一整列 28 个学院挂在页面上没有意义。
        // 「再换一个」由「看看别的学院」再打开。
        unlocked = false
        persistChoice(next?.id, null)
    }

    fun selectMajor(next: NavMajor?) {
        major = next
        persistChoice(college?.id, next?.id)
    }

    /* ───────────── 选择记忆（2.2.19）───────────── */

    /**
     * 上次手动选的学院 / 专业 id。
     *
     * 为什么要记住：自动定位到本院之后，用户若去看别的学院，下一次进页再被拉回本院
     * 会非常烦躁 —— 「看看别的学院」就成了一个必须每次重点的按钮。
     * 所以这里存的是**用户的选择**，不是默认值；默认值由 [HomeCollege] 每次现算。
     *
     * 存本机、按设备不分账号：竞赛目录与账号无关，换账号看到的是同一份目录，
     * 留着上次看的位置反而更顺手。登出也不清（登出后根本进不到这一页）。
     */
    private var savedCollegeId: String? = null
    private var savedMajorId: String? = null

    /** 读一次盘。`load()` 在 IO 线程里调用它前面的解析，这里只碰 prefs，很快。 */
    private fun readPrefs(ctx: Context) {
        val p = runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }.getOrNull() ?: return
        savedCollegeId = p.getString(KEY_COLLEGE, null)?.takeIf { it.isNotBlank() }
        savedMajorId = p.getString(KEY_MAJOR, null)?.takeIf { it.isNotBlank() }
    }

    private fun persistChoice(collegeId: String?, majorId: String?) {
        val ctx = ctxRef ?: return
        savedCollegeId = collegeId
        savedMajorId = majorId
        runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_COLLEGE, collegeId)
                .putString(KEY_MAJOR, majorId)
                .apply()
        }
    }

    /** 扫一扫看一个学院：不引入随机数依赖，按下标轮转，行为可预期。 */
    fun cycleCollege() {
        val all = colleges()
        if (all.isEmpty()) return
        val i = all.indexOfFirst { it.id == college?.id }
        selectCollege(all[(i + 1).mod(all.size)])
    }

    /* ───────────── 派生：学院 ───────────── */

    fun campuses(): List<String> =
        catalog?.colleges.orEmpty().map { it.campus }.filter { it.isNotBlank() }.distinct()

    fun colleges(): List<NavCollege> {
        val all = catalog?.colleges.orEmpty()
        val campus = campusFilter ?: return all
        return all.filter { it.campus == campus }
    }

    /** 当前学院下的专业；未选学院时为空。 */
    fun majorsOfSelected(): List<NavMajor> = college?.majors.orEmpty()

    /* ───────────── 派生：赛事 ───────────── */

    /**
     * 当前学院的推荐赛事，按 适配度 → 名称 排序。
     *
     * 同时把 `secondary`（只有 id 的次级推荐）折进「拓展」档：
     * 数据里主推已经覆盖了核心/重点，secondary 是「也该看看」的长尾。
     */
    fun recommendations(): List<RecommendedCompetition> {
        val c = college ?: return emptyList()
        val cat = catalog ?: return emptyList()
        val out = ArrayList<RecommendedCompetition>(c.primary.size + c.secondary.size)

        c.primary.mapNotNullTo(out) { rec ->
            cat.competition(rec.id)?.let {
                RecommendedCompetition(it, rec.fit, rec.reason)
            }
        }
        c.secondary.mapNotNullTo(out) { id ->
            cat.competition(id)?.let { RecommendedCompetition(it, "拓展", "") }
        }
        return out.sortedWith(
            compareBy<RecommendedCompetition> { fitRank(it.fit) }.thenBy { it.competition.displayName },
        )
    }

    /** 选中专业后的专业级推荐；没有该专业的数据时返回空（页面退回学院整体清单）。 */
    fun majorFocus(): List<MajorPickView> {
        val m = major ?: return emptyList()
        val focus = catalog?.majorFocus?.get(m.id) ?: return emptyList()
        val cat = catalog ?: return emptyList()
        return focus.top.mapNotNull { pick ->
            cat.competition(pick.id)?.let { MajorPickView(it, pick.why) }
        }
    }

    /** 检索页签的可见赛事。 */
    fun explore(): List<NavCompetition> {
        val all = catalog?.competitions.orEmpty()
        val q = query.trim()
        return all.asSequence()
            .filter { c ->
                levelFilter == null || c.level == levelFilter
            }
            .filter { c ->
                subjectFilter == null || c.subjects.contains(subjectFilter)
            }
            .filter { c ->
                q.isEmpty() ||
                    c.name.contains(q, ignoreCase = true) ||
                    c.shortName.contains(q, ignoreCase = true) ||
                    c.organizer.contains(q, ignoreCase = true) ||
                    c.subjects.any { it.contains(q, ignoreCase = true) } ||
                    c.summary.contains(q, ignoreCase = true)
            }
            .sortedWith(compareBy<NavCompetition> { levelRank(it.level) }.thenBy { it.displayName })
            .toList()
    }

    /** 级别筛选项：从数据里出现过的级别取，按等级排序。 */
    fun levels(): List<String> =
        catalog?.competitions.orEmpty().map { it.level }.filter { it.isNotBlank() }
            .distinct().sortedBy { levelRank(it) }

    fun subjects(): List<String> =
        catalog?.competitions.orEmpty().flatMap { it.subjects }.filter { it.isNotBlank() }
            .distinct().sorted()

    /** 年度赛程：只保留报名窗口有起止日期的，按开始日排序。 */
    fun timeline(): List<NavCompetition> = catalog?.competitions.orEmpty()
        .filter { c -> c.registration?.start?.let { it.length >= 10 } == true }
        .sortedWith(compareBy { it.registration?.start.orEmpty() })

    /**
     * 赛程页的月份筛选（"2026-03"）。
     *
     * `null` 不再表示「全部」——2.2.13 起表示**本学年**（见 [schoolYear]）。
     * 原来的「全部」会把 2025-03 这种一年半前的条目也列出来，对用户没有意义。
     */
    var monthFilter by mutableStateOf<String?>(null)

    /**
     * 本学年的起止月份：9 月 1 日起 12 个月。
     *
     * 8 月及以前算上一学年（暑假还在上一个学年里），9 月开学后翻到新学年。
     */
    fun schoolYear(today: LocalDate = LocalDate.now()): List<String> {
        val startYear = if (today.monthValue >= 9) today.year else today.year - 1
        val start = java.time.YearMonth.of(startYear, 9)
        return (0 until 12).map { start.plusMonths(it.toLong()).toString() }
    }

    /** 有赛程的月份，按时间排序；只列本学年。 */
    fun timelineMonths(): List<String> {
        val year = schoolYear().toSet()
        return timeline()
            .mapNotNull { it.registration?.start?.take(7)?.takeIf { m -> m.length == 7 } }
            .distinct()
            .filter { it in year }
            .sorted()
    }

    /**
     * 按 [monthFilter] 裁过的赛程；未选月份时返回**本学年**的赛程。
     */
    fun timelineOfMonth(): List<NavCompetition> {
        val m = monthFilter
        if (m != null) return timeline().filter { it.registration?.start?.startsWith(m) == true }
        val year = schoolYear().toSet()
        return timeline().filter { it.registration?.start?.take(7) in year }
    }

    private companion object {
        /** 选择记忆（2.2.19）：只存「用户手动选过谁」，默认值每次由 HomeCollege 现算。 */
        const val PREFS = "scnu_competition_prefs"
        const val KEY_COLLEGE = "college_id"
        const val KEY_MAJOR = "major_id"
    }
}

enum class NavSection(val label: String) {
    COLLEGE("学院"),
    EXPLORE("检索"),
    TIMELINE("赛程"),
}

/** 一条带上下文的推荐。 */
data class RecommendedCompetition(
    val competition: NavCompetition,
    val fit: String,
    val reason: String,
)

data class MajorPickView(
    val competition: NavCompetition,
    val why: String,
)

/** 级别排序：T > A1 > A2 … > B3 > 其他。 */
internal fun levelRank(level: String): Int = when (level) {
    "T" -> 0
    "A1" -> 1
    "A2" -> 2
    "A3" -> 3
    "A4" -> 4
    "B1" -> 5
    "B2" -> 6
    "B3" -> 7
    else -> 99
}
