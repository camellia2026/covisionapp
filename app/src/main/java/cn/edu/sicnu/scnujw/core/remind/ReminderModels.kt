package cn.edu.sicnu.scnujw.core.remind

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 提醒的三种来源（2.2.9）。
 *
 * 范围是用户点名的三件：上课前、考试前、图书馆预约开始前，各提前 15 分钟。
 * **不做**上课进度条、洗衣、热水、雨课堂 —— 那些是「进行中的实时状态」，需要长驻刷新，
 * 与本模块「一次性定点提醒」不是同一件事（见 `REMINDER_PLAN.md`）。
 *
 * [wire] 进指纹与投影文件，改名等于让旧指纹失效，别随手改。
 */
enum class ReminderKind(val wire: String) {
    COURSE("course"),
    EXAM("exam"),
    LIBRARY("library"),
}

/**
 * 一条待发的提醒。
 *
 * 两个时刻都要留着：`at` 是事件真正开始的时刻（用来算倒计时、`setTimeoutAfter`），
 * [fireAt] 是提前量之后的时刻（用来排闹钟、判 `due`）。
 */
data class ReminderCandidate(
    val kind: ReminderKind,
    /** 去重键，同一次事件在同一账号下必须唯一。形如 `course:<lessonId>:<date>`。 */
    val key: String,
    val at: LocalDateTime,
    val fireAt: LocalDateTime,
    /** 主行：课程名 / 科目 / 座位名。 */
    val title: String,
    /** 次行：教室 / 考场 / 房间。空串表示没有。 */
    val place: String,
    /** 第三行补充（老师、座位号）。空串表示没有。 */
    val detail: String,
    /** 划掉即「本次不再提醒」的键，见 [ReminderFingerprint]。 */
    val fingerprint: String,
)

/**
 * 三个开关 + 已忽略的事件。
 *
 * [dismissed] 用指纹集合而不是事件键：同一门课每周都提醒，学生只想忽略「这一次」。
 */
data class ReminderSettings(
    val course: Boolean = true,
    val exam: Boolean = false,
    val library: Boolean = false,
    val dismissed: Set<String> = emptySet(),
)

/**
 * 一场考试的纯数据形态。
 *
 * 刻意不与 `core.jw.ExamRow` 合并：那个模型绑定教务页的解析细节（term/termLabel/seat 原串），
 * 提醒只关心「什么时候、在哪、考什么」，中间隔着 [ReminderSeeds] 做一次容错转换，
 * 教务页格式变了只改转换层。
 */
data class ExamSeed(
    val date: LocalDate,
    val timeStart: LocalTime,
    val timeEnd: LocalTime,
    val course: String,
    val room: String,
    val seat: String,
    val term: String,
)

/** 一条图书馆预约的纯数据形态。时间在转换时就解析成 [LocalDateTime]，坏数据直接丢。 */
data class ReservationSeed(
    val id: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val room: String,
    val seat: String,
)

/** 一次输入装配的结果：考试与预约两份纯数据。 */
data class ReminderInputs(
    val exams: List<ExamSeed> = emptyList(),
    val reservations: List<ReservationSeed> = emptyList(),
)
