package cn.edu.sicnu.scnujw.ui.roomfree

import cn.edu.sicnu.scnujw.core.jwcxk.TimeUnit

/**
 * 把轨道交回的集合归一化成节次序。
 *
 * 请求参数仍是 `value` 字符串数组，集合逐项等价；但顺序不再取决于点击 / 拖选轨迹，
 * 这样 [RoomFreeViewModel.conditionSignature] 不会因为「同样的节次、不同的点选顺序」假过期。
 */
internal fun orderedUnitValues(units: List<TimeUnit>, selected: Set<String>): List<String> =
    units.map { it.value }.filter { it in selected }

/**
 * 轨道下的一句话摘要：空 →「未选节次」；连续区间 →「第 a-b 节 08:10-11:45」；其余 →「已选 N 节」。
 *
 * 钟点取服务端每节自带的 [TimeUnit.time]（形如 08:10-08:55），拿不到规范格式就只报节次，不猜时间。
 */
internal fun unitSelectionSummary(units: List<TimeUnit>, selected: Set<String>): String {
    if (selected.isEmpty()) return "未选节次"
    val picked = units.withIndex().filter { (_, unit) -> unit.value in selected }
    if (picked.isEmpty()) return "已选 ${selected.size} 节"
    val (firstIndex, firstUnit) = picked.first()
    val (lastIndex, lastUnit) = picked.last()
    if (picked.size != lastIndex - firstIndex + 1) return "已选 ${picked.size} 节"
    val head = if (firstUnit.value == lastUnit.value) {
        "第 ${firstUnit.value} 节"
    } else {
        "第 ${firstUnit.value}-${lastUnit.value} 节"
    }
    val time = unitTimeRange(firstUnit.time, lastUnit.time) ?: return head
    return "$head $time"
}

private val UNIT_TIME = Regex("""\d{2}:\d{2}""")

/** 首节的开始钟点 + 末节的结束钟点；任一侧不是 HH:mm 或区间不成立就返回 null。 */
private fun unitTimeRange(first: String, last: String): String? {
    if ('-' !in first || '-' !in last) return null
    val start = first.substringBefore('-').trim()
    val end = last.substringAfter('-').trim()
    return if (UNIT_TIME.matches(start) && UNIT_TIME.matches(end) && start != end) {
        "$start-$end"
    } else {
        null
    }
}
