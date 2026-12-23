package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import cn.edu.sicnu.scnujw.core.net.ScheduleCache
import cn.edu.sicnu.scnujw.core.todo.TodoDay
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 「今天第一次开新对话」时助手主动说的那一句（2.2.14）。
 *
 * ## 按早 6 点换日，不按零点
 *
 * 额度是零点重置的，问候却按早 6 点 —— 两者不一致是**有意的**：
 * 半夜三点还在聊的人，额度已经刷新了，但他心理上还是「今天」；
 * 这时候冒出一句「早上好」很奇怪。所以 0:00–5:59 都算前一天。
 *
 * ## 优先让模型写，失败退回本地模板
 *
 * 模型写的那句更自然，但会花额度、断网时也出不来。所以：
 *  - 能用就调一次小请求（`maxTokens` 很小）；
 *  - 失败 / 未配置 / 额度已用完 → 用 [template]。
 *
 * [template] 只用**本机已有的真实数据**（今天的课、近期待办、教学周），
 * 一条都对不上时就说一句普通寒暄 —— 人设卡里写着「主动提醒必须建立在
 * 真实、可验证的数据之上，不得虚构事件或截止时间」，这一条对问候同样成立。
 */
object AiGreeting {

    private const val PREFS = "scnu_prefs"
    private const val KEY = "ai_greet_v1"

    /** 早上 6 点之前算前一天。 */
    const val DAY_START_HOUR = 6

    /** 计算「这一天」用的日期键。 */
    fun dayKey(now: LocalDateTime = LocalDateTime.now()): String {
        val date = if (now.hour < DAY_START_HOUR) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return date.toString()
    }

    private fun prefKey(owner: String) = "$KEY/${owner.ifBlank { AiOwner.DEVICE }}"

    /**
     * 今天模型那句是不是已经写过一次了（2.2.14 的 `shouldGreet`，2.2.17 反过来问）。
     *
     * **它不再决定「开不开口」**，只决定「这一次值不值得花一次模型请求」：
     * 新对话一律由助手先说话（见 `AiViewModel.maybeGreet`），当天之后几次直接用本地兜底文案。
     *
     * 2.2.14 原来叫 `shouldGreet`，语义是「今天还没问候过」。改名的原因是它已经不等于
     * 「该不该问候」了 —— 留着旧名字会让后来人以为对话开口仍然受它控制。
     */
    fun greetedToday(ctx: Context, owner: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val prefs = runCatching { prefs(ctx) }.getOrNull() ?: return false
        val last = runCatching { prefs.getString(prefKey(owner), null) }.getOrNull()
        return last == dayKey(now)
    }

    /** 记下「今天问候过了」。 */
    fun markGreeted(ctx: Context, owner: String, now: LocalDateTime = LocalDateTime.now()) {
        runCatching {
            prefs(ctx).edit().putString(prefKey(owner), dayKey(now)).apply()
        }
    }

    /** 换账号 / 退出登录时清掉，避免新账号继承「今天已经问候过」的状态。 */
    fun clear(ctx: Context, owner: String) {
        runCatching { prefs(ctx).edit().remove(prefKey(owner)).apply() }
    }

    /**
     * 兜底文案：模型写不出来时用这一句（2.2.14，2.2.17 改口吻）。
     *
     * **它不是问候的内容，是问候缺席时的占位。** 问候正常情况下由模型写（见 [prompt]），
     * 这里只保证「开新对话时那个位置不会空着」。
     *
     * 2.2.14 原来的写法是「第 8 教学周，今天有 3 节课，待办里还有 2 件。想先聊聊哪一件？」——
     * 用的是本机真实数据，但读起来像一块仪表盘：信息有了，温度没有；下半句还是祈使句，
     * 像在催人干活。现在换成一句轻一点的邀请，事实只作**顺带提起**。
     *
     * @param name 人设名字，如「小梦」。空串时用「我」。
     */
    fun template(ctx: Context, now: LocalDateTime = LocalDateTime.now(), name: String = ""): String {
        val today = now.toLocalDate()
        val courses = coursesToday(ctx, today)
        val todos = todosAhead(ctx, today)
        val week = teachingWeek(ctx, today)

        val who = name.takeIf { it.isNotBlank() }?.let { "我是$it，" }.orEmpty()
        // 今天的课优先：它对「今天怎么安排」最有用，也最容易被学生当下的处境验证
        val fact = when {
            courses > 0 && week != null -> "这周是第 $week 周，今天有 $courses 节课"
            courses > 0 -> "今天有 $courses 节课"
            week != null -> "这周是第 $week 周"
            else -> ""
        }
        // 逗号衔接而不是句号：组成「下午好。这周是第 8 周……，待办里还有 2 件…」
        // 一段连着的邀请，而不是一句陈述后面再挂一句。
        val tail = when {
            fact.isNotEmpty() && todos > 0 -> "，待办里还有 $todos 件小事等着，想从哪件开始都可以。"
            fact.isNotEmpty() -> "。想聊点什么，或者只是歇一会儿，都可以。"
            todos > 0 -> "待办里还有 $todos 件小事等着，想从哪件开始都可以。"
            else -> "想聊点什么，或者只是歇一会儿，都可以。"
        }
        val opener = if (who.isEmpty()) timeOfDayWord(now.hour) else "$who${timeOfDayWord(now.hour)}"
        // 有事实时用句号分段（「下午好。这周是…」），没有就直接接一句招呼
        return "$opener" + (if (fact.isEmpty()) "。" else "。$fact") + tail
    }

    /** 时段问候语。与首页 `HomeGreeting` 同一套口径，不另造一句。 */
    internal fun timeOfDayWord(hour: Int): String = when {
        hour < DAY_START_HOUR -> "夜深了"
        hour < 12 -> "早上好"
        hour < 18 -> "下午好"
        else -> "晚上好"
    }

    /* ─────────────────────────── 真实数据 ─────────────────────────── */

    private fun coursesToday(ctx: Context, today: LocalDate): Int {
        val cached = runCatching { ScheduleCache.read(ctx) }.getOrNull() ?: return 0
        if (cached.sessions.isEmpty()) return 0
        val week = runCatching {
            cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek.weekOf(cached.termStart, cached.weekIndex, today)
        }.getOrNull() ?: cached.weekIndex
        val dow = today.dayOfWeek.value
        return cached.sessions
            .filter { it.dayOfWeek == dow && it.activeOn(week) }
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .size
    }

    /** 近 14 天未完成的待办件数（与 `AiContext` 同一窗口，口径一致）。 */
    private fun todosAhead(ctx: Context, today: LocalDate): Int {
        val owner = runCatching { cn.edu.sicnu.scnujw.core.jw.ScoreCache.profileCode(ctx) }.getOrNull()
        val doc = runCatching { TodoStore.load(ctx, owner = owner) }.getOrNull() ?: return 0
        var count = 0
        var day = today
        val horizon = today.plusDays(14)
        while (!day.isAfter(horizon) && count < 50) {
            val view = runCatching { TodoDay.view(doc, day, today) }.getOrNull() ?: break
            count += view.items.count { !it.done }
            day = day.plusDays(1)
        }
        return count
    }

    private fun teachingWeek(ctx: Context, today: LocalDate): Int? {
        val cached = runCatching { ScheduleCache.read(ctx) }.getOrNull() ?: return null
        return runCatching {
            cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek.weekOf(cached.termStart, cached.weekIndex, today)
        }.getOrNull()?.takeIf { it > 0 }
    }

    /**
     * 让模型写一句问候时的提示（2.2.14；2.2.17 改口吻与信息边界）。
     *
     * 两件事在这一版里一起改了：
     *
     *  1. **天气变了**。原来是「只说一到两句、不要问『有什么可以帮你』」，读起来像一条
     *     使用说明。用户要的是「温柔、热情」——那是人设本身的气质，但提示词如果把话框死了，
     *     人设也没地方发挥。现在要求的是「像朋友刚看到你上线那样」，并允许它带一点情绪。
     *  2. **给真实数据**。原来明令「不要编造任何课程」——这条守的是不能瞎说，但它同时
     *     让模型只剩泛泛寒暄可选。现在把本机真实的课程/待办摘要交给它（与兜底文案同一份数据，
     *     由 [contextLine] 生成），并要求**有数据时自然提一句，没有就不提**。
     *     真实数据 + 不编造，两句并不冲突：数据我们给，语气它来定。
     */
    fun prompt(context: String = ""): String {
        val facts = context.trim()
        val data = if (facts.isEmpty()) {
            "（本机没有读到今天的课表与待办，那就什么都别提，只打个招呼。）"
        } else {
            "今天的真实情况：$facts。可以自然地提一句，但不要像播报，也不要把数字念一遍。"
        }
        return """
            现在是「今天第一次打开对话」。这位同学刚打开 App，你主动跟他打个招呼。

            $data

            要求：
            1. 一到两句，总共不超过 50 字。像朋友刚看到你上线那样，温柔一点、有精神一点。
            2. 可以带一点情绪和温度，但不要撒娇，不要连续堆 emoji。
            3. 不要问「有什么可以帮你」「有什么需要吗」这种客服话术；也不要催他做事。
            4. 不知道的事一律不提（不要编造课程名、成绩、截止时间、天气）。
            5. 只输出这句话本身：不加引号、不加称呼前缀、不加解释。
        """.trimIndent()
    }

    /**
     * 交给模型的那一小段真实数据（与 [template] 同一份来源、同一个取舍）。
     *
     * 只给「今天几节课、这周第几周、待办还剩几件」这三项，不给具体课程名 ——
     * 课程名进提示词会把「别背课表」这件事变得很难做到，而且学生自己已经知道上什么课。
     */
    fun contextLine(ctx: Context, now: LocalDateTime = LocalDateTime.now()): String {
        val today = now.toLocalDate()
        val courses = coursesToday(ctx, today)
        val todos = todosAhead(ctx, today)
        val week = teachingWeek(ctx, today)
        val parts = ArrayList<String>(3)
        if (week != null) parts += "第 $week 教学周"
        if (courses > 0) parts += "今天有 $courses 节课"
        if (todos > 0) parts += "待办里还剩 $todos 件没做"
        return parts.joinToString("，")
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
