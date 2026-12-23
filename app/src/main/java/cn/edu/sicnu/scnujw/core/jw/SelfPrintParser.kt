package cn.edu.sicnu.scnujw.core.jw

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

/**
 * 证明打印页解析与离线化（纯 JVM，可单测）。
 *
 * 校方模板随时可能改版，所以这里的分支原则是「能降级就不崩」：
 * 找不到 #divContent 时，有筛选项就当空态（让用户先选学期），
 * 没有筛选项才区分「模板变了」与「校方没提供」；纸张方向识别失败只记 directionDetected=false，
 * 图片地址不合法就丢弃单张图，绝不让一张坏图把整页解析炸掉。
 * 依据 iSicnu 的打印页契约（见 README「关于 iSicnu」），未连真实会话验证，
 * 首次联调须用诊断日志里 src=webview 的原文核对 #divContent 与 select 的 id/name。
 */
object SelfPrintParser {
    const val CONTENT_ID: String = "divContent"
    const val PORTRAIT_WIDTH: Int = 740
    const val LANDSCAPE_WIDTH: Int = 1060
    const val MAX_IMAGE_BYTES: Long = 4L * 1024 * 1024

    /** 水印容器的固定 id，与离线外壳 CSS 选择器一一对应 */
    private const val WATERMARK_ID = "school-watermark"

    /** 水印地址固定取上级 images 目录；真实页面里它就是 ../images/WaterMark.jpg */
    private const val WATERMARK_SRC = "../images/WaterMark.jpg"

    data class ParsedProof(
        val doc: Document,
        val filters: List<PrintFilter>,
        val selected: Map<String, String>,
        val landscape: Boolean,
        val directionDetected: Boolean,
        val empty: Boolean,
        val images: List<ProofImage>,
        val watermark: ProofImage?,
        val watermarkExpected: Boolean,
    )

    /**
     * 筛选项的识别口径写死：id 含片段且必须带 name，顺序固定（学期在前，决定回发 target 的优先级）。
     * 标签用中文常量而不是页面文本——页面里 select 附近没有稳定的 label 节点。
     */
    private val FILTER_SPECS: List<Pair<String, String>> = listOf(
        "wucXndXq" to "学期",
        "wucExamType" to "考试类型",
    )

    /**
     * 图片路径白名单：只认证明页自带的 images/SelfPrint 目录。
     * 对 encodedPath 做全串匹配，百分号编码（%2e 之类）天然被排除，避免路径穿越与跨目录读取。
     */
    private val IMAGE_PATH_RE = Regex("(?i)/(images|SelfPrint)/[a-z0-9_./-]+\\.(png|jpe?g|gif)")

    /** 只读首个匹配（与校方脚本一致）：捕获组 2 = 横向，0/1 = 纵向 */
    private val PAGE_SIZE_RE = Regex("""SET_PRINT_PAGESIZE\s*\(\s*([012])\s*,""")

    fun parse(html: String, baseUrl: String): ParsedProof {
        val doc = Jsoup.parse(html, baseUrl)
        // 先解析筛选项：③④ 的降级分支要靠它判断是「空态」还是「真不可用」
        val filters = parseFilters(doc)
        val selected = filters.associate { it.name to it.selected }
        val content = doc.getElementById(CONTENT_ID)
        val doprint = doprintScript(doc)

        if (content == null) {
            if (filters.isNotEmpty()) {
                // 有筛选说明是「选完学期才出内容」的正常页面，交给 UI 先渲染下拉
                return emptyResult(doc, filters, selected)
            }
            // 没有 #divContent 但脚本还留着 doprint → 模板结构变了，属于可上报的解析异常
            if (doprint != null) throw ProofParseException("校方打印模板已变化")
            // 连 doprint 骨架都没有 → 校方当前不提供该证明
            throw NoPrintableProofException()
        }

        if (content.text().isBlank()) {
            // 有筛选时空白内容常见于「该学期无记录」，仍应是空态而非异常
            if (filters.isNotEmpty()) return emptyResult(doc, filters, selected)
            throw NoPrintableProofException()
        }

        val scriptText = doprint?.data().orEmpty()
        // 方向识别失败不抛异常：拿不到就按竖版渲染，最多纸张方向不符，不能让预览整页失败
        val pageSize = PAGE_SIZE_RE.find(scriptText)
        val directionDetected = pageSize != null
        val landscape = pageSize?.groupValues?.get(1) == "2"

        val images = content.select("img[src]")
            .mapNotNull { resolveImage(baseUrl, it.attr("src")) }
            .distinctBy { it.path }

        // 水印的触发条件是 doprint 脚本里出现 WaterMark.jpg（不是页面里有 img）
        val watermarkExpected = scriptText.contains("WaterMark.jpg", ignoreCase = true)
        // 期望有水印但地址解析失败时只丢图，expected 仍为 true，供上层记录/提示
        val watermark = if (watermarkExpected) resolveImage(baseUrl, WATERMARK_SRC) else null

        return ParsedProof(
            doc = doc,
            filters = filters,
            selected = selected,
            landscape = landscape,
            directionDetected = directionDetected,
            empty = false,
            images = images,
            watermark = watermark,
            watermarkExpected = watermarkExpected,
        )
    }

    /**
     * 生成离线 HTML。调用方已按 [ParsedProof.images] 的 path 下好 data URI；
     * 这里只做地址替换与白名单清洗，不做任何网络请求。
     * 清洗后只取 body 内容，再套上固定外壳：Cleaner 会丢掉 head/meta/style，
     * 所以外壳必须由我们自己拼回来，不能直接用 clean.html()。
     */
    fun renderOffline(parsed: ParsedProof, images: Map<String, String>, watermark: String?): String {
        val shell = Document.createShell(parsed.doc.baseUri())
        parsed.doc.getElementById(CONTENT_ID)?.let { shell.body().appendChild(it.clone()) }

        // 缺 data URI 的图片直接删：留 http src 会触发 CSP，留相对 src 在 baseURL=null 时是白块
        for (img in shell.select("img[src]").toList()) {
            val path = runCatching { img.absUrl("src").toHttpUrlOrNull()?.encodedPath }.getOrNull()
            val data = path?.let { images[it] }
            if (data != null) img.attr("src", data) else img.remove()
        }

        val clean = Cleaner(imageSafelist()).clean(shell)
        val width = if (parsed.landscape) LANDSCAPE_WIDTH else PORTRAIT_WIDTH
        // 水印用 jsoup 拼节点，data URI 里的 & " 由库转义，避免手拼字符串注入
        val watermarkHtml = watermark?.let {
            Element("img")
                .attr("id", WATERMARK_ID)
                .attr("src", it)
                .attr("alt", "")
                .outerHtml()
        }.orEmpty()

        return "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=$width\">" +
            "<meta http-equiv=\"Content-Security-Policy\" " +
            "content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'\">" +
            "<style>${shellCss(width)}</style></head><body><main>" +
            watermarkHtml + clean.body().html() +
            "</main></body></html>"
    }

    /** 图片地址是否可用；公开给单测，并保证任何非法输入只返回 false、不抛异常 */
    fun isAllowedImageUrl(baseUrl: String, raw: String): Boolean = resolveImage(baseUrl, raw) != null

    private fun emptyResult(doc: Document, filters: List<PrintFilter>, selected: Map<String, String>) =
        ParsedProof(
            doc = doc,
            filters = filters,
            selected = selected,
            landscape = false,
            directionDetected = false,
            empty = true,
            images = emptyList(),
            watermark = null,
            watermarkExpected = false,
        )

    private fun parseFilters(doc: Document): List<PrintFilter> {
        val result = mutableListOf<PrintFilter>()
        for ((fragment, label) in FILTER_SPECS) {
            // [name] 只保证属性存在，name="" 仍需再挡一次
            val select = doc.selectFirst("select[id*=$fragment][name]") ?: continue
            val name = select.attr("name").trim()
            if (name.isEmpty()) continue

            val seen = mutableSetOf<String>()
            val options = mutableListOf<PrintFilterOption>()
            for (option in select.select("option")) {
                val value = option.attr("value").trim()
                if (value.isEmpty() || !seen.add(value)) continue
                options += PrintFilterOption(value = value, label = option.text().trim())
            }
            // 没有可选项的下拉等于不存在，整体丢弃（否则回发时会提交空值）
            if (options.isEmpty()) continue

            // selected 是服务端真值；值不在 option 里（或没标 selected）就回退首个
            val marked = select.selectFirst("option[selected]")?.attr("value")?.trim().orEmpty()
            val selected = if (marked.isNotEmpty() && options.any { it.value == marked }) {
                marked
            } else {
                options.first().value
            }
            result += PrintFilter(
                name = name,
                id = select.attr("id"),
                label = label,
                options = options,
                selected = selected,
            )
        }
        return result
    }

    private fun doprintScript(doc: Document): Element? =
        doc.select("script").firstOrNull { it.data().contains("function doprint") }

    /**
     * 同源校验：scheme + host + port 全等，且不能带用户名密码。
     * base 解析失败、地址非法、跨域、路径不在白名单都返回 null。
     */
    private fun resolveImage(baseUrl: String, raw: String): ProofImage? {
        val base: HttpUrl = baseUrl.toHttpUrlOrNull() ?: return null
        val url = runCatching { base.resolve(raw.trim()) }.getOrNull() ?: return null
        if (url.scheme != base.scheme) return null
        if (url.host != base.host) return null
        if (url.port != base.port) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (!IMAGE_PATH_RE.matches(url.encodedPath)) return null
        return ProofImage(url = url.toString(), path = url.encodedPath)
    }

    /**
     * 清洗规则：在 relaxed 基础上补回校方表格/字体标签与布局属性，
     * 图片协议只留 data（离线页 CSP 也是 img-src data:），并移除脚本、表单与外链标签。
     * 注意 Cleaner 在 org.jsoup.safety 包下（1.18.3 没有 org.jsoup.select.Cleaner）。
     */
    private fun imageSafelist(): Safelist = Safelist.relaxed()
        .addTags("center", "font", "style", "colgroup", "col")
        .addAttributes(
            ":all",
            "style", "id", "class", "align", "valign", "width", "height",
            "border", "cellpadding", "cellspacing", "rules",
        )
        .addAttributes("font", "face", "size", "color")
        .addProtocols("img", "src", "data")
        .removeProtocols("img", "src", "http", "https")
        .removeTags("a", "script", "iframe", "object", "embed", "form", "input", "button", "link", "meta")

    /**
     * 外壳样式：main 建立层叠上下文（isolation + flow-root），
     * 水印 z-index:-2 沉到正文下方，正文图片不依赖 z-index 抬层（iSicnu 的 z-index:2 是空规则，不可信）。
     * 校方 #divContent 的内联样式自带 background-color:#FFF，会把整块水印盖掉；
     * 这里强制透明（body 本来就是白底，观感不变）。
     */
    private fun shellCss(width: Int): String =
        "html,body{margin:0;background:white}" +
            "main{position:relative;isolation:isolate;display:flow-root;width:${width}px}" +
            "#$WATERMARK_ID{position:absolute;inset:0;width:100%;height:100%;" +
            "object-fit:contain;z-index:-2}" +
            "#$CONTENT_ID{background-color:transparent!important}"
}
