package cn.edu.sicnu.scnujw.core.competition

/**
 * 学院竞赛导航的数据模型（对应 `assets/competition/navigator.json`）。
 *
 * 三个实体：赛事 / 学院 / 专业焦点。
 * 学院通过 [NavCollege.primary] 带出「为什么对口」的理由，这是这套数据相对
 * 平铺目录（`competitions.json`）的唯一增量，也是页面最有价值的部分。
 */
data class NavigatorCatalog(
    val meta: NavigatorMeta,
    val competitions: List<NavCompetition>,
    val colleges: List<NavCollege>,
    /** majorId → 专业级推荐；不是每个专业都有，缺省即为空。 */
    val majorFocus: Map<String, NavMajorFocus>,
) {
    private val byId: Map<String, NavCompetition> by lazy {
        competitions.associateBy { it.id }
    }

    fun competition(id: String): NavCompetition? = byId[id]
}

data class NavigatorMeta(
    val catalog: String,
    val built: String,
    val source: String,
    val collegeCount: Int,
    val competitionCount: Int,
    /**
     * 这份目录对应的教务处目录年份（2.2.19 起）。
     *
     * 界面上的「哪一年的目录」一律读它，不写死年份 —— 2022.18 之前这里没有字段，
     * 于是 2025 的年份散落在六七处文案里，换目录时要一个个找。
     */
    val catalogYear: Int = 0,
)

/** 赛事。`entryType = catalogClause` 的是「获奖认定条款」，本身不设报名与赛程。 */
data class NavCompetition(
    val id: String,
    val name: String,
    val shortName: String,
    val level: String,
    val subjects: List<String>,
    val organizer: String,
    val summary: String,
    val requirements: String,
    val assessment: String,
    val registration: NavWindow?,
    val stages: List<NavStage>,
    val links: List<NavLink>,
    val entryType: String,
    val season: String,
    val verifiedAt: String,
    val foreignFeature: Boolean,
    val tagline: String,
    val grades: String,
    val format: String,
    /** 收录该条目的教务处目录年份；0 = 数据里没写（`sfl-foreign-*` 那几条目录外条目）。 */
    val catalogYear: Int = 0,
    /** 目录原表的「备注」列，例如「省赛获奖认定为B2」。空 = 该行没有备注。 */
    val catalogNote: String = "",
) {
    val isClause: Boolean get() = entryType == "catalogClause"
    val displayName: String get() = shortName.ifBlank { name }
}

/** 一个时间窗（报名 / 某个赛程阶段）。`end` 为空表示「截止日未定」。 */
data class NavWindow(
    val start: String,
    val end: String,
    /** confirmed / estimated / tba */
    val status: String,
    val note: String,
)

data class NavStage(
    /** register / school / province / national */
    val type: String,
    val start: String,
    val end: String,
    val status: String,
    val note: String,
)

data class NavLink(
    /** school / province / national / other */
    val type: String,
    val label: String,
    val url: String,
    val status: String,
)

/** 学院。 */
data class NavCollege(
    val id: String,
    val name: String,
    val campus: String,
    val site: String,
    val majors: List<NavMajor>,
    val positioning: String,
    val primary: List<NavRecommendation>,
    /** 只给 id、没有理由的次级推荐。 */
    val secondary: List<String>,
    val notes: String,
) {
    /** 推荐总数：主推 + 次级。列表行上用它显示「N 项」而不必把两组都展开。 */
    val recommendedCount: Int get() = primary.size + secondary.size
}

data class NavMajor(
    val id: String,
    val name: String,
    /** 国家级 / 省级 / 空（无独立本科专业） */
    val level: String,
    val note: String,
)

/** 学院对某赛事的推荐：`fit` 为 核心 / 重点 / 拓展。 */
data class NavRecommendation(
    val id: String,
    val reason: String,
    val fit: String,
)

/** 专业视角的推荐：`top` 带「为什么对口」，`also` 只有 id。 */
data class NavMajorFocus(
    val majorId: String,
    val major: String,
    val college: String,
    val emphasis: String,
    val top: List<NavMajorPick>,
    val also: List<String>,
)

data class NavMajorPick(
    val id: String,
    val why: String,
)

/**
 * 适配度的排序权重：[核心] 最前。
 * 未知值落到最后而不是抛异常 —— 数据里将来可能出现「可参与」这类新档位。
 */
fun fitRank(fit: String): Int = when (fit) {
    "核心" -> 0
    "重点" -> 1
    "拓展" -> 2
    "可参与" -> 3
    else -> 4
}

/** 适配度说明，用于详情页的解释行。 */
fun fitDescription(fit: String): String = when (fit) {
    "核心" -> "学院主攻方向，资源与课程最集中"
    "重点" -> "与学院培养方向强相关，值得重点投入"
    "拓展" -> "可冲高或补充的方向"
    "可参与" -> "面向全校开放，可按兴趣参与"
    else -> ""
}

/** 赛程阶段的中文名。 */
fun stageLabel(type: String): String = when (type) {
    "register" -> "报名"
    "school" -> "校赛"
    "province" -> "省赛"
    "national" -> "国赛"
    else -> type
}

/** 日期可信度：确认 / 预计 / 待公布。 */
fun dateStatusLabel(status: String): String = when (status) {
    "confirmed" -> "已确认"
    "estimated" -> "预计"
    "tba" -> "待公布"
    else -> ""
}
