package cn.edu.sicnu.scnujw.core.pickup

/**
 * 快递通知正文 → 取件码（2.2.5）。
 *
 * 为什么需要这一层：拼多多 / 抖音商城 / 得物在 App 内**根本读不到码**，京东与淘宝的码也只在
 * 官方页渲染之后才有。而驿站到件的通知几乎所有平台都会发，正文里基本都带码。
 * 这是目前唯一能覆盖「全部六家」的信息来源。
 *
 * 设计口径：
 *  - **纯函数**。输入是通知的标题与正文（已由调用方从 `EXTRA_TITLE` / `EXTRA_TEXT` /
 *    `EXTRA_BIG_TEXT` / `EXTRA_TEXT_LINES` 取出并拼好），输出是解析结果，不碰 Android API，
 *    单测可以直接跑。
 *  - **宁可漏、不可错**。码的形态各家都不一样，纯数字在验证码、订单号、手机号里满地都是。
 *    所以每条规则都要求**上下文锚点**（「取件码」「取货码」「码」+ 驿站/快递字样），
 *    单靠数字串一律不认。
 *  - 解析不出来就返回 null，由 [PickupCodeAi] 兜底（用户开了「AI 解析取件码」才走）。
 */
object PickupCodeNotify {

    /** 一条通知的解析结果。 */
    data class Parsed(
        /** 平台 routeValue：`jd` / `cainiao` / `sf` / `pdd` / `douyin` / `dewu`。 */
        val platform: String,
        val code: String,
        /** 驿站名；解析不到时为空串（界面按平台名显示）。 */
        val station: String,
        /** 货架 / 格口 / 门牌号之类的补充位置。 */
        val shelf: String,
    )

    /**
     * 包名 → 平台。只认白名单，**其余包名一律不解析**（用户确认的策略：
     * 只处理主流快递/电商 App 的通知，不做全量扫描）。
     *
     * 同一家可能有多个包名（京东有主 App 与「京东快递」，淘宝与菜鸟是两家但共享一个客户端的入口）。
     */
    private val PACKAGES: Map<String, String> = mapOf(
        "com.jingdong.app.mall" to "jd",
        "com.jdl.app" to "jd",
        "com.taobao.taobao" to "cainiao",
        "com.taobao.idlefish" to "cainiao",
        "com.cainiao.wireless" to "cainiao",
        "com.sf.activity" to "sf",
        "com.xunmeng.pinduoduo" to "pdd",
        "com.ss.android.ugc.aweme" to "douyin",
        "com.shizhuang.duapp" to "dewu",
    )

    /** 包名 → 平台；不在白名单返回 null。 */
    fun platformOf(pkg: String?): String? = PACKAGES[pkg?.trim().orEmpty()]

    /** 白名单包名（`NotificationListenerService` 与单测共用一份）。 */
    val packages: Set<String> get() = PACKAGES.keys

    /**
     * 正文里出现这些词才算「一条取件通知」。
     *
     * 只要求命中一个：各家的措辞差得很远（「已到站」「请凭取件码」「包裹已到驿站」
     * 「您的快件已存放」），但它们一定都提到取、驿站、柜或柜机位。
     */
    private val CONTEXT = listOf("取件", "取货", "驿站", "快递柜", "丰巢", "菜鸟", "包裹", "快件", "代收点")

    fun looksLikePickup(text: String): Boolean =
        text.isNotBlank() && CONTEXT.any { text.contains(it) }

    /**
     * 从一条通知解析取件码。
     *
     * @param pkg 通知所属包名（决定平台；不在白名单直接 null）
     * @param title `EXTRA_TITLE`
     * @param body `EXTRA_TEXT` + `EXTRA_BIG_TEXT` + `EXTRA_TEXT_LINES` 拼起来的正文
     */
    fun parse(pkg: String?, title: String, body: String): Parsed? {
        val platform = platformOf(pkg) ?: return null
        val text = (title + "\n" + body).trim()
        if (!looksLikePickup(text)) return null
        val code = extractCode(text) ?: return null
        return Parsed(
            platform = platform,
            code = code,
            station = extractStation(text),
            shelf = extractShelf(text),
        )
    }

    /**
     * 取件码本体。按可信度从高到低试：
     *
     *  1. 带明确标签的：`取件码` / `取货码` / `提货码` / `取件号` / `格口` 后面紧跟的串；
     *  2. 京东的 `JD` 前缀码（20 位，与官方页同一形态）；
     *  3. 「码」字后面紧跟的三段式（`1-2-3` / `A-12-3`），丰巢与菜鸟最常见的形态；
     *
     * **不做「纯数字 ≥ N 位就算码」这条**：那样会把验证码、订单号、运单号全吞进来。
     */
    fun extractCode(text: String): String? {
        for (label in CODE_LABELS) {
            val m = Regex("""$label\s*[:：]?\s*([0-9A-Za-z][0-9A-Za-z\-]{1,19})""").find(text)
            val v = m?.groupValues?.getOrNull(1)?.trim()?.trimEnd('-')
            if (!v.isNullOrBlank() && validCode(v)) return v
        }
        // 京东：JDM + 17 位；或正文里裸的 20 位 JD 码
        Regex("""\b(JD[A-Z0-9]{17})\b""").find(text)?.groupValues?.getOrNull(1)?.let { return it }
        // 三段式货架码：1-2-3 / A-12-3 / 8-4-3021
        Regex("""\b([0-9A-Za-z]{1,3}-[0-9]{1,3}-[0-9]{1,5})\b""")
            .find(text)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private val CODE_LABELS = listOf("取件码", "取货码", "提货码", "取件号", "格口号", "货架码")

    /** 合法性：2–20 位、至少一位字母或数字，且不能是纯手机号。 */
    private fun validCode(v: String): Boolean {
        if (v.length !in 2..20) return false
        if (v.any { !it.isLetterOrDigit() && it != '-' }) return false
        // 11 位纯数字基本是手机号或运单号，不是取件码
        if (v.length == 11 && v.all { it.isDigit() }) return false
        return true
    }

    /**
     * 驿站名。各家格式都在「【】」或「」里，或在「已存放至」「已到」之后。
     * 只取第一个像驿站的名字，取不到就空着 —— 界面会回落到平台名，不会显示假地点。
     */
    fun extractStation(text: String): String {
        Regex("""[【\[]([^】\]]{2,20}(?:驿站|代收点|快递柜|丰巢|服务点|自提点)[^】\]]{0,10})[】\]]""")
            .find(text)?.groupValues?.getOrNull(1)?.let { return it.trim() }
        Regex("""(?:已存放至|已到达|已到|存放于|送至)([^\s，,。；;]{2,24})""")
            .find(text)?.groupValues?.getOrNull(1)?.let { return it.trim() }
        return ""
    }

    /** 货架 / 格口 / 门牌。常见写法：「货架 8」「8 号货架」「格口 A-12」「柜机 2 号」。 */
    fun extractShelf(text: String): String {
        Regex("""(?:货架|货架号|格口|柜机|柜门|门牌)\s*[:：]?\s*([0-9A-Za-z\-]{1,10})""")
            .find(text)?.groupValues?.getOrNull(1)?.let { return it.trim() }
        Regex("""([0-9]{1,3})\s*号\s*(?:货架|格口|柜机)""")
            .find(text)?.groupValues?.getOrNull(1)?.let { return it }
        return ""
    }
}
