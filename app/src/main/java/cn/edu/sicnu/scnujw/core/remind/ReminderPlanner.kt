package cn.edu.sicnu.scnujw.core.remind

import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.startMinutesOf
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 提醒的时间数学（2.2.9）—— 本模块唯一需要认真单测的一段。
 *
 * 输入全是纯值（课表会话、考试、预约、设置），不碰 Android；输出是「哪些该发、下次几点醒」。
 * Android 那一侧只做两件事：把输入读出来、把结果发出去。
 *
 * 四条口径（改任何一条都要同时改这里的 KDoc 与 `ReminderPlannerTest`）：
 *  1. **提前量固定 15 分钟**，`fireAt = at - 15min`。允许落在前一天（00:10 的课 → 23:55 发），
 *     不做「当天 23:59 截断」。
 *  2. **过期不补，但迟到照发**：`fireAt <= now < at` 才算到期。闹钟晚到十分钟仍在窗口内，
 *     这是我们敢用非精确闹钟兜底的全部理由。
 *  3. **周次不可知时只认「每周都有」的课**。宁可漏一次，也不在错误的教学周把学生叫去上课。
 *  4. **只看设备本地钟点**，不做时区换算（与课表页、桌面小部件同一口径）。异地提醒会错位，
 *     这是已知限制，不在这里偷偷补。
 */
object ReminderPlanner {

    const val LEAD_MINUTES = 15L

    /** 一次最多往后看多少天。参考实现排 7 天的闹钟链，同一个量级够用。 */
    const val HORIZON_DAYS = 7L

    /** 闹钟最小间隔，防止「下一次就是现在」导致自旋。 */
    const val MIN_ARM_GAP_SECONDS = 60L

    /** 周次未知时，只有覆盖整学期的课才提醒。 */
    private val FULL_TERM_WEEKS = (1..LocalCourses.MAX_WEEK).toSet()

    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * 生成 [now] 起 [horizonDays] 天内的全部候选，按 `fireAt` 升序。
     *
     * @param week 当前教学周；null 表示算不出来（见 [activeOnWeek]）
     * @param account 学号，只进指纹，不上屏
     */
    fun candidates(
        now: LocalDateTime,
        sessions: List<CourseSession>,
        week: Int?,
        inputs: ReminderInputs,
        settings: ReminderSettings,
        account: String,
        horizonDays: Long = HORIZON_DAYS,
        leadMinutes: Long = LEAD_MINUTES,
    ): List<ReminderCandidate> {
        val today = now.toLocalDate()
        val lastDay = today.plusDays(horizonDays)
        val out = ArrayList<ReminderCandidate>()

        if (settings.course) {
            out += courseCandidates(now, today, lastDay, sessions, week, account, leadMinutes)
        }
        if (settings.exam) {
            out += examCandidates(today, lastDay, inputs.exams, account, leadMinutes)
        }
        if (settings.library) {
            out += libraryCandidates(today, lastDay, inputs.reservations, account, leadMinutes)
        }
        return out
            // 已忽略的不出现：指纹里带时刻，所以只压住「这一次」
            .filter { it.fingerprint !in settings.dismissed }
            // 教务课与本地课可能把同一节课各录一份（同名同刻同地），key 相同只留一条
            .distinctBy { it.key }
            .sortedBy { it.fireAt }
    }

    private fun courseCandidates(
        now: LocalDateTime,
        today: LocalDate,
        lastDay: LocalDate,
        sessions: List<CourseSession>,
        week: Int?,
        account: String,
        leadMinutes: Long,
    ): List<ReminderCandidate> {
        val out = ArrayList<ReminderCandidate>()
        var day = today
        while (!day.isAfter(lastDay)) {
            val dayWeek = weekAt(day, today, week)
            val dow = day.dayOfWeek.value
            val dayStart = day.atStartOfDay()
            for (s in sessions) {
                if (s.dayOfWeek != dow) continue
                if (!activeOnWeek(s, dayWeek, week)) continue
                // 钟点解析不出来就无法算提醒时刻：跳过，不猜
                val startMin = startMinutesOf(s) ?: continue
                if (startMin <= 0) continue
                val at = dayStart.plusMinutes(startMin.toLong())
                val fireAt = at.minusMinutes(leadMinutes)
                // 已经上完的课不再提醒；还在倒计时窗口里的保留
                if (!at.isAfter(now)) continue
                // key 必须带上开始钟点：同一门课一天可能上两次（教务与原生两条解析器都允许
                // 同一个 lessonId 在同一天出现多条），只用 lessonId+日期会把第二节 de-dup 掉。
                val key = "course:${s.lessonId}:$startMin:$day"
                out += ReminderCandidate(
                    kind = ReminderKind.COURSE,
                    key = key,
                    at = at,
                    fireAt = fireAt,
                    title = s.name,
                    place = listOf(s.campus, s.room).filter { it.isNotBlank() }.joinToString(" "),
                    detail = s.teacher,
                    fingerprint = ReminderFingerprint.of(account, ReminderKind.COURSE, key, at),
                )
            }
            day = day.plusDays(1)
        }
        return out
    }

    /** [day] 这一天的周次。`week` 已知时从**本周周一**起按自然日推进；未知时整天都未知。 */
    private fun weekAt(day: LocalDate, today: LocalDate, week: Int?): Int? {
        if (week == null) return null
        // 以**本周周一**为基准推进，而不是以「今天」为基准。
        //
        // 2.2.17 修的：原来算的是 `(day - today) / 7`，跨周的那一刻落在
        // 「今天 + 7 天」上，于是 horizon 里从明天到下周同一天之间，日子已经进入下一周、
        // 却还按本周算。例子：今天周三第 8 周，下周一的课会被算成第 8 周 ——
        // 只在前 8 周上的课被漏掉，而从第 9 周才开的课被当成「本周已经上过」而不提醒。
        // 两者都是「该提醒的没提醒」，比多提醒一次更糟。
        val mondayOffset = today.dayOfWeek.value - 1
        val daysFromMonday = mondayOffset + ChronoUnit.DAYS.between(today, day).toInt()
        return (week + Math.floorDiv(daysFromMonday, 7)).takeIf { it in 1..LocalCourses.MAX_WEEK }
    }

    /**
     * @param dayWeek 这一天推算出的周次
     * @param baseWeek 整个区间共用的周次（null = 算不出来）
     */
    /**
     * 这一天这门课要不要提醒。
     *
     * [dayWeek] 为 null 有**两种**含义，必须分开处理（2.2.17 修）：
     *  - 整个区间都算不出周次（`baseWeek == null`）→ 只认「整学期都上」的课；
     *  - 只有这一天算不出（通常是**学期结束后**，周次越出 1..MAX_WEEK）→
     *    **不提醒**。原来这里会回落到 `baseWeek`，于是第 30 周的最后一天之后，
     *    「1..30 周都有课」的课仍会在 horizon 里被当成第 30 周的课提醒一次 ——
     *    学生在放假后收到「15 分钟后上数据结构」。这条正好违反「宁可漏一次，
     *    也不在错误的教学周把学生叫去上课」。
     */
    private fun activeOnWeek(session: CourseSession, dayWeek: Int?, baseWeek: Int?): Boolean {
        if (dayWeek != null) return session.activeOn(dayWeek)
        // 区间本身算不出周次：退回「整学期都上」（文档规则 3）
        if (baseWeek == null) return session.weeks.containsAll(FULL_TERM_WEEKS)
        // 只有这一天越界：学期已经结束，这一天的课不该提醒
        return false
    }

    private fun examCandidates(
        today: LocalDate,
        lastDay: LocalDate,
        exams: List<ExamSeed>,
        account: String,
        leadMinutes: Long,
    ): List<ReminderCandidate> = exams.mapNotNull { e ->
        if (e.date.isBefore(today) || e.date.isAfter(lastDay)) return@mapNotNull null
        val at = LocalDateTime.of(e.date, e.timeStart)
        val key = "exam:${e.term}:${e.date}:${e.course}"
        ReminderCandidate(
            kind = ReminderKind.EXAM,
            key = key,
            at = at,
            fireAt = at.minusMinutes(leadMinutes),
            title = e.course,
            place = e.room,
            detail = if (e.seat.isBlank()) "" else "座位 ${e.seat}",
            fingerprint = ReminderFingerprint.of(account, ReminderKind.EXAM, key, at),
        )
    }

    private fun libraryCandidates(
        today: LocalDate,
        lastDay: LocalDate,
        reservations: List<ReservationSeed>,
        account: String,
        leadMinutes: Long,
    ): List<ReminderCandidate> = reservations.mapNotNull { r ->
        // 结束早于开始就是脏数据，丢掉；不要「当作今天」
        if (!r.end.isAfter(r.start)) return@mapNotNull null
        val date = r.start.toLocalDate()
        if (date.isBefore(today) || date.isAfter(lastDay)) return@mapNotNull null
        val key = "lib:${r.id}"
        ReminderCandidate(
            kind = ReminderKind.LIBRARY,
            key = key,
            at = r.start,
            fireAt = r.start.minusMinutes(leadMinutes),
            title = r.seat.ifBlank { "座位" },
            place = r.room,
            detail = "",
            fingerprint = ReminderFingerprint.of(account, ReminderKind.LIBRARY, key, r.start),
        )
    }

    /**
     * 该发的：`fireAt <= now < at`。
     *
     * 上界用 `at` 而不是「发过就不再发」：闹钟迟到十分钟也应该发（学生还没上课），
     * 但已经开始的事件再弹一条倒计时只会让人困惑。真正的防重复靠固定通知 id。
     */
    fun due(candidates: List<ReminderCandidate>, now: LocalDateTime): List<ReminderCandidate> =
        candidates.filter { !it.fireAt.isAfter(now) && it.at.isAfter(now) }

    /**
     * 下一次该醒的时刻：晚于 `now + 最小间隔` 的最早 `fireAt`。
     *
     * 跳过已经过去的时刻，避免闹钟一醒来又把自己排到过去。
     */
    fun nextArmAt(candidates: List<ReminderCandidate>, now: LocalDateTime): LocalDateTime? {
        val earliest = now.plusSeconds(MIN_ARM_GAP_SECONDS)
        return candidates.asSequence()
            .map { it.fireAt }
            .filter { it.isAfter(earliest) }
            .minOrNull()
    }

    /** 零候选时的兜底：次日 00:05 —— 与 `WidgetTiming.nextWakeAt` 同一口径。 */
    fun fallbackArmAt(now: LocalDateTime): LocalDateTime =
        now.toLocalDate().plusDays(1).atTime(0, 5)

    /** 倒计时百分比（0..100），给 ColorOS 流体云的 `ProgressStyle` 用。 */
    fun progressPercent(c: ReminderCandidate, now: LocalDateTime): Int {
        val total = Duration.between(c.fireAt, c.at).toMillis()
        if (total <= 0) return 0
        val done = Duration.between(c.fireAt, now).toMillis().coerceIn(0, total)
        return ((done * 100) / total).toInt()
    }

    /** 距离事件开始还剩多少分钟（向下取整，负数按 0 处理）。 */
    fun remainingMinutes(c: ReminderCandidate, now: LocalDateTime): Long {
        val seconds = Duration.between(now, c.at).seconds
        return (seconds / 60).coerceAtLeast(0)
    }

    /** `HH:mm` 形式的开始时刻，给通知正文用。 */
    fun clockText(at: LocalDateTime): String = at.toLocalTime().format(CLOCK)
}
