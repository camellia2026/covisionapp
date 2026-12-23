package cn.edu.sicnu.scnujw.ui.features

import cn.edu.sicnu.scnujw.ui.common.FeatureTile

/**
 * 搜索口径（PAGE_LAYOUTS §3.3）：按功能名过滤，保持传入顺序（= `FeatureOrder` 保存顺序）。
 *
 * 只做「名称包含」匹配，不复制标题 / 路由，也不维护第二份别名表；
 * 中文输入法组词期间由页面决定是否调用（见 `FeaturesScreen` 的 composition 处理）。
 */
internal fun normalizeFeatureQuery(raw: String): String =
    raw.trim().lowercase().replace(" ", "")

/** 纯函数：空查询返回原列表；否则按规范化后的名称包含关系过滤。 */
internal fun filterTiles(tiles: List<FeatureTile>, query: String): List<FeatureTile> {
    val q = normalizeFeatureQuery(query)
    if (q.isEmpty()) return tiles
    return tiles.filter { normalizeFeatureQuery(it.label).contains(q) }
}
