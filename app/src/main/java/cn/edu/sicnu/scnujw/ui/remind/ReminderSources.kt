package cn.edu.sicnu.scnujw.ui.remind

import android.content.Context
import cn.edu.sicnu.scnujw.core.jw.ExamParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jwcxk.CourseSession
import cn.edu.sicnu.scnujw.core.jwcxk.TeachingWeek
import cn.edu.sicnu.scnujw.core.remind.ReminderInputs
import cn.edu.sicnu.scnujw.core.remind.ReminderProjection
import cn.edu.sicnu.scnujw.core.remind.ReminderSeeds
import cn.edu.sicnu.scnujw.core.schedule.LocalCourses
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusRepository
import java.time.LocalDateTime

/**
 * 把三处输入装配成提醒需要的东西（2.2.9）。
 *
 * 一处收口的意义：课表、考试、预约各有各的缓存与生命周期，散落在引擎里会变成三段
 * 差不多的 try/catch。这里统一成「读到就用、读不到回落投影、都没有就空着」。
 *
 * | 来源 | 首选 | 回落 |
 * |---|---|---|
 * | 课表 | `LocalCourses.merged`（教务快照 + 本地课，与小部件同一口径） | 空 |
 * | 考试 | `ScoreCache.readPage(EXAMS)` 的 HTML 现场解析 | 投影文件 |
 * | 图书馆 | `LibicStatusRepository.cached()` 的进程内存快照 | 投影文件 |
 *
 * 投影只在**真的读到**时重写：读失败不能用空列表把好数据覆盖掉（`ProgressParser`
 * 与 `ScheduleCache.write` 都踩过这个坑，这里沿用同一个防线）。
 */
object ReminderSources {

    /** 一次装配的结果。 */
    data class Loaded(
        val sessions: List<CourseSession>,
        val week: Int?,
        val inputs: ReminderInputs,
        val account: String,
    )

    fun load(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Loaded {
        val account = runCatching { ScoreCache.profileCode(ctx) }.getOrNull().orEmpty()

        // ── 课表：唯一的「学生实际有哪些课」口径 ──
        val cached = runCatching { LocalCourses.merged(ctx) }.getOrNull()
        val sessions = cached?.sessions.orEmpty()
        val week = runCatching {
            TeachingWeek.weekOf(cached?.termStart, cached?.weekIndex, now.toLocalDate())
        }.getOrNull()

        // ── 考试 + 图书馆：优先现场数据，回落投影 ──
        val projection = ReminderInputStore.read(ctx, account)

        // 2.2.10：「解析没抛异常」不等于「这是一张考试页」。`ExamParser.parse` 对空白页 /
        // 登录页 / 维护页只会安静地返回空列表，照旧写投影就会把已有的考试安排覆盖成空。
        // 所以先确认页面确实是考试页，否则当作没读到、回落投影。
        val examPage = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.EXAMS) }.getOrNull()
        val freshExams = examPage
            ?.takeIf { ExamParser.looksLikeExamPage(it.html) }
            ?.let { page ->
                runCatching {
                    ReminderSeeds.exams(
                        ExamParser.parse(page.html, page.meta1.orEmpty(), page.meta2.orEmpty()),
                    )
                }.getOrNull()
            }
        val examsFresh = freshExams != null

        val libSnapshot = runCatching { LibicStatusRepository.cached() }.getOrNull()
        val freshReservations = libSnapshot?.takeIf { it.reservationsLoaded }?.let { snap ->
            runCatching { ReminderSeeds.reservations(snap.reservations) }.getOrNull()
        }
        val reservationsFresh = freshReservations != null

        val exams = freshExams ?: projection?.exams.orEmpty()
        val reservations = freshReservations ?: projection?.reservations.orEmpty()

        // 读到了才写回；写回前先剪掉已经结束的，投影不是历史库
        if (account.isNotBlank() && (examsFresh || reservationsFresh)) {
            val merged = ReminderProjection.Snapshot(
                studentCode = account,
                savedAt = System.currentTimeMillis(),
                exams = exams,
                reservations = reservations,
            )
            ReminderInputStore.write(ctx, ReminderProjection.prune(merged, now))
        }

        return Loaded(
            sessions = sessions,
            week = week,
            inputs = ReminderInputs(exams = exams, reservations = reservations),
            account = account,
        )
    }
}
