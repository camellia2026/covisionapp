package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** 一条对话消息（落盘形态）。 */
data class AiMessage(
    val role: String,
    val content: String,
    val at: Long = 0L,
    /**
     * 2.2.14：这条是「今天第一次开新对话」时助手主动说的问候，不是对用户提问的回答。
     *
     * 它要落盘（用户下次进来还该看到），但**不能作为历史发给模型** ——
     * 昨天那句问候今天再发过去，模型会以为自己在接续一段不存在的话题。
     * 见 `AiViewModel.wireHistory`。
     */
    val greet: Boolean = false,
    /**
     * 这条消息带的图片（2.2.19）。
     *
     * 只存路径与 mime —— base64 落盘会让存档大一个数量级，而且同一张图
     * 在历史里出现几次就存几份。文本附件不进这里：它发送时就已经拼进 [content]。
     */
    val images: List<AiAttachment> = emptyList(),
)

/** 一个会话：一份独立的对话历史。 */
data class AiSession(
    val id: String,
    val title: String,
    val messages: List<AiMessage> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /**
     * 2.2.3 自动压缩的结果：早先对话的事实摘要。
     *
     * 与 [messages] 并存 —— 记录一条都不删（用户要求「记录全留」），
     * 只是发给模型时用 [summary] + 从 [summaryUpTo] 起的那一段。
     * 空串 = 没压过。
     */
    val summary: String = "",
    /** [messages] 里已经被摘要掉的长度（下标）。裁剪历史时同步左移。 */
    val summaryUpTo: Int = 0,
    /**
     * 这个会话钉住的人设 id（2.2.14）。空串 = 还没钉。
     *
     * 在**首次发送消息**时写入，之后再也不改。用户在人设页换一个，
     * 只影响之后新建的会话 —— 已经聊了一半的对话被换掉性格，
     * 上下文里的「我是谁」会和前文自相矛盾，比不换更难解释。
     */
    val personaId: String = "",
    /**
     * 这个会话开着学习模式（2.2.19）。
     *
     * 跟着会话走而不是跟着人走：同一个学生在「讲极限」这个对话里要教学节奏，
     * 在「帮我查课表」那个对话里只想快点拿到答案。开关做在输入卡上、
     * 状态存在会话里，切回来还是上一次的样子。
     */
    val study: Boolean = false,
)

/**
 * 多会话的存储与规则（2.1.9）。
 *
 * 2.1.8 只有一个平铺的 `ai_history_v1`（最近 50 条），没有会话概念，也没有标题。
 * 现在抽成会话：新建 / 切换 / 改名 / 删除，每个会话各自保留 [MAX_MESSAGES] 条。
 *
 * 迁移：首次加载时如果还有 `ai_history_v1`，把它收成一个「之前的对话」会话并删掉旧键 ——
 * 用户升级后打开 AI 页，之前聊过的东西还在。
 *
 * 存储格式（`scnu_prefs/ai_sessions_v1`）：
 * ```json
 * { "activeId": "s_xxx", "sessions": [ { "id": "...", "title": "...", "messages": [...] } ] }
 * ```
 */
object AiSessionStore {

    private const val PREFS = "scnu_prefs"
    const val KEY = "ai_sessions_v1"

    /** 旧键：2.1.8 的单会话历史，读到即迁移。 */
    private const val LEGACY_KEY = "ai_history_v1"

    const val MAX_SESSIONS = 50

    /**
     * 单个会话保留的消息条数。
     *
     * 2.2.3 从 200 抬到 2000：用户要求「聊天记录全留」，压缩只改发给模型的部分。
     * 2000 条纯文本 ≈ 几百 KB，`SharedPreferences` 放得下；再往上会拖慢每次落盘。
     */
    const val MAX_MESSAGES = 2000
    const val MAX_TITLE = 24

    /** 整个存储快照。 */
    data class Snapshot(
        val sessions: List<AiSession> = emptyList(),
        val activeId: String? = null,
    ) {
        val active: AiSession? get() = sessions.firstOrNull { it.id == activeId } ?: sessions.firstOrNull()
    }

    fun load(ctx: Context): Snapshot {
        val prefs = prefs(ctx)
        val raw = runCatching { prefs.getString(KEY, null) }.getOrNull()
        val parsed = decode(raw)
        if (parsed.sessions.isNotEmpty()) return parsed
        // 迁移旧格式：有内容就收成一个会话
        val legacy = runCatching { prefs.getString(LEGACY_KEY, null) }.getOrNull()
        val migrated = migrateLegacy(legacy)
        if (migrated != null) {
            val snapshot = Snapshot(listOf(migrated), migrated.id)
            save(ctx, snapshot)
            runCatching { prefs.edit().remove(LEGACY_KEY).apply() }
            return snapshot
        }
        return parsed
    }

    fun save(ctx: Context, snapshot: Snapshot) {
        runCatching {
            prefs(ctx).edit().putString(KEY, encode(snapshot)).apply()
        }
    }

    fun newSession(now: Long, id: String = newId()): AiSession =
        AiSession(id = id, title = "新对话", messages = emptyList(), createdAt = now, updatedAt = now)

    fun newId(): String = "s_" + java.util.UUID.randomUUID().toString().take(8)

    /**
     * 首条用户消息自动成为标题（截 [MAX_TITLE] 字）。
     * 已经有自定义标题（不等于「新对话」）的会话不再覆盖 —— 用户改过名就该保留。
     */
    fun titleFrom(text: String): String =
        text.trim().replace(Regex("[ \t\n]+"), " ").take(MAX_TITLE).ifBlank { "新对话" }

    /**
     * 把模型给出的标题清洗成能落库的样子（2.2.17）。
     *
     * 模型不会每次都守约束：常见是「标题：「高数二考试时间」」、带句号、
     * 或者干脆回一整句解释。这里只做**可预期的几种**处理，不做语义判断：
     *
     *  - 取第一行（有人会回「标题\n解释」）；
     *  - 去掉 `标题：` / `标题` 前缀；
     *  - 去掉包裹的引号、书名号、末尾标点；
     *  - 连成一行、截到 [MAX_TITLE]。
     *
     * 清完是空串就返回 null，调用方保留原来的截断标题 —— **不要**用一个空标题
     * 盖掉有用的东西。
     */
    fun cleanTitle(raw: String): String? {
        var t = raw.lineSequence().firstOrNull().orEmpty().trim()
        t = t.removePrefix("标题：").removePrefix("标题:").removePrefix("标题").trim()
        t = t.trim('"', '“', '”', '「', '」', '『', '』', '《', '》', '\'', '*', '#', ' ')
        t = t.trimEnd('。', '，', ',', '.', '！', '!', '？', '?', '；', ';', '…', ' ')
        t = t.replace(Regex("[ \t\n]+"), " ").trim()
        if (t.isEmpty() || t == "新对话") return null
        return t.take(MAX_TITLE).ifBlank { null }
    }

    /**
     * 这个标题是不是**自动生成**的（2.2.17）。
     *
     * 起标题的请求要等首轮回答结束才发，而那时 `updateActive(autoTitle = text)`
     * 早就把标题写成了首条提问的截断 —— 只判「还是不是新建时的占位标题」永远不成立。
     *
     * 所以用「等于 `titleFrom(首条提问)`」来认定「没被人改过」。
     * 用户恰好手改成同一串字符时认不出来，但那种情况下两者本来就长得一样，
     * 换成模型给的概括也不会丢信息。
     */
    fun isAutoTitle(title: String, firstUserText: String?): Boolean =
        title == "新对话" || (firstUserText != null && title == titleFrom(firstUserText))

    /**
     * 裁剪历史：从**第一条 user 消息**开始截，保证不会把一轮拆成「有回答没提问」。
     * 超过 [MAX_MESSAGES] 条时丢最早的整轮。
     */
    fun trim(messages: List<AiMessage>): List<AiMessage> {
        if (messages.size <= MAX_MESSAGES) return messages
        val cut = messages.drop(messages.size - MAX_MESSAGES)
        val firstUser = cut.indexOfFirst { it.role == "user" }
        return if (firstUser <= 0) cut else cut.drop(firstUser)
    }

    /**
     * 裁剪后 [AiSession.summaryUpTo] 的新值。
     *
     * 丢掉的条数是 `原长 - 新长`，摘要标记整体左移；不低于 0。
     * 裁剪发生在 `AiViewModel.updateActive`，那里会调用它。
     */
    fun summaryUpToAfterTrim(before: Int, removed: Int): Int = (before - removed).coerceAtLeast(0)

    /** 会话列表排序：最近更新的在前。 */
    fun sorted(sessions: List<AiSession>): List<AiSession> = sessions.sortedByDescending { it.updatedAt }

    /* ─────────────────────────── 编解码 ─────────────────────────── */

    internal fun encode(snapshot: Snapshot): String = JSONObject()
        .put("activeId", snapshot.activeId ?: JSONObject.NULL)
        .put("sessions", JSONArray().also { arr ->
            snapshot.sessions.forEach { s ->
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("title", s.title)
                        .put("createdAt", s.createdAt)
                        .put("updatedAt", s.updatedAt)
                        .put("summary", s.summary)
                        .put("summaryUpTo", s.summaryUpTo)
                        .also { o -> if (s.personaId.isNotBlank()) o.put("personaId", s.personaId) }
                        .also { o -> if (s.study) o.put("study", true) }
                        .put(
                            "messages",
                            JSONArray().also { msgs ->
                                s.messages.forEach { m ->
                                    val o = JSONObject()
                                        .put("role", m.role)
                                        .put("content", m.content)
                                        .put("at", m.at)
                                    // 只在是问候时写这个字段 —— 绝大多数消息不打标记，存档能小一点
                                    if (m.greet) o.put("greet", true)
                                    if (m.images.isNotEmpty()) {
                                        o.put(
                                            "images",
                                            JSONArray().also { imgs ->
                                                m.images.forEach { img ->
                                                    imgs.put(
                                                        JSONObject()
                                                            .put("path", img.path)
                                                            .put("mime", img.mime)
                                                            .put("name", img.name),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                    msgs.put(o)
                                }
                            },
                        ),
                )
            }
        })
        .toString()

    internal fun decode(raw: String?): Snapshot {
        if (raw.isNullOrBlank()) return Snapshot()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return Snapshot()
        val sessions = runCatching {
            val arr = root.optJSONArray("sessions") ?: return@runCatching emptyList<AiSession>()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.aiText("id") ?: return@mapNotNull null
                AiSession(
                    id = id,
                    title = o.aiText("title") ?: "新对话",
                    messages = runCatching {
                        val msgs = o.optJSONArray("messages") ?: return@runCatching emptyList<AiMessage>()
                        (0 until msgs.length()).mapNotNull { j ->
                            val m = msgs.optJSONObject(j) ?: return@mapNotNull null
                            val role = m.aiText("role")?.takeIf { it in setOf("user", "assistant", "system") }
                                ?: return@mapNotNull null
                            val content = m.aiString("content").orEmpty()
                            if (content.isEmpty()) return@mapNotNull null
                            AiMessage(
                                role = role,
                                content = content,
                                at = m.optLong("at"),
                                greet = m.optBoolean("greet", false),
                                images = m.optJSONArray("images")?.let { arr ->
                                    (0 until arr.length()).mapNotNull { k ->
                                        val im = arr.optJSONObject(k) ?: return@mapNotNull null
                                        val path = im.optString("path")
                                        if (path.isBlank()) return@mapNotNull null
                                        AiAttachment(
                                            path = path,
                                            mime = im.optString("mime", "image/jpeg"),
                                            name = im.optString("name"),
                                        )
                                    }
                                }.orEmpty(),
                            )
                        }
                    }.getOrDefault(emptyList()),
                    createdAt = o.optLong("createdAt"),
                    updatedAt = o.optLong("updatedAt"),
                    summary = o.aiString("summary").orEmpty(),
                    summaryUpTo = o.optInt("summaryUpTo", 0)
                        .coerceIn(0, runCatching { msgsLength(o) }.getOrDefault(0)),
                    // 老存档没有这个字段：读出来是空串，行为不变（首次发送时才钉）
                    personaId = o.aiString("personaId").orEmpty(),
                    study = o.optBoolean("study", false),
                )
            }.take(MAX_SESSIONS)
        }.getOrDefault(emptyList())
        val activeId = root.aiText("activeId")
        return Snapshot(sessions, activeId)
    }

    private fun msgsLength(o: JSONObject): Int = o.optJSONArray("messages")?.length() ?: 0

    /** 2.1.8 的裸数组 `[{role, content}]` → 一个会话；没内容返回 null。 */
    internal fun migrateLegacy(raw: String?, now: Long = System.currentTimeMillis()): AiSession? {
        if (raw.isNullOrBlank()) return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val messages = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val role = o.aiText("role")?.takeIf { it in setOf("user", "assistant", "system") } ?: return@mapNotNull null
            val content = o.aiString("content").orEmpty()
            if (content.isEmpty()) return@mapNotNull null
            AiMessage(role, content, now)
        }
        if (messages.isEmpty()) return null
        val firstUser = messages.firstOrNull { it.role == "user" }?.content
        return AiSession(
            id = newId(),
            title = firstUser?.let(::titleFrom) ?: "之前的对话",
            messages = messages,
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
