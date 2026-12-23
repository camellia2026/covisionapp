package cn.edu.sicnu.scnujw.core.calendar

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 校历数据（**随 APK 打包**，不联网；更新方式是改 assets + 发版）。 */
data class AcademicCalendar(
    val schemaVersion: Int,
    val updatedAt: String,
    val source: String,
    /** 全局说明（如「第一/第二学期各行课20周」「法定节假日另行通知」） */
    val notes: List<String>,
    val semesters: List<CalendarSemester>,
)

data class CalendarSemester(
    val id: String,
    val name: String,
    val fullName: String,
    val startDate: LocalDate,
    val weekCount: Int,
    val phases: List<CalendarPhase>,
    val notes: List<String>,
) {
    /** 第 [week] 周的周一。 */
    fun weekStart(week: Int): LocalDate = startDate.plusWeeks((week - 1).toLong())

    /** 第 [week] 周的周日。 */
    fun weekEnd(week: Int): LocalDate = weekStart(week).plusDays(6)

    fun phaseOf(week: Int): String =
        phases.firstOrNull { week >= it.fromWeek && week <= it.toWeek }?.label.orEmpty()

    /** 日期落在第几周；不在本学期范围返回 null。 */
    fun weekOf(date: LocalDate): Int? {
        if (date.isBefore(startDate)) return null
        val index = (ChronoUnit.DAYS.between(startDate, date) / 7).toInt() + 1
        return if (index in 1..weekCount) index else null
    }
}

data class CalendarPhase(val fromWeek: Int, val toWeek: Int, val label: String)

object AcademicCalendarRepository {

    private const val ASSET = "calendar/academic_calendar.json"

    /** 读打包的 JSON。损坏/缺文件时抛异常，页面显示错误态（不缓存、不联网）。 */
    fun load(ctx: Context): AcademicCalendar {
        val raw = ctx.assets.open(ASSET).bufferedReader().use { it.readText() }
        val root = JSONObject(raw)
        val semesters = ArrayList<CalendarSemester>()
        val years = root.getJSONArray("years")
        for (i in 0 until years.length()) {
            val year = years.getJSONObject(i)
            val arr = year.optJSONArray("semesters") ?: continue
            for (j in 0 until arr.length()) {
                val s = arr.getJSONObject(j)
                val phases = ArrayList<CalendarPhase>()
                s.optJSONArray("phases")?.let { p ->
                    for (k in 0 until p.length()) {
                        val o = p.getJSONObject(k)
                        phases += CalendarPhase(
                            fromWeek = o.optInt("fromWeek"),
                            toWeek = o.optInt("toWeek"),
                            label = o.optString("label"),
                        )
                    }
                }
                semesters += CalendarSemester(
                    id = s.optString("id"),
                    name = s.optString("name"),
                    fullName = s.optString("fullName"),
                    startDate = LocalDate.parse(s.getString("startDate")),
                    weekCount = s.optInt("weekCount"),
                    phases = phases,
                    notes = s.optJSONArray("notes").toStringList(),
                )
            }
        }
        return AcademicCalendar(
            schemaVersion = root.optInt("schemaVersion", 1),
            updatedAt = root.optString("updatedAt"),
            source = root.optString("source"),
            notes = root.optJSONArray("notes").toStringList(),
            semesters = semesters,
        )
    }

    private fun org.json.JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) out += optString(i)
        return out
    }
}
