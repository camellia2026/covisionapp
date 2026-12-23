package cn.edu.sicnu.scnujw.core.remind

import org.json.JSONArray
import org.json.JSONObject

/**
 * 考试与图书馆预约的**落盘投影**（2.2.9）。
 *
 * 为什么需要：图书馆预约只活在 `LibicStatusRepository` 的进程内存里，进程被系统杀掉后
 * 就全没了；而提醒的闹钟链是跨进程的（开机、改时间都会重排）。如果那时读不到预约，
 * 「预约开始前 15 分钟」就形同虚设。
 *
 * 所以提醒层把上一次拿到的预约与考试**照着学号存一份**，读的时候校验归属；
 * 归属不符、或整份坏掉，就整份丢弃 —— 宁可少一条提醒，也不要把别人的预约弹到自己手机上。
 *
 * 存在 `filesDir/score_cache/` 下，与课表快照同一层、同一套按学号校验的做法。
 */
object ReminderProjection {

    private const val VERSION = 1

    /** 一份投影。`savedAt` 只用来显示「按 HH:mm 缓存的数据」，不参与是否提醒的判定。 */
    data class Snapshot(
        val studentCode: String,
        val savedAt: Long,
        val exams: List<ExamSeed>,
        val reservations: List<ReservationSeed>,
    )

    fun encode(s: Snapshot): String = JSONObject()
        .put("v", VERSION)
        .put("student", s.studentCode)
        .put("at", s.savedAt)
        .put(
            "exams",
            JSONArray().also { arr ->
                s.exams.forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("date", e.date.toString())
                            .put("from", e.timeStart.toString())
                            .put("to", e.timeEnd.toString())
                            .put("course", e.course)
                            .put("room", e.room)
                            .put("seat", e.seat)
                            .put("term", e.term),
                    )
                }
            },
        )
        .put(
            "reservations",
            JSONArray().also { arr ->
                s.reservations.forEach { r ->
                    arr.put(
                        JSONObject()
                            .put("id", r.id)
                            .put("from", r.start.toString())
                            .put("to", r.end.toString())
                            .put("room", r.room)
                            .put("seat", r.seat),
                    )
                }
            },
        )
        .toString()

    /**
     * 解码。任何一项读不出来就整份返回 null —— 半份投影比没有更危险
     * （学生会看到「有预约但提醒不来」或反过来）。
     */
    fun decode(raw: String?): Snapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            if (root.optInt("v") != VERSION) return null
            val student = root.optString("student")
            if (student.isBlank()) return null

            val exams = ArrayList<ExamSeed>()
            val examArr = root.optJSONArray("exams") ?: JSONArray()
            for (i in 0 until examArr.length()) {
                val o = examArr.optJSONObject(i) ?: return null
                if (o.isNull("date") || o.isNull("from") || o.isNull("to")) return null
                exams += ExamSeed(
                    date = java.time.LocalDate.parse(o.getString("date")),
                    timeStart = java.time.LocalTime.parse(o.getString("from")),
                    timeEnd = java.time.LocalTime.parse(o.getString("to")),
                    course = o.optString("course"),
                    room = o.optString("room"),
                    seat = o.optString("seat"),
                    term = o.optString("term"),
                )
            }

            val reservations = ArrayList<ReservationSeed>()
            val resvArr = root.optJSONArray("reservations") ?: JSONArray()
            for (i in 0 until resvArr.length()) {
                val o = resvArr.optJSONObject(i) ?: return null
                if (o.isNull("id") || o.isNull("from") || o.isNull("to")) return null
                reservations += ReservationSeed(
                    id = o.getString("id"),
                    start = java.time.LocalDateTime.parse(o.getString("from")),
                    end = java.time.LocalDateTime.parse(o.getString("to")),
                    room = o.optString("room"),
                    seat = o.optString("seat"),
                )
            }

            Snapshot(student, root.optLong("at", 0L), exams, reservations)
        }.getOrNull()
    }

    /** 只留还在未来的条目再写盘：投影不是历史库。 */
    fun prune(s: Snapshot, now: java.time.LocalDateTime): Snapshot = s.copy(
        exams = s.exams.filter { java.time.LocalDateTime.of(it.date, it.timeEnd).isAfter(now) },
        reservations = s.reservations.filter { it.end.isAfter(now) },
    )
}
