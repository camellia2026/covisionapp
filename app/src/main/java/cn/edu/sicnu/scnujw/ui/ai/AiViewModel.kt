package cn.edu.sicnu.scnujw.ui.ai

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.ai.AiAction
import cn.edu.sicnu.scnujw.core.ai.AiAttachment
import cn.edu.sicnu.scnujw.core.ai.AiAttachments
import cn.edu.sicnu.scnujw.core.ai.AiActionGate
import cn.edu.sicnu.scnujw.core.ai.AiClient
import cn.edu.sicnu.scnujw.core.ai.AiCompact
import cn.edu.sicnu.scnujw.core.ai.AiConfig
import cn.edu.sicnu.scnujw.core.ai.AiConfigStore
import cn.edu.sicnu.scnujw.core.ai.AiUsageStore
import cn.edu.sicnu.scnujw.core.ai.AiContext
import cn.edu.sicnu.scnujw.core.ai.AiMemory
import cn.edu.sicnu.scnujw.core.ai.AiMemoryRefiner
import cn.edu.sicnu.scnujw.core.ai.AiGreeting
import cn.edu.sicnu.scnujw.core.ai.AiMemoryStore
import cn.edu.sicnu.scnujw.core.ai.AiMessage
import cn.edu.sicnu.scnujw.core.ai.AiOwner
import cn.edu.sicnu.scnujw.core.ai.skill.AiSources
import cn.edu.sicnu.scnujw.core.ai.PersonaStore
import cn.edu.sicnu.scnujw.core.ai.Personality
import cn.edu.sicnu.scnujw.core.cloud.CloudClient
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.ai.AiPrompt
import cn.edu.sicnu.scnujw.core.ai.AiSession
import cn.edu.sicnu.scnujw.core.ai.AiSessionStore
import cn.edu.sicnu.scnujw.core.ai.AiTokens
import cn.edu.sicnu.scnujw.core.ai.AiToolCall
import cn.edu.sicnu.scnujw.core.ai.AiToolDef
import cn.edu.sicnu.scnujw.core.ai.AiToolLoop
import cn.edu.sicnu.scnujw.core.ai.PendingWrite
import cn.edu.sicnu.scnujw.core.ai.RoundOutcome
import cn.edu.sicnu.scnujw.core.ai.STUDY_ASK
import cn.edu.sicnu.scnujw.core.ai.StudyAnswer
import cn.edu.sicnu.scnujw.core.ai.StudyQuestion
import cn.edu.sicnu.scnujw.core.ai.study.StudyPrompt
import cn.edu.sicnu.scnujw.core.ai.StreamHandle
import cn.edu.sicnu.scnujw.core.ai.ToolDispatcher
import cn.edu.sicnu.scnujw.core.ai.TurnRunner
import cn.edu.sicnu.scnujw.core.ai.TurnResult
import cn.edu.sicnu.scnujw.core.ai.skill.AiRouter
import cn.edu.sicnu.scnujw.core.ai.skill.AiSkill
import cn.edu.sicnu.scnujw.core.ai.skill.SkillId
import cn.edu.sicnu.scnujw.core.ai.skill.SkillPacks
import cn.edu.sicnu.scnujw.core.ai.skill.activityOf
import cn.edu.sicnu.scnujw.core.ai.skill.defsForSkill
import cn.edu.sicnu.scnujw.core.ai.skill.executorFor
import cn.edu.sicnu.scnujw.core.ai.skill.writeToolNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 助手的状态（2.1.9 重做，2.2.3 接入路由与工具调用）。
 *
 * 2.2.3 新增的四件事：
 *  - **路由**：每条消息先过关键词，定不了再发一个 16 token 的分类请求，挑一个技能；
 *  - **工具**：技能把自己的工具交给模型，读工具直接执行，写工具停下来等逐项确认；
 *  - **不设轮次上限**：只防「同名同参数连续重复」；
 *  - **自动压缩**：估算到 420K 时后台把早先对话压成摘要，记录本身仍然全留。
 *
 * 落盘：会话在 [AiSessionStore]，记忆在 [AiMemoryStore]，配置仍在 [AiConfigStore]。
 * 三者都是本机存储，不经过任何自建服务。
 */
class AiViewModel : ViewModel() {

    /** 当前接口配置；null = 还没配置。 */
    var config by mutableStateOf<AiConfig?>(null)
        private set

    /** 全部会话（最近更新的在前）。 */
    var sessions by mutableStateOf<List<AiSession>>(emptyList())
        private set

    /** 当前会话 id。 */
    var activeId by mutableStateOf<String?>(null)
        private set

    /** 当前会话的消息（跟随 [activeId]）。 */
    var messages by mutableStateOf<List<AiMessage>>(emptyList())
        private set

    var memories by mutableStateOf<List<AiMemory>>(emptyList())
        private set

    var input by mutableStateOf("")

    /**
     * 已选但还没发出去的附件（2.2.19）。
     *
     * 跟着「下一步动作」而不是会话：发出去就清空，切会话也清空 ——
     * 一条草稿带三张图跑到另一段对话里去，是很典型的惊吓。
     */
    var pendingAttachments by mutableStateOf<List<AiAttachment>>(emptyList())
        private set

    fun addAttachment(att: AiAttachment) {
        if (pendingAttachments.any { it.path == att.path }) return
        if (pendingAttachments.size >= MAX_ATTACHMENTS) return
        pendingAttachments = pendingAttachments + att
    }

    fun removeAttachment(path: String) {
        pendingAttachments = pendingAttachments.filterNot { it.path == path }
    }

    fun clearAttachments() {
        pendingAttachments = emptyList()
    }

    var sending by mutableStateOf(false)
        private set

    /**
     * 本轮生成是什么时候开始的（`System.currentTimeMillis()`），0 = 没有在生成（2.2.19）。
     *
     * 之前「本轮已用 N 秒」是 `ChatColumn` 里的 `remember`，切走页面就销毁、
     * 回来归零 —— 于是「N 秒 · 正在回答」那一行消失，只剩一句干巴巴的「正在回答…」，
     * 用户以为回答断了。时间放在 VM 上，进出页面都接着走。
     */
    var turnStartedAt by mutableStateOf(0L)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    /** 工具的实时动作说明（「正在读取课表…」），生成中且没有正文时顶替「正在回答…」。 */
    var toolActivity by mutableStateOf<String?>(null)
        private set

    /**
     * 这个会话开着学习模式（2.2.19）。跟着会话走，见 [AiSession.study]。
     *
     * 只有管理员能开（人群面在输入卡的胶囊上把关）；这里不判权限 ——
     * ViewModel 看不到「这个包是不是管理员版」的完整判据，判在 UI 层更准。
     */
    var studyMode by mutableStateOf(false)
        private set

    /** 正在等学生回答的那道学习模式题（2.2.19）。null = 没在等。 */
    var pendingQuestion by mutableStateOf<StudyQuestion?>(null)
        private set

    /**
     * 刚答完的那道题与学生的回答（2.2.20）。
     *
     * `pendingQuestion` 一提交就清空了，卡片直接从组合树上消失 —— 而设计是「提交即收成一行
     * 回执，可以展开参考答案」。2.2.19 在 `AiScreen` 里把 `answered` 写死成 null，
     * 于是题目卡的回执分支（连同 `committed` 的展示）成了死代码。
     *
     * 与 `pendingQuestion` 互斥：有它在就说明该画回执的样子（2.2.21 起是聊天页那一行入口
     * 与 `ai_answer` 作答页里的参考答案）。
     */
    var answeredStudy by mutableStateOf<Pair<StudyQuestion, StudyAnswer>?>(null)
        private set

    /**
     * 按 callId 找这道题的当前状态（2.2.21，整页作答用）。
     *
     * 返回 `null` = 这道题已经结束了（切了会话、删了会话、或又出了新题）。
     * 返回 `question to null` = 还在等回答；`question to answer` = 已作答。
     *
     * 用 callId 而不是直接读 `pendingQuestion`：作答页是独立路由，用户可能从
     * 通知/返回栈回到一个已经过期的页面，那时不该把「下一道题」画上去。
     */
    fun questionState(callId: String): Pair<StudyQuestion, StudyAnswer?>? {
        pendingQuestion?.let { if (it.callId == callId) return it to null }
        answeredStudy?.let { if (it.first.callId == callId) return it.first to it.second }
        return null
    }

    /** 一次性提示（降级、压缩完成等），展示后可清。 */
    var notice by mutableStateOf<String?>(null)
        private set

    /** 等学生逐项确认的写操作；null = 没有。 */
    var pendingWrites by mutableStateOf<List<PendingWrite>?>(null)
        private set

    /** 当前这一轮已经跑了几次工具（气泡脚注用，不落盘）。 */
    var toolRounds by mutableStateOf(0)
        private set

    /** 当前会话的领域技能（只用于提示词；路由在发送时决定）。 */
    var activeSkill by mutableStateOf(SkillId.GENERAL)
        private set

    /**
     * 全局生效的人设（2.2.14）。null = 还没拿到 —— 未登录、或服务端没分配下来。
     *
     * 会话里钉住的那个优先，见 [personaFor]。
     */
    var persona by mutableStateOf<Personality?>(null)
        private set

    /** 当前数据属于哪个账号（`AiOwner.DEVICE` 或云账号 id）。记忆与人设缓存都按它分桶。 */
    var owner by mutableStateOf(AiOwner.DEVICE)
        private set

    /** 今天的官方额度是否已经用完（2.2.14）。界面据此画枯花卡。 */
    var quotaExhausted by mutableStateOf(false)
        private set

    /**
     * 正在生成那条「开场白」（2.2.17）。
     *
     * 与 [sending] 分开：它不是回答，不占输入区、不禁用发送键 —— 学生在开场白出来的
     * 那两秒里完全可以自己先打一句发出去，两件事互不冲突。界面只在空对话处画一行提示。
     */
    var greeting by mutableStateOf(false)
        private set

    private var handle: StreamHandle? = null

    private var ctxRef: Context? = null

    /**
     * 已经按哪个 owner 加载过。
     *
     * 2.2.13 之前是 `private var loaded = false` 的一次性布尔 —— 于是从账号页登录回来，
     * `load()` 直接被守卫挡掉，界面上还是「未登录」的引导页，用户会以为没登上。
     * 现在按 owner 记：登录 / 登出 / 换账号都会让 owner 变，自然重新加载。
     */
    private var loadedOwner: String? = null

    /** 内存里的工具循环；一轮结束时丢弃。 */
    private var loop: AiToolLoop? = null

    /** 「这个模型不支持 tools」按配置 id 记，换配置重置。 */
    private var toolsUnsupportedFor: String? = null

    /**
     * 本进程里已经尝试过「让模型起标题」的会话 id（2.2.17）。
     *
     * 防的是**重复花钱**：`refineTitle` 挂在每一轮成功回答的末尾，而一段对话可能
     * 有好几轮。起过一次就不再试 —— 包括失败的（一个起不出标题的模型，
     * 第二次也一样起不出）。
     */
    private val titleTried = mutableSetOf<String>()

    val activeSession: AiSession? get() = sessions.firstOrNull { it.id == activeId }

    /**
     * 顶栏标题（2.2.15）。
     *
     * 跟着**当前会话**走，而不是恒定写「AI 助手」：会话标题是用户能改的，
     * 顶栏显示它，这一页才回答得了「我在哪个对话里」。没有会话时退回页面名。
     */
    val title: String
        get() = activeSession?.title?.takeIf { it.isNotBlank() } ?: "AI 助手"

    val configured: Boolean get() = config?.usable == true

    /** 当前会话被压缩过（抽屉里给它打标）。 */
    val activeCompacted: Boolean get() = (activeSession?.summary?.isNotEmpty() == true)

    fun load(ctx: Context) {
        ctxRef = ctx.applicationContext
        val current = AiOwner.of(ctx)
        if (loadedOwner == current) return
        loadedOwner = current
        owner = current
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    // 登录之后官方服务才是可用的：登录成功顺手把生效配置设成官方
                    // （只在一份可用的自配都没有时才动，见 ensureDefault）
                    if (current != AiOwner.DEVICE) AiConfigStore.ensureDefault(ctx)
                    val cfg = AiConfigStore.activeFor(ctx)
                    val store = AiSessionStore.load(ctx)
                    val mem = AiMemoryStore.migrateIfNeeded(ctx, current)
                    // 附件清理（2.2.20）：`ai_attach/` 是按内容寻址的，2.2.19 只写不删。
                    // 引用集取自会话记录（消息不会被裁掉，见 `sweep` 的说明），跟着本次读盘一起做。
                    AiAttachments.sweep(
                        ctx,
                        store.sessions.asSequence()
                            .flatMap { it.messages.asSequence() }
                            .flatMap { it.images.asSequence() }
                            .map { it.path }
                            .toSet(),
                    )
                    Triple(cfg, store, mem)
                }.getOrNull()
            }
            val (cfg, store, mem) = snapshot ?: return@launch
            config = cfg
            memories = mem
            applySnapshot(store)
            refreshPersona(ctx, current)
        }
    }

    /**
     * 账号变了（登录 / 登出 / 换人）—— 重读配置、人设、记忆。
     *
     * `LaunchedEffect(Unit)` 只在首次进入跑一次，从账号页登录回来不会重跑。
     * 界面按会话 token 做 key 调用这个函数，登录后无需切页面就能反映状态。
     */
    fun onSessionChanged(ctx: Context) {
        loadedOwner = null
        load(ctx)
    }

    /**
     * 同步全校公共课表快照（2.2.15）。
     *
     * 数据由管理员每月上传一次，普通用户看不到那个入口，但 AI 需要它来回答
     * 「这学期开了哪些课」。登录后拉一份存本机，之后 AI 工具只读本机 ——
     * 每次问答都去拉几 MB 的课表既慢又没意义。
     *
     * 每天最多同步一次（`lastSync` 时间戳存 prefs）。服务端那份一个月才变一次，
     * 每次进 AI 页都请求是纯浪费；同时失败不重试、不影响其它功能。
     */
    fun syncSchoolTimetable(ctx: Context) {
        val current = AiOwner.of(ctx)
        if (current == AiOwner.DEVICE) return
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val prefs = ctx.applicationContext
                        .getSharedPreferences("scnu_prefs", android.content.Context.MODE_PRIVATE)
                    val key = "ai_school_tt_synced_at/$current"
                    val last = prefs.getLong(key, 0L)
                    val now = System.currentTimeMillis()
                    if (now - last < 24L * 60 * 60 * 1000) return@runCatching true

                    val session = CloudSessionStore.load(ctx).session ?: return@runCatching false
                    val root = CloudClient().schoolTimetable(session.baseUrl, session.token)
                    val node = root.optJSONObject("timetable") ?: run {
                        // 管理员还没上传：把时间戳也写掉，别每进一次页面就再问一次
                        prefs.edit().putLong(key, now).apply()
                        return@runCatching true
                    }
                    val payloadObj = node.opt("payload")
                    val payloadText = payloadObj?.toString().orEmpty()
                    if (payloadText.isBlank() || payloadText == "null") return@runCatching false
                    AiSources.SchoolTimetable.save(
                        ctx,
                        current,
                        AiSources.SchoolTimetable.Snapshot(
                            semester = node.optString("semester"),
                            title = node.optString("title"),
                            updatedAt = node.optString("updatedAt"),
                            payload = payloadText,
                        ),
                    )
                    prefs.edit().putLong(key, now).apply()
                    true
                }.getOrDefault(false)
            }
            // 失败就下次再说；这里刻意不抛、不提示
            if (!done) return@launch
        }
    }

    /** 从配置页返回后刷新（配置在别的页面改过）。 */
    fun refreshConfig(ctx: Context) {
        viewModelScope.launch {
            val cfg = withContext(Dispatchers.IO) { runCatching { AiConfigStore.activeFor(ctx) }.getOrNull() }
            config = cfg
        }
    }

    /** 换过人设之后调用：清掉全局人设的缓存并重拉。会话里钉住的不受影响。 */
    fun refreshPersona(ctx: Context) {
        val current = AiOwner.of(ctx)
        viewModelScope.launch { refreshPersona(ctx, current) }
    }

    /**
     * 取人设：先读本机缓存，未登录或缓存缺失才去服务端。
     *
     * 网络失败一律沿用旧缓存 —— 断网时助手突然没性格，比性格旧一点更难受。
     */
    private suspend fun refreshPersona(ctx: Context, current: String) {
        val cached = withContext(Dispatchers.IO) { PersonaStore.load(ctx, current) }
        if (cached != null) persona = cached
        if (current == AiOwner.DEVICE) {
            // 未登录：不上服务端，也不清掉已经缓存的（登录态可能只是暂时失效）
            return
        }
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull() ?: return
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                val root = CloudClient().persona(session.baseUrl, session.token)
                Personality(
                    id = root.optString("id"),
                    name = root.optString("name"),
                    englishName = root.optString("englishName"),
                    brief = root.optString("brief"),
                ).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
            }.getOrNull()
        }
        if (fresh != null) {
            persona = fresh
            withContext(Dispatchers.IO) { PersonaStore.save(ctx, current, fresh) }
        }
    }

    /**
     * 某个会话该用哪个人设。
     *
     * 会话钉住了就用它（从「见过的」缓存里取 —— 用户换过人设之后，
     * 老会话仍然要用原来那张卡的 brief）；没钉住用全局生效值。
     *
     * **不按「当前选的是哪个」重算**：否则换了人设之后，所有历史会话的
     * 下一条回复都会换性格，上下文里的「我是谁」会和前文自相矛盾。
     */
    private fun personaFor(session: AiSession?): Personality? {
        val pinned = session?.personaId.orEmpty()
        if (pinned.isBlank()) return persona
        if (pinned == persona?.id) return persona
        val ctx = ctxRef ?: return persona
        return PersonaStore.loadKnown(ctx, owner, pinned) ?: persona
    }

    private fun applySnapshot(store: AiSessionStore.Snapshot) {
        var list = AiSessionStore.sorted(store.sessions)
        val active = store.active
        if (active == null) {
            // 一个会话都没有：建一个空的，保证界面总有东西可画
            val fresh = AiSessionStore.newSession(System.currentTimeMillis())
            list = listOf(fresh)
            activeId = fresh.id
            messages = emptyList()
            persist(list, fresh.id)
            maybeGreet()
            return
        }
        activeId = active.id
        // 2.2.19：**正在生成时不能用磁盘上的消息盖掉内存里的**。
        //
        // 磁盘里没有那条空气泡（空 content 的消息在解码时就被丢了，见 AiSession），
        // 而 `appendDelta` 要靠它接增量。以前这里无条件 `messages = active.messages`，
        // 于是「切页 → 登录态变化触发 reload → 空气泡没了 → 后续增量被静默丢弃」，
        // 表现就是回答消失、直到这一轮结束才凭空冒出一段。
        if (sending) {
            sessions = list
            return
        }
        messages = active.messages
        sessions = list
        studyMode = active.study
        // 打开的这一段还是空的（上次点了「新对话」没聊就走）：同样主动开口一次，
        // 否则用户回到 AI 页看到的是一片空白，和 2.2.14 那个「它在等我」是同一个毛病。
        if (active.messages.isEmpty()) maybeGreet()
    }

    fun clearNotice() {
        notice = null
    }

    /* ─────────────────────────── 会话 ─────────────────────────── */

    fun newSession() {
        abortForSessionSwitch()
        val fresh = AiSessionStore.newSession(System.currentTimeMillis())
        val next = listOf(fresh) + sessions
        sessions = AiSessionStore.sorted(next.take(AiSessionStore.MAX_SESSIONS))
        activeId = fresh.id
        messages = emptyList()
        input = ""
        lastError = null
        notice = null
        pendingWrites = null
        toolRounds = 0
        activeSkill = SkillId.GENERAL
        loop = null
        // 新会话默认不开学习模式（2.2.20）；`abortForSessionSwitch` 已经清过题卡。
        studyMode = false
        quotaExhausted = false
        persist(sessions, fresh.id)
        maybeGreet()
    }

    /**
     * 开新对话时，让助手**自己先开口**（2.2.14；2.2.17 改成每次新对话都开口）。
     *
     * ## 2.2.17 改了什么
     *
     * 2.2.14 是「每天只问候一次」，于是当天第二次、第三次点「新对话」都是一片空白，
     * 得由学生先说话。用户看到的就是「打开新通话，助手不说话，在等人」。
     * 现在改成：**只要这段会话还是空的，就主动开口**。
     *  - 每次 [newSession] 都会开一次口（只要额度还在）；
     *  - 当天第一次仍然可以走模型（花几十 token），之后的几次直接用本地兜底文案 ——
     *    避免学生一天点五次「新对话」就烧五次请求。
     *
     * ## 不留白：用兜底文案先把位置填上
     *
     * 模型那条要等一次网络往返（连接超时 15 秒、读超时 120 秒）。若只在结果回来时插入，
     * 那几秒里对话框仍是空的 —— 又回到「它在等我」。所以模型请求一发起就**先放一条兜底文案**，
     * 模型写出来了再原地替换掉它。请求失败时那条兜底就在原地留着，学生不会看到空白。
     *
     * ## 为什么不会和「今天已经问候过」打架
     *
     * 「今天问候过」这个标记现在只决定走不走模型，不再决定开不开口。
     * 见 [AiGreeting.greetedToday]。
     *
     * ## 配置不可用时一个字都不说（2.2.18 修）
     *
     * 开头那条 `config?.usable != true` 是**必须**的，不是优化。
     * 2.2.17 只在「走模型」那一步判了 `usable`，本机兜底照发 —— 于是未登录的用户
     * 一进 AI 页就看到一句问候，`messages` 非空，`AiScreen` 那条
     * `else if (vm.messages.isEmpty()) EmptyState(...)` 永远走不到，
     * 「登录 Dreamcamellia 账号」的引导页从此再也没出现过。
     *
     * 开场白是「有助手可用」的产物。摆一句问候，等于同时吃掉未登录引导与
     * 「未配置」说明卡这两条唯一能说清状态的路径。
     */
    private fun maybeGreet() {
        val ctx = ctxRef ?: return
        if (greeting) return
        // 没有可用配置（未登录 / 配置被清空）：不开口，让引导页占住这一屏。
        if (config?.usable != true) return
        // 额度用完：连兜底也不放。那时候输入区本身就是禁用的，
        // 再摆一句「想聊点什么」只会让人以为能聊、却发不出去。
        if (quotaExhausted) return
        val sessionId = activeId ?: return
        if (messages.isNotEmpty()) return

        // 当天第一次才值得花一次模型请求；之后几次直接用兜底。
        val useModel = !AiGreeting.greetedToday(ctx, owner)
        val name = persona?.name.orEmpty()

        greeting = true
        viewModelScope.launch {
            try {
                // 1) 先把位置填上：模板是同步的、纯本机数据，几十毫秒就能画出来。
                val fallback = withContext(Dispatchers.IO) {
                    runCatching { AiGreeting.template(ctx, name = name) }.getOrNull()
                }
                if (fallback != null && activeId == sessionId && messages.isEmpty()) {
                    appendGreeting(fallback)
                }
                if (!useModel) return@launch

                // 2) 再让模型写一句更好的，写出来就原地替换掉兜底那一条。
                val written = buildGreeting(ctx) ?: return@launch
                if (activeId != sessionId) return@launch
                replaceGreeting(written)
                // 「今天已经问候过」在**模型那一次成功之后**才记：
                // 先记的话，一次失败就让今天剩下的新对话都只剩模板。
                AiGreeting.markGreeted(ctx, owner)
            } finally {
                greeting = false
            }
        }
    }

    /** 往当前会话追加一条开场白（`greet = true`：落盘、但不会再发给模型）。 */
    private fun appendGreeting(text: String) {
        val message = AiMessage(
            role = "assistant",
            content = text,
            at = System.currentTimeMillis(),
            greet = true,
        )
        messages = messages + message
        updateActive(messages, autoTitle = null)
    }

    /**
     * 用模型写的那句替换掉兜底那条。
     *
     * 只替换「最后一条且是问候」的情况：若这期间学生已经自己发了消息（完全可能，
     * 他在那两秒里打了字），开场白就不该再被改写 —— 那会让上一条消息在对话中途变内容。
     */
    private fun replaceGreeting(text: String) {
        val last = messages.lastOrNull() ?: return
        if (!last.greet) return
        if (last.content == text) return
        messages = messages.dropLast(1) + last.copy(content = text)
        updateActive(messages, autoTitle = null)
    }

    /** 优先模型，失败回退模板。返回 null 表示连模板都给不出（不该发生）。 */
    private suspend fun buildGreeting(ctx: Context): String? {
        val cfg = config
        val active = persona
        // 真实数据与兜底文案同源：课上几节、这周第几周、待办还剩几件。
        // 不给具体课程名 —— 那会让「不要背课表」这条要求很难做到。
        val context = withContext(Dispatchers.IO) {
            runCatching { AiGreeting.contextLine(ctx) }.getOrDefault("")
        }
        if (cfg != null && cfg.usable) {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    when (val r = AiClient.chat(
                        config = cfg,
                        history = emptyList(),
                        userText = AiGreeting.prompt(context),
                        systemPrompt = AiPrompt.build(emptyList(), "", active),
                        maxTokens = 160,
                    )) {
                        is AiClient.Result.Ok -> {
                            recordUsage(ctx, r.usage)
                            r.content.trim().lines().firstOrNull()?.trim()
                                ?.takeIf { it.length in 4..120 }
                        }
                        is AiClient.Result.Fail -> null
                    }
                }.getOrNull()
            }
            if (written != null) return written
        }
        return withContext(Dispatchers.IO) {
            runCatching { AiGreeting.template(ctx, name = active?.name.orEmpty()) }.getOrNull()
        }
    }

    fun selectSession(id: String) {
        if (id == activeId) return
        val target = sessions.firstOrNull { it.id == id } ?: return
        abortForSessionSwitch()
        activeId = id
        messages = target.messages
        lastError = null
        notice = null
        pendingWrites = null
        toolRounds = 0
        activeSkill = SkillId.GENERAL
        loop = null
        // 学习模式**跟着会话走**（2.2.20 修）：2.2.19 只有首次加载的 `applySnapshot` 读它，
        // 切换时不读 —— 从开着学习模式的对话切到没开的那段，胶囊仍亮着、提示词仍追加、
        // `study_ask` 仍挂着，而落盘的 `study` 是 false。反向也一样。
        studyMode = target.study
        persist(sessions, id)
        // 切到的这段是空的：主动开口，理由同 [applySnapshot]
        if (target.messages.isEmpty()) maybeGreet()
    }

    fun renameSession(id: String, title: String) {
        val text = title.trim().take(AiSessionStore.MAX_TITLE)
        if (text.isEmpty()) return
        val next = sessions.map { if (it.id == id) it.copy(title = text) else it }
        sessions = next
        persist(next, activeId)
    }

    fun deleteSession(id: String) {
        abortForSessionSwitch()
        val next = sessions.filterNot { it.id == id }
        if (next.isEmpty()) {
            newSession()
            return
        }
        sessions = next
        var switchedToEmpty = false
        if (activeId == id) {
            activeId = next.first().id
            messages = next.first().messages
            switchedToEmpty = next.first().messages.isEmpty()
        }
        persist(sessions, activeId)
        // 删掉的正是当前会话、顶上来的又恰好是空的：同样主动开口（理由同 [selectSession]）
        if (switchedToEmpty) maybeGreet()
    }

    /* ─────────────────────────── 记忆 ─────────────────────────── */

    fun remember(text: String) {
        val ctx = ctxRef ?: return
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { AiMemoryStore.add(ctx, owner, text) }
            memories = next
        }
    }

    fun forget(id: String) {
        val ctx = ctxRef ?: return
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { AiMemoryStore.remove(ctx, owner, id) }
            memories = next
        }
    }

    /* ─────────────────────────── 发送 / 停止 ─────────────────────────── */

    fun send() {
        val ctx = ctxRef ?: return
        val text = input.trim()
        if (text.isEmpty() || sending) return
        input = ""

        // 附件（2.2.19）：图片随消息走（落盘只存路径），文本拼进正文。
        //
        // 文本附件拼进正文而不是单独一个字段，是因为模型对「用户消息里的文字」
        // 比对任何自定义结构都更敏感 —— 而且这样压缩、导出、搜索都不用为它加分支。
        val attachments = pendingAttachments
        val textParts = attachments.filter { !it.isImage && it.text.isNotBlank() }
        val imageParts = attachments.filter { it.isImage }
        val composed = if (textParts.isEmpty()) {
            text
        } else {
            val sb = StringBuilder(text)
            textParts.forEach { a ->
                sb.append("\n\n【附件：").append(a.name.ifBlank { "文本" }).append("】\n")
                sb.append(a.text)
            }
            sb.toString()
        }
        pendingAttachments = emptyList()
        val userMessage = AiMessage(
            role = "user",
            content = composed,
            at = System.currentTimeMillis(),
            images = imageParts,
        )
        val nextMessages = messages + userMessage
        messages = nextMessages
        updateActive(nextMessages, autoTitle = text)
        lastError = null
        notice = null
        pendingWrites = null
        answeredStudy = null
        toolRounds = 0

        loop = null
        val cfg = config
        if (cfg == null || !cfg.usable) {
            // 未配置：给一条「去配置」的提示，但保留用户刚输入的内容，不丢。
            messages = nextMessages + AiMessage(
                "assistant",
                "AI 助手需要先登录 Dreamcamellia 账号。登录后默认就能用，不需要自己配置。",
                System.currentTimeMillis(),
            )
            updateActive(messages, autoTitle = null)
            return
        }

        sending = true
        turnStartedAt = System.currentTimeMillis()
        val memoryTexts = memories.map { it.text }
        val academicContext = runCatching { AiContext.read(ctx) }.getOrDefault("")

        // 历史必须在插空气泡之前算：空气泡是给流式增量用的占位，
        // 把它带给模型等于用一条「assistant 说空话」收尾，模型会以为轮到它继续沉默。
        val sessionSnapshot = sessions.firstOrNull { it.id == activeId }
        // 2.2.14：首次发送把当前人设钉进会话。之后换人设不影响这段对话。
        val pinned = pinPersona(sessionSnapshot)
        val history = wireHistory(sessionSnapshot)
        messages = messages + AiMessage("assistant", "", System.currentTimeMillis())
        viewModelScope.launch {
            val skill = routeSkill(ctx, cfg, text, sessionSnapshot)
            activeSkill = skill.id
            val tools = toolsFor(skill, Env.skills(ctx))
            val systemPrompt = buildSystemPrompt(memoryTexts, academicContext, skill, pinned)

            val engine = buildLoop(ctx, tools)
            loop = engine
            engine.reset(history)

            val outcome = engine.start(systemPrompt, tools) { delta -> appendDelta(delta) }
            toolRounds = engine.toolRounds
            toolActivity = null
            finishTurn(ctx, outcome)
        }
    }

    /** 用户在审批卡上点了「写入所选」。 */
    fun approve(selectedIds: Set<String>) {
        val ctx = ctxRef ?: return
        val pending = pendingWrites ?: return
        val cfg = config ?: return
        if (sending) return
        pendingWrites = null
        sending = true
        turnStartedAt = System.currentTimeMillis()
        messages = messages + AiMessage("assistant", "", System.currentTimeMillis())
        val engine = loop ?: return
        viewModelScope.launch {
            val allSkills = Env.skills(ctx)
            val skill = allSkills.first { it.id == activeSkill }
            val tools = toolsFor(skill, allSkills)
            val systemPrompt = buildSystemPrompt(
                memories.map { it.text },
                runCatching { AiContext.read(ctx) }.getOrDefault(""),
                skill,
                personaFor(activeSession),
            )
            val outcome = engine.resume(systemPrompt, tools, selectedIds) { delta -> appendDelta(delta) }
            toolRounds = engine.toolRounds
            toolActivity = null
            finishTurn(ctx, outcome)
            // 写操作落盘后让课表/待办/小部件重读
            if (pending.isNotEmpty()) {
                cn.edu.sicnu.scnujw.ui.widget.WidgetRefresh.updateAllAsync(ctx)
            }
        }
    }

    /** 用户在审批卡上点了「全部取消」。 */
    fun cancelPending() {
        val pending = pendingWrites ?: return
        val ctx = ctxRef ?: return
        val cfg = config ?: return
        pendingWrites = null
        val engine = loop
        if (engine == null) {
            applyRejected(pending)
            return
        }
        // 取消也要走一次循环：每个 call 都必须有 tool 回复，否则模型下一轮会等一个永远不会来的结果
        sending = true
        turnStartedAt = System.currentTimeMillis()
        val skill = activeSkill
        viewModelScope.launch {
            val allSkills = Env.skills(ctx)
            val current = allSkills.first { it.id == skill }
            val tools = toolsFor(current, allSkills)
            val systemPrompt = buildSystemPrompt(
                memories.map { it.text },
                runCatching { AiContext.read(ctx) }.getOrDefault(""),
                current,
                personaFor(activeSession),
            )
            val outcome = engine.resume(systemPrompt, tools, emptySet()) { delta -> appendDelta(delta) }
            toolRounds = engine.toolRounds
            finishTurn(ctx, outcome)
        }
    }

    private fun applyRejected(pending: List<PendingWrite>) {
        val notes = pending.joinToString("；") { it.action.label }
        messages = messages + AiMessage(
            "assistant",
            "已取消这次修改：$notes。本地数据没有任何变化。",
            System.currentTimeMillis(),
        )
        updateActive(messages, autoTitle = null)
        toolRounds = 0
    }

    /**
     * 开 / 关学习模式（2.2.19）。跟着会话走，立刻落盘。
     *
     * 权限不在这里判 —— 判在输入卡的胶囊上（`AdminGate.visible`）。
     * ViewModel 拿不到「这个包是不是管理员版」的完整判据。
     */
    fun toggleStudy(on: Boolean) {
        if (studyMode == on) return
        studyMode = on
        val updated = sessions.map { if (it.id == activeId) it.copy(study = on) else it }
        sessions = updated
        persist(updated, activeId)
    }

    /**
     * 学生提交了学习模式的那道题（2.2.19）。
     *
     * 流程与 [send] 的「继续一轮」一致：清掉题目 → 置 `sending` → 让 loop 带着
     * 学生的回答重新跑。判分由模型做（它在出题时提交了 committed 答案），
     * 客户端只负责把学生的原话原封不动送回去。
     */
    fun answerStudy(answer: StudyAnswer) {
        val ctx = ctxRef ?: return
        val q = pendingQuestion ?: return
        val engine = loop ?: return
        val cfg = config ?: return
        if (sending) return

        pendingQuestion = null
        // 题卡收成回执（含参考答案），直到下一轮开始（2.2.20）。
        answeredStudy = q to answer
        // 学生的回答也进聊天记录（否则切走再回来，这一段就成了「AI 自问自答」）
        val label = if (answer.optionIndex >= 0 && answer.optionIndex < q.options.size) {
            "选项 ${answer.optionIndex + 1}：${answer.text}"
        } else {
            answer.text
        }
        messages = messages + AiMessage("user", label, System.currentTimeMillis())
        val thinking = answer.thinking.trim()
        messages = messages + AiMessage("assistant", "", System.currentTimeMillis())
        updateActive(messages, autoTitle = null)
        sending = true
        turnStartedAt = System.currentTimeMillis()

        viewModelScope.launch {
            val allSkills = Env.skills(ctx)
            val skill = allSkills.firstOrNull { it.id == activeSkill } ?: allSkills.first()
            val tools = toolsFor(skill, allSkills)
            val systemPrompt = buildSystemPrompt(
                memories.map { it.text },
                runCatching { AiContext.read(ctx) }.getOrDefault(""),
                skill,
                personaFor(activeSession),
            )
            val payload = if (thinking.isEmpty()) answer else answer.copy(thinking = thinking)
            val outcome = engine.resumeWithAnswer(systemPrompt, tools, payload) { delta -> appendDelta(delta) }
            toolRounds = engine.toolRounds
            toolActivity = null
            finishTurn(ctx, outcome)
        }
    }

    fun cancel() {
        handle?.cancel()
        sending = false
        turnStartedAt = 0L
        toolActivity = null
        updateActive(messages, autoTitle = null)
    }

    /**
     * 切走当前会话之前**必须先停掉在跑的生成**（2.2.17 修）。
     *
     * 2.2.15 去掉了「离开页面就取消生成」（那时是对的：切去看课表不该把答案掐断）。
     * 但对话框里的「新对话 / 切会话 / 删会话」是另一回事 —— 它们会换掉 `messages`，
     * 而 `appendDelta` / `finalizeAssistant` 都写 `messages`：
     *  - 流式增量会落到**另一段对话**的最后一条气泡上，把已保存的历史改花；
     *  - 收尾时 `finalizeAssistant` 会把整段回答追加到新会话里，
     *    原对话只剩提问。
     *
     * 所以这三处入口先调它：停流、清掉空气泡，然后才换会话。
     */
    private fun abortForSessionSwitch() {
        // 附件是「这段时间要发的东西」，不跟着会话走。
        clearAttachments()
        // 题卡属于**这一段对话**（2.2.20 修）。不清的话 A 会话出的题会画在 B 会话上，
        // 点提交还会把答案记进 B 的 messages。整条 `wire` 本来就会随 `loop = null` 丢掉
        // （它只在内存里，下一轮 `send()` 从持久化消息重建），所以不需要回填 tool 结果。
        //
        // 必须放在下面那个早退**之前**：停在题卡上等回答时既没有 `sending` 也没有 `handle`，
        // 早退会把这几个字段原样留下。
        val hadQuestion = pendingQuestion != null
        pendingQuestion = null
        answeredStudy = null
        if (!sending && handle == null) {
            if (hadQuestion) updateActive(messages, autoTitle = null)
            return
        }
        handle?.cancel()
        handle = null
        loop = null
        sending = false
        turnStartedAt = 0L
        toolActivity = null
        pendingWrites = null
        toolRounds = 0
        // 把没收到正文的空气泡收掉，免得留在旧会话里变成一条空白助手消息
        dropEmptyBubble()
        updateActive(messages, autoTitle = null)
    }

    /* ─────────────────────────── 内部：一轮的收尾 ─────────────────────────── */

    private fun finishTurn(ctx: Context, outcome: RoundOutcome) {
        sending = false
        turnStartedAt = 0L
        when (outcome) {
            is RoundOutcome.Done -> {
                // 模型讲完判分/讲解之后，聊天页那条「已作答 · 看参考答案」的入口就该收了
                // （2.2.21）。之前它要等到下一次 `send()` 才消失，等于一条无关的常驻行。
                answeredStudy = null
                finalizeAssistant(outcome.text)
                updateActive(messages, autoTitle = null)
                val tail = messages.lastOrNull()
                if (tail?.role == "assistant" && tail.content.isNotBlank()) refineMemories(ctx)
                if (tail?.role == "assistant" && tail.content.isNotBlank()) refineTitle(ctx)
                maybeCompact(ctx)
            }

            is RoundOutcome.NeedsApproval -> {
                finalizeAssistant("")
                pendingWrites = outcome.pending
                updateActive(messages, autoTitle = null)
            }

            is RoundOutcome.NeedsAnswer -> {
                // 学习模式出题（2.2.19）：收口这一轮的正文，把题目交给界面。
                // `sending` 已经置 false（模型这一轮确实说完了），但会话仍在等回答 ——
                // 输入卡照常可用（学生可能想追问），提交由题目卡片负责。
                //
                // `dropEmptyBubble` 不能漏（2.2.20 修）：模型只发 tool_call 不出正文是常见情况，
                // 少了这一句列表末尾会留一条空 assistant 消息，还会跟着落盘。
                finalizeAssistant("")
                dropEmptyBubble()
                pendingQuestion = outcome.question
                answeredStudy = null
                updateActive(messages, autoTitle = null)
            }

            is RoundOutcome.Failed -> {
                lastError = outcome.message
                if (outcome.quotaExceeded) quotaExhausted = true
                dropEmptyBubble()
                updateActive(messages, autoTitle = null)
            }

            is RoundOutcome.Aborted -> {
                notice = outcome.message
                finalizeAssistant("")
                updateActive(messages, autoTitle = null)
            }

            RoundOutcome.Cancelled -> {
                updateActive(messages, autoTitle = null)
            }
        }
        // loop 只在「这一轮真的没有后续」时才丢（2.2.20 修）。
        //
        // 2.2.19 只判了 `pendingWrites`，而 `NeedsAnswer` 不设它 —— 于是题一出来 loop 就被
        // 置空，学生点「提交回答」时 `answerStudy` 的 `loop ?: return` 静默返回，
        // 题卡永远不消失。审批（NeedsApproval）与提问（NeedsAnswer）都是「这一轮在等你」，
        // 判断口径必须一致。
        loop?.let { if (pendingWrites == null && pendingQuestion == null) loop = null }
    }

    /** 用循环里的最终文本收口最后那条助手消息（工具往返期间可能有中间气泡）。 */
    private fun finalizeAssistant(text: String) {
        val tail = messages.lastOrNull()
        if (tail?.role != "assistant") {
            if (text.isNotBlank()) {
                messages = messages + AiMessage("assistant", text, System.currentTimeMillis())
            }
            return
        }
        // 流式增量已经把正文写进气泡了，以它为准；只有气泡还空着（纯工具轮次）才用 final 文本补
        val content = tail.content.ifBlank { text }
        if (content.isNotBlank() && content != tail.content) {
            messages = messages.dropLast(1) + tail.copy(content = content)
        }
    }

    private fun dropEmptyBubble() {
        val tail = messages.lastOrNull()
        if (tail?.role == "assistant" && tail.content.isBlank()) {
            messages = messages.dropLast(1)
        }
    }

    /**
     * 把流式增量接到最后那条助手消息上（2.2.19 加兜底）。
     *
     * 原来只在 tail 是 assistant 时才接 —— 一旦那次 reload 把空气泡抹掉了
     * （见 [applySnapshot] 的说明），后面所有的增量都会**静默消失**，
     * 用户看到的是「AI 想了很久然后一条空回答」。现在补建一条：
     * 宁可多出一条气泡，也不能把已经生成的内容扔掉。
     */
    private fun appendDelta(delta: String) {
        viewModelScope.launch {
            val tail = messages.lastOrNull()
            messages = if (tail?.role == "assistant") {
                messages.dropLast(1) + tail.copy(content = tail.content + delta)
            } else {
                messages + AiMessage("assistant", delta, System.currentTimeMillis())
            }
        }
    }

    /* ─────────────────────────── 内部：路由与组装 ─────────────────────────── */

    private suspend fun routeSkill(
        ctx: Context,
        cfg: AiConfig,
        text: String,
        session: AiSession?,
    ): AiSkill {
        val skills = Env.skills(ctx)
        val current = if (session != null) activeSkill else null
        val classify: (suspend (String, List<AiSkill>) -> SkillId?)? =
            if (cfg.usable && toolsUnsupportedFor != cfg.id) {
                { message, all ->
                    classifyWithModel(ctx, cfg, message, all)
                }
            } else {
                null
            }
        return AiRouter.routeMessage(text, skills, current, enabled = true, classify = classify)
    }

    private suspend fun classifyWithModel(
        ctx: Context,
        cfg: AiConfig,
        text: String,
        skills: List<AiSkill>,
    ): SkillId? = withContext(Dispatchers.IO) {
        runCatching {
            val result = AiClient.chat(
                config = cfg,
                history = emptyList(),
                userText = text.take(400),
                systemPrompt = AiRouter.buildRouterPrompt(skills),
                temperature = 0.0,
                maxTokens = 16,
            )
            when (result) {
                is AiClient.Result.Ok -> {
                    // 路由是一次真实调用，哪怕只花 16 token 也要记（否则用量页的数字偏小）
                    recordUsage(ctx, result.usage)
                    AiRouter.parseSkillId(result.content)
                }
                is AiClient.Result.Fail -> null
            }
        }.getOrNull()
    }

    private fun buildSystemPrompt(
        memories: List<String>,
        academicContext: String,
        skill: AiSkill,
        persona: Personality? = this.persona,
    ): String {
        val base = AiPrompt.build(memories, academicContext, persona)
        val withSkill = if (skill.id == SkillId.GENERAL || skill.system.isBlank()) {
            base
        } else {
            base + "\n\n" + skill.system
        }
        // 学习模式（2.2.19）：**追加在最后**，优先级最高 —— 它与「学业助手」的默认口径
        // 有一处直接冲突（助手倾向一次说清，学习模式要求一次只讲一步），
        // 放在后面才压得住前面那些「把话说完整」的指令。
        return if (studyMode) withSkill + "\n\n" + StudyPrompt.SYSTEM else withSkill
    }

    /**
     * 把当前生效的人设钉进这个会话（只在还没钉过时写）。
     *
     * 钉住的时点是**首次发送**，不是新建会话 —— 新建完就放着不用的会话
     * 不该占一份人设标记；而那些在升级前就存在的老会话，也该在第一次真的
     * 说话时拿到人设，而不是永远没有。
     *
     * @return 这个会话该用的人设。
     */
    private fun pinPersona(session: AiSession?): Personality? {
        if (session == null) return persona
        if (session.personaId.isNotBlank()) return personaFor(session)
        val active = persona ?: return null
        val updated = session.copy(personaId = active.id)
        sessions = sessions.map { if (it.id == updated.id) updated else it }
        persist(sessions, activeId)
        return active
    }

    /**
     * 这一轮给模型的工具清单（2.2.19 抽出，为了学习模式）。
     *
     * 学习模式开着时额外加 `study_ask` —— 它不属于任何一个技能包：
     * 教学节奏与「查什么数据」正交，配课表技能也能教学，配综合技能也能教学。
     * 而且它是**第三个出口**（出题后停下等回答），不该混进 `writeToolNames`。
     */
    private fun toolsFor(skill: AiSkill, allSkills: List<AiSkill>): List<AiToolDef> {
        val base = defsForSkill(skill, allSkills)
        if (!studyMode) return base
        return base.filterNot { it.name == STUDY_ASK } + StudyPrompt.TOOL_DEF
    }


    private fun buildLoop(ctx: Context, tools: List<AiToolDef>): AiToolLoop {
        val runner = TurnRunner { request, onDelta ->
            runStreaming(ctx, request, onDelta)
        }
        // 建一次注册表，后面三处都用它 —— 写工具集合、动作说明、读工具派发
        // 都从同一份数据来，不会再出现「三份名单各改各的」。
        val skills = Env.skills(ctx)
        val dispatcher = ToolDispatcher { name, arguments ->
            val skillTools = skills
            skillTools.asSequence()
                .mapNotNull { skill -> skill.executorFor(name) }
                .firstOrNull()
                ?.let { exec ->
                    val args = cn.edu.sicnu.scnujw.core.ai.parseArgs(arguments)
                        ?: return@let cn.edu.sicnu.scnujw.core.ai.ToolResult.fail(
                            """{"ok":false,"error":"参数不是合法 JSON"}""",
                        )
                    runCatching { exec(args) }
                        .getOrElse { e ->
                            cn.edu.sicnu.scnujw.core.ai.ToolResult.fail(
                                """{"ok":false,"error":"${e.javaClass.simpleName}: ${e.message?.replace("\"", "'")}"}""",
                            )
                        }
                }
        }
        return AiToolLoop(
            runner = runner,
            dispatcher = dispatcher,
            actionOf = { call -> AiActionGate.actionOf(call, ctx) },
            applyAction = { action -> AiActionGate.apply(ctx, action) },
            // 2.2.15：从注册表现算，不再维护一份手写的名字表。
            // 以前这里有 `WRITE_TOOLS`，`AiActionGate` 有 `CHANNEL_WRITE_TOOLS`，
            // 测试里还有第三份副本 —— 加一个写工具要改三处，漏一处它就会被当成
            // 读工具派发，然后静默返回「工具在本次对话里不可用」。
            writeToolNames = writeToolNames(skills),
            activityOf = { name ->
                skills.firstNotNullOfOrNull { it.activityOf(name) }
            },
            onToolActivity = { label -> toolActivity = label },
            onNotice = { text -> notice = text },
            onOverflow = { history ->
                withContext(Dispatchers.IO) { compactNow(ctx, history) }
            },
        )
    }

    /**
     * 记一次用量（2.2.12）。
     *
     * 放在 IO 线程不划算也不必要：SharedPreferences 的 `apply()` 本身是异步落盘的，
     * 这里写的是内存里的账本，主线程写一份小 JSON 不值得再切一次线程。
     * 记不上（Keystore 之类）也不该影响这一次回答，所以整个包在 runCatching 里。
     */
    private fun recordUsage(ctx: Context, usage: cn.edu.sicnu.scnujw.core.ai.AiUsage?) {
        val source = if (config?.official == true) AiUsageStore.Source.OFFICIAL else AiUsageStore.Source.SELF
        runCatching { AiUsageStore.record(ctx, source, usage) }
    }

    /** 把一次请求交给 `AiClient.streamMessages`，同步等它结束（轮询句柄）。 */
    private suspend fun runStreaming(
        ctx: Context,
        request: cn.edu.sicnu.scnujw.core.ai.TurnRequest,
        onDelta: (String) -> Unit,
    ): TurnResult {
        val cfg = config ?: return TurnResult("", error = "还没有配置 AI 服务")
        // 必须在 IO 线程构造请求体（2.2.20 修）。
        //
        // `streamMessages` 会同步调 `buildMessages` → `buildParts`，后者对
        // **历史里每一张图** 做 `File.readBytes()` + base64。而这里的调用事上跑在
        // `viewModelScope`（Main.immediate）。带过图的对话，之后每一轮都在主线程搬几 MB。
        // 包一层 `withContext` 不影响流式（`streamMessages` 只是构请求、起线程）。
        val h = withContext(Dispatchers.IO) {
            AiClient.streamMessages(
                config = cfg,
                messages = request.history,
                systemPrompt = request.systemPrompt,
                tools = request.tools,
                onDelta = onDelta,
            )
        }
        handle = h
        while (!h.isFinished) {
            kotlinx.coroutines.delay(60)
        }
        handle = null
        // 流式只在最后一帧带 usage；拿不到就只记一次请求数。
        recordUsage(ctx, h.usageValue)
        return TurnResult(
            text = h.contentText,
            toolCalls = h.toolCallsText,
            finishReason = h.finishReasonText,
            error = h.errorMessage,
            rawError = h.rawError,
            cancelled = h.isCancelled,
            quotaExceeded = h.quotaExceededValue,
        )
    }

    /** 本轮发给模型的历史：会话摘要 + 原文尾部。 */
    private fun wireHistory(session: AiSession?): List<AiClient.Message> {
        // 2.2.14：问候消息不发给模型。它是我们合成的开场白，
        // 昨天那句今天再发过去，模型会以为自己在接续一段不存在的话题。
        val list = messages.filterNot { it.greet }.map {
            AiClient.Message(it.role, it.content, images = it.images)
        }
        val summary = session?.summary.orEmpty()
        val upTo = session?.summaryUpTo ?: 0
        return if (summary.isBlank()) list else AiCompact.wireHistory(list, summary, upTo)
    }

    /* ─────────────────────────── 内部：压缩 ─────────────────────────── */

    /**
     * 每轮结束后检查一次估算值；超阈值就后台压。
     *
     * 「后台」是相对 UI 的：不阻塞输入，也不改这一轮已经显示的回答。
     */
    private fun maybeCompact(ctx: Context) {
        val cfg = config ?: return
        val session = sessions.firstOrNull { it.id == activeId } ?: return
        val systemPrompt = buildSystemPrompt(
            memories.map { it.text },
            "",
            Env.generalSkill(ctx),
            personaFor(session),
        )
        val estimate = AiTokens.estimateRequest(
            systemPrompt = systemPrompt,
            history = wireHistory(session),
        )
        if (!AiTokens.overflow(estimate)) return
        viewModelScope.launch {
            val compacted = withContext(Dispatchers.IO) {
                compactNow(ctx, wireHistory(session), session)
            }
            if (compacted != null) notice = "早先的对话已压缩成摘要，聊天记录仍可回看。"
        }
    }

    /**
     * 压缩一次：把 `messages[0, cut)` 交给模型压成摘要，写回会话。
     *
     * @return 压缩后的 wire 历史（溢出重试路径要用）；压不了返回 null。
     */
    private suspend fun compactNow(
        ctx: Context,
        wire: List<AiClient.Message>,
        knownSession: AiSession? = null,
    ): List<AiClient.Message>? {
        val cfg = config ?: return null
        val session = knownSession ?: sessions.firstOrNull { it.id == activeId } ?: return null
        val plain = session.messages.map { AiClient.Message(it.role, it.content) }
        val cut = AiCompact.cutIndex(plain, session.summaryUpTo)
        if (cut <= session.summaryUpTo) return null
        val prompt = AiCompact.buildPrompt(plain, cut)
        val result = runCatching {
            AiClient.chat(
                config = cfg,
                history = emptyList(),
                userText = prompt,
                systemPrompt = AiCompact.SUMMARY_PROMPT,
                temperature = 0.2,
                maxTokens = 800,
            )
        }.getOrNull()
        (result as? AiClient.Result.Ok)?.let { recordUsage(ctx, it.usage) }
        val fresh = (result as? AiClient.Result.Ok)?.content?.trim().orEmpty()
        if (fresh.isEmpty()) return null
        val merged = AiCompact.mergeSummary(session.summary, fresh)
        val updated = session.copy(summary = merged, summaryUpTo = cut)
        sessions = sessions.map { if (it.id == session.id) updated else it }
        persist(sessions, activeId)
        return AiCompact.wireHistory(plain, merged, cut)
    }

    /* ─────────────────────────── 落盘 ─────────────────────────── */

    private fun updateActive(next: List<AiMessage>, autoTitle: String?) {
        val id = activeId ?: return
        val trimmed = AiSessionStore.trim(next)
        val now = System.currentTimeMillis()
        val session = sessions.firstOrNull { it.id == id }
        val title = when {
            autoTitle != null && (session == null || session.title == "新对话") -> AiSessionStore.titleFrom(autoTitle)
            else -> session?.title ?: "新对话"
        }
        val removed = next.size - trimmed.size
        val updated = AiSession(
            id = id,
            title = title,
            messages = trimmed,
            createdAt = session?.createdAt ?: now,
            updatedAt = now,
            summary = session?.summary.orEmpty(),
            summaryUpTo = AiSessionStore.summaryUpToAfterTrim(session?.summaryUpTo ?: 0, removed),
            personaId = session?.personaId.orEmpty(),
            // 2.2.20 修：2.2.19 在这里漏了 `study`，`data class` 的默认值 false 会把
            // 内存与磁盘一起覆盖 —— 开着学习模式发一条消息，它就静默关了，
            // 而胶囊还亮着（`vm.studyMode` 是另一份状态）。退出重进才看得出。
            study = session?.study ?: false,
        )
        val merged = sessions.map { if (it.id == id) updated else it }
        val list = if (merged.any { it.id == id }) merged else listOf(updated) + merged
        val sorted = AiSessionStore.sorted(list)
        sessions = sorted
        if (trimmed !== next) messages = trimmed
        persist(sorted, id)
    }

    private fun persist(list: List<AiSession>, active: String?) {
        val ctx = ctxRef ?: return
        val snapshot = AiSessionStore.Snapshot(list, active)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { AiSessionStore.save(ctx, snapshot) }
        }
    }

    /**
     * 每轮后台提炼记忆。另发一次**非流式**小请求；失败静默。
     */
    private fun refineMemories(ctx: Context) {
        val cfg = config ?: return
        val transcript = messages.takeLast(8)
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) {
                runCatching {
                    when (val r = AiClient.chat(
                        config = cfg,
                        history = emptyList(),
                        userText = AiMemoryRefiner.buildPrompt(transcript),
                        systemPrompt = AiPrompt.MEMORY_EXTRACT,
                    )) {
                        is AiClient.Result.Ok -> {
                            recordUsage(ctx, r.usage)
                            AiMemoryStore.parseModelOutput(r.content)
                        }
                        is AiClient.Result.Fail -> emptyList()
                    }
                }.getOrDefault(emptyList())
            }
            if (extracted.isEmpty()) return@launch
            val next = withContext(Dispatchers.IO) { AiMemoryStore.merge(memories, extracted) }
            AiMemoryStore.save(ctx, owner, next)
            memories = next
        }
    }

    /**
     * 首轮回答结束后，用一次极短请求把「新对话」换成真正的标题（2.2.17）。
     *
     * ## 触发条件故意收得很窄
     *
     *  - 这个会话的标题**还是自动生成的那一串**（见 [AiSessionStore.isAutoTitle]）
     *  - 这是**第一轮**（`user` 消息恰好一条）；
     *  - 本进程还没为这个会话试过（[titleTried]）。
     *
     * 三条一起收窄的结果是：每段对话最多花一次，几十个 token。
     *
     * ## 失败一律静默
     *
     * 起标题是**锦上添花**，不是用户要的结果。网络断了、模型不听话、额度刚好用完 ——
     * 任何一种都直接放弃，保留 `AiSession.titleFrom` 那个截断标题。
     * 绝不能因为起不了标题给用户弹一个错误：那会让人以为刚才的回答出了问题。
     *
     * 走官方服务时这次请求的 token 记进当天额度（`recordUsage`），
     * 与记忆提炼、技能分类同一个口径。
     */
    private fun refineTitle(ctx: Context) {
        val cfg = config ?: return
        val session = activeSession ?: return
        // 注意：这里**不能**只判 `title != "新对话"`。send() 在第一次
        // `updateActive(autoTitle = text)` 时就把标题写成了首条提问的截断，
        // 等 finishTurn 走到这里时它早就不是「新对话」了 —— 那样这一整段
        // 永远不会执行（2.2.17 第一版就是这么写的，标题功能等于没上）。
        val firstUser = messages.firstOrNull { it.role == "user" }?.content
        if (!AiSessionStore.isAutoTitle(session.title, firstUser)) return
        if (messages.count { it.role == "user" } != 1) return
        if (!titleTried.add(session.id)) return

        // 过滤 greet：开新对话时助手会先主动说一句开场白（每天的第一次由模型写）。
        // 那句问候与用户在问什么毫无关系，混进来会让模型把「问候 / 开场」当成话题。
        // 与 wireHistory 同一口径（那边也不把问候发给模型）。
        val qa = messages
            .filter { !it.greet && (it.role == "user" || it.role == "assistant") }
            .joinToString("\n") { (if (it.role == "user") "学生：" else "助手：") + it.content.take(300) }
        if (qa.isBlank()) return

        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    when (val r = AiClient.chat(
                        config = cfg,
                        history = emptyList(),
                        userText = qa,
                        systemPrompt = AiPrompt.TITLE_SUMMARY,
                        // 12 个汉字 ≈ 20 token，留一倍余量。不设限的话个别网关会给
                        // 一个很长的解释性回答，还得靠 cleanTitle 截 —— 那是兜底，不是常态。
                        maxTokens = 40,
                        temperature = 0.3,
                    )) {
                        is AiClient.Result.Ok -> {
                            recordUsage(ctx, r.usage)
                            AiSessionStore.cleanTitle(r.content)
                        }
                        is AiClient.Result.Fail -> null
                    }
                }.getOrNull()
            } ?: return@launch

            // 写回前再看一眼：这几秒里用户可能已经自己改了名。
            val current = sessions.firstOrNull { it.id == session.id } ?: return@launch
            if (!AiSessionStore.isAutoTitle(current.title, firstUser)) return@launch
            renameSession(session.id, name)
        }
    }

    /**
     * 技能注册表的缓存。每次 `Env.skills(ctx)` 都重建一份对象，但工具定义本身是不可变的，
     * 重建的代价只是几十个对象 —— 换来的是不用维护一个与 Context 绑定的单例。
     */
    private object Env {
        fun skills(ctx: Context): List<AiSkill> = SkillPacks.all(SkillPacks.Tools(ctx))
        fun generalSkill(ctx: Context): AiSkill = SkillPacks.byId(skills(ctx), SkillId.GENERAL)
    }

    companion object {
        private const val TAG = "AiViewModel"
        /** 一次最多带几张图。多了既贵又慢，模型也看不过来。 */
        const val MAX_ATTACHMENTS = 4
    }

    override fun onCleared() {
        // 2.2.18：VM 被清掉时把底层 SSE 一起停掉。
        //
        // `StreamHandle` 内部是一个裸 Thread 在读 OkHttp 响应（见 `AiClient.StreamHandle.start`），
        // 它不听 `viewModelScope` 的取消 —— 只取消协程的话，轮询那个 `while (!h.isFinished)`
        // 会先抛 CancellationException，而网络线程继续读到上游自己结束，白占流量。
        // `handle.cancel()` 里调的是 `call.cancel()`，那才是真正的停止。
        handle?.cancel()
        handle = null
        super.onCleared()
    }
}
