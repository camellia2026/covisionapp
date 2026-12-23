package cn.edu.sicnu.scnujw.core.competition

import android.content.Context
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jw.StudentInfoParser

/**
 * 「我属于哪个学院 / 哪个专业」——竞赛指南的默认定位（2.2.19）。
 *
 * ## 为什么要这一层
 *
 * 2.2.19 之前 `NavigatorViewModel` 的 `college` / `major` 是纯 Compose 状态、默认 null，
 * 每个用户每次进页都要在 28 个学院里找自己那个。而这两件事系统本来就知道 ——
 * 只是一直散在三个地方，谁也不去读。
 *
 * ## 三个来源，按可信度排序
 *
 * 1. **云账号绑定字段**（`users.college` / `users.major`）：教务登录后由服务端换学号时一并写入，
 *    「真的是我」的那一份。只有学号已关联的账号才有值。
 * 2. **教务学生信息卡**（`page_student_info` 缓存）：学生自己打开过一次学生信息页就有。
 *    不依赖云账号，本地模式也能命中。
 * 就这两级（2.2.20）。早先还有一级「培养方案」兜底，已删：
 * 它的 `college/major` 是**方案本身的**，不是使用者的 —— 而内置只有一份方案，
 * 等于把每一个拿不到前两级的人都锁进数学学院。详见 [candidates] 里的说明。
 *
 * ## 匹配：宁可锁不上，也不要锁错
 *
 * 三份来源的学院名与竞赛目录（28 个学院）是两套人工整理的字符串。
 * 先规范化后精确相等，再退到「互相包含」，都对不上就返回 null ——
 * 界面上表现为「跟今天一样，不预选」，而不是把人锁进一个不属于他的学院。
 * [ALIASES] 只收**已经观察到的**同义写法；没见过的差异一律不猜。
 */
data class HomeSelection(val college: NavCollege, val major: NavMajor?)

object HomeCollege {

    /**
     * 已知的学院异名。
     *
     * 只收教务/培养方案里实际出现过的写法。加了新条目要能说出「在哪里见过」，
     * 否则这条表迟早变成猜测的堆积场。
     */
    private val ALIASES: Map<String, String> = mapOf(
        "计算机学院" to "计算机科学学院",
        "计算机科学与技术学院" to "计算机科学学院",
        "数学学院" to "数学科学学院",
        "化学学院" to "化学与材料科学学院",
        "化学与材料学院" to "化学与材料科学学院",
        "外国语学院" to "外国语学院",
        "体育学院" to "体育学院",
        "美术学院" to "美术学院·书法学院",
        "美术学院书法学院" to "美术学院·书法学院",
        "服装与艺术设计学院" to "服装与设计艺术学院",
        "经济与管理学院" to "经济与管理学院",
        "文学院" to "文学院",
        "物理与电子工程学院" to "物理与电子工程学院",
    )

    /**
     * 解析默认的学院 / 专业。
     *
     * 不抛异常：三个来源任一读失败都跳过，最后拿不到就返回 null。
     * 这是进页面时的一次性计算，慢一点没关系，失败必须静默（否则一个坏掉的缓存文件
     * 会让整个竞赛页出不来）。
     */
    fun resolve(ctx: Context, colleges: List<NavCollege>): HomeSelection? {
        if (colleges.isEmpty()) return null
        for ((collegeName, majorName) in candidates(ctx)) {
            val college = matchCollege(collegeName, colleges) ?: continue
            return HomeSelection(college, matchMajor(majorName, college))
        }
        return null
    }

    /** 按可信度逐级取 (学院, 专业) 名称。第一个非空的学院名就用来匹配。 */
    private fun candidates(ctx: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(3)

        // 1) 云账号
        runCatching {
            val user = CloudSessionStore.load(ctx).user
            if (user != null) out += user.college.orEmpty() to user.major.orEmpty()
        }

        // 2) 教务学生信息卡
        runCatching {
            val info = ScoreCache.readPage(ctx, ScoreCache.Keys.STUDENT_INFO)
                ?.let { StudentInfoParser.parse(it.html) }
            if (info != null) out += info.college to info.major
        }

        // 不做第三级兜底（2.2.20）。
        //
        // 2.2.19 这里还有一级 `CurriculumRepository.load(ctx)`，把培养方案的
        // college/major 当成候选。问题在于：`CurriculumRepository` 只带**一份**
        // 内置方案（`xxjs_2025`），它的 college/major 写死是「数学科学学院 / 信息与计算科学」。
        // 于是任何「云账号没绑学号 + 从未打开过学生信息页」的用户
        // 都会被锁进数学学院 —— 而这正是本文件「宁可锁不上，也不要锁错」
        // 要避免的结果，而且它从界面上完全看不出来（选择器还会收起来）。
        //
        // 根本原因是「内置方案的学院」与「这个人的学院」是两回事：前者只说明
        // 「这份方案属于哪个专业」，不是「你是谁」。只有前两级（云账号、息课学生信息卡）
        // 才是关于使用者本人的证据。两级都拿不到就不预选 ——
        // 界面表现与 2.2.19 之前一样：列出 28 个学院让用户自己挑。
        //
        // 将来真的接上云端方案库时，那一份方案带着「属于谁」的信息，
        // 到时候在这里加回来才是对的。现在加回来只能是一个猜测。

        return out.filter { it.first.isNotBlank() }
    }

    /** 学院匹配：精确 → 异名 → 包含。都不中返回 null。 */
    fun matchCollege(raw: String, colleges: List<NavCollege>): NavCollege? {
        val want = normalize(raw)
        if (want.isEmpty()) return null

        colleges.firstOrNull { normalize(it.name) == want }?.let { return it }

        val alias = ALIASES[want]
        if (alias != null) {
            colleges.firstOrNull { normalize(it.name) == normalize(alias) }?.let { return it }
        }

        // 互相包含：只接受**唯一**命中。两个学院都能「包含」时不猜。
        val loose = colleges.filter {
            val n = normalize(it.name)
            n.contains(want) || want.contains(n)
        }
        return loose.singleOrNull()
    }

    /** 专业匹配：在给定学院内按精确 → 去掉括号后缀 → 包含。 */
    fun matchMajor(raw: String, college: NavCollege): NavMajor? {
        val want = normalize(raw)
        if (want.isEmpty()) return null
        val majors = college.majors
        if (majors.isEmpty()) return null

        majors.firstOrNull { normalize(it.name) == want }?.let { return it }

        // 「数学与应用数学（中高计划3+2）」这类：去掉括号后再比一次
        val bare = want.substringBefore('(')
        majors.firstOrNull { normalize(it.name).substringBefore('(') == bare }?.let { return it }

        val loose = majors.filter {
            val n = normalize(it.name)
            n.contains(want) || want.contains(n)
        }
        return loose.singleOrNull()
    }

    /**
     * 规范化：去空白与全角空格，全角括号/冒号统一成半角。
     *
     * 不做同义词、不去「大学」「学院」后缀 —— 那些属于 [ALIASES] 的职责，
     * 混进这里会让「文学院」与「文理学院」被判成同一个。
     */
    internal fun normalize(s: String): String {
        var t = s.trim().replace('\u3000', ' ')
        t = t.filterNot { it.isWhitespace() }
        for ((a, b) in listOf('（' to '(', '）' to ')', '：' to ':', '，' to ',', '、' to ',')) {
            t = t.replace(a, b)
        }
        return t
    }
}
