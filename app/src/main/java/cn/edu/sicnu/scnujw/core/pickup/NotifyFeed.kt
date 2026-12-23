package cn.edu.sicnu.scnujw.core.pickup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「消息集成」的观测缓冲（2.2.19）。
 *
 * ## 它存在的原因
 *
 * 取件码这条链路是通的（`PickupNotifyListener` → 白名单 → 正则 → AI 兜底 → `LocalCodes`），
 * 但**成功解析一条码不写任何日志**。于是「怎么没生效」只能靠 adb 抓 SharedPreferences 猜，
 * 而断点有六个：没收到通知 / 包名不在白名单 / App 内开关关了 / 正则没命中 /
 * AI 也没命中 / 入库失败。这六种在界面上长得一模一样。
 *
 * 这个类把每一次「通知到达时发生了什么」记成一条，管理员打开「消息集成」就能直接看。
 *
 * ## 隐私边界（用户 2.2.19 明确确认的口径）
 *
 * 原来 `LocalCodes` 与本项目的 PRIVACY 都写着「通知原文一个字不落盘」。这一版改成：
 *
 * > **默认不落盘**；管理员调试模式打开「消息集成」后，本机保留最近 [MAX] 条
 * > **已脱敏**的原通知，不上传、不进日志、关掉开关即清空。
 *
 * 三层闸门缺一不可：
 *  1. [setEnabled] 的开关（默认**关**）；
 *  2. [AdminGate.visible] —— 普通用户这条路径根本不存在，不是「藏起来」；
 *  3. [PickupCodeAi.redact] 脱敏（手机号 / 运单号 / 300 字截断）。
 *
 * 存储是 `SharedPreferences` 里的一个 JSON 数组，超 [MAX] 条丢最旧 ——
 * 不引数据库、不做索引：它是个排查窗口，不是业务数据。
 */
enum class Verdict(val label: String) {
    /** 监听器连上了 / 断开了。 */
    ListenerUp("监听已连接"),
    ListenerDown("监听已断开"),

    /** 包名不在白名单（正文不记，只记包名）。 */
    NotWhitelisted("不在白名单"),

    /** App 内的「从通知读取取件码」关着（正文不记）。 */
    Disabled("开关已关闭"),

    /** 常驻 / 无正文的通知，按设计忽略。 */
    Ignored("已忽略"),

    /** 正则命中。 */
    RegexHit("正则命中"),

    /** 正则没命中、AI 兜底命中。 */
    AiHit("AI 命中"),

    /** 两条都没命中。 */
    AiMiss("未解析出取件码"),

    /** 解析出码并写入本机。 */
    Stored("已入库"),
}

/** 一条观测记录。正文已脱敏。 */
data class FeedEntry(
    val at: Long,
    val pkg: String,
    val platform: String?,
    val title: String,
    val body: String,
    val verdict: Verdict,
    val code: String = "",
    val note: String = "",
    /**
     * 写入顺序，单调递增（2.2.20）。
     *
     * 界面拿它做 LazyColumn 的 key。之前用的是
     * `at + verdict + pkg` —— 同一毫秒、同包名、同判定的两条会撞 key，
     * LazyColumn 会抛 `IllegalArgumentException: Key ... was already used` 而整页崩掉。
     *
     * 放在末尾是为了不打乱已有的位置参数调用点（监听器里有六处）。
     */
    val seq: Long = 0L,
) {
    /** 这条是「有码」的（供「只读取件码」过滤）。 */
    val hasCode: Boolean
        get() = verdict == Verdict.RegexHit || verdict == Verdict.AiHit || verdict == Verdict.Stored
}

object NotifyFeed {

    /**
     * 最多留这么多条。
     *
     * 100 是「够排查一次到件、又不至于让人翻半天」的量。按一天三五条通知算，
     * 打开开关之后能回看两三周。
     */
    const val MAX = 100

    private const val PREFS = "scnu_pickup_feed"
    private const val KEY = "entries"
    private const val KEY_ON = "enabled"

    /**
     * 记录版本号（2.2.21）。每写入一条就 +1，界面据此把面板刷新成最新。
     *
     * 用 `StateFlow` 而不是回调列表：监听器与页面**在同一个进程**（Manifest 里没有
     * `android:process`），所以这是一个进程内信号，不涉及跨进程那一套。
     * 值本身没有意义，只当「变了」用。
     */
    val version = MutableStateFlow(0L)

    /** 「消息集成」的开关本身。默认关 —— 关着的时候 [record] 一个字节都不写。 */
    fun isEnabled(ctx: Context): Boolean =
        prefs(ctx)?.getBoolean(KEY_ON, false) ?: false

    /**
     * 开关。**关掉时顺手清空**：用户关开关的意图是「别再留了」，
     * 留着旧记录等下次打开再看，与那句话不符。
     */
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx)?.edit()?.putBoolean(KEY_ON, on)?.apply()
        if (!on) clear(ctx)
    }

    /**
     * 记一条。
     *
     * **两个闸门都在这里判**：开关关着、或不是管理员 → 直接 return。
     * 调用方（`PickupNotifyListener`）因此不需要知道权限的事 ——
     * 它只管「发生了什么」。这样即使以后加了新的通知来源，也不会漏判权限。
     */
    fun record(ctx: Context, entry: FeedEntry) {
        if (!isEnabled(ctx)) return
        if (!adminVisible(ctx)) return
        // 读-改-写必须互斥（2.2.20）：同一瞬间来两条通知时，
        // 两个线程各自 `load` 一份、各自写回去 —— 先写的那条被覆盖掉。
        synchronized(LOCK) {
            runCatching {
                write(ctx, withNewEntry(load(ctx), entry))
                version.value = version.value + 1
            }
        }
    }

    /**
     * 把一条新记录合进缓冲：贴序号、去敏、超 [MAX] 丢最旧。
     *
     * 抽成 internal 是为了能在 JVM 单测里钉住（这个项目没有 Robolectric，
     * `record` 要 Context）。顺序与去敏是这个缓存仅有的两个规则。
     */
    internal fun withNewEntry(current: List<FeedEntry>, entry: FeedEntry): List<FeedEntry> {
        val stamped = entry.copy(seq = nextSeq(current)).sanitized()
        return (listOf(stamped) + current).take(MAX)
    }

    private val LOCK = Any()

    /**
     * 下一个序号。取“当前最大 + 1”而不是另存一个计数器 ——
     * 计数器跟不上清空、也跟不上旧版本留下的记录，而序号只需要**在当前缓存里**
     * 唯一、且比旧的大。
     */
    private fun nextSeq(current: List<FeedEntry>): Long =
        (current.maxOfOrNull { it.seq } ?: 0L) + 1L

    /**
     * 管理员判定按进程缓一次（2.2.20）。
     *
     * `AdminGate.visible` 在 debug 构建下会去读设备号，而那条路径可能触发 Keystore 生成密钥。
     * 每来一条通知都算一次是没必要的。
     */
    @Volatile
    private var adminCache: Boolean? = null

    private fun adminVisible(ctx: Context): Boolean {
        adminCache?.let { return it }
        val v = runCatching { cn.edu.sicnu.scnujw.ui.common.AdminGate.visible(ctx) }.getOrDefault(false)
        adminCache = v
        return v
    }

    fun load(ctx: Context): List<FeedEntry> = runCatching {
        val raw = prefs(ctx)?.getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val verdict = runCatching {
                Verdict.valueOf(o.optString("verdict"))
            }.getOrDefault(Verdict.Ignored)
            FeedEntry(
                seq = o.optLong("seq"),
                at = o.optLong("at"),
                pkg = o.optString("pkg"),
                platform = o.optString("platform").takeIf { it.isNotBlank() },
                title = o.optString("title"),
                body = o.optString("body"),
                verdict = verdict,
                code = o.optString("code"),
                note = o.optString("note"),
            )
        }
    }.getOrDefault(emptyList())

    fun clear(ctx: Context) {
        prefs(ctx)?.edit()?.remove(KEY)?.apply()
        version.value = version.value + 1
    }

    private fun write(ctx: Context, entries: List<FeedEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("seq", e.seq)
                    .put("at", e.at)
                    .put("pkg", e.pkg)
                    .put("platform", e.platform.orEmpty())
                    .put("title", e.title)
                    .put("body", e.body)
                    .put("verdict", e.verdict.name)
                    .put("code", e.code)
                    .put("note", e.note),
            )
        }
        prefs(ctx)?.edit()?.putString(KEY, arr.toString())?.apply()
    }

    private fun prefs(ctx: Context) = runCatching {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    /**
     * 再脱敏一次（纵深防御）。
     *
     * 调用方本该已经过 `PickupCodeAi.redact`，但记录这条路径是**新增的**，
     * 而「以后有人在这里加一处 record、忘了脱敏」是必然会发生的事。
     * 在唯一的写入口再做一次比在每个调用点提醒便宜。
     */
    private fun FeedEntry.sanitized(): FeedEntry = copy(
        title = PickupCodeAi.redact(title),
        body = PickupCodeAi.redact(body),
    )
}

/**
 * 「只读取件码」过滤器的存储（2.2.19）。
 *
 * 放在这里而不是页面里，是为了让它跨页面进出保持：管理员排查时会在
 * 「取件码」与「消息集成」之间来回切。
 */
object FeedFilter {
    private const val PREFS = "scnu_pickup_feed"
    private const val KEY = "only_codes"

    fun isOn(ctx: Context): Boolean =
        runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY, false)
        }.getOrDefault(false)

    fun set(ctx: Context, on: Boolean) {
        runCatching {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY, on).apply()
        }
    }
}
