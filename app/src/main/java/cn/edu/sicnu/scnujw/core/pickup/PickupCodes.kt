package cn.edu.sicnu.scnujw.core.pickup

/**
 * 「取件码」汇总页的纯数据装配（2.2.5）。
 *
 * 这一层刻意只做**合并与排序**，不联网：一张取件码要么来自 App 已经读到的官方页面
 * （[PickupParcelCache]），要么来自用户自己手输（[ManualCodes]）。没有第三方来源就**不出现**，
 * 绝不去猜一个码出来。
 *
 * 单独抽成纯函数是因为三条规则都很容易写错、又都只能用单测钉住：
 *  1. 京东/淘宝/顺丰三家里，只有京东的码是逐票补的 —— 列表读到了但详情没补上时，码是空串，
 *     这一票必须**单独报**「尚未读取取件码」而不是从汇总里消失；
 *  1b. 本地记录（通知解析 / 手动录入）作为**补充**：平台已在官方结果里出现的码不重复列；
 *  2. 同一个码在缓存与本地记录里都出现时，**以缓存为准**（缓存是官方页读出来的，更可信）；
 *  3. 排序按「驿站 → 取件码」，因为人到驿站是先在架子上找位子，不是先找平台。
 */
object PickupCodes {

    /** 一条可展示的取件码。 */
    data class Line(
        /** 平台 routeValue（`jd` / `cainiao` / `sf` / 手输的平台 id）。 */
        val platform: String,
        val platformLabel: String,
        val code: String,
        val station: String,
        val shelf: String,
        /** 到站描述或手输时间说明；可为空。 */
        val arrival: String,
        /** 本地记录（通知解析或手动录入）：界面上与「官方页读到」区分开。 */
        val local: Boolean,
        /** 本地记录来自哪儿；[local] 为 false 时无意义。 */
        val source: LocalCodes.Source,
    ) {
        /** 同一行去重键：平台 + 码 + 驿站。 */
        val key: String get() = listOf(platform, code, station).joinToString("|")
    }

    /** 读到过、但没拿到码的一件。用来在页脚如实说明「差在哪」。 */
    data class Missing(val platform: String, val platformLabel: String, val count: Int)

    data class Result(
        /** 有码可展示的行，已排序。 */
        val lines: List<Line>,
        /** 有运单但没码的件数，按平台归并（页脚用）。 */
        val missing: List<Missing>,
        /** 数据里最新的一个时间戳（缓存 savedAt / 手输 addedAt），用于页面角标。 */
        val freshestAt: Long,
    )

    /** 汇总页只认这三家：它们是 App 真正能把码读出来的平台。 */
    private val CACHE_PLATFORMS = listOf(
        "jd" to "京东",
        "cainiao" to "淘宝",
        "sf" to "顺丰",
    )

    /**
     * 装配。
     *
     * @param cached 每个平台最近一次读到的快照（`platform routeValue → Snapshot`），没读到的不传
     * @param manual 用户手动录入的条目
     */
    fun build(
        cached: Map<String, PickupParcelCache.Snapshot>,
        manual: List<LocalCodes.Entry>,
    ): Result {
        val lines = ArrayList<Line>()
        val missing = ArrayList<Missing>()
        var freshest = 0L

        CACHE_PLATFORMS.forEach { (platform, label) ->
            val snap = cached[platform] ?: return@forEach
            freshest = maxOf(freshest, snap.savedAt)
            var noCode = 0
            snap.pending.forEach { item ->
                val code = item.code.trim()
                if (code.isEmpty()) {
                    noCode++
                } else {
                    lines += Line(
                        platform = platform,
                        platformLabel = item.company.ifBlank { label },
                        code = code,
                        station = item.station,
                        shelf = item.shelf,
                        arrival = item.arrival,
                        local = false,
                        source = LocalCodes.Source.MANUAL,
                    )
                }
            }
            if (noCode > 0) missing += Missing(platform, label, noCode)
        }

        // 本地记录：同码同平台已有官方结果时丢掉本地那条（官方页读出来的更可信）
        val official = lines.map { it.platform to it.code.trim().uppercase() }.toSet()
        manual.forEach { e ->
            freshest = maxOf(freshest, e.addedAt)
            if ((e.platform to e.code.trim().uppercase()) in official) return@forEach
            lines += Line(
                platform = e.platform,
                platformLabel = platformLabelOf(e.platform),
                code = e.code,
                station = e.place,
                shelf = "",
                arrival = "",
                local = true,
                source = e.source,
            )
        }

        // 排序：驿站名在前（到驿站是先找货架所在的位置），同一个驿站再按取件码。
        // 驿站名用 Unicode 码点序 —— 不做拼音排序：那需要一张汉字读音表，为一个「按驿站分组」
        // 的列表引入几十 KB 常量不值得；同一个驿站的行一定相邻，这才是真正要的性质。
        val sorted = lines
            .distinctBy { it.key }
            .sortedWith(
                compareBy<Line> { it.station.ifBlank { "￿" } }
                    .thenBy { it.code },
            )
        return Result(sorted, missing, freshest)
    }

    /** 手输条目允许挂到六家里的任一家；未知 id 原样显示。 */
    fun platformLabelOf(platform: String): String = when (platform) {
        "jd" -> "京东"
        "cainiao" -> "淘宝"
        "sf" -> "顺丰"
        "pdd" -> "拼多多"
        "douyin" -> "抖音商城"
        "dewu" -> "得物"
        else -> "手动"
    }

    @Deprecated("改名：现在也承载通知解析出来的码")
    fun manualLabelOf(platform: String): String = platformLabelOf(platform)
}
