package cn.edu.sicnu.scnujw.core.jw

/**
 * 自助打印的 13 项证明。枚举名、标题、文件名逐字取自校方一侧的证明常量，
 * 标题同时承担三处文案：清单页条目、证明页顶栏、PDF 文件名，改动会连带影响已保存文件的命名。
 *
 * 不可回退的规则：
 *  1. [path] 用 [String.contains] 判断是否自带目录，而不是 startsWith——准考证/领书明细带
 *     ExamManage/、BookManage/ 前缀，其余 11 项位于 SelfPrint/ 下；用前缀判断会在校方换目录时静默拼错。
 *  2. [page] 只用于与 iSicnu 的 `print/<枚举名>` 路由做对照，本仓库导航走 `proof/<枚举名>`，
 *     别拿它去 navigate（两边路由前缀不同，混用会落到 404 页面）。
 */
enum class SchoolProof(val title: String, val file: String) {
    GRADES("成绩证明", "wp_xsscore.aspx"),
    DEGREE("学位证明", "wp_ywxwz.aspx"),
    ENROLLMENT("学籍证明（普通版）", "wp_zdzm.aspx"),
    GRADUATE_ENROLLMENT("学籍证明（毕业版）", "wp_byszdzm.aspx"),
    GPA_METHOD("绩点算法证明", "wp_jd.aspx"),
    ENGLISH_GRADES("成绩证明（英文版）", "wp_yw.aspx"),
    ENGLISH_ENROLLMENT("学籍证明（英文版）", "wp_ywzd.aspx"),
    ENGLISH_GPA("绩点证明（英文版）", "wp_ywjd.aspx"),
    RECOMMENDATION("推免生证明", "wp_byzm.aspx"),
    QUALIFICATION("学历证明（中英文）", "wp_xl.aspx"),
    GRADUATION("毕业证明", "wp_ywbyz.aspx"),
    EXAM_TICKET("准考证打印", "ExamManage/wp_StudentExamCertificate_PrintBySelf.aspx"),
    TEXTBOOK_RECEIPT("领书明细", "BookManage/wp_BookStudentReceive_PrintBySelf.aspx");

    /** 校方相对路径；`SelfPrint/` 前缀只在 file 本身不含目录时补上 */
    val path: String get() = if (file.contains('/')) file else "SelfPrint/$file"

    /** 仅与 iSicnu 路由对照用；本仓库导航是 `proof/<枚举名>` */
    val page: String get() = "print/$name"

    companion object {
        /** 清单顺序：准考证置顶，其余按枚举声明顺序（顺序漂移会让入口与服务端参考实现不一致） */
        val menuOrder: List<SchoolProof>
            get() = listOf(EXAM_TICKET) + entries.filter { it != EXAM_TICKET }

        /** 路由参数 `kind` 反解；未知值返回 null，由调用方落到「页面不可用」而不是崩溃 */
        fun ofName(raw: String?): SchoolProof? = entries.firstOrNull { it.name == raw }
    }
}

/** 一个筛选项的可选值；value 是回发时要原样提交的 option value，不是显示文案 */
data class PrintFilterOption(val value: String, val label: String)

/**
 * 校方页面上的一个下拉筛选。
 *
 * [name] 是控件的 name 属性（如 `ctl00$ContentPlaceHolder1$wucXndXq`），回发字段与 target 都用它；
 * [id] 只用于按片段定位控件，二者不可互换。顺序即回发时 target 的优先级（服务端真值优先于请求参数）。
 */
data class PrintFilter(
    val name: String,
    val id: String,
    val label: String,
    val options: List<PrintFilterOption>,
    val selected: String,
)

/**
 * 需要离线化的打印图片。
 *
 * 缓存/去重键用 [path]（HttpUrl.encodedPath，含前导 `/`）而不是 [url]：同一张图可能带不同的
 * sid 查询串，用 url 当键会重复下载。
 */
data class ProofImage(val url: String, val path: String)

/**
 * 证明页的最终产物，交给 WebView 离线渲染。
 *
 * 证明页一律实时读取、**不写任何缓存**：[html] 正文含姓名/学号/身份证号等 PII，
 * 落盘即违规，也不得复制进仓库或作为单元测试样本（成绩证明/学籍证明页尤其如此）。
 *
 * @param html 离线外壳 HTML（图片已内联为 data:，可配合 baseUrl=null 加载）
 * @param baseUrl 打印页地址（不含 sid），仅用于相对地址解析
 * @param filters 服务端真实筛选项；筛选项以最终响应为准，不沿用请求参数
 * @param selected 各筛选项的当前值，取服务端 HTML 的真值
 * @param landscape doprint 的 SET_PRINT_PAGESIZE 首参为 2（0/1 为竖向）
 * @param empty 有页面骨架但没有可打印内容：属正常空态，与「页面不可用」分开
 * @param notices 页面级提示（如英文版姓名/出生日期核对提醒）
 */
data class SelfPrintPage(
    val html: String,
    val baseUrl: String,
    val filters: List<PrintFilter>,
    val selected: Map<String, String>,
    val landscape: Boolean,
    val empty: Boolean,
    val notices: List<String>,
)

/**
 * 校方没有这一项证明，或正文 `#divContent` 为空。
 * message 只用固定文案，UI 不得把底层异常原文当正文展示。
 */
class NoPrintableProofException(message: String = "校方暂未提供此证明") : Exception(message)

/**
 * 页面结构与预期不符（找不到内容容器、doprint 脚本或纸张设置）。
 * 与 [NoPrintableProofException] 区分开：前者是「校方暂时没有」，后者是「模板变了，需要跟进」。
 */
class ProofParseException(message: String) : Exception(message)
