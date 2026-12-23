package cn.edu.sicnu.scnujw.core.diag

import android.content.Context
import cn.edu.sicnu.scnujw.BuildConfig
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 交互日志（2.2.4）：记录「用户走了哪些节点、做了什么操作」，以 **Markdown 文档** 形式存放。
 *
 * ## 与 [Diag] 的分工
 * 两者刻意分开，文件、开关、线程池都不共用：
 *  - [Diag] 管「页面长什么样」：HTTP 正文、WebView outerHTML、崩溃/登录事件，JSONL；
 *  - 本对象管「用户点了什么」：导航目的地与有限的几个关键操作，Markdown。
 *
 * 为什么不用同一份：JSONL 是给解析用的流水，Markdown 是给人直接读的文档（用户的要求是
 * 「内置文档的形式存储」）。混在一份里，导出时既要按行解析又要排版，两边都做不好。
 * 另外崩溃路径的 `awaitWrite` 要求同步落盘，不能让一串交互记录排在它前面。
 *
 * ## 记录什么 / 不记什么
 * 只记**节点与动作的标识**：路由（去掉 query）、动作名（`home.card.swipe`）、目标 id
 * （`local:aa01`、`251606`）。**绝不记**输入框内容、AI 对话正文、课程名以外的自由文本。
 * 写盘与导出各过一次 [Diag.sanitize]，并遵守 [Diag.isBlocked] 的整域禁抓。
 *
 * 路由的 query 必须剥掉：`webauth?url=…&sid=…`、`devbrowse?url=…`、`libic/cas?url=…`
 * 这几条路由的 query 里带着完整地址甚至会话参数 —— 这是最容易漏的一处泄露。
 *
 * ## 边界
 * - 默认**关**，用户在诊断页主动开启（与抓包同一个信任模型：宁可用户自己开，不要默认采集）；
 * - 只落本机 `files/diag/interaction.md`，不联网、不上传；导出才写文件；
 * - 单文件上限 [MAX_FILE_BYTES]，超出轮转成 `interaction.1.md`；随时可清空，卸载即删。
 */
object InteractionLog {

    /** 一条记录的类型。四种够了 —— 再加就会出现「这条到底算哪类」的争论。 */
    enum class Kind(val wire: String) {
        /** 导航：进入某个目的地。 */
        NAV("nav"),

        /** 界面操作：按钮、手势、切换。 */
        ACTION("action"),

        /** 写入：落盘的数据变更。 */
        WRITE("write"),

        /** 会话头 / 版本 / 开关本身。 */
        NOTE("note"),
    }

    data class Entry(
        val at: Long,
        val kind: Kind,
        val node: String,
        val op: String,
        val target: String? = null,
        val result: String? = null,
    )

    data class Stats(val entries: Int, val bytes: Long, val enabled: Boolean, val lastAt: Long)

    private const val PREFS = "scnu_diag"
    private const val KEY_ENABLED = "interaction"
    private const val DIR = "diag"
    private const val FILE = "interaction.md"
    private const val ROTATED = "interaction.1.md"
    private const val MAX_FILE_BYTES = 512L * 1024
    private const val MAX_FIELD_CHARS = 120

    /** 默认关：与抓包同一口径，见 PRIVACY.md §2。 */
    private const val DEFAULT_ENABLED = false

    private const val HEADER = """# 玩转川狮交互日志

> 仅用于排障。只记节点与操作标识，不记输入内容、不记 AI 对话正文。
> 学号 / 姓名 / 票据 / 证件号 / 手机号 / 邮箱在写入与导出时各脱敏一次。

"""

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "interaction-io").apply { isDaemon = true }
    }
    @Volatile private var appCtx: Context? = null
    @Volatile private var lastAt = 0L
    /** 当前文件里的日期分节，用来决定要不要新起一节。只在 io 线程读写。 */
    private var currentDay: String? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun isEnabled(ctx: Context? = null): Boolean {
        val c = ctx?.applicationContext ?: appCtx ?: return false
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, DEFAULT_ENABLED)
    }

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) init(ctx)
    }

    fun stats(ctx: Context): Stats {
        val f = file(ctx)
        val rotated = File(f.parentFile, ROTATED)
        return Stats(
            entries = lineCount(f) + lineCount(rotated),
            bytes = (if (f.isFile) f.length() else 0L) + (if (rotated.isFile) rotated.length() else 0L),
            enabled = isEnabled(ctx),
            lastAt = lastAt,
        )
    }

    private fun lineCount(f: File): Int =
        if (!f.isFile) 0 else runCatching { f.useLines { it.count { line -> line.startsWith("- ") } } }
            .getOrDefault(0)

    /** 进入某个页面。node 是路由（query 会剥掉）。 */
    fun enter(route: String?, op: String = "navigate") {
        record(Kind.NAV, nodeOf(route), op)
    }

    /** 一次界面操作；[target] 只放稳定 id，不放自由文本。 */
    fun action(node: String, op: String = "", target: String? = null, result: String? = null) {
        record(Kind.ACTION, node, op, target, result)
    }

    /** 一次落盘写入。 */
    fun write(node: String, op: String, target: String? = null, result: String? = null) {
        record(Kind.WRITE, node, op, target, result)
    }

    fun note(text: String) {
        record(Kind.NOTE, "session", text)
    }

    /**
     * 落一条。关闭时直接返回；任何异常都吞掉 —— 诊断功能不能影响业务。
     */
    fun record(
        kind: Kind,
        node: String,
        op: String = "",
        target: String? = null,
        result: String? = null,
    ) {
        runCatching {
            val ctx = appCtx ?: return
            if (!isEnabled(ctx)) return
            if (node.isBlank()) return
            // 万一 node/target 里带了禁抓域（异常回显、外部 URL），整条丢弃
            if (Diag.isBlocked(node) || Diag.isBlocked(target.orEmpty())) return
            val entry = Entry(
                at = System.currentTimeMillis(),
                kind = kind,
                node = node,
                op = op,
                target = target,
                result = result,
            )
            lastAt = entry.at
            io.execute { runCatching { append(ctx, entry) } }
        }
    }

    private fun append(ctx: Context, entry: Entry) {
        val safe = Entry(
            at = entry.at,
            kind = entry.kind,
            node = Diag.sanitize(ctx, clip(entry.node)),
            op = Diag.sanitize(ctx, clip(entry.op)),
            target = entry.target?.let { Diag.sanitize(ctx, clip(it)) },
            result = entry.result?.let { Diag.sanitize(ctx, clip(it)) },
        )
        val f = file(ctx)
        if (f.isFile && f.length() > MAX_FILE_BYTES) {
            val old = File(f.parentFile, ROTATED)
            old.delete()
            f.renameTo(old)
            currentDay = null
        }
        if (!f.isFile) {
            f.parentFile?.mkdirs()
            f.writeText(HEADER + headerOf(ctx) + "\n", Charsets.UTF_8)
            currentDay = null
        }
        val day = dayOf(safe.at)
        val sb = StringBuilder()
        if (day != currentDay) {
            sb.append("\n## ").append(day).append('\n')
            currentDay = day
        }
        sb.append(renderEntry(safe, withDay = false)).append('\n')
        f.appendText(sb.toString(), Charsets.UTF_8)
    }

    fun clear(ctx: Context) {
        runCatching {
            file(ctx).delete()
            File(file(ctx).parentFile, ROTATED).delete()
            currentDay = null
            lastAt = 0L
        }
    }

    /** 导出为 Markdown：头部写清版本与脱敏规则，后面逐条。 */
    fun export(ctx: Context, out: OutputStream) {
        out.write(documentOf(ctx).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    /** 拼接完整文档（导出用；也便于测试）。 */
    fun documentOf(ctx: Context): String {
        val sb = StringBuilder(HEADER).append(headerOf(ctx)).append('\n')
        listOf(File(file(ctx).parentFile, ROTATED), file(ctx)).forEach { f ->
            if (!f.isFile) return@forEach
            f.forEachLine { line ->
                when {
                    // 轮转文件自带完整头部：只挑内容行，避免两份标题重复
                    line.startsWith("# ") || HEADER.contains(line) -> Unit
                    line.startsWith("> ") || line.isBlank() -> Unit
                    line.startsWith("## ") -> sb.append('\n').append(line).append('\n')
                    line.startsWith("- ") -> sb.append(sanitizeLine(ctx, line)).append('\n')
                }
            }
        }
        return sb.toString()
    }

    private fun sanitizeLine(ctx: Context, line: String): String =
        // 二次脱敏（纵深防御）：记录时已脱敏，导出再跑一次，
        // 防止将来新增的调用点漏了、或旧文件是旧版本写的。
        Diag.sanitize(ctx, line)

    private fun headerOf(ctx: Context): String = buildString {
        append("版本：").append(BuildConfig.VERSION_NAME)
        append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("设备：").append(android.os.Build.MANUFACTURER).append(' ')
        append(android.os.Build.MODEL).append(" / Android ")
        append(android.os.Build.VERSION.RELEASE).append('\n')
        append("生成：").append(dayOf(System.currentTimeMillis())).append('\n')
    }

    private fun file(ctx: Context): File {
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        return File(dir, FILE)
    }

    private fun clip(raw: String): String =
        if (raw.length <= MAX_FIELD_CHARS) raw else raw.take(MAX_FIELD_CHARS)

    // ─────────────────────────── 纯函数（可单测） ───────────────────────────

    /**
     * 路由 → 节点名：剥掉 query。
     *
     * 这不是洁癖：`webauth?url=…&sid=…` 这类路由把完整地址与会话参数放在 query 里，
     * 原样落盘等于把 sid 写进日志。只留 scheme+path 部分，够定位页面又不带参数。
     */
    internal fun nodeOf(route: String?): String =
        route?.substringBefore('?')?.substringBefore('&')?.trim().orEmpty()

    internal fun dayOf(at: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(at))

    /**
     * 一条记录 → Markdown 列表行。格式固定，导出后肉眼可读、也能 grep。
     *
     * 例：`- 09:12:11 action  home.card.swipe  target=TOMORROW`
     */
    internal fun renderEntry(e: Entry, withDay: Boolean = true): String = buildString {
        append("- ")
        append(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(e.at)))
        append(' ')
        append(e.kind.wire)
        if (withDay) {
            append(' ')
            append(dayOf(e.at))
        }
        append("  ").append(e.node)
        if (e.op.isNotBlank()) append("  op=").append(e.op)
        e.target?.takeIf { it.isNotBlank() }?.let { append("  target=").append(it) }
        e.result?.takeIf { it.isNotBlank() }?.let { append("  result=").append(it) }
    }

    /** 供测试与界面显示：条数与体积的单位换算。 */
    internal fun sizeLabel(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    }

    /** 等待排队写入落盘（导出/清空前调用，避免刚记的几条丢在队列里）。 */
    internal fun drain(timeoutMs: Long = 1_000) {
        runCatching { io.submit {}.get(timeoutMs, TimeUnit.MILLISECONDS) }
    }
}
