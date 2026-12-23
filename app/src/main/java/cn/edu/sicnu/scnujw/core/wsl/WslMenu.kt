package cn.edu.sicnu.scnujw.core.wsl

import org.json.JSONArray
import org.json.JSONObject

/**
 * 服务大厅的一条功能入口。
 *
 * [rawUrl] 原样保留（含 BOM / `"a"` / 空串这些实测脏数据），[launchUrl] 才是清洗结果；
 * 两者分开是为了排障时能看出「是接口脏」还是「我们拼错」。
 */
data class WslMenuItem(
    val id: Int,
    val name: String,
    val categoryId: Int,
    val categoryName: String,
    val rawUrl: String,
    val pagePath: String?,
    /** 清理后的绝对地址；null = 该条不可用（脏数据），列表里不展示 */
    val launchUrl: String?,
)

data class WslMenuCategory(
    val id: Int,
    val name: String,
    val items: List<WslMenuItem>,
)

/**
 * `GET wap/vcard/menu/list` 的解析与地址拼装。
 *
 * 刻意不用 `android.net.Uri`：它在 JVM 单测里是空壳（调用即抛 not mocked），而脏数据清洗
 * 与地址拼装恰恰是最需要单测覆盖的部分。host 判断与 query 编码都用纯 JVM 实现。
 *
 * 实测脏数据（2026-11-06）：智能用电的 url 尾部带 BOM、智能云印/智能洗衣 url 是 `"a"`、
 * 卡德掌上易趣 url 为空。**不能拿 url 当唯一判据，也不能硬编码 URL 表**——菜单是动态下发的。
 */
object WslMenuParser {
    const val TENANT_CODE = "S10113"
    const val POINT_URL = "https://saas-wap.sicnu.edu.cn"

    /** 「测试入口（请勿支付）」整类不上界面：里面是真金白银的下单入口 */
    private const val TEST_CATEGORY_WORD = "测试"

    /**
     * 分类级白名单：**只给列出来的分类加限制**，没列出的分类照旧全量下发。
     *
     * 「智慧服务」里校方下发了 11 项，但公车出行/学生公寓/公寓管理/智慧门禁/智慧巡检/AI智小狮
     * 要么是管理端入口、要么当前用不上，收了反而让列表变长、点进去还多半是空白或需另外绑定。
     * 只留四个高频入口；要放开某一项，往这里加名字即可（**按名字而不是 id**——id 是租户配置里的
     * 自增主键，重配就会变）。
     */
    private val CATEGORY_WHITELIST = mapOf(
        "智慧服务" to listOf("报修服务", "智能用电", "座位预约", "服务监督"),
    )

    /**
     * 只对管理员开放的分类（2.2.18）。
     *
     * 「智慧生活」里是 老一卡通服务 / 智能洗衣 / 成龙自助洗衣 / 川师云食堂 / 狮子山洗衣房 /
     * 跳蚤市场 / 卡德掌上易趣 / 卡德热水淋浴 / 凯路热水淋浴 —— 九个入口全部指向第三方系统，
     * 各自要单独绑定，链路也没有逐项验过。先不给普通用户看，免得点进去是白屏或空白表单。
     *
     * **按分类名匹配**，与 [CATEGORY_WHITELIST] 同一个理由：`menu id` 是租户配置里的自增主键，
     * 换租户/重配就会变（实测「智慧生活」现在是 58，但那个数不能写进代码）。
     */
    private val ADMIN_ONLY_CATEGORIES = setOf("智慧生活")

    /** 按身份过滤分类。`admin = true` 时原样返回（同一个 List 实例）。 */
    fun visibleCategories(cats: List<WslMenuCategory>, admin: Boolean): List<WslMenuCategory> =
        if (admin) cats else cats.filterNot { it.name in ADMIN_ONLY_CATEGORIES }

    /**
     * 这一类里的条目当前身份能否打开。
     *
     * 列表过滤挡不住 `wsl/app/{id}` 这条**按 id 直开**的路由（旧深链、收藏、通知点进来），
     * 所以落地时再用这个函数判一次。分类名未知（`null` / 空）一律放行 —— 那是脏数据，
     * 交给原有逻辑去试，不在这里拦。
     */
    fun canOpen(categoryName: String?, admin: Boolean): Boolean =
        admin || categoryName.isNullOrBlank() || categoryName !in ADMIN_ONLY_CATEGORIES

    private val HOST_RE = Regex("^https?://([^/?#]+)", RegexOption.IGNORE_CASE)

    fun parse(json: String): List<WslMenuCategory> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("data") ?: return emptyList()
        return parseCategories(arr)
    }

    fun parseCategories(arr: JSONArray): List<WslMenuCategory> = buildList {
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val cid = c.optInt("id")
            val cname = c.optString("name").trim()
            if (cname.contains(TEST_CATEGORY_WORD)) continue
            val whitelist = CATEGORY_WHITELIST[cname]
            val menus = c.optJSONArray("menu") ?: JSONArray()
            val items = buildList {
                for (j in 0 until menus.length()) {
                    val m = menus.optJSONObject(j) ?: continue
                    val name = m.optString("name").trim().ifBlank { "未命名功能" }
                    if (whitelist != null && name !in whitelist) continue
                    val raw = m.optString("url")
                    val path = m.optString("page_path").trim().ifBlank { null }
                    val launch = cleanUrl(raw)
                    // 地址不可用的条目直接丢：点进去只会白屏
                    if (launch == null) continue
                    add(
                        WslMenuItem(
                            id = m.optInt("id"),
                            name = name,
                            categoryId = cid,
                            categoryName = cname,
                            rawUrl = raw,
                            pagePath = path,
                            launchUrl = launch,
                        )
                    )
                }
            }
            if (items.isNotEmpty()) {
                // 白名单分类按名单顺序排：服务端改排序也不会让常用入口乱跳
                val ordered = if (whitelist != null) items.sortedBy { whitelist.indexOf(it.name) } else items
                add(WslMenuCategory(cid, cname, ordered))
            }
        }
    }

    /**
     * 清洗单条 url。
     * - 去首尾空白与 U+FEFF（BOM 可能在尾部，`trim()` 不管它）；
     * - 只接受 http/https 且带 host；
     * - `"a"`、`""`、`null` 一律视为不可用。
     */
    fun cleanUrl(raw: String?): String? {
        if (raw == null) return null
        val v = raw.replace("\uFEFF", "").trim()
        if (v.isEmpty()) return null
        if (!v.startsWith("http://", true) && !v.startsWith("https://", true)) return null
        val host = hostOf(v)
        return if (host.isNullOrBlank()) null else v
    }

    /** 从绝对地址取 host；`https://intelligent-maintenance.sicnu.edu.cn/weixin/index.html` → 域名 */
    fun hostOf(url: String): String? {
        val m = HOST_RE.find(url) ?: return null
        return m.groupValues[1].substringBefore(':').ifBlank { null }
    }

    /**
     * 拼出子应用真正要打开的地址：`base?tenantCode=&userCode=&point_url=`，uni-app 再加 `#/page_path`。
     *
     * 身份只靠 URL query 传播（子应用自己会把它写进自己 origin 的 localStorage），
     * 所以这里必须带 `userCode`——缺了子应用会退到自己的授权页。
     */
    fun launchUrl(item: WslMenuItem, userCode: String, tenantCode: String = TENANT_CODE): String? {
        val base = item.launchUrl ?: return null
        val withQuery = appendQuery(base, listOf(
            "tenantCode" to tenantCode,
            "userCode" to userCode,
            "point_url" to POINT_URL,
        ))
        val path = item.pagePath
        if (path.isNullOrBlank() || withQuery.contains('#')) return withQuery
        return "$withQuery#/${path.trim('/')}"
    }

    /** 保留已有 query 的追加（`Uri.Builder` 在没有 scheme 的脏串上会抛，这里先校验过再进来） */
    private fun appendQuery(url: String, params: List<Pair<String, String>>): String {
        val frag = url.indexOf('#')
        val head = if (frag >= 0) url.substring(0, frag) else url
        val tail = if (frag >= 0) url.substring(frag) else ""
        val sb = StringBuilder(head)
        var sep = if (head.contains('?')) '&' else '?'
        params.forEach { (k, v) ->
            sb.append(sep).append(encode(k)).append('=').append(encode(v))
            sep = '&'
        }
        return sb.append(tail).toString()
    }

    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
