package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * 空闲教室页面的「校区 / 教室类型 / 教学楼」字典（2.2.3 从 `RoomFreeScreen` 抽出来）。
 *
 * 为什么抽：这些值不是接口返回的，而是从 `/student/for-std/room-free` 渲染页里
 * 内嵌的 JS 变量（`_campusList` / `_roomTypeList`）抠出来的。原来只有那个 ViewModel 用，
 * AI 的空闲教室工具也要用同一套解析 —— 复制一份出去迟早两边口径漂移。
 *
 * 两个易错点（原实现已经踩过，保留注释）：
 *  - 页面里的中文是 `\uXXXX` 转义形式，必须解码；
 *  - 同一页里有多组形状相同的数组（`_roomTypeList` / `_units` …），必须**按变量名分段**，
 *    否则会把别的列表混进来。
 */
object RoomFreeCatalog {

    /** 解析 `_campusList = [{'text':'狮子山校区','value':1},...]`。 */
    fun campuses(html: String): List<Campus> =
        items(html, "_campusList").map { (text, value) -> Campus(value, text) }

    /** 解析 `_roomTypeList = [{'text':'普通教室','value':2},...]`。 */
    fun roomTypes(html: String): List<RoomType> =
        items(html, "_roomTypeList").mapNotNull { (text, value) ->
            value.toIntOrNull()?.let { RoomType(it, text) }
        }

    /** 通用：`<var> = [{'text':'…','value':N}, …];` → (text, value) 列表。 */
    private fun items(html: String, varName: String): List<Pair<String, String>> {
        val m = Regex("""$varName\s*=\s*\[(.*?)\]\s*;""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: return emptyList()
        val itemRegex = """\{'text':'([^']+)','value':(\d+)\}""".toRegex()
        return itemRegex.findAll(m.groupValues[1]).map {
            unicodeUnescape(it.groupValues[1]) to it.groupValues[2]
        }.toList()
    }

    /** 解码页面内嵌 JS 里的 `\uXXXX` 转义（服务端输出中文为转义形式）。 */
    fun unicodeUnescape(s: String): String {
        if (!s.contains("\\u")) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 5 < s.length && s[i + 1] == 'u') {
                val hex = s.substring(i + 2, i + 6)
                val code = hex.toIntOrNull(16)
                if (code != null) { sb.append(code.toChar()); i += 6; continue }
            }
            sb.append(s[i]); i++
        }
        return sb.toString()
    }

    /**
     * 从登录后的课表页统计校区名出现次数，取出现最多的那个：课表只含本人课程，
     * 校区分布天然收敛到 1 个（实测：成龙校区 40 次、其余 0 次）。
     */
    fun detectCampus(campuses: List<Campus>, courseTableHtml: String?): Campus? {
        val html = courseTableHtml ?: return null
        return campuses
            .map { it to html.windowed(it.nameZh.length).count { w -> w == it.nameZh } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    /** 抓目录页（`ROUTE_ROOM_FREE`）并解析出校区；失败返回空列表。 */
    suspend fun fetchCampuses(): List<Campus> {
        // 调用方都在协程里（工具层 / ViewModel 的 launch(IO)），这里不自带调度器
        val html = runCatching {
            JwcxkClient.fetchRenderedPage(JwcxkClient.ROUTE_ROOM_FREE).html()
        }.getOrNull()
        return html?.let(::campuses).orEmpty()
    }
}
