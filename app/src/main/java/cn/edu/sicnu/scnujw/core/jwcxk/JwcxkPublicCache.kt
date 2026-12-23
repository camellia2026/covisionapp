package cn.edu.sicnu.scnujw.core.jwcxk

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 学期级公共课表缓存：`filesDir/ref_cache/`（验收指定的目录名）。
 *
 * 与 `score_cache`（按账号、换号清空）**生命周期分开**：本目录不随退出登录 / 换号清空。
 * 目录名也不能叫 `jwcxk_*`——`SessionManager.clearJwcxkPages()` 会删除 filesDir 下所有
 * 以 `jwcxk_` 开头的文件。
 *
 * 早期实现写的是 `filesDir/public_jwcxk/`：首次访问时把旧目录内容迁移到 `ref_cache`，
 * 不丢已有缓存。契约（`design/class_table_plan.md` §4）：
 *  - 每个文件 `schemaVersion = 1`、`fetchedAt`（epoch millis）必填；缺失/为 0 视为损坏。
 *  - 损坏 / schema 不符 → 删文件按未命中处理，不尝试迁移。
 *  - 写入 temp + fsync + rename；失败删 temp，绝不半截覆盖旧文件。
 *  - 学期级文件最多保留 2 个学期；班级课表 LRU 200（总计）；教室占用 6 楼/学期。
 *  - 读取命中后 best-effort touch mtime（LRU 依据）。
 */
object JwcxkPublicCache {

    internal const val DIR = "ref_cache"
    internal const val LEGACY_DIR = "public_jwcxk"
    internal const val SCHEMA_VERSION = 1

    const val TTL_DAY_MS = 24L * 60 * 60 * 1000
    const val TTL_WEEK_MS = 7L * 24 * 60 * 60 * 1000
    const val TTL_30_DAYS_MS = 30L * 24 * 60 * 60 * 1000

    const val MAX_CLASS_TIMETABLES = 200
    const val MAX_ROOM_OCCUPANCY_PER_SEMESTER = 6
    const val MAX_SEMESTERS = 2

    data class Entry<T>(val data: T, val fetchedAt: Long)

    // ── 目录 / 键 ──

    private fun dir(ctx: Context): File {
        val target = File(ctx.filesDir, DIR)
        if (!target.exists()) target.mkdirs()
        migrateLegacy(ctx, target)
        return target
    }

    /**
     * 旧版本把公共课表写在 `public_jwcxk/`。验收目录是 `ref_cache/`：
     * 目标目录为空且旧目录存在时，best-effort 迁移文件（不生成任何数据）。
     * 任一文件迁移失败就保留在旧目录，不删除、不伪造。
     */
    @Synchronized
    private fun migrateLegacy(ctx: Context, target: File) {
        if (target.listFiles()?.isNotEmpty() == true) return
        val legacy = File(ctx.filesDir, LEGACY_DIR)
        if (!legacy.isDirectory) return
        target.mkdirs()
        legacy.listFiles()?.forEach { src ->
            if (!src.isFile) return@forEach
            val dest = File(target, src.name)
            val moved = runCatching { src.renameTo(dest) }.getOrDefault(false)
            if (!moved) {
                runCatching { src.copyTo(dest, overwrite = true) }
            }
        }
        if (legacy.listFiles()?.isEmpty() == true) {
            runCatching { legacy.delete() }
        }
    }

    private fun safeKey(s: String) = s.replace(Regex("[^0-9A-Za-z_-]"), "_")

    private fun nameSemesters() = "semesters"
    private fun nameCurrentWeek() = "current_week"
    private fun nameSearchId() = "search_view"
    private fun nameClassList(sid: String) = "class_list_${safeKey(sid)}"
    private fun nameClassTimetable(sid: String, classId: Long) =
        "class_timetable_${safeKey(sid)}_$classId"
    private fun nameRoom(sid: String, buildingId: Long) = "room_${safeKey(sid)}_$buildingId"
    private fun nameBuildings(campusId: String) = "buildings_${safeKey(campusId)}"
    private fun nameRooms(buildingId: Long) = "rooms_$buildingId"

    // ── TTL ──

    fun isFresh(fetchedAt: Long?, ttlMs: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (fetchedAt == null || fetchedAt <= 0) return false
        val age = now - fetchedAt
        return age >= 0 && age < ttlMs
    }

    fun isDailyFresh(fetchedAt: Long?): Boolean = isFresh(fetchedAt, TTL_DAY_MS)
    fun isWeeklyFresh(fetchedAt: Long?): Boolean = isFresh(fetchedAt, TTL_WEEK_MS)

    // ── 学期 / 当前周 / searchId ──

    fun readSemesters(ctx: Context): Entry<List<SemesterOption>>? {
        val o = readRoot(dir(ctx), nameSemesters()) ?: return null
        return try {
            val arr = o.getJSONArray("options")
            val out = ArrayList<SemesterOption>(arr.length())
            for (i in 0 until arr.length()) {
                val x = arr.getJSONObject(i)
                val id = x.optString("id")
                val name = x.optString("name")
                if (id.isNotBlank() && name.isNotBlank()) out += SemesterOption(id, name)
            }
            if (out.isEmpty()) {
                file(ctx, nameSemesters()).delete()
                return null
            }
            Entry(out, o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, nameSemesters()).delete()
            null
        }
    }

    @Synchronized
    fun writeSemesters(ctx: Context, options: List<SemesterOption>) {
        val o = JSONObject().put("options", JSONArray().apply {
            options.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
        })
        writeRoot(dir(ctx), nameSemesters(), o)
    }

    fun readCurrentWeek(ctx: Context): Entry<CurrentWeek>? {
        val o = readRoot(dir(ctx), nameCurrentWeek()) ?: return null
        return try {
            val name = o.optString("currentSemester")
            val week = o.optInt("weekIndex", 0)
            if (name.isBlank() || week <= 0) throw IllegalArgumentException("bad current_week")
            Entry(CurrentWeek(name, week), o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, nameCurrentWeek()).delete()
            null
        }
    }

    @Synchronized
    fun writeCurrentWeek(ctx: Context, week: CurrentWeek) {
        writeRoot(
            dir(ctx), nameCurrentWeek(),
            JSONObject()
                .put("currentSemester", week.semesterName)
                .put("weekIndex", week.weekIndex),
        )
    }

    fun readSearchId(ctx: Context): Entry<String>? {
        val o = readRoot(dir(ctx), nameSearchId()) ?: return null
        return try {
            val id = o.optString("searchId").trim()
            if (id.isBlank()) throw IllegalArgumentException("bad search_view")
            Entry(id, o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, nameSearchId()).delete()
            null
        }
    }

    @Synchronized
    fun writeSearchId(ctx: Context, searchId: String) {
        if (searchId.isBlank()) return
        writeRoot(dir(ctx), nameSearchId(), JSONObject().put("searchId", searchId))
    }

    @Synchronized
    fun invalidateSearchId(ctx: Context) {
        file(ctx, nameSearchId()).delete()
    }

    // ── 班级列表 ──

    fun readClassList(ctx: Context, semesterId: String): Entry<List<AdminClass>>? {
        val name = nameClassList(semesterId)
        val o = readRoot(dir(ctx), name) ?: return null
        return try {
            if (o.optString("semesterId") != semesterId) throw IllegalArgumentException("sid mismatch")
            val arr = o.getJSONArray("classes")
            val out = ArrayList<AdminClass>(arr.length())
            for (i in 0 until arr.length()) {
                out += classFromJson(arr.getJSONObject(i))
            }
            Entry(out, o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, name).delete()
            null
        }
    }

    @Synchronized
    fun writeClassList(ctx: Context, semesterId: String, classes: List<AdminClass>) {
        val o = JSONObject()
            .put("semesterId", semesterId)
            .put("totalRows", classes.size)
            .put("classes", JSONArray().apply { classes.forEach { put(classToJson(it)) } })
        val d = dir(ctx)
        writeRoot(d, nameClassList(semesterId), o)
        pruneSemesters(d, MAX_SEMESTERS)
    }

    // ── 班级课表 ──

    fun readClassTimetable(ctx: Context, semesterId: String, classId: Long): Entry<ClassTimetable>? {
        val name = nameClassTimetable(semesterId, classId)
        val o = readRoot(dir(ctx), name) ?: return null
        return try {
            if (o.optString("semesterId") != semesterId) throw IllegalArgumentException("sid mismatch")
            Entry(timetableFromJson(o), o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, name).delete()
            null
        }
    }

    @Synchronized
    fun writeClassTimetable(ctx: Context, semesterId: String, timetable: ClassTimetable) {
        val d = dir(ctx)
        writeRoot(d, nameClassTimetable(semesterId, timetable.classId), timetableToJson(semesterId, timetable))
        pruneSemesters(d, MAX_SEMESTERS)
        pruneLru(d, "class_timetable_", MAX_CLASS_TIMETABLES)
    }

    // ── 教室字典 ──

    fun readBuildings(ctx: Context, campusId: String): Entry<List<BuildingInfo>>? {
        val name = nameBuildings(campusId)
        val o = readRoot(dir(ctx), name) ?: return null
        return try {
            if (o.optString("campusId") != campusId) throw IllegalArgumentException("campus mismatch")
            val arr = o.getJSONArray("buildings")
            val out = ArrayList<BuildingInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val x = arr.getJSONObject(i)
                out += BuildingInfo(x.optLong("id"), x.optString("name"), x.optString("code"))
            }
            Entry(out, o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, name).delete()
            null
        }
    }

    @Synchronized
    fun writeBuildings(ctx: Context, campusId: String, buildings: List<BuildingInfo>) {
        val o = JSONObject()
            .put("campusId", campusId)
            .put("buildings", JSONArray().apply {
                buildings.forEach {
                    put(JSONObject().put("id", it.id).put("name", it.name).put("code", it.code))
                }
            })
        writeRoot(dir(ctx), nameBuildings(campusId), o)
    }

    fun readRooms(ctx: Context, buildingId: Long): Entry<List<RoomInfo>>? {
        val name = nameRooms(buildingId)
        val o = readRoot(dir(ctx), name) ?: return null
        return try {
            if (o.optLong("buildingId") != buildingId) throw IllegalArgumentException("building mismatch")
            Entry(roomsFromJson(o.getJSONArray("rooms")), o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, name).delete()
            null
        }
    }

    @Synchronized
    fun writeRooms(ctx: Context, buildingId: Long, rooms: List<RoomInfo>) {
        writeRoot(
            dir(ctx), nameRooms(buildingId),
            JSONObject()
                .put("buildingId", buildingId)
                .put("rooms", roomsToJson(rooms)),
        )
    }

    // ── 教室占用 ──

    fun readRoomOccupancy(ctx: Context, semesterId: String, buildingId: Long): Entry<RoomOccupancy>? {
        val name = nameRoom(semesterId, buildingId)
        val o = readRoot(dir(ctx), name) ?: return null
        return try {
            if (o.optString("semesterId") != semesterId) throw IllegalArgumentException("sid mismatch")
            if (o.optLong("buildingId") != buildingId) throw IllegalArgumentException("building mismatch")
            Entry(occupancyFromJson(o), o.getLong("fetchedAt"))
        } catch (_: Exception) {
            file(ctx, name).delete()
            null
        }
    }

    @Synchronized
    fun writeRoomOccupancy(ctx: Context, semesterId: String, occupancy: RoomOccupancy) {
        val d = dir(ctx)
        writeRoot(d, nameRoom(semesterId, occupancy.buildingId), occupancyToJson(semesterId, occupancy))
        pruneSemesters(d, MAX_SEMESTERS)
        pruneLru(d, "room_${safeKey(semesterId)}_", MAX_ROOM_OCCUPANCY_PER_SEMESTER)
    }

    // ── 淘汰策略（internal 供 JVM 单测） ──

    /**
     * 最多保留 [keep] 个学期：从文件名解析 sid，按每个 sid 的最大 mtime 排序。
     * `semesters` / `current_week` / `search_view` / `buildings_…` / `rooms_…` 不参与。
     */
    internal fun pruneSemesters(dir: File, keep: Int = MAX_SEMESTERS) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") } ?: return
        val bySid = HashMap<String, MutableList<File>>()
        for (f in files) {
            val sid = semesterIdOf(f.name) ?: continue
            bySid.getOrPut(sid) { ArrayList() } += f
        }
        if (bySid.size <= keep) return
        val ranked = bySid.entries.sortedByDescending { entry ->
            entry.value.maxOfOrNull { it.lastModified() } ?: 0L
        }
        ranked.drop(keep).forEach { (_, list) -> list.forEach { runCatching { it.delete() } } }
    }

    internal fun pruneLru(dir: File, prefix: String, max: Int) {
        if (max < 0) return
        val files = dir.listFiles()?.filter {
            it.isFile && it.name.startsWith(prefix) && it.name.endsWith(".json")
        } ?: return
        if (files.size <= max) return
        files.sortedBy { it.lastModified() }
            .take(files.size - max)
            .forEach { runCatching { it.delete() } }
    }

    private fun semesterIdOf(name: String): String? {
        Regex("^class_list_(\\d+)\\.json$").find(name)?.let { return it.groupValues[1] }
        Regex("^class_timetable_(\\d+)_\\d+\\.json$").find(name)?.let { return it.groupValues[1] }
        Regex("^room_(\\d+)_\\d+\\.json$").find(name)?.let { return it.groupValues[1] }
        return null
    }

    // ── 原子读写 ──

    internal fun readRoot(dir: File, name: String): JSONObject? {
        val f = File(dir, "$name.json")
        if (!f.exists() || !f.isFile) return null
        return try {
            val o = JSONObject(f.readText())
            if (o.optInt("schemaVersion", -1) != SCHEMA_VERSION) {
                f.delete()
                return null
            }
            if (o.optLong("fetchedAt", 0L) <= 0L) {
                f.delete()
                return null
            }
            runCatching { f.setLastModified(System.currentTimeMillis()) }
            o
        } catch (_: Exception) {
            // JSON 损坏：删文件按未命中处理
            runCatching { f.delete() }
            null
        }
    }

    /** 写 `<name>.json.tmp` → fsync → rename；rename 失败删 tmp，保留旧文件。 */
    internal fun writeRoot(dir: File, name: String, obj: JSONObject): Boolean {
        val target = File(dir, "$name.json")
        val tmp = File(dir, "$name.json.tmp")
        return try {
            dir.mkdirs()
            obj.put("schemaVersion", SCHEMA_VERSION)
            if (obj.optLong("fetchedAt", 0L) <= 0L) obj.put("fetchedAt", System.currentTimeMillis())
            FileOutputStream(tmp).use { out ->
                out.write(obj.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (tmp.renameTo(target)) {
                true
            } else {
                runCatching { tmp.delete() }
                logW("rename 失败，保留旧缓存: ${target.name}")
                false
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            logW("缓存写入失败: ${target.name}: ${e.javaClass.simpleName}")
            false
        }
    }

    /** JVM 单测里 android.util.Log 是空壳；缓存写失败本来就不影响主流程，日志也必须 best-effort */
    private fun logW(message: String) {
        runCatching { Log.w("JwcxkPublicCache", message) }
    }

    private fun file(ctx: Context, name: String) = File(dir(ctx), "$name.json")

    // ── JSON ↔ 模型 ──

    internal fun classToJson(c: AdminClass): JSONObject = JSONObject()
        .put("id", c.id)
        .put("code", c.code)
        .put("nameZh", c.nameZh)
        .put("grade", c.grade)
        .put("stdCount", c.stdCount)
        // 不要写 JSONObject.NULL：Android 平台 org.json 的 optString 会把 JSON null
        // 回读成字面量 "null"，微专业班就会被当成有校区（campusId="null"）。
        // 空串在写入/读回两侧都是安全的「无值」标记。
        .put("campusId", c.campusId.orEmpty())
        .put("campusName", c.campusName)
        .put("departmentId", c.departmentId.orEmpty())
        .put("departmentName", c.departmentName)
        .put("majorName", c.majorName)
        .put("cultivateTypeName", c.cultivateTypeName)
        .put("stdTypeName", c.stdTypeName)

    internal fun classFromJson(o: JSONObject): AdminClass = AdminClass(
        id = o.optLong("id"),
        code = o.optString("code"),
        nameZh = o.optString("nameZh"),
        grade = o.optString("grade"),
        stdCount = o.optInt("stdCount"),
        campusId = optNullableText(o, "campusId"),
        campusName = o.optString("campusName"),
        departmentId = optNullableText(o, "departmentId"),
        departmentName = o.optString("departmentName"),
        majorName = o.optString("majorName"),
        cultivateTypeName = o.optString("cultivateTypeName"),
        stdTypeName = o.optString("stdTypeName"),
    )

    /**
     * 可空文本字段统一读取：
     *  - 缺少 / JSON null → null；
     *  - Android 平台 org.json 对 JSON null 的 optString 返回字面量 "null"，也归一为 null；
     *  - 空串 / 全空白 → null。
     * 这样旧版缓存（写 JSON null）和新版缓存（写空串）都能正确还原微专业班。
     */
    private fun optNullableText(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.optString(key, "").trim()
        return v.takeIf { it.isNotEmpty() && it != "null" }
    }

    private fun timetableToJson(semesterId: String, t: ClassTimetable): JSONObject = JSONObject()
        .put("semesterId", semesterId)
        .put("classId", t.classId)
        .put("classCode", t.classCode)
        .put("className", t.className)
        .put("rowCount", t.rowCount)
        .put("entryCount", t.entryCount)
        .put("parseErrors", t.parseErrors)
        .put("sessions", JSONArray().apply { t.sessions.forEach { put(sessionToJson(it)) } })
        .put("unscheduled", JSONArray().apply {
            t.unscheduled.forEach {
                put(
                    JSONObject()
                        .put("lessonId", it.lessonId)
                        .put("name", it.name)
                        .put("teachingClassName", it.teachingClassName)
                        .put("teachers", it.teachers),
                )
            }
        })
        .put("lessonInfo", JSONObject().apply {
            t.lessonInfo.forEach { (id, info) ->
                put(id, JSONObject()
                    .put("courseCode", info.courseCode)
                    .put("teachingClassName", info.teachingClassName)
                    .put("credits", info.credits ?: JSONObject.NULL))
            }
        })

    private fun timetableFromJson(o: JSONObject): ClassTimetable {
        val sessions = ArrayList<CourseSession>()
        o.optJSONArray("sessions")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { sessions += sessionFromJson(it) }
            }
        }
        val unscheduled = ArrayList<UnscheduledLesson>()
        o.optJSONArray("unscheduled")?.let { arr ->
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                unscheduled += UnscheduledLesson(
                    lessonId = x.optString("lessonId"),
                    name = x.optString("name"),
                    teachingClassName = x.optString("teachingClassName"),
                    teachers = x.optString("teachers"),
                )
            }
        }
        val info = LinkedHashMap<String, LessonInfo>()
        o.optJSONObject("lessonInfo")?.let { obj ->
            obj.keys().forEach { key ->
                val x = obj.optJSONObject(key) ?: return@forEach
                info[key] = LessonInfo(
                    courseCode = x.optString("courseCode"),
                    teachingClassName = x.optString("teachingClassName"),
                    credits = if (x.has("credits") && !x.isNull("credits")) x.optDouble("credits") else null,
                )
            }
        }
        return ClassTimetable(
            classId = o.optLong("classId"),
            classCode = o.optString("classCode"),
            className = o.optString("className"),
            sessions = sessions,
            unscheduled = unscheduled,
            lessonInfo = info,
            rowCount = o.optInt("rowCount"),
            entryCount = o.optInt("entryCount"),
            parseErrors = o.optInt("parseErrors"),
            maxPeriod = o.optInt("maxPeriod", 15),
        )
    }

    private fun sessionToJson(s: CourseSession): JSONObject = JSONObject()
        .put("lessonId", s.lessonId)
        .put("name", s.name)
        .put("dayOfWeek", s.dayOfWeek)
        .put("startPeriod", s.startPeriod)
        .put("spanPeriods", s.spanPeriods)
        .put("weekStart", s.weekStart)
        .put("weekEnd", s.weekEnd)
        .put("startTime", s.startTime)
        .put("endTime", s.endTime)
        .put("campus", s.campus)
        .put("room", s.room)
        .put("teacher", s.teacher)
        .put("weeks", JSONArray().apply { s.weeks.sorted().forEach { put(it) } })

    private fun sessionFromJson(o: JSONObject): CourseSession {
        val weekStart = o.optInt("weekStart", 1)
        val weekEnd = o.optInt("weekEnd", weekStart)
        val weeks = LinkedHashSet<Int>()
        o.optJSONArray("weeks")?.let { arr ->
            for (i in 0 until arr.length()) weeks += arr.optInt(i)
        }
        return CourseSession(
            lessonId = o.optString("lessonId"),
            name = o.optString("name"),
            dayOfWeek = o.optInt("dayOfWeek", 1),
            startPeriod = o.optInt("startPeriod", 1),
            spanPeriods = o.optInt("spanPeriods", 1).coerceAtLeast(1),
            weekStart = weekStart,
            weekEnd = weekEnd,
            startTime = o.optString("startTime"),
            endTime = o.optString("endTime"),
            campus = o.optString("campus"),
            room = o.optString("room"),
            teacher = o.optString("teacher"),
            weeks = if (weeks.isNotEmpty()) weeks else (weekStart..weekEnd).toSet(),
        )
    }

    private fun roomsToJson(rooms: List<RoomInfo>): JSONArray = JSONArray().apply {
        rooms.forEach {
            put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("floor", it.floor)
                    .put("seats", it.seats)
                    .put("virtual", it.virtual),
            )
        }
    }

    private fun roomsFromJson(arr: JSONArray): List<RoomInfo> {
        val out = ArrayList<RoomInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val x = arr.optJSONObject(i) ?: continue
            out += RoomInfo(
                id = x.optLong("id"),
                name = x.optString("name"),
                floor = x.optInt("floor"),
                seats = x.optInt("seats"),
                virtual = x.optBoolean("virtual"),
            )
        }
        return out
    }

    private fun occupancyToJson(semesterId: String, occ: RoomOccupancy): JSONObject = JSONObject()
        .put("semesterId", semesterId)
        .put("buildingId", occ.buildingId)
        .put("buildingName", occ.buildingName)
        .put("rowCount", occ.rowCount)
        .put("entryCount", occ.entryCount)
        .put("unmatchedEntries", occ.unmatchedEntries)
        .put("parseErrors", occ.parseErrors)
        .put("onlineOrOtherCount", occ.onlineOrOtherCount)
        .put("rooms", roomsToJson(occ.rooms))
        .put("entries", JSONArray().apply {
            occ.entries.forEach {
                put(
                    JSONObject()
                        .put("room", it.room)
                        .put("day", it.day)
                        .put("start", it.start)
                        .put("end", it.end)
                        .put("weeks", JSONArray().apply { it.weeks.sorted().forEach { w -> put(w) } })
                        .put("lessonId", it.lessonId)
                        .put("courseName", it.courseName)
                        .put("teachers", it.teachers)
                        .put("teachingClassName", it.teachingClassName)
                        .put("group", it.group ?: JSONObject.NULL),
                )
            }
        })

    private fun occupancyFromJson(o: JSONObject): RoomOccupancy {
        val entries = ArrayList<RoomEntry>()
        o.optJSONArray("entries")?.let { arr ->
            for (i in 0 until arr.length()) {
                val x = arr.optJSONObject(i) ?: continue
                val weeks = java.util.TreeSet<Int>()
                x.optJSONArray("weeks")?.let { wa ->
                    for (j in 0 until wa.length()) weeks += wa.optInt(j)
                }
                entries += RoomEntry(
                    room = x.optString("room"),
                    day = x.optInt("day"),
                    start = x.optInt("start"),
                    end = x.optInt("end"),
                    weeks = weeks,
                    lessonId = x.optString("lessonId"),
                    courseName = x.optString("courseName"),
                    teachers = x.optString("teachers"),
                    teachingClassName = x.optString("teachingClassName"),
                    group = if (x.has("group") && !x.isNull("group")) x.optInt("group") else null,
                )
            }
        }
        return RoomOccupancy(
            buildingId = o.optLong("buildingId"),
            buildingName = o.optString("buildingName"),
            rooms = roomsFromJson(o.optJSONArray("rooms") ?: JSONArray()),
            entries = entries,
            rowCount = o.optInt("rowCount"),
            entryCount = o.optInt("entryCount"),
            unmatchedEntries = o.optInt("unmatchedEntries"),
            parseErrors = o.optInt("parseErrors"),
            onlineOrOtherCount = o.optInt("onlineOrOtherCount"),
            maxPeriod = o.optInt("maxPeriod", 15),
        )
    }
}
