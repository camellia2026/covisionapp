package cn.edu.sicnu.scnujw.core.jwcxk

/**
 * 节次 → 上课钟点（HH:mm），用于课表轴与详情里的时间显示。
 *
 * 数据来源：semester 153 的 `timeTableLayout`（id=2，15 节），两个校区样本一致：
 *  - `printdata_153_7716.json`（成龙校区）
 *  - `printdata_153_2500.json`（狮子山校区）
 * 服务端字段 `startTime/endTime` 是 HHmm 整数（810 → 08:10），这里按同一张表展开。
 * 作息若调整，只改这一张表；不依赖网络，也不与 free-list 的 08:30/21:25 那套混用。
 */
object UnitTimeTable {

    private val STARTS = arrayOf(
        "08:10", "09:00", "10:10", "11:00", "11:50", "12:35", "13:25", "14:10",
        "15:00", "16:10", "17:00", "17:50", "19:10", "20:00", "20:50",
    )
    private val ENDS = arrayOf(
        "08:55", "09:45", "10:55", "11:45", "12:35", "13:20", "14:10", "14:55",
        "15:45", "16:55", "17:45", "18:35", "19:55", "20:45", "21:35",
    )

    val maxPeriod: Int get() = STARTS.size

    /** 第 [period] 节的开始时间；越界返回空串（调用方据此回退只显示节次）。 */
    fun start(period: Int): String = STARTS.getOrElse(period - 1) { "" }

    /** 第 [period] 节的结束时间。 */
    fun end(period: Int): String = ENDS.getOrElse(period - 1) { "" }

    /** "08:10-09:45"；任一越界返回空串。 */
    fun range(startPeriod: Int, endPeriod: Int): String {
        val s = start(startPeriod)
        val e = end(endPeriod)
        return if (s.isNotEmpty() && e.isNotEmpty()) "$s-$e" else ""
    }
}
