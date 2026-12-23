package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi
import cn.edu.sicnu.scnujw.core.qqchannel.QqLikeTarget
import cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest
import cn.edu.sicnu.scnujw.core.schedule.LocalCourse
import cn.edu.sicnu.scnujw.core.schedule.LocalCourseStore
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import cn.edu.sicnu.scnujw.core.todo.TodoRules
import cn.edu.sicnu.scnujw.core.todo.TodoStore
import org.json.JSONObject
import java.time.LocalDate

/**
 * AI 的一次写操作（2.2.3）。
 *
 * 分界：**技能包里没有任何落盘能力**。写工具只有声明，模型调了之后循环会停下来，
 * 把工具调用翻译成 [AiAction] 交给界面，由学生逐项勾选确认，确认之后才走 [apply]。
 *
 * 三个必须守住的点：
 *  1. **只能动本地课程**。教务课表是同步过来的只读数据，`update_course` / `delete_course`
 *     收到非 `local:` 前缀的 id 一律拒绝 —— 提示词里说了不算，代码里挡住才算。
 *  2. **校验比桌面端严**。桌面端的 `add_course` 会把 `NaN` 星期原样传下去；这里全部校验，
 *     不合法就回一条可读错误，让模型改口而不是写进一份坏数据。
 *  3. **完成待办要复核**。`TodoRules.toggle` 是「翻转」，不是「设为完成」——
 *     批准的那一刻要重新确认它仍未完成，否则会把学生刚勾掉的又勾回来。
 */
sealed interface AiAction {
    val label: String

    data class AddCourse(
        val name: String,
        val teacher: String,
        val room: String,
        val campus: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val spanPeriods: Int,
        val weeks: Set<Int>,
        val date: String,
        override val label: String,
    ) : AiAction

    data class UpdateCourse(
        val id: String,
        val before: LocalCourse,
        val patch: JSONObject,
        override val label: String,
    ) : AiAction

    data class DeleteCourse(
        val id: String,
        val before: LocalCourse,
        override val label: String,
    ) : AiAction

    data class AddTodo(
        val title: String,
        val date: String,
        override val label: String,
    ) : AiAction

    /** 2.2.9：在 QQ 频道发一条纯文字帖子。 */
    data class PublishChannelPost(
        val guildId: String,
        val channelId: String,
        val guildName: String,
        val title: String,
        val content: String,
        override val label: String,
    ) : AiAction

    /** 2.2.9：评论某条频道帖子。 */
    data class CommentChannelPost(
        val guildId: String,
        val channelId: String,
        val feedId: String,
        val content: String,
        override val label: String,
    ) : AiAction

    /** 2.2.9：给频道帖子点赞 / 取消点赞。 */
    /**
     * 2.2.10：点赞 / 取消点赞。目标可以是帖子、评论或回复。
     *
     * [commentId] / [replyId] 只在 [target] 是 `COMMENT` / `REPLY` 时有值；
     * 帖子点赞走 `do_feed_prefer`，评论 3/4、回复 5/6 走 `do_like`（见 `QqChannelWrite`）。
     */
    data class LikeChannelPost(
        val guildId: String,
        val channelId: String,
        val feedId: String,
        val like: Boolean,
        override val label: String,
        val target: QqLikeTarget = QqLikeTarget.FEED,
        val commentId: String? = null,
        val replyId: String? = null,
    ) : AiAction

    data class CompleteTodo(
        val id: String,
        val title: String,
        override val label: String,
    ) : AiAction
}

data class ActionResult(val action: AiAction?, val label: String, val error: String? = null) {
    val ok: Boolean get() = error == null && action != null
}

/**
 * 校验时要用到的本机事实。
 *
 * 单独抽出来是为了让 `actionOf` 变成**纯函数**：它决定「这次修改是否合法、该写成什么样」，
 * 是最需要单测的一段，不该因为要读 `SharedPreferences` 就只能在真机上验。
 * 真正落盘的 `apply` 才碰 Context。
 */
data class ActionSnapshot(
    val termStart: String? = null,
    val localCourses: List<LocalCourse> = emptyList(),
    val todoItems: List<cn.edu.sicnu.scnujw.core.todo.TodoItem> = emptyList(),
    val today: LocalDate = LocalDate.now(),
    /**
     * 本次会话取到的「本人已加入的频道」id 集合（2.2.9）。
     *
     * **不预写任何频道 id**：写操作的目标必须落在这张表里，表是运行期从
     * `get_my_join_guild_info` 取的。模型编一个 id 出来会被这里挡住。
     * 为空表示「这次没有取过频道列表」—— 那种情况下频道写操作一律拒绝。
     */
    val channelGuilds: Set<String> = emptySet(),
    /** 这些频道下的子频道 id（同样来自运行期）。 */
    val channelIds: Set<String> = emptySet(),
    /**
     * 频道 id → 频道名（2.2.17）。
     *
     * 存在的理由是**确认卡要写清楚在哪个频道发**。以前这件事靠模型把读工具输出里的
     * `guild` 字段搬进写工具的 `guildName` 参数里 —— 读侧与写侧的键名不一样，
     * 漏搬一次就降级成「QQ 频道」，用户看不出自己点的是哪个频道。
     *
     * 现在由客户端在取频道范围时顺手记下名字，三个写分支按 `guildId` 自己反查；
     * 模型填不填 `guildName` 都不再影响卡片显示。
     */
    val guildNames: Map<String, String> = emptyMap(),
    /**
     * 这次取频道范围是否**全部成功**（2.2.17）。
     *
     * false 的含义是「有一批频道的 id 没取到」。此时 [channelIds] 是不完整的，
     * 不能用它做「这个 id 在不在集合里」的反向判断 —— 集合缺项时校验会静默放行。
     * 所以 `channelTarget` 在 false 时**拒绝**写操作：少发一条，好过发错频道。
     */
    val channelScopeComplete: Boolean = true,
) {
    /** 频道名；没取到过就 null（调用方决定用什么兜底文案）。 */
    fun guildNameOf(id: String): String? =
        guildNames[id]?.trim()?.takeIf { it.isNotEmpty() }

    fun localCourse(id: String): LocalCourse? = localCourses.firstOrNull { it.id == id }

    fun todoCountOn(date: String): Int = todoItems.count { it.date == date }

    fun todoItem(id: String): cn.edu.sicnu.scnujw.core.todo.TodoItem? = todoItems.firstOrNull { it.id == id }
}

object AiActionGate {

    /** 读一次本机事实。调用方负责在 IO 线程调用。 */
    fun snapshot(ctx: Context): ActionSnapshot {
        val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
        return ActionSnapshot(
            termStart = runCatching { cn.edu.sicnu.scnujw.core.net.ScheduleCache.read(ctx)?.termStart }.getOrNull(),
            localCourses = runCatching { LocalCourseStore.read(ctx) }.getOrDefault(emptyList()),
            todoItems = runCatching { TodoStore.load(ctx, owner).items }.getOrDefault(emptyList()),
            today = LocalDate.now(),
        )
    }

    /**
     * 只有频道写操作才去取频道范围（2.2.9）。
     *
     * 分开取的理由很实在：`QqChannelApi` 进程内**串行 1 秒节流**，一次 `listMyGuilds`
     * 加一轮 `listChannels` 至少两秒。把它塞进通用 `snapshot()` 会让「加一条待办」
     * 也白等两秒，还可能因为网络不通让本来没问题的写操作一起失败。
     */
    private suspend fun withChannelScope(ctx: Context, base: ActionSnapshot): ActionSnapshot {
        val token = runCatching {
            cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore.loadToken(ctx)
        }.getOrNull() ?: return base
        val guilds = runCatching {
            cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listMyGuilds(token)
        }.getOrNull() ?: return base
        // 每个频道单独 try：整个 flatMap 包一个 runCatching 的话，
        // 任何一个频道（或任何一次限流）失败，`channelIds` 就变成空集 ——
        // 而 `channelTarget` 只在「集合非空」时才校验。结果是 MODEL 随便填一个
        // channelId 都能通过，频道归属校验静默失效（2.2.17 修）。
        //
        // 取不到的频道记进 `channelScopeComplete = false`，由 `channelTarget`
        // 决定拒绝而不是放行 —— 少发一条消息，好过把帖子发到别人的频道里。
        var complete = true
        val channelIds = guilds.flatMap { g ->
            runCatching {
                cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listChannels(token, g.id).map { it.id }
            }.getOrElse {
                complete = false
                emptyList()
            }
        }.toSet()
        return base.copy(
            channelGuilds = guilds.map { it.id }.toSet(),
            channelIds = channelIds,
            channelScopeComplete = complete,
            // 2.2.17：名字与 id 一起记下来，确认卡按 guildId 反查。
            guildNames = guilds.associate { it.id to it.name },
        )
    }

    private val DAY_NAMES = listOf("一", "二", "三", "四", "五", "六", "日")

    private fun weekdayText(day: Int): String =
        if (day in 1..7) "周${DAY_NAMES[day - 1]}" else "星期 $day"

    private fun periodText(start: Int, end: Int): String =
        if (end > start) "第 $start-$end 节" else "第 $start 节"

    /**
     * 把一次工具调用翻译成人能读的操作。参数不合法时返回 `error`，循环会把这句话
     * 作为失败的工具结果回给模型（模型据此重试或改口）。
     */
    /** Context 版本：自己读一次快照；频道类工具再补一次频道范围。 */
    suspend fun actionOf(call: AiToolCall, ctx: Context): ActionResult {
        val base = snapshot(ctx)
        val scoped = if (call.name in CHANNEL_SCOPED_TOOLS) withChannelScope(ctx, base) else base
        return actionOf(call, scoped)
    }

    /**
     * 需要频道范围的工具名。
     *
     * 这一份与 `SkillPacks` 里的 `SkillTool.write` 不是重复声明：它的用途是
     * 「这一次校验要不要额外拉一次频道列表」，而不是「这是不是写工具」。
     * 判断写工具请用 `writeToolNames(skills)`（从注册表现算），不要再抄一份。
     */
    private val CHANNEL_SCOPED_TOOLS = setOf(
        "publish_channel_post", "comment_channel_post", "like_channel_post",
    )

    /** 纯函数版本：校验 + 生成人话标签，不碰磁盘。 */
    fun actionOf(call: AiToolCall, snapshot: ActionSnapshot): ActionResult {
        val args = parseArgs(call)
            ?: return ActionResult(null, "", "工具参数不是合法的 JSON 对象，请重新调用。")
        return when (call.name) {
            "add_course" -> addCourse(args, snapshot)
            "update_course" -> updateCourse(args, snapshot)
            "delete_course" -> deleteCourse(args, snapshot)
            "add_todo" -> addTodo(args, snapshot)
            "complete_todo" -> completeTodo(args, snapshot)
            "publish_channel_post" -> publishChannelPost(args, snapshot)
            "comment_channel_post" -> commentChannelPost(args, snapshot)
            "like_channel_post" -> likeChannelPost(args, snapshot)
            else -> ActionResult(null, "", "未知的写工具：${call.name}")
        }
    }

    /* ─────────────────────────── 课程 ─────────────────────────── */

    private fun addCourse(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val name = args.optString("name").trim().take(60)
        if (name.isEmpty()) return ActionResult(null, "", "课程名不能为空。")

        val start = args.optInt("startSection", 0)
        val rawEnd = if (args.has("endSection")) args.optInt("endSection", start) else start
        val end = rawEnd.coerceAtLeast(start)
        if (start !in 1..15 || end !in 1..15) {
            return ActionResult(null, "", "节次必须在 1-15 之间（收到 $start-$rawEnd）。")
        }

        val dateArg = args.optString("date").trim()
        val weekOfDate: LocalDate? = dateArg.takeIf { it.isNotEmpty() }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
                ?: return ActionResult(null, "", "date 必须是 YYYY-MM-DD 格式（收到 $dateArg）。")
        }

        val weekday: Int
        val weeks: Set<Int>
        val dateText: String
        if (weekOfDate != null) {
            weekday = weekOfDate.dayOfWeek.value
            val week = LocalCourses.weekOfDate(snapshot.termStart, weekOfDate)
            if (week == null) {
                return ActionResult(
                    null, "",
                    "算不出 $dateArg 是第几教学周（本机没有学期起始日）。" +
                        "请让学生打开课表页加载一次，或改成按星期+周次的方式添加。",
                )
            }
            weeks = setOf(week)
            dateText = dateArg
        } else {
            weekday = args.optInt("weekday", 0)
            if (weekday !in 1..7) return ActionResult(null, "", "weekday 必须是 1-7（周一=1）。")
            val weeksRaw = args.optString("weeks").trim()
            weeks = if (weeksRaw.isEmpty()) (1..LocalCourses.MAX_WEEK).toSet() else LocalCourses.parseWeeks(weeksRaw)
            if (weeks.isEmpty()) return ActionResult(null, "", "weeks 解析不出有效的周次（收到「$weeksRaw」）。")
            dateText = ""
        }

        val where = listOf(args.optString("location").trim(), args.optString("campus").trim())
            .filter { it.isNotEmpty() }
        val label = buildString {
            append("新增本地课程「").append(name).append("」")
            append(weekdayText(weekday)).append(' ').append(periodText(start, end))
            when {
                dateText.isNotEmpty() -> append("（$dateText）")
                weeks.size < LocalCourses.MAX_WEEK -> append("（").append(weeksLabel(weeks)).append("）")
            }
            if (where.isNotEmpty()) append(" @ ").append(where.first())
        }
        return ActionResult(
            AiAction.AddCourse(
                name = name,
                teacher = args.optString("teacher").trim().take(40),
                room = args.optString("location").trim().take(40),
                campus = args.optString("campus").trim().take(30),
                dayOfWeek = weekday,
                startPeriod = start,
                spanPeriods = end - start + 1,
                weeks = weeks,
                date = dateText,
                label = label,
            ),
            label,
        )
    }

    private fun updateCourse(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return ActionResult(null, "", "缺少课程 id。")
        if (!LocalCourseStore.isLocalId(id)) {
            return ActionResult(
                null, "",
                "「$id」不是本地课程（教务同步来的课改不了）。" +
                    "如果要改，请说明只能新增一门本地课程来记。",
            )
        }
        val before = snapshot.localCourse(id)
            ?: return ActionResult(null, "", "本机没有 id 为 $id 的本地课程。")

        val patch = JSONObject()
        listOf("name", "weeks", "location", "teacher").forEach { key ->
            if (args.has(key) && !args.isNull(key)) patch.put(key, args.optString(key).trim())
        }
        listOf("weekday", "startSection", "endSection").forEach { key ->
            if (args.has(key) && !args.isNull(key)) patch.put(key, args.optInt(key))
        }
        // 周次表达式先算成集合，写入时用
        if (patch.has("weeks")) {
            val parsed = LocalCourses.parseWeeks(patch.optString("weeks"))
            if (parsed.isEmpty()) return ActionResult(null, "", "weeks 解析不出有效的周次。")
            patch.put("weeksParsed", org.json.JSONArray().also { a -> parsed.sorted().forEach { a.put(it) } })
        }
        if (patch.has("weekday")) {
            val d = patch.optInt("weekday")
            if (d !in 1..7) return ActionResult(null, "", "weekday 必须是 1-7。")
        }
        if (patch.has("startSection")) {
            val s = patch.optInt("startSection")
            if (s !in 1..15) return ActionResult(null, "", "startSection 必须在 1-15。")
        }
        if (patch.has("endSection")) {
            val e = patch.optInt("endSection")
            if (e !in 1..15) return ActionResult(null, "", "endSection 必须在 1-15。")
        }
        if (patch.length() == 0) return ActionResult(null, "", "没有要修改的字段。")

        val fields = patch.keys().asSequence().filter { it != "weeksParsed" }.toList()
        val label = "修改本地课程「${before.name}」：${fields.joinToString("、")}"
        return ActionResult(AiAction.UpdateCourse(id, before, patch, label), label)
    }

    private fun deleteCourse(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return ActionResult(null, "", "缺少课程 id。")
        if (!LocalCourseStore.isLocalId(id)) {
            return ActionResult(
                null, "",
                "「$id」不是本地课程，删不了。只有学生自己加的课程可以删。",
            )
        }
        val before = snapshot.localCourse(id)
            ?: return ActionResult(null, "", "本机没有 id 为 $id 的本地课程。")
        val label = "删除本地课程「${before.name}」"
        return ActionResult(AiAction.DeleteCourse(id, before, label), label)
    }

    /* ─────────────────────────── 待办 ─────────────────────────── */

    private fun addTodo(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val title = TodoRules.normalize(args.optString("title"))
        if (title.isEmpty()) return ActionResult(null, "", "待办内容不能为空。")
        val rawDate = args.optString("date").trim()
        val date = if (rawDate.isEmpty()) {
            snapshot.today
        } else {
            runCatching { LocalDate.parse(rawDate) }.getOrNull()
                ?: return ActionResult(null, "", "date 必须是 YYYY-MM-DD 格式。")
        }
        if (snapshot.todoCountOn(date.toString()) >= TodoRules.MAX_PER_DAY) {
            return ActionResult(null, "", "${date.monthValue}/${date.dayOfMonth} 已经有 ${TodoRules.MAX_PER_DAY} 条待办，加不下了。")
        }

        val label = "新增待办「$title」（${date.monthValue}/${date.dayOfMonth}）"
        return ActionResult(AiAction.AddTodo(title, date.toString(), label), label)
    }

    private fun completeTodo(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val id = args.optString("id").trim()
        if (id.isEmpty()) return ActionResult(null, "", "缺少待办 id。")
        val item = snapshot.todoItem(id)
            ?: return ActionResult(null, "", "找不到 id 为 $id 的待办（可能已被删除）。")
        if (item.done) return ActionResult(null, "", "「${item.text}」已经是完成的，不用再勾。")
        val label = "完成待办「${item.text}」"
        return ActionResult(AiAction.CompleteTodo(id, item.text, label), label)
    }

    /* ─────────────────────────── QQ 频道（2.2.9） ─────────────────────────── */

    /**
     * 频道范围校验。
     *
     * 三条一起判：`guildId` 必须在本次会话取到的已加入频道里、`channelId` 在已取到的子频道里、
     * 正文长度不超限。**没有硬编码的频道名单** —— 用户加入哪些频道由运行期决定。
     */
    private fun channelTarget(args: JSONObject, snapshot: ActionSnapshot): Pair<String, String>? {
        val guildId = args.optString("guildId").trim()
        val channelId = args.optString("channelId").trim()
        if (guildId.isEmpty() || channelId.isEmpty()) return null
        if (snapshot.channelGuilds.isEmpty()) return null
        if (guildId !in snapshot.channelGuilds) return null
        // 频道范围没取全：宁可拒绝，也不要拿一份残缺名单去「校验」。
        if (!snapshot.channelScopeComplete) return null
        if (channelId !in snapshot.channelIds) return null
        return guildId to channelId
    }

    private fun publishChannelPost(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val target = channelTarget(args, snapshot)
            ?: return ActionResult(
                null, "",
                "频道不在你已加入的列表里，或者这次还没有取过频道列表。请先让我搜一次频道再发。",
            )
        val content = args.optString("content").trim()
        if (content.isEmpty()) return ActionResult(null, "", "帖子正文不能为空。")
        if (content.length > 5_000) return ActionResult(null, "", "帖子正文最多 5000 字。")
        val title = args.optString("title").trim().take(150)
        // 2.2.17：先按 guildId 反查客户端记下的名字，模型填的 guildName 只做兜底。
        val guildName = snapshot.guildNameOf(target.first)
            ?: args.optString("guildName").trim().ifBlank { "QQ 频道" }
        val label = "在「$guildName」发帖：" + content.take(24) + if (content.length > 24) "…" else ""
        return ActionResult(
            AiAction.PublishChannelPost(
                guildId = target.first,
                channelId = target.second,
                guildName = guildName,
                title = title,
                content = content,
                label = label,
            ),
            label,
        )
    }

    private fun commentChannelPost(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val target = channelTarget(args, snapshot)
            ?: return ActionResult(null, "", "频道不在你已加入的列表里，或者这次还没有取过频道列表。")
        val feedId = args.optString("feedId").trim()
        if (feedId.isEmpty()) return ActionResult(null, "", "缺少帖子 id。")
        val content = args.optString("content").trim()
        if (content.isEmpty()) return ActionResult(null, "", "评论内容不能为空。")
        if (content.length > 5_000) return ActionResult(null, "", "评论最多 5000 字。")
        val where = snapshot.guildNameOf(target.first)?.let { "在「$it」" } ?: "在频道里"
        val label = where + "评论帖子：" + content.take(24) + if (content.length > 24) "…" else ""
        return ActionResult(
            AiAction.CommentChannelPost(
                guildId = target.first,
                channelId = target.second,
                feedId = feedId,
                content = content,
                label = label,
            ),
            label,
        )
    }

    private fun likeChannelPost(args: JSONObject, snapshot: ActionSnapshot): ActionResult {
        val target = channelTarget(args, snapshot)
            ?: return ActionResult(null, "", "频道不在你已加入的列表里，或者这次还没有取过频道列表。")
        val feedId = args.optString("feedId").trim()
        if (feedId.isEmpty()) return ActionResult(null, "", "缺少帖子 id。")
        val like = if (args.has("like")) args.optBoolean("like", true) else true
        // 2.2.10：评论 / 回复也能点赞。replyId 给了就是回复，只给 commentId 就是评论。
        val commentId = args.optString("commentId").trim().takeIf { it.isNotEmpty() }
        val replyId = args.optString("replyId").trim().takeIf { it.isNotEmpty() }
        val kind = when {
            replyId != null -> QqLikeTarget.REPLY
            commentId != null -> QqLikeTarget.COMMENT
            else -> QqLikeTarget.FEED
        }
        if (kind != QqLikeTarget.FEED && commentId == null) {
            return ActionResult(null, "", "点赞回复时还要给出 commentId（回复所属的一级评论）。")
        }
        val what = when (kind) {
            QqLikeTarget.FEED -> "帖子"
            QqLikeTarget.COMMENT -> "评论"
            QqLikeTarget.REPLY -> "回复"
        }
        // 2.2.17：有频道名就写出来，没有才退回原来那句不带名字的。
        val name = snapshot.guildNameOf(target.first)
        val label = if (name != null) {
            if (like) "在「$name」点赞$what" else "在「$name」取消点赞$what"
        } else {
            (if (like) "点赞频道$what" else "取消点赞频道$what") + "（$feedId）"
        }
        return ActionResult(
            AiAction.LikeChannelPost(
                guildId = target.first,
                channelId = target.second,
                feedId = feedId,
                like = like,
                label = label,
                target = kind,
                commentId = commentId,
                replyId = replyId,
            ),
            label,
        )
    }

    /* ─────────────────────────── 落盘 ─────────────────────────── */

    /**
     * 真正执行。返回一段给模型看的可读结果（会作为 `role = tool` 消息回填）。
     *
     * **线程**：本函数自己不做切换。调用方 `AiViewModel` 在 Main scope 上驱动
     * `AiToolLoop`，所以这里读盘的几个分支（课程 / 待办）实际跑在主线程上 ——
     * 2.2.10 复核时发现这句 KDoc 原来写反了，记在这里以免再被当成事实引用。
     */
    suspend fun apply(ctx: Context, action: AiAction): ToolResult = when (action) {
        is AiAction.AddCourse -> {
            val id = LocalCourseStore.newId()
            val course = LocalCourse(
                id = id,
                name = action.name,
                teacher = action.teacher,
                room = action.room,
                campus = action.campus,
                dayOfWeek = action.dayOfWeek,
                startPeriod = action.startPeriod,
                spanPeriods = action.spanPeriods,
                weeks = action.weeks,
                date = action.date,
                createdAt = System.currentTimeMillis(),
            )
            LocalCourseStore.upsert(ctx, course)
            ToolResult.ok(
                JSONObject().put("ok", true).put("id", id).put("summary", action.label).toString(),
            )
        }

        is AiAction.UpdateCourse -> {
            val patch = action.patch
            val weeks = if (patch.has("weeksParsed")) {
                val arr = patch.optJSONArray("weeksParsed")
                (0 until (arr?.length() ?: 0)).map { arr!!.optInt(it) }.toSet()
            } else {
                action.before.weeks
            }
            val start = if (patch.has("startSection")) patch.optInt("startSection") else action.before.startPeriod
            val end = if (patch.has("endSection")) {
                patch.optInt("endSection")
            } else {
                action.before.startPeriod + action.before.spanPeriods - 1
            }
            val updated = action.before.copy(
                name = patch.optString("name").takeIf { patch.has("name") && it.isNotBlank() } ?: action.before.name,
                teacher = if (patch.has("teacher")) patch.optString("teacher") else action.before.teacher,
                room = if (patch.has("location")) patch.optString("location") else action.before.room,
                dayOfWeek = if (patch.has("weekday")) patch.optInt("weekday") else action.before.dayOfWeek,
                startPeriod = start,
                spanPeriods = (end - start + 1).coerceAtLeast(1),
                weeks = weeks,
            )
            LocalCourseStore.upsert(ctx, updated)
            ToolResult.ok(JSONObject().put("ok", true).put("summary", action.label).toString())
        }

        is AiAction.DeleteCourse -> {
            LocalCourseStore.remove(ctx, action.id)
            ToolResult.ok(JSONObject().put("ok", true).put("summary", action.label).toString())
        }

        is AiAction.AddTodo -> {
            val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
            val doc = TodoStore.load(ctx, owner)
            val date = runCatching { LocalDate.parse(action.date) }.getOrElse { LocalDate.now() }
            val items = TodoRules.add(doc.items, action.title, date, System.currentTimeMillis())
            if (items === doc.items) {
                ToolResult.fail(
                    JSONObject().put("ok", false).put("error", "这条待办没加进去（当天可能已满）。").toString(),
                )
            } else {
                TodoStore.save(ctx, doc.copy(items = items), owner)
                TodoStore.notifyChanged()
                ToolResult.ok(JSONObject().put("ok", true).put("summary", action.label).toString())
            }
        }

        is AiAction.CompleteTodo -> {
            val owner = runCatching { ScoreCache.profileCode(ctx) }.getOrNull()
            val doc = TodoStore.load(ctx, owner)
            // TOCTOU：批准的那一刻重新确认仍未完成，避免把学生刚勾掉的又勾回来
            val item = doc.items.firstOrNull { it.id == action.id }
            if (item == null || item.done) {
                ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", "「${action.title}」已经完成或已被删除，这一次没有改动。").toString(),
                )
            } else {
                val items = TodoRules.toggle(doc.items, action.id)
                TodoStore.save(
                    ctx,
                    doc.copy(
                        items = items,
                        log = (doc.log + cn.edu.sicnu.scnujw.core.todo.DoneEvent(
                            text = item.text,
                            at = System.currentTimeMillis(),
                            source = item.source,
                        )).takeLast(TodoRules.LOG_MAX),
                    ),
                    owner,
                )
                TodoStore.notifyChanged()
                ToolResult.ok(JSONObject().put("ok", true).put("summary", action.label).toString())
            }
        }

        is AiAction.PublishChannelPost -> channelWrite(ctx, action.guildId, action.label) { token ->
            QqChannelApi.execute(
                token,
                QqWriteRequest.Publish(
                    guildId = action.guildId,
                    channelId = action.channelId,
                    title = action.title,
                    content = action.content,
                ),
            )
        }

        is AiAction.CommentChannelPost -> channelWrite(ctx, action.guildId, action.label) { token ->
            QqChannelApi.execute(
                token,
                QqWriteRequest.Comment(
                    guildId = action.guildId,
                    channelId = action.channelId,
                    feedId = action.feedId,
                    content = action.content,
                ),
            )
        }

        is AiAction.LikeChannelPost -> channelWrite(ctx, action.guildId, action.label) { token ->
            // 2.2.10：AI 侧同样支持评论/回复点赞，按 action 里的目标分流
            val request = when (action.target) {
                QqLikeTarget.COMMENT -> QqWriteRequest.LikeComment(
                    guildId = action.guildId,
                    channelId = action.channelId,
                    feedId = action.feedId,
                    commentId = action.commentId.orEmpty(),
                    like = action.like,
                )

                QqLikeTarget.REPLY -> QqWriteRequest.LikeReply(
                    guildId = action.guildId,
                    channelId = action.channelId,
                    feedId = action.feedId,
                    commentId = action.commentId.orEmpty(),
                    replyId = action.replyId.orEmpty(),
                    like = action.like,
                )

                QqLikeTarget.FEED -> QqWriteRequest.LikeFeed(
                    guildId = action.guildId,
                    channelId = action.channelId,
                    feedId = action.feedId,
                    like = action.like,
                )
            }
            QqChannelApi.execute(token, request)
        }
    }

    /**
     * 频道写操作的公共外壳（2.2.9）。
     *
     * 批准之后**再取一次**已加入的频道列表：确认卡开着的这段时间里，用户可能在别处退出了频道。
     * 那时再按旧目标发出去就是发到一个已经不属于他的频道 —— 直接拒绝比发出去好。
     */
    private suspend fun channelWrite(
        ctx: Context,
        guildId: String,
        label: String,
        run: suspend (String) -> Unit,
    ): ToolResult {
        val token = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore.loadToken(ctx)
            ?: return ToolResult.fail(
                JSONObject().put("ok", false).put("error", "QQ 授权已失效，请重新授权频道。").toString(),
            )
        val stillMember = runCatching {
            cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listMyGuilds(token).any { it.id == guildId }
        }.getOrDefault(false)
        if (!stillMember) {
            return ToolResult.fail(
                JSONObject().put("ok", false)
                    .put("error", "你现在不在这个频道里了，这一次没有发出任何内容。").toString(),
            )
        }
        return runCatching { run(token) }.fold(
            onSuccess = { ToolResult.ok(JSONObject().put("ok", true).put("summary", label).toString()) },
            onFailure = { e ->
                ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", (e.message ?: "频道操作失败").replace("\"", "'"))
                        .toString(),
                )
            },
        )
    }

    private fun weeksLabel(weeks: Set<Int>): String {
        val sorted = weeks.sorted()
        if (sorted.isEmpty()) return "整学期"
        val sb = StringBuilder()
        var start = sorted.first()
        var prev = start
        for (w in sorted.drop(1)) {
            if (w == prev + 1) { prev = w; continue }
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(if (start == prev) "$start" else "$start-$prev")
            start = w; prev = w
        }
        if (sb.isNotEmpty()) sb.append(',')
        sb.append(if (start == prev) "$start" else "$start-$prev")
        return "$sb 周"
    }


}
