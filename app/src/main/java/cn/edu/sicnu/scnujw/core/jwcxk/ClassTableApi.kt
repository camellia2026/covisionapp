package cn.edu.sicnu.scnujw.core.jwcxk

import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.AuthGuard
import cn.edu.sicnu.scnujw.core.auth.AuthSystem
import cn.edu.sicnu.scnujw.core.auth.CasTicketClient
import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Duration

/**
 * 全校班级课表 / 教室占用 API（`design/class_table_plan.md` §6）。
 *
 * 链路：
 *  - 学期：`GET /student/for-std/course-table` + `GET /student/home/get-current-teach-week`
 *  - 班级列表：`/student/for-student/adminclass-course-table/semester/{sid}/search`（1000/页）
 *  - 班级课表 / 教室占用：`/student/for-std/lesson-search/semester/{sid}/search/{searchId}`
 *    - `adminClassAssoc` / `buildingAssoc` **大小写敏感**
 *    - 行数守卫：单班 >200、单楼 >6000 立即拒绝（参数被忽略时会返回 7,391 行）
 *
 * 所有公共方法入口先 `AuthGuard.ensure(JWCXK)`；302/401 从
 * [JwcxkClient.fetchJsonAuthorized] 抛 [JwcxkClient.JwcxkSessionExpiredException]，
 * 这里再转成 [AuthGuard.AuthExpiredException]，让 `dataIssueOf` 归到 AUTH_EXPIRED。
 */
object ClassTableApi {

    private const val ORIGIN = "https://jwcxk.sicnu.edu.cn"
    private const val ROUTE_COURSE_TABLE = "/student/for-std/course-table"
    private const val ROUTE_LESSON_SEARCH = "/student/for-std/lesson-search"
    private const val ROUTE_CLASS_LIST =
        "/student/for-student/adminclass-course-table/semester/%s/search"
    private const val ASSEMBLE_FIELDS =
        "course.nameZh,course.code,teacherAssignmentList,scheduleText"

    /**
     * 入口 302 解析失败时的兜底 searchId（ask 事实 #4 的当前值）。
     * 只作兜底：成功解析后写 `search_view.json`；请求 404/500 时仍会重新解析入口。
     */
    private const val FALLBACK_SEARCH_ID = "260392"

    /** 单班教学班数实测最大 43；200 是「参数没生效、返回全校 7,391」的硬保险 */
    const val MAX_CLASS_LESSON_ROWS = 200

    /** 单楼实测最大 1,978；6,000 是「buildingAssoc 被忽略、返回全校」的硬保险 */
    const val MAX_BUILDING_LESSON_ROWS = 6_000

    private const val CLASS_LIST_PAGE_SIZE = 1_000
    private const val CLASS_LIST_FALLBACK_PAGE_SIZE = 500
    private const val LESSON_PAGE_SIZE = 8_000

    /** 1.75 MB 班级列表 / 4 MB 教室占用：20s 默认 read timeout 不够 */
    private val client by lazy {
        SessionManager.client.newBuilder()
            .readTimeout(Duration.ofSeconds(60))
            .build()
    }

    // ── 学期 + 当前周 ──

    suspend fun fetchSemesterBundle(): SemesterBundle = withAuth {
        withContext(Dispatchers.IO) {
            val options = fetchSemestersBlocking()
            val current = try {
                fetchCurrentWeekBlocking()
            } catch (e: JwcxkClient.JwcxkSessionExpiredException) {
                throw e
            } catch (e: AuthGuard.AuthExpiredException) {
                throw e
            } catch (e: AuthGuard.InteractiveAuthRequired) {
                throw e
            } catch (e: Exception) {
                // 契约：当前周失败不阻塞页面，默认第 1 周；学期仍按 option 的第一个
                Log.w("ClassTable", "get-current-teach-week 失败: ${e.javaClass.simpleName}")
                CurrentWeek("", 1)
            }
            SemesterBundle(options, current.semesterName, current.weekIndex)
        }
    }

    suspend fun fetchSemesters(): List<SemesterOption> = withAuth {
        withContext(Dispatchers.IO) { fetchSemestersBlocking() }
    }

    suspend fun fetchCurrentWeek(): CurrentWeek = withAuth {
        withContext(Dispatchers.IO) { fetchCurrentWeekBlocking() }
    }

    private suspend fun fetchSemestersBlocking(): List<SemesterOption> {
        val html = JwcxkClient.fetchJsonAuthorized(ROUTE_COURSE_TABLE, client)
        val options = ClassTableParser.parseSemesterOptions(html)
        if (options.isEmpty()) {
            throw NoSemesterException("course-table 页没有解析到学期 option")
        }
        return options
    }

    private suspend fun fetchCurrentWeekBlocking(): CurrentWeek {
        val json = JwcxkClient.fetchJsonAuthorized(JwcxkClient.API_CURRENT_WEEK, client)
        return ClassTableParser.parseCurrentWeek(json)
    }

    // ── 班级列表 ──

    suspend fun fetchClassList(semesterId: String): ClassListPage = withAuth {
        withContext(Dispatchers.IO) {
            try {
                fetchClassListWithPageSize(semesterId, CLASS_LIST_PAGE_SIZE)
            } catch (e: JwcxkClient.JwcxkHttpException) {
                // 单页命中 >1000 个 adminclass id 会 500 ORA-01795：回退 500 行/页重拉一次
                if (e.code == 500 && e.body.contains("ORA-01795")) {
                    Log.w("ClassTable", "班级列表 1000/页触发 ORA-01795，回退 500/页")
                    fetchClassListWithPageSize(semesterId, CLASS_LIST_FALLBACK_PAGE_SIZE)
                } else {
                    throw e
                }
            }
        }
    }

    private suspend fun fetchClassListWithPageSize(
        semesterId: String,
        pageSize: Int,
    ): ClassListPage {
        val first = fetchClassListPage(semesterId, 1, pageSize)
        if (first.totalRows > 10_000 || first.totalPages > 10) {
            throw IllegalStateException(
                "班级列表分页异常: totalRows=${first.totalRows}, totalPages=${first.totalPages}"
            )
        }
        val all = ArrayList<AdminClass>(first.totalRows.coerceAtLeast(first.classes.size))
        all += first.classes
        for (page in 2..first.totalPages) {
            all += fetchClassListPage(semesterId, page, pageSize).classes
        }
        val unique = all.distinctBy { it.id }
        if (all.size != first.totalRows || unique.size != first.totalRows) {
            throw IllegalStateException(
                "班级列表分页校验失败: rows=${all.size}, unique=${unique.size}, " +
                    "totalRows=${first.totalRows}"
            )
        }
        return ClassListPage(unique, first.totalRows, first.totalPages)
    }

    private suspend fun fetchClassListPage(
        semesterId: String,
        page: Int,
        pageSize: Int,
    ): ClassListPage {
        val path = ROUTE_CLASS_LIST.format(semesterId) +
            "?queryPage__=$page,$pageSize&sort__=code,asc"
        return ClassTableParser.parseClassList(
            JwcxkClient.fetchJsonAuthorized(path, client)
        )
    }

    // ── searchId ──

    /**
     * `GET /student/for-std/lesson-search` → 302 `Location: /student/for-std/lesson-search/index/{searchId}`。
     * 若入口直接 200（已落地），从 HTML 里扫同一个路径。**不硬编码 searchId。**
     */
    suspend fun resolveSearchId(): String = withAuth {
        withContext(Dispatchers.IO) { resolveSearchIdBlocking() }
    }

    private fun resolveSearchIdBlocking(): String {
        return try {
            resolveSearchIdFromEntry()
        } catch (e: JwcxkClient.JwcxkSessionExpiredException) {
            throw e
        } catch (e: Exception) {
            Log.w(
                "ClassTable",
                "lesson-search 入口解析失败（${e.javaClass.simpleName}），回退 searchId $FALLBACK_SEARCH_ID",
            )
            FALLBACK_SEARCH_ID
        }
    }

    private fun resolveSearchIdFromEntry(): String {
        val resp = client.newCall(
            Request.Builder()
                .url("$ORIGIN$ROUTE_LESSON_SEARCH")
                .header("User-Agent", CasTicketClient.UA)
                .build()
        ).execute()
        return resp.use { r ->
            if (r.code == 401) {
                throw JwcxkClient.JwcxkSessionExpiredException("jwcxk 会话已失效（HTTP 401）")
            }
            val location = r.header("Location").orEmpty()
            if (r.code == 302) {
                searchIdIn(location)?.let { return it }
                if (location.contains("/student/login") || location.contains("authserver")) {
                    throw JwcxkClient.JwcxkSessionExpiredException("lesson-search 入口跳到登录页")
                }
                throw JwcxkClient.JwcxkHttpException(302, ROUTE_LESSON_SEARCH, location)
            }
            val body = r.body?.string().orEmpty()
            if (r.code != 200) {
                throw JwcxkClient.JwcxkHttpException(r.code, ROUTE_LESSON_SEARCH, body)
            }
            searchIdIn(body)
                ?: throw IllegalStateException("lesson-search 入口未解析到 searchId")
        }
    }

    private fun searchIdIn(text: String): String? =
        Regex("/lesson-search/index/(\\d+)").find(text)?.groupValues?.get(1)

    // ── 班级课表 / 教室占用 ──

    /**
     * 单班课表：`adminClassAssoc`（**大写 C**）。一次请求返回该班全部教学班。
     * 失败时若 HTTP 404/500，视为 searchId 失效：重解析一次再试。
     */
    suspend fun fetchClassTimetable(
        semesterId: String,
        classId: Long,
        cachedSearchId: String? = null,
    ): LessonRowsResult = withAuth {
        withContext(Dispatchers.IO) {
            var searchId = cachedSearchId?.takeIf { it.isNotBlank() }
                ?: resolveSearchIdBlocking()
            val page = try {
                fetchLessonRows(
                    semesterId = semesterId,
                    searchId = searchId,
                    filterName = "adminClassAssoc",
                    filterValue = classId.toString(),
                    maxRows = MAX_CLASS_LESSON_ROWS,
                )
            } catch (e: JwcxkClient.JwcxkHttpException) {
                if (e.code == 404 || e.code == 500) {
                    Log.w("ClassTable", "班级课表 searchId=$searchId 失效（HTTP ${e.code}），重解析")
                    searchId = resolveSearchIdBlocking()
                    fetchLessonRows(
                        semesterId = semesterId,
                        searchId = searchId,
                        filterName = "adminClassAssoc",
                        filterValue = classId.toString(),
                        maxRows = MAX_CLASS_LESSON_ROWS,
                    )
                } else {
                    throw e
                }
            }
            LessonRowsResult(page.rows, page.totalRows, searchId)
        }
    }

    /**
     * 单楼教室占用：`buildingAssoc`（**不是 buildings**）。
     * 行数守卫 6,000；404/500 时重解析 searchId 一次。
     */
    suspend fun fetchRoomLessonRows(
        semesterId: String,
        buildingId: Long,
        cachedSearchId: String? = null,
    ): LessonRowsResult = withAuth {
        withContext(Dispatchers.IO) {
            var searchId = cachedSearchId?.takeIf { it.isNotBlank() }
                ?: resolveSearchIdBlocking()
            val page = try {
                fetchLessonRows(
                    semesterId = semesterId,
                    searchId = searchId,
                    filterName = "buildingAssoc",
                    filterValue = buildingId.toString(),
                    maxRows = MAX_BUILDING_LESSON_ROWS,
                )
            } catch (e: JwcxkClient.JwcxkHttpException) {
                if (e.code == 404 || e.code == 500) {
                    Log.w("ClassTable", "教室占用 searchId=$searchId 失效（HTTP ${e.code}），重解析")
                    searchId = resolveSearchIdBlocking()
                    fetchLessonRows(
                        semesterId = semesterId,
                        searchId = searchId,
                        filterName = "buildingAssoc",
                        filterValue = buildingId.toString(),
                        maxRows = MAX_BUILDING_LESSON_ROWS,
                    )
                } else {
                    throw e
                }
            }
            LessonRowsResult(page.rows, page.totalRows, searchId)
        }
    }

    private suspend fun fetchLessonRows(
        semesterId: String,
        searchId: String,
        filterName: String,
        filterValue: String,
        maxRows: Int,
    ): LessonSearchPage {
        val all = ArrayList<LessonRow>()
        var totalRows = 0
        var totalPages = 1
        var page = 1
        while (page <= totalPages) {
            val path = "/student/for-std/lesson-search/semester/$semesterId/search/$searchId" +
                "?bizTypeAssoc=2&queryPage__=$page,$LESSON_PAGE_SIZE" +
                "&$filterName=$filterValue&assembleFields=$ASSEMBLE_FIELDS"
            val body = JwcxkClient.fetchJsonAuthorized(path, client)
            if (page == 1) {
                // 参数没生效时先按 totalRows 拒绝，避免把 7,391 行全校数据建成对象图
                val peek = ClassTableParser.peekTotalRows(body)
                if (peek != null && peek > maxRows) {
                    throw FilterNotAppliedException(
                        "过滤参数 $filterName 未生效：totalRows=$peek（上限 $maxRows）, path=$path"
                    )
                }
            }
            val parsed = ClassTableParser.parseLessonSearch(body)
            if (page == 1) {
                totalRows = parsed.totalRows
                totalPages = parsed.totalPages.coerceAtLeast(1)
                if (totalRows > maxRows || parsed.rows.size > maxRows) {
                    throw FilterNotAppliedException(
                        "过滤参数 $filterName 未生效：totalRows=$totalRows（上限 $maxRows）"
                    )
                }
                if (totalPages > 6) {
                    throw FilterNotAppliedException(
                        "过滤参数 $filterName 未生效：totalPages=$totalPages"
                    )
                }
            }
            all += parsed.rows
            page++
        }
        if (all.size != totalRows) {
            throw IllegalStateException(
                "lesson-search 分页行数不符: rows=${all.size}, totalRows=$totalRows"
            )
        }
        return LessonSearchPage(all, totalRows)
    }

    // ── 教室字典 ──

    suspend fun fetchBuildings(campusId: String): List<BuildingInfo> = withAuth {
        withContext(Dispatchers.IO) {
            val path = "${JwcxkClient.API_ROOM_BUILDINGS}?campusId=$campusId&hasDataPermission=false"
            ClassTableParser.parseBuildings(JwcxkClient.fetchJsonAuthorized(path, client))
        }
    }

    suspend fun fetchRooms(buildingId: Long): List<RoomInfo> = withAuth {
        withContext(Dispatchers.IO) {
            val path = "${JwcxkClient.API_ROOM_ROOMS}?buildingId=$buildingId" +
                "&hasDataPermission=false&hasUsableDepartPermission=false"
            ClassTableParser.parseRooms(JwcxkClient.fetchJsonAuthorized(path, client))
        }
    }

    // ── 鉴权包装 ──

    private suspend fun <T> withAuth(block: suspend () -> T): T {
        AuthGuard.ensure(AuthSystem.JWCXK)
        // 302/401 由 JwcxkClient 抛 JwcxkSessionExpiredException（AuthExpiredException 子类），
        // 原样上抛；dataIssueOf 会归到 AUTH_EXPIRED。
        return block()
    }
}
