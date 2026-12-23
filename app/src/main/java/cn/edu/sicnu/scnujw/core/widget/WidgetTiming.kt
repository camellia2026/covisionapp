package cn.edu.sicnu.scnujw.core.widget

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.endMinutesOf
import cn.edu.sicnu.scnujw.core.jwcxk.startMinutesOf
import java.time.LocalDateTime

/**
 * 小部件的「下一次该醒来的时刻」。
 *
 * 系统自带的 `updatePeriodMillis` 最小 30 分钟且会被批量合并，用来做课间切换完全不可靠；
 * 因此每次渲染后自己排一个一次性的 WorkManager 任务，卡在下一节课的上课/下课边界。
 * 这里只算时刻，不碰 Android API，便于单测。
 */
object WidgetTiming {

    /** 今天此刻之后最近的上课/下课时刻；今天没有下一节时返回 null。 */
    fun nextBoundary(
        now: LocalDateTime,
        sessions: List<CourseSession>,
        week: Int?,
    ): LocalDateTime? {
        val dow = now.dayOfWeek.value
        val effectiveWeek = week ?: 1
        val dayStart = now.toLocalDate().atStartOfDay()
        return sessions.asSequence()
            .filter { it.dayOfWeek == dow && it.activeOn(effectiveWeek) }
            .flatMap { session ->
                listOfNotNull(
                    startMinutesOf(session)?.let { dayStart.plusMinutes(it.toLong()) },
                    endMinutesOf(session)?.let { dayStart.plusMinutes(it.toLong()) },
                ).asSequence()
            }
            .filter { it.isAfter(now) }
            .minOrNull()
    }

    /**
     * 下次刷新时刻：边界 +1 分钟（让「正在上课」的判定真的翻过去），
     * 今天已无课则排到明天 00:05（跨天必须重画一次，否则桌面会一直停在前一天）。
     */
    fun nextWakeAt(
        now: LocalDateTime,
        sessions: List<CourseSession>,
        week: Int?,
    ): LocalDateTime {
        val boundary = nextBoundary(now, sessions, week)
        return if (boundary != null) {
            boundary.plusMinutes(1)
        } else {
            now.toLocalDate().plusDays(1).atTime(0, 5)
        }
    }
}
