package cn.edu.sicnu.scnujw.core.ai.skill

import android.content.Context
import cn.edu.sicnu.scnujw.core.ai.ToolResult
import cn.edu.sicnu.scnujw.core.ai.prop
import cn.edu.sicnu.scnujw.core.calendar.AcademicCalendarRepository
import cn.edu.sicnu.scnujw.core.jw.ExamParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jwcxk.FreeListParam
import cn.edu.sicnu.scnujw.core.jwcxk.JwcxkClient
import cn.edu.sicnu.scnujw.core.jwcxk.RoomFreeCatalog
import cn.edu.sicnu.scnujw.core.pickup.LocalCodes
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicStatusRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 技能包（2.2.3，2.2.15 整份重写）。
 *
 * 每个包 = 关键词 + 工具 + 一段领域提示词。
 *
 * ## 这一版改了什么
 *
 * 2.2.3 起这个文件只被「加东西」，没有被重新读过一遍。积累下来的问题：
 *  - 五处参数声明与实现不符（声明了 `weekday` 但处理器只读 `campus`/`date`；
 *    `add_course` 读了未声明的 `campus`；频道写工具要一个搜不到的 `channelId`…）；
 *  - **考试根本没有技能** —— `AiSources.exams` 写好了但没有任何调用点，
 *    而「学校信息」把「考试安排」当关键词，「我什么时候考试」会被路由到空数据；
 *  - 文件头的「写工具集中在 courses / todo 两个包里」从 2.2.9 起就是错的；
 *  - 注释写「九个技能」，注册表实际 10 条。
 *
 * 现在 13 条：新增 `exam`（考试）、`notice`（频道通知）、`pickup`（取件码）。
 * 写工具仍然只在明确允许的三类：**本地课程、今日待办、QQ 频道** ——
 * 落盘一律走 `AiAction.apply` 与用户逐项确认。
 *
 * ## 隐私边界（改这个文件前先看）
 *
 * 读工具只读**本机已有**的数据（缓存、本地存储）或学生自己的账号数据。
 * 不读别人的东西，不上传任何东西。唯一的联网读是图书馆座位与空闲教室，
 * 它们本来就是学生自己的账号在查自己的学校服务。
 */
object SkillPacks {

    /**
     * 读工具执行时需要的东西：Context 在包外传，避免把 Android 依赖写进纯逻辑的注册表。
     *
     * 允许为 null：路由与工具声明是纯数据，JVM 单测只要「建一份技能表」时不必造一个
     * Android Context（真跑工具时才会有非空断言）。
     */
    class Tools(private val ctx: Context?) {

        private fun requireCtx(): Context = ctx ?: error("工具执行需要一个 Android Context")

        fun listCourses(): ToolResult {
            val ctx = requireCtx()
            val rows = AiSources.courses(ctx)
            if (rows.isEmpty()) {
                return AiSources.miss("课表", "让学生打开课表页加载一次，或在课表页下拉刷新。")
            }
            val week = AiSources.currentWeek(ctx)
            return ToolResult.ok(
                JSONObject()
                    .put("currentWeek", week ?: JSONObject.NULL)
                    .put("count", rows.size)
                    .put("courses", org.json.JSONArray().also { arr ->
                        rows.forEach { r ->
                            arr.put(
                                JSONObject()
                                    .put("id", r.id)
                                    .put("name", r.name)
                                    .put("weekday", r.weekday)
                                    .put("startSection", r.startPeriod)
                                    .put("endSection", r.endPeriod)
                                    .put("weeks", r.weeks)
                                    .put("location", r.room)
                                    .put("teacher", r.teacher)
                                    .put("local", r.local),
                            )
                        }
                    })
                    .toString(),
            )
        }

        fun listTodos(): ToolResult {
            val rows = AiSources.todos(requireCtx())
            if (rows.isEmpty()) return ToolResult.ok("""{"count":0,"todos":[],"note":"近 14 天没有未完成的待办。"}""")
            return ToolResult.ok(AiSources.todoJson(rows))
        }

        fun readAcademics(): ToolResult {
            val ctx = requireCtx()
            // 「读不到」分两种（2.2.18）：缓存真的没有，还是有页面但解析不出学分模块。
            // 前一种是用户点一下就好，后一种是解析要改 —— 混成一句会让人白点很多次。
            val a = AiSources.academics(ctx) ?: return AiSources.miss(
                "成绩",
                "让学生打开一次「成绩」页，成绩出来之后再问。",
            )
            val rows = a.rows.takeLast(120).map { r ->
                JSONObject()
                    .put("term", r.termLabel)
                    .put("name", r.name)
                    .put("credit", r.credit)
                    .put("score", r.scoreText)
                    .put("gpa", r.gpa ?: JSONObject.NULL)
                    .put("category", r.category)
            }
            val attentions = a.rows.filter { r -> (r.gpa ?: 0.0) <= 0.0 }.take(20).map { r ->
                JSONObject().put("name", r.name).put("credit", r.credit).put("score", r.scoreText)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("gpa", a.gpa ?: JSONObject.NULL)
                    .put("scoredCourses", a.scoredCourses)
                    .put("earnedCredits", a.earnedCredits ?: JSONObject.NULL)
                    .put("requiredCredits", a.requiredCredits ?: JSONObject.NULL)
                    .put("failOrRetake", org.json.JSONArray(attentions))
                    .put("courses", org.json.JSONArray(rows))
                    // 2.2.18：学分那一半来自学习进度页，成绩那一半来自成绩页。
                    // 有 `learn` 时才有「最低学分要求」这种教务口径的数字，没有就只有
                    // 成绩页能算出来的「已获学分」。让模型能分清这两件事。
                    .put("creditSource", if (a.learn != null) "教务学习进度页" else "成绩页按学分累加")
                    .put("note", "数据来自本机缓存，可能不是最新的；要最新请让学生打开成绩页刷新。")
                    .toString(),
            )
        }

        fun readPlan(): ToolResult {
            val p = AiSources.plan(requireCtx()) ?: return AiSources.miss(
                "培养方案", "让学生打开「培养计划」页一次，页面出数字之后再问。",
            )
            val modules = p.modules.map { m ->
                JSONObject()
                    .put("name", m.name)
                    .put("shortLabel", m.shortLabel)
                    .put("required", m.required)
                    .put("earned", m.earned)
                    .put("inProgress", m.inProgress)
                    .put("remaining", m.remaining)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("major", p.scheme.major)
                    .put("college", p.scheme.college)
                    .put("grade", p.scheme.grade)
                    .put("totalMinCredits", p.scheme.totalMinCredits)
                    // 2.2.18：这份数字的来源。不是「教务」时必须让模型说明，
                    // 否则用户会以为「还差 12 学分」是教务给出的结论。
                    .put("source", p.source)
                    .put("modules", org.json.JSONArray(modules))
                    .toString(),
            )
        }

        fun readPlanSemester(semester: Int): ToolResult {
            val p = AiSources.plan(requireCtx()) ?: return AiSources.miss(
                "培养方案", "让学生打开「培养计划」页一次。",
            )
            if (semester !in 1..8) return ToolResult.fail("""{"ok":false,"error":"semester 必须是 1-8 的整数"}""")
            val courses = p.scheme.courses.filter { it.semester == semester }.map { c ->
                JSONObject()
                    .put("name", c.name)
                    .put("credits", c.credits)
                    .put("category", c.categoryCode)
                    .put("core", c.isCore)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("semester", semester)
                    .put("courses", org.json.JSONArray(courses))
                    .toString(),
            )
        }

        fun searchCompetitions(args: JSONObject): ToolResult {
            val rows = AiSources.competitions(
                requireCtx(),
                query = args.optString("query").takeIf { it.isNotBlank() },
                level = args.optString("level").takeIf { it.isNotBlank() },
                subject = args.optString("subject").takeIf { it.isNotBlank() },
                limit = args.optInt("limit", 8),
            )
            val arr = rows.map { c ->
                JSONObject()
                    .put("name", c.name)
                    .put("level", c.level)
                    .put("organizer", c.organizer)
                    .put("summary", c.summary)
                    .put("registerStart", c.registration?.start ?: JSONObject.NULL)
                    .put("registerEnd", c.registration?.end ?: JSONObject.NULL)
                    .put("subjects", org.json.JSONArray(c.subjects))
            }
            return ToolResult.ok(JSONObject().put("count", arr.size).put("competitions", org.json.JSONArray(arr)).toString())
        }

        fun mySchoolProfile(): ToolResult {
            val p = AiSources.schoolProfile(requireCtx()) ?: return AiSources.miss(
                "学业档案", "让学生打开「培养计划」或「我的」页一次。",
            )
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("college", p.college)
                    .put("major", p.major)
                    .put("grade", p.grade)
                    .toString(),
            )
        }

        /**
         * 校历（2.2.19 重做）。
         *
         * ## 之前为什么「查不到校历」
         *
         * 2.2.15 起这个工具只回 `semester / week / phase / startDate` 四个字段，
         * 而且**今天不在学期内就直接 fail**（"可能在假期"）。于是：
         *  - 问「什么时候放寒假」→ 工具里根本没有放假日期；
         *  - 寒暑假期间问「什么时候开学」→ 工具直接报错；
         *  - 两者都只剩模型自己的常识，答案要么空要么编。
         *
         * 校历数据其实一直在（`assets/calendar/academic_calendar.json`，
         * 与「校历」页同一个源），只是没被这个工具读出来。
         *
         * ## 现在回什么
         *
         * 整份校历：每个学期的起止日期、周数、各阶段（教学/复习/寒暑假）、
         * 以及学校写下的每一条说明（放假日期、报到日期、下一学年开学日期都在这）。
         * 再附上「今天」与「现在第几周」（不在学期内就如实说）。
         *
         * 一次性全给是为了让模型能回答**任意**时间类问题（哪天开学、寒假多长、
         * 第 19 周是什么），而不是我们预先猜它要问什么。
         */
        fun readCalendar(): ToolResult {
            val ctx = requireCtx()
            val today = LocalDate.now()
            val cal = runCatching { AcademicCalendarRepository.load(ctx) }.getOrNull()
            if (cal == null) {
                return ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", "本机没有可读的校历数据（内置文件损坏），让用户到「校历」页确认一下。")
                        .toString(),
                )
            }

            val semesters = JSONArray()
            cal.semesters.forEach { sem ->
                val phases = JSONArray()
                sem.phases.forEach { ph ->
                    phases.put(
                        JSONObject()
                            .put("fromWeek", ph.fromWeek)
                            .put("toWeek", ph.toWeek)
                            .put("label", ph.label),
                    )
                }
                // 起止日期是模型最需要的东西：只给 startDate + weekCount，
                // 让它自己算「1 月 24 日放假」很容易算错一天。
                val end = sem.startDate.plusWeeks(sem.weekCount.toLong()).minusDays(1)
                semesters.put(
                    JSONObject()
                        .put("id", sem.id)
                        .put("name", sem.fullName.ifBlank { sem.name })
                        .put("startDate", sem.startDate.toString())
                        .put("endDate", end?.toString() ?: JSONObject.NULL)
                        .put("weekCount", sem.weekCount)
                        .put("phases", phases)
                        .put("notes", JSONArray(sem.notes)),
                )
            }

            val currentSemester = cal.semesters.firstOrNull { it.weekOf(today) != null }
            val week = currentSemester?.weekOf(today)
            val obj = JSONObject()
                .put("ok", true)
                .put("source", cal.source)
                .put("updatedAt", cal.updatedAt)
                .put("today", today.toString())
                .put("semesters", semesters)
                .put("generalNotes", JSONArray(cal.notes))
            if (currentSemester != null && week != null) {
                obj.put("currentSemester", currentSemester.fullName.ifBlank { currentSemester.name })
                obj.put("currentWeek", week)
                obj.put("currentPhase", currentSemester.phaseOf(week))
            } else {
                // 假期里也要能答「什么时候开学」—— 所以这里不是错误，是一个事实。
                obj.put("duringBreak", true)
                obj.put(
                    "breakHint",
                    "今天（" + today + "）不在任何学期的教学周内，按校历是假期。" +
                        "开学日期见 semesters 里下一个学期的 startDate 与 notes。",
                )
            }
            return ToolResult.ok(obj.toString())
        }

        /**
         * QQ 频道的两个读工具（2.2.9）。
         *
         * 都要求**先授权**：`QqChannelStore` 里没有 token 时直接返回「请先在 QQ 频道页授权」，
         * 不伪造结果。写工具不在这里 —— 它们只有声明，执行在 `AiAction.apply`。
         */
        suspend fun searchChannel(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val token = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore.loadToken(ctx)
                ?: return ToolResult.fail(
                    """{"ok":false,"error":"还没有授权 QQ 频道。请先打开「QQ 频道」页完成一次设备码授权。"}""",
                )
            val query = args.optString("query").trim().take(80)
            if (query.isEmpty()) return ToolResult.fail("""{"ok":false,"error":"query 不能为空。"}""")
            return runCatching {
                val guilds = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listMyGuilds(token)
                val wanted = args.optString("guildId").trim()
                val guild = guilds.firstOrNull { it.id == wanted } ?: guilds.firstOrNull()
                    ?: return ToolResult.fail("""{"ok":false,"error":"这个 QQ 授权下没有可访问的频道。"}""")
                val posts = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.search(token, guild.id, query)
                ToolResult.ok(
                    JSONObject()
                        .put("ok", true)
                        .put("guildId", guild.id)
                        .put("guild", guild.name)
                        .put("count", posts.size)
                        .put(
                            "posts",
                            org.json.JSONArray().also { arr ->
                                posts.take(20).forEach { post ->
                                    arr.put(
                                        JSONObject()
                                            .put("feedId", post.feedId)
                                            .put("title", post.title)
                                            .put("channel", post.channel)
                                            // 2.2.15：写工具必须要 channelId，而这里以前只给频道名，
                                            // 模型只能猜一个 id 出来。搜索结果本身有它所属的子频道，补上。
                                            .put("channelId", post.channelId)
                                            .put("time", post.time)
                                            .put("excerpt", post.excerpt.take(200)),
                                    )
                                }
                            },
                        )
                        .toString(),
                )
            }.getOrElse { e ->
                ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", (e.message ?: "频道查询失败").replace("\"", "'"))
                        .toString(),
                )
            }
        }

        suspend fun readChannelPost(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val token = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore.loadToken(ctx)
                ?: return ToolResult.fail(
                    """{"ok":false,"error":"还没有授权 QQ 频道。请先打开「QQ 频道」页完成一次设备码授权。"}""",
                )
            val feedId = args.optString("feedId").trim()
            if (feedId.isEmpty()) return ToolResult.fail("""{"ok":false,"error":"feedId 不能为空。"}""")
            return runCatching {
                val guilds = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listMyGuilds(token)
                val wantedGuild = args.optString("guildId").trim()
                val guild = guilds.firstOrNull { it.id == wantedGuild } ?: guilds.firstOrNull()
                    ?: return ToolResult.fail("""{"ok":false,"error":"这个 QQ 授权下没有可访问的频道。"}""")
                val channels = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listChannels(token, guild.id)
                val channelId = args.optString("channelId").trim().ifBlank {
                    channels.firstOrNull()?.id.orEmpty()
                }
                val post = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.feedDetail(token, guild.id, feedId)
                val comments = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.comments(token, guild.id, feedId)
                ToolResult.ok(
                    JSONObject()
                        .put("ok", true)
                        .put("guildId", guild.id)
                        .put("guild", guild.name)
                        .put("channelId", channelId)
                        .put("feedId", feedId)
                        .put("title", post?.title.orEmpty())
                        .put("body", post?.excerpt.orEmpty().take(2_000))
                        .put("time", post?.time.orEmpty())
                        .put(
                            "comments",
                            org.json.JSONArray().also { arr ->
                                comments.take(30).forEach { comment ->
                                    arr.put(
                                        JSONObject()
                                            .put("id", comment.id)
                                            .put("text", comment.text)
                                            .put("time", comment.time)
                                            .put("authorId", comment.authorId)
                                            // 2.2.15：`like_channel_post` 支持给回复点赞，
                                            // 但这里以前把 replyId / replies 整个丢了 ——
                                            // 模型永远拿不到 replyId，那个能力是死的。
                                            .put("replyId", comment.replyId)
                                            .put(
                                                "replies",
                                                org.json.JSONArray().also { ra ->
                                                    comment.replies.take(20).forEach { r ->
                                                        ra.put(
                                                            JSONObject()
                                                                .put("id", r.id)
                                                                .put("text", r.text)
                                                                .put("time", r.time)
                                                                .put("authorId", r.authorId),
                                                        )
                                                    }
                                                },
                                            ),
                                    )
                                }
                            },
                        )
                        .toString(),
                )
            }.getOrElse { e ->
                ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", (e.message ?: "帖子读取失败").replace("\"", "'"))
                        .toString(),
                )
            }
        }

        suspend fun freeRooms(args: JSONObject): ToolResult {
            requireCtx()
            val campuses = RoomFreeCatalog.fetchCampuses()
            if (campuses.isEmpty()) return ToolResult.fail(
                """{"ok":false,"error":"空闲教室查不了：没有读到校区列表（多未登录或不在校园网）。"}""",
            )
            val html = runCatching { cn.edu.sicnu.scnujw.core.net.SessionManager.getJwcxkPage(JwcxkClient.ROUTE_COURSE_TABLE) }
                .getOrNull()
            val wanted = args.optString("campus").takeIf { it.isNotBlank() }
            val campus = campuses.firstOrNull { wanted != null && it.nameZh.contains(wanted, true) }
                ?: RoomFreeCatalog.detectCampus(campuses, html)
                ?: campuses.first()

            // 2.2.15：`weekday` 参数以前声明了但**从来没被读过** ——
            // 模型传「周三」，处理器只认 `date`，于是永远返回今天。
            // 现在：给了 date 用 date；只给 weekday 就取本周的那一天（已过则下周）；都没给是今天。
            val dateArg = args.optString("date").takeIf { it.isNotBlank() }
            val explicit = dateArg?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val wantedDay = args.optInt("weekday", 0).takeIf { it in 1..7 }
            val now = LocalDate.now()
            val date = explicit ?: wantedDay?.let { d ->
                val delta = (d - now.dayOfWeek.value + 7) % 7
                now.plusDays(delta.toLong())
            } ?: now
            val weekday = (date.dayOfWeek.value).coerceIn(1, 7)

            val buildings = runCatching { JwcxkClient.fetchBuildings(campus.id) }.getOrDefault(emptyList())
            val units = runCatching { JwcxkClient.fetchUnitCampus(campus.id) }.getOrDefault(emptyList())
            if (buildings.isEmpty() || units.isEmpty()) return ToolResult.fail(
                """{"ok":false,"error":"空闲教室查不了：校区字典没读到。"}""",
            )
            val rooms = runCatching {
                JwcxkClient.fetchRoomFreeList(
                    FreeListParam(
                        campusId = campus.id,
                        buildingId = "",
                        roomId = "",
                        byWeek = false,
                        byTime = false,
                        startDateTime = date.toString(),
                        endDateTime = date.toString(),
                        units = units.map { it.value },
                        weekdays = listOf(weekday.toString()),
                    ),
                )
            }.getOrElse { e ->
                return ToolResult.fail(
                    JSONObject().put("ok", false).put("error", "空闲教室查询失败：${e.javaClass.simpleName}").toString(),
                )
            }
            if (rooms.isEmpty()) {
                return ToolResult.ok(
                    JSONObject().put("ok", true).put("campus", campus.nameZh).put("date", date.toString())
                        .put("count", 0).put("rooms", org.json.JSONArray())
                        .put("note", "这个时段没有空教室。").toString(),
                )
            }
            val arr = rooms.sortedWith(compareBy({ it.buildingName }, { it.floor }, { it.nameZh }))
                .take(40)
                .map { r ->
                    JSONObject()
                        .put("name", r.nameZh)
                        .put("building", r.buildingName)
                        .put("floor", r.floor)
                        .put("seats", r.seatsForLesson)
                        .put("type", r.roomTypeName)
                }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("campus", campus.nameZh)
                    .put("date", date.toString())
                    .put("weekday", weekday)
                    .put("count", arr.size)
                    .put("rooms", org.json.JSONArray(arr))
                    .put("note", "只列前 40 间；按楼栋与楼层排序。")
                    .toString(),
            )
        }

        suspend fun librarySeat(force: Boolean): ToolResult {
            requireCtx()
            val snap = runCatching {
                LibicStatusRepository.load(force = force, includeReservations = true, includeCampus = true)
            }.getOrNull() ?: return ToolResult.fail(
                """{"ok":false,"error":"图书馆服务暂时读不到（网络或登录态问题）。"}""",
            )
            val upcoming = snap.upcomingReservations.take(5).map { r ->
                JSONObject()
                    .put("room", r.roomName)
                    .put("seat", r.deviceName)
                    .put("start", r.startTime)
                    .put("end", r.endTime)
            }
            val campuses = snap.campusAvailability.map { c ->
                JSONObject().put("name", c.name).put("available", c.available).put("total", c.total)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("loggedIn", snap.loggedIn)
                    .put("expired", snap.expired)
                    .put("available", snap.available ?: JSONObject.NULL)
                    .put("used", snap.used ?: JSONObject.NULL)
                    .put("campuses", org.json.JSONArray(campuses))
                    .put("myReservations", org.json.JSONArray(upcoming))
                    .put("note", "空位是实时数据；未登录时只能看到全馆空位，看不到本人预约。")
                    .toString(),
            )
        }

        /* ─────────────────── 2.2.15 新增：考试 / 通知 / 取件码 ─────────────────── */

        /**
         * 近期考试（2.2.15）。
         *
         * `AiSources.exams` 从 2.2.3 就存在，但从没有任何调用点 ——
         * 因为没人为它建技能。而「学校信息」把「考试安排」当关键词，
         * 学生问考试时间会被路由到一个只有校历的工具上，于是助手老实回答
         * 「本机没有缓存」。这里把它接上。
         */
        fun listExams(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val today = LocalDate.now()
            val page = runCatching { ScoreCache.readPage(ctx, ScoreCache.Keys.EXAMS) }.getOrNull()
                ?: return AiSources.miss("考试安排", "让学生打开「考试」页加载一次，本机才会缓存。")
            val rows: List<cn.edu.sicnu.scnujw.core.jw.ExamRow> = runCatching {
                ExamParser.parse(page.html, page.meta1.orEmpty(), page.meta2.orEmpty())
            }.getOrNull().orEmpty()
            if (rows.isEmpty()) {
                return AiSources.miss("考试安排", "打开「考试」页刷新一次；也可能是这个学期还没排考。")
            }
            // onlyUpcoming 默认 true：学生问「什么时候考」几乎都是在问接下来。
            val onlyUpcoming = args.optBoolean("onlyUpcoming", true)
            val scope = rows.filter { !onlyUpcoming || !it.date.isBefore(today) }
                .sortedBy { it.startAt }
            if (scope.isEmpty()) {
                return ToolResult.ok(
                    JSONObject().put("ok", true).put("count", 0)
                        .put("note", "这学期已经没有未考的科目了。")
                        .toString(),
                )
            }
            val limit = args.optInt("limit", 20).coerceIn(1, 50)
            val arr = scope.take(limit).map { e ->
                JSONObject()
                    .put("course", e.course)
                    .put("date", e.date.toString())
                    .put("weekday", e.date.dayOfWeek.value)
                    .put("timeStart", e.timeStart.toString())
                    .put("timeEnd", e.timeEnd.toString())
                    .put("room", e.room)
                    .put("seat", e.seat)
                    .put("daysUntil", ChronoUnit.DAYS.between(today, e.date))
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("today", today.toString())
                    .put("count", arr.size)
                    .put("exams", org.json.JSONArray(arr))
                    .put("note", "日期已按最早在前排序；daysUntil 是距今天的天数。")
                    .toString(),
            )
        }

        /**
         * 频道消息通知（2.2.15）。
         *
         * `QqChannelApi.notices` 一直存在但没有任何入口能读到它。
         * 只读，不提供「标记已读」之类会写远端状态的动作。
         */
        suspend fun readChannelNotices(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val token = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore.loadToken(ctx)
                ?: return ToolResult.fail(
                    """{"ok":false,"error":"还没有授权 QQ 频道。请先打开「QQ 频道」页完成一次设备码授权。"}""",
                )
            return runCatching {
                val guilds = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.listMyGuilds(token)
                val wanted = args.optString("guildId").trim()
                val guild = guilds.firstOrNull { it.id == wanted } ?: guilds.firstOrNull()
                    ?: return ToolResult.fail("""{"ok":false,"error":"这个 QQ 授权下没有可访问的频道。"}""")
                val items = cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi.notices(
                    token,
                    guild.id,
                    args.optInt("pageNum", 1),
                )
                ToolResult.ok(
                    JSONObject()
                        .put("ok", true)
                        .put("guildId", guild.id)
                        .put("guild", guild.name)
                        .put("count", items.size)
                        .put(
                            "notices",
                            org.json.JSONArray().also { arr ->
                                items.take(30).forEach { n ->
                                    arr.put(
                                        JSONObject()
                                            .put("title", n.title)
                                            .put("text", n.text.take(300))
                                            .put("time", n.time),
                                    )
                                }
                            },
                        )
                        .toString(),
                )
            }.getOrElse { e ->
                ToolResult.fail(
                    JSONObject().put("ok", false)
                        .put("error", (e.message ?: "通知读取失败").replace("\"", "'"))
                        .toString(),
                )
            }
        }

        /**
         * 全校公共课表快照（2.2.15）。
         *
         * 数据由管理员每月上传到服务端；App 登录后拉一份存本机（`AiSources.SchoolTimetable`）。
         * 这里只做**本机查询**，不发网络请求 —— 每次问答都去拉几 MB 的课表既慢又没意义。
         *
         * payload 的结构由服务端决定，客户端只做「按关键词找工作表行」这种浅查询：
         * - `query` 给了 → 在所有课名里做子串匹配，返回命中的那些（最多 [limit] 条）；
         * - 没给 → 返回这份快照的元信息（学期、条目数、更新时刻）供模型判断。
         */
        fun readSchoolTimetable(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val owner = cn.edu.sicnu.scnujw.core.ai.AiOwner.of(ctx)
            val snap = AiSources.SchoolTimetable.load(ctx, owner)
                ?: return AiSources.miss(
                    "全校课表",
                    "全校课表由管理员每月上传一次；登录后会自动同步一份到本机，稍后再试。",
                )
            val root = runCatching { JSONObject(snap.payload) }.getOrNull()
                ?: return AiSources.miss("全校课表", "本机这份快照解析不出来，稍后会自动重新同步。")

            // payload 的顶层可能是数组，也可能是 {rows:[...]} / {courses:[...]} —— 都兼容。
            val rows = when {
                root.has("rows") -> root.optJSONArray("rows")
                root.has("courses") -> root.optJSONArray("courses")
                else -> null
            }
            val list = rows ?: run {
                // 顶层就是数组的情况
                runCatching { org.json.JSONArray(snap.payload) }.getOrNull()
            }

            val query = args.optString("query").trim()
            val limit = args.optInt("limit", 30).coerceIn(1, 100)

            if (list == null) {
                return ToolResult.ok(
                    JSONObject()
                        .put("ok", true)
                        .put("semester", snap.semester)
                        .put("title", snap.title)
                        .put("updatedAt", snap.updatedAt)
                        .put("note", "这份快照里没有可检索的课表行。")
                        .toString(),
                )
            }

            val all = (0 until list.length()).mapNotNull { i -> list.optJSONObject(i) }
            val hit = if (query.isEmpty()) {
                all.take(limit)
            } else {
                all.filter { o ->
                    // 课名 / 班级 / 教师 / 地点任一命中就算
                    listOf("name", "courseName", "className", "teacher", "location", "room")
                        .any { k -> o.optString(k).contains(query, ignoreCase = true) }
                }.take(limit)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("semester", snap.semester)
                    .put("title", snap.title)
                    .put("updatedAt", snap.updatedAt)
                    .put("total", all.size)
                    .put("matched", hit.size)
                    .put("rows", org.json.JSONArray(hit))
                    .put("note", "这是管理员上传的全校公共课表快照，不是学生本人的课表。")
                    .toString(),
            )
        }

        /**
         * 本机记着的取件码（2.2.15）。
         *
         * 只读 `LocalCodes`（通知解析出来的 + 学生手动记的），不发任何网络请求。
         * 与 `PickupCodeAi` 那条**通知触发的单次解析**是两回事，不要合并：
         * 那条是「来了一条驿站的短信，帮我认一下」，这条是「我手上还有哪些码」。
         */
        /**
         * 读本机钱包快照（2.2.18）。
         *
         * 与「图书馆座位」「空闲教室」那两个联网工具不同：这条**绝不联网**，
         * 只读已经落在盘上的数字。所以「有没有」完全取决于用户以前有没有打开过那些页面 ——
         * 读不到时要如实说，不能让模型编一个数字出来。
         */
        fun readWalletBalances(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val w = AiSources.wallets(ctx)
            val kind = args.optString("kind").trim().lowercase()
            val filtered = when (kind) {
                "", "all" -> w
                "vcard" -> AiSources.Wallets(vcard = w.vcard)
                "electric", "electricity" -> AiSources.Wallets(electricity = w.electricity)
                "shower" -> AiSources.Wallets(shower = w.shower)
                "water" -> AiSources.Wallets(water = w.water)
                else -> w
            }
            if (filtered.isEmpty) {
                return ToolResult.ok(
                    JSONObject().put("ok", true).put("count", 0)
                        .put(
                            "note",
                            "本机还没有任何钱包快照。余额靠你打开过一次对应页面才会存下来：" +
                                "电费在「川师微生活 → 智能用电」、淋浴在首页淋浴卡、" +
                                "一卡通在「我的 → 一卡通」、饮水在住理饮水页。",
                        )
                        .toString(),
                )
            }
            return ToolResult.ok(AiSources.walletsJson(filtered))
        }

        fun listPickupCodes(args: JSONObject): ToolResult {
            val ctx = requireCtx()
            val all = runCatching { LocalCodes.loadAll(ctx) }.getOrDefault(emptyList())
            val wanted = args.optString("platform").trim()
            val scoped = if (wanted.isEmpty()) all else all.filter { it.platform.contains(wanted, true) }
            if (scoped.isEmpty()) {
                return ToolResult.ok(
                    JSONObject().put("ok", true).put("count", 0)
                        .put("note", "本机没有记录里的取件码。驿站短信来的时候可以自动记下来。")
                        .toString(),
                )
            }
            val arr = scoped.sortedByDescending { it.addedAt }.take(50).map { e ->
                JSONObject()
                    .put("platform", e.platform)
                    .put("code", e.code)
                    .put("place", e.place)
                    .put("addedAt", e.addedAt)
            }
            return ToolResult.ok(
                JSONObject()
                    .put("ok", true)
                    .put("count", arr.size)
                    .put("codes", org.json.JSONArray(arr))
                    .put("note", "取件码用一次就失效；取到之后就当它作废了。")
                    .toString(),
            )
        }
    }

    /* ─────────────────────────── 技能表 ─────────────────────────── */

    private fun coursesSkill(t: Tools) = AiSkill(
        id = SkillId.COURSES,
        label = "课表",
        summary = "查课表、加/改/删本地课程（不改教务的数据）",
        keywords = listOf(
            Regex("课表"), Regex("课程"), Regex("加.{0,4}课"), Regex("删.{0,4}课"),
            Regex("改.{0,4}课"), Regex("挪.{0,4}课"), Regex("排课"), Regex("调课"),
            Regex("换课"), Regex("上课"), Regex("第.{0,3}节"),
            Regex("星期[一二三四五六日天]"), Regex("周[一二三四五六日天]"),
        ),
        tools = listOf(
            readTool(
                "list_courses",
                "列出课表里的全部课程（教务课 + 本地课）。修改或删除本地课程前必须先调用它拿 id。",
                activity = "正在读取课表…",
            ) { t.listCourses() },
            writeTool(
                "add_course",
                "新增一门**本地课程**（叠加在教务课表之上，不影响教务数据）。需要学生确认后才写入。" +
                    "日期只有一天时用 date（YYYY-MM-DD），每周重复时用 weekday + weeks。",
                mapOf(
                    "name" to prop("string", "课程名，例如「物理实验」"),
                    "weekday" to prop("integer", "星期，周一=1；单次课程可不填", minimum = 1, maximum = 7),
                    "startSection" to prop("integer", "开始节次（1-15）", minimum = 1, maximum = 15),
                    "endSection" to prop("integer", "结束节次（1-15）", minimum = 1, maximum = 15),
                    "weeks" to prop("string", "周次，例如 1-16、1-16(单)、1,3,5；不填视为整学期"),
                    "date" to prop("string", "单次课程的日期 YYYY-MM-DD；填了就不看 weekday/weeks"),
                    "location" to prop("string", "上课地点"),
                    "teacher" to prop("string", "任课教师"),
                    // 2.2.15：`AiAction.addCourse` 一直读这个参数来区分校区，
                    // 但声明里没有它 —— 模型永远不会传，那半边逻辑是死的。补上。
                    "campus" to prop("string", "校区，例如「成龙校区」；不填按本机常用校区"),
                ),
                required = listOf("name", "startSection"),
            ),
            writeTool(
                "update_course",
                "修改一门**本地课程**。先用 list_courses 拿 id；教务课程的 id 不能改。",
                mapOf(
                    "id" to prop("string", "本地课程 id（list_courses 返回、local=true 的那条）"),
                    "name" to prop("string", "新课程名"),
                    "weekday" to prop("integer", "新星期", minimum = 1, maximum = 7),
                    "startSection" to prop("integer", "新开始节次", minimum = 1, maximum = 15),
                    "endSection" to prop("integer", "新结束节次", minimum = 1, maximum = 15),
                    "weeks" to prop("string", "新周次"),
                    "location" to prop("string", "新地点"),
                    "teacher" to prop("string", "新教师"),
                ),
                required = listOf("id"),
            ),
            writeTool(
                "delete_course",
                "删除一门**本地课程**。必须先用 list_courses 确认 id。",
                mapOf("id" to prop("string", "本地课程 id")),
                required = listOf("id"),
            ),
        ),
        system = """
            【本次技能：课表】
            1. 改或删之前必须先用 list_courses 拿到 id，不要猜 id。
            2. 只能改**本地课程**（local=true）。教务同步来的课不能改 ——
               学生要改教务课，就说明可以新增一门本地课程来记，别假装改了。
            3. 一次只改学生明确说到的那一条，不要顺手整理。
        """.trimIndent(),
        hint = "修改或查询课表、加减课程、查看某天/星期几上什么课",
    )

    private fun todoSkill(t: Tools) = AiSkill(
        id = SkillId.TODO,
        label = "待办",
        summary = "新增或完成今日待办",
        keywords = listOf(
            Regex("待办"), Regex("任务"), Regex("提醒我"), Regex("记一下"),
            Regex("要做"), Regex("得做"), Regex("完成.{0,4}任务"), Regex("截止"),
        ),
        tools = listOf(
            readTool(
                "list_todos",
                "列出近 14 天未完成的待办（含 id）。完成前先调它拿 id。",
                activity = "正在读取待办…",
            ) { t.listTodos() },
            writeTool(
                "add_todo",
                "新增一条待办，需要学生确认。日期不填就放到今天。",
                mapOf(
                    "title" to prop("string", "待办内容，尽量具体"),
                    "date" to prop("string", "日期 YYYY-MM-DD；不填是今天"),
                ),
                required = listOf("title"),
            ),
            writeTool(
                "complete_todo",
                "把一条未完成的待办标记为完成。必须先用 list_todos 拿 id。",
                mapOf("id" to prop("string", "待办 id（来自 list_todos）")),
                required = listOf("id"),
            ),
        ),
        system = """
            【本次技能：待办】
            1. 完成待办前先用 list_todos 拿 id，不要猜。
            2. 新增待办时把学生的话整理成一句可执行的短句（不超过 40 字），不要照抄一整段。
        """.trimIndent(),
        hint = "新增、完成或查看待办事项",
    )

    private fun academicsSkill(t: Tools) = AiSkill(
        id = SkillId.ACADEMICS,
        label = "成绩",
        summary = "查成绩、绩点、学分与挂科",
        keywords = listOf(
            Regex("绩点"), Regex("成绩"), Regex("gpa", RegexOption.IGNORE_CASE), Regex("学分"),
            Regex("挂科"), Regex("重修"), Regex("学期排名"), Regex("成绩单"), Regex("必修"), Regex("选修"),
        ),
        tools = listOf(
            readTool(
                "read_academics",
                "读取本机缓存的完整成绩单、加权绩点、学分进度与不及格课程。",
                activity = "正在读取成绩…",
            ) { t.readAcademics() },
        ),
        system = """
            【本次技能：成绩】
            1. 绩点、学分这类数字只能来自 read_academics 的返回，不要凭印象说。
            2. 数据是本机缓存；学生要「最新」，提醒他打开成绩页刷新一次。
            3. 不及格的课要单独点出来（failOrRetake），但不要替学生判断保研资格。
        """.trimIndent(),
        hint = "查成绩、算绩点、看学分进度、挂科与重修",
    )

    /**
     * 考试（2.2.15 新增）。
     *
     * 之前「考试安排」是 `schoolSkill` 的关键词，而那个技能只有
     * `my_school_profile` / `read_calendar` 两个工具，都读不到考试。
     * 学生问「我什么时候考试」，模型只能回答「本机没有缓存」——
     * 而本机其实有，`AiSources.exams` 早就写好了。
     */
    private fun examSkill(t: Tools) = AiSkill(
        id = SkillId.EXAM,
        label = "考试",
        summary = "查近期考试的时间、考场与座位",
        keywords = listOf(
            Regex("考试"), Regex("考期"), Regex("考场"), Regex("考完"),
            Regex("哪门.{0,4}考"), Regex("几号考"), Regex("补考"), Regex("缓考"), Regex("准考证"),
        ),
        tools = listOf(
            readTool(
                "list_exams",
                "列出考试安排（默认只列还没考的），带日期、时间、考场与座位。数据来自本机缓存的考试页。",
                mapOf(
                    "onlyUpcoming" to prop("boolean", "true（默认）= 只列今天及以后；false = 整学期"),
                    "limit" to prop("integer", "最多返回几条，默认 20", minimum = 1, maximum = 50),
                ),
                activity = "正在读取考试安排…",
            ) { args -> t.listExams(args) },
        ),
        system = """
            【本次技能：考试】
            1. 考试时间、考场、座位只能来自 list_exams，不要凭印象说。
            2. 数据是本机缓存（学生打开「考试」页时写的）。读不到就让他打开那一页刷新一次，
               不要改口说「这学期没有考试」。
            3. 学生问「还有几天」，用返回里的 daysUntil，不要自己算。
            4. 不提供替考、代考、考场作弊相关的任何帮助。
        """.trimIndent(),
        hint = "查考试时间、考场、座位、补考缓考",
    )

    private fun planSkill(t: Tools) = AiSkill(
        id = SkillId.PLAN,
        label = "培养计划",
        summary = "查培养方案、模块学分、还差什么",
        keywords = listOf(
            Regex("培养方案"), Regex("培养计划"), Regex("方案"), Regex("模块"),
            Regex("还差.{0,6}学分"), Regex("差.{0,4}学分"), Regex("未修"), Regex("该修"),
            Regex("先修"), Regex("课程结构"), Regex("毕业学分"), Regex("通识"), Regex("专业核心"),
        ),
        tools = listOf(
            readTool(
                "read_plan",
                "读取培养方案的全部模块与已修/在修/剩余学分。",
                activity = "正在读取培养方案…",
            ) { t.readPlan() },
            readTool(
                "read_plan_semester",
                "读取培养方案里某一学期该修的课程清单。",
                mapOf("semester" to prop("integer", "第几学期（1-8）", minimum = 1, maximum = 8)),
                required = listOf("semester"),
                activity = "正在读取培养方案…",
            ) { args -> t.readPlanSemester(args.optInt("semester", 1)) },
        ),
        system = """
            【本次技能：培养计划】
            1. 学分数字只能来自工具返回，不要估算。
            2. 学生问「还差什么」时按模块说，不要把所有课铺开。
            3. 你不能替学生认定学分；有争议就让他去教务处。
            4. 工具返回的 source 不是「教务」时（本机手录 / 仅内置方案），
               回答里要说明这些数字是按培养方案估算的，并以培养计划页为准。
        """.trimIndent(),
        hint = "查培养方案、模块学分、还差哪些课",
    )

    private fun competitionSkill(t: Tools) = AiSkill(
        id = SkillId.COMPETITION,
        label = "竞赛",
        summary = "检索竞赛目录、级别与报名时间",
        keywords = listOf(
            Regex("竞赛"), Regex("比赛"), Regex("大赛"), Regex("挑战杯"),
            Regex("建模"), Regex("奖项"), Regex("报名.{0,4}赛"), Regex("学科竞赛"),
        ),
        tools = listOf(
            readTool(
                "search_competitions",
                "在竞赛目录里按名称、级别或学科检索。",
                mapOf(
                    "query" to prop("string", "关键词，例如「建模」「数学」"),
                    "level" to prop("string", "级别：T / A1 / A2 / A3 / A4 / B1 / B2 / B3"),
                    "subject" to prop("string", "学科方向"),
                    "limit" to prop("integer", "最多返回几条，默认 8", minimum = 1, maximum = 20),
                ),
                activity = "正在检索竞赛目录…",
            ) { args -> t.searchCompetitions(args) },
        ),
        system = """
            【本次技能：竞赛】
            1. 竞赛名称、级别、报名时间只能来自工具返回。
            2. 目录里没有的竞赛就直说没收录，不要凭常识补一个。
            3. 不评价学生「该不该参赛」，只给事实与时间点。
        """.trimIndent(),
        hint = "查学科竞赛目录、级别、报名截止时间",
    )

    /**
     * 学校信息。
     *
     * 2.2.15：把「考试安排」从关键词里**移走**（挪到 [examSkill]）。留着它只会
     * 让「什么时候考试」路由到一个读不到考试的技能上，然后模型老实说「没有数据」。
     */
    private fun schoolSkill(t: Tools) = AiSkill(
        id = SkillId.SCHOOL,
        label = "学校信息",
        summary = "学业档案与校历周次",
        keywords = listOf(
            Regex("校区"), Regex("学院"), Regex("专业介绍"), Regex("教务"), Regex("选课"),
            Regex("转专业"), Regex("保研"), Regex("推免"), Regex("绩点规则"), Regex("学分认定"),
            Regex("学籍"), Regex("教材"), Regex("校历"), Regex("第几周"), Regex("现在第.{0,2}周"),
            // 2.2.19：放假/开学是同一份校历里的问题，以前这些词匹配不到 SCHOOL 技能，
            // 于是「什么时候放假」落进综合技能，模型只能凭常识答。
            Regex("放假"), Regex("开学"), Regex("寒假"), Regex("暑假"), Regex("学期"), Regex("报到"),
        ),
        tools = listOf(
            readTool(
                "my_school_profile",
                "读取本人缓存的学院、专业、年级。",
                activity = "正在读取学业档案…",
            ) { t.mySchoolProfile() },
            readTool(
                "read_calendar",
                "读取**整份**校历：每学期的起止日期、总周数、各阶段（教学/复习/寒暑假）、" +
                    "以及学校写下的放假与开学说明；同时告诉你今天第几周。" +
                    "任何时间类问题（什么时候开学、什么时候放假、第 N 周是什么）都用它。",
                activity = "正在读取校历…",
            ) { t.readCalendar() },
        ),
        system = """
            【本次技能：学校信息】
            1. 学院、专业、年级、周次只能来自工具返回。
            2. 培养方案、竞赛、考试各有专门的工具，别在这个技能里硬答。
            3. 制度性问题（转专业条件、保研名额）本端没有权威数据源 ——
               说清楚「这个要以教务处当年文件为准」，不要把通用说法当成本校规定。

            【校历（2.2.19）】
            - 「什么时候放假」「寒假放多久」「什么时候开学」这类问题**一定**先调 read_calendar，
              不要凭常识回答 —— 校历里的日期与常识差一周是常事。
            - 日期从 tools 返回的 startDate / endDate / phases / notes 里取。notes 里那句
              「寒假 2027-01-25 至 2027-02-28，共5周」就是放假安排的权威说法，优先用它。
            - 现在不在学期内时（结果带 duringBreak）**不是错误**：直接拿下一个学期的
              startDate 回答「什么时候开学」。
            - 校历只有内置的那一学年。问到更远的学年，如实说「校历数据只到 X」，不要推测。
        """.trimIndent(),
        hint = "查学院专业年级、校历周次、学校的通用制度",
    )

    private fun librarySkill(t: Tools) = AiSkill(
        id = SkillId.LIBRARY,
        label = "图书馆",
        summary = "查图书馆空座与我的预约",
        keywords = listOf(
            // 不写「自习」：学生说「找空教室自习」时那句话该归空闲教室，图书馆靠「图书馆/座位」命中
            Regex("图书馆"), Regex("座位"), Regex("空位"), Regex("余位"),
            Regex("预约.{0,4}座"), Regex("占座"),
        ),
        tools = listOf(
            readTool(
                "library_seat_status",
                "读取图书馆实时空位、各校区余位与我的预约。force=true 时强制联网刷新。",
                mapOf("force" to prop("boolean", "true = 跳过缓存，联网重新取一次")),
                activity = "正在查询图书馆座位…",
            ) { args -> t.librarySeat(args.optBoolean("force", false)) },
        ),
        system = """
            【本次技能：图书馆】
            1. 空位是实时数据，回答时带上「刚刚查的」。
            2. 未登录时只能看到全馆空位；要查本人预约得先在「图书馆服务」里登录。
            3. 你只能查，不能替学生预约或取消。
        """.trimIndent(),
        hint = "查图书馆空座、校区余位、我的图书馆预约",
    )

    private fun classroomSkill(t: Tools) = AiSkill(
        id = SkillId.CLASSROOM,
        label = "空闲教室",
        summary = "查某天哪些教室空着",
        keywords = listOf(
            Regex("空闲教室"), Regex("空教室"), Regex("空.{0,4}教室"), Regex("教室.{0,4}空"),
            Regex("哪里.{0,6}自习"), Regex("找个.{0,4}教室"), Regex("教室占用"), Regex("自习"),
        ),
        tools = listOf(
            readTool(
                "find_free_rooms",
                "查询某天有哪些空闲教室。需要联网（jwcxk 教务系统）。" +
                    "**只能按天查**：返回的是那一天整体空着的教室，不区分节次。",
                mapOf(
                    "campus" to prop("string", "校区名，例如「成龙校区」；不填用常用校区"),
                    "weekday" to prop("integer", "星期 1-7；不填是今天", minimum = 1, maximum = 7),
                    "date" to prop("string", "日期 YYYY-MM-DD；填了就不看 weekday"),
                ),
                activity = "正在查询空闲教室…",
            ) { args -> t.freeRooms(args) },
        ),
        system = """
            【本次技能：空闲教室】
            1. 查不到就直说查不到（多为未登录或不在校园网），不要编教室号。
            2. 学生问「现在能去哪自习」时同时给图书馆空位与空闲教室两条路。
            3. 这个工具**只能按天查**，没有「第几节有没有空」的数据 ——
               学生问某节课的空教室，要直说查不到，不要拿整天结果冒充。
        """.trimIndent(),
        hint = "查空闲教室、教室占用、找自习的地方",
    )

    /**
     * QQ 频道（2.2.9）。
     *
     * 读工具真执行；写工具**只有声明、没有执行器** —— 模型调了之后循环停下来，
     * 把调用转成 `AiAction` 交给学生逐项确认（与本地课程、待办同一条边界）。
     *
     * 工具描述里把「必须给出频道 id」写死：模型不能凭印象编一个频道，
     * `actionOf` 会拿它核对本次会话取到的已加入频道列表。
     */
    private fun channelSkill(t: Tools) = AiSkill(
        id = SkillId.CHANNEL,
        label = "QQ 频道",
        summary = "搜频道帖子、读详情；发帖 / 评论 / 点赞需要你逐条确认",
        keywords = listOf(
            Regex("频道"), Regex("狮谷村"), Regex("二手集市"), Regex("贴子"), Regex("帖子"),
            Regex("发帖"), Regex("水贴"),
        ),
        tools = listOf(
            readTool(
                "search_channel_posts",
                "在本人已加入的 QQ 频道里按关键词搜帖子。需要先在「QQ 频道」页授权。" +
                    "返回里的 channelId 就是发帖/评论时要传的那个。",
                mapOf(
                    "query" to prop("string", "搜索关键词"),
                    "guildId" to prop("string", "频道 id；不填用第一个已加入的频道"),
                ),
                required = listOf("query"),
                activity = "正在搜索频道帖子…",
            ) { args -> t.searchChannel(args) },
            readTool(
                "read_channel_post",
                "读取一条频道帖子的正文与评论（评论里带 replyId，回复点赞要用它）。",
                mapOf(
                    "feedId" to prop("string", "帖子 id，来自搜索结果"),
                    "guildId" to prop("string", "频道 id"),
                    "channelId" to prop("string", "子频道 id；不填用第一个"),
                ),
                required = listOf("feedId"),
                activity = "正在读取频道帖子…",
            ) { args -> t.readChannelPost(args) },
            writeTool(
                "publish_channel_post",
                "在指定子频道发一条纯文字帖子。guildId 与 channelId 必须来自 search_channel_posts 的返回。",
                mapOf(
                    "guildId" to prop("string", "频道 id"),
                    "channelId" to prop("string", "子频道 id"),
                    "guildName" to prop("string", "频道名（只用于确认卡显示，不会发给服务器）"),
                    "title" to prop("string", "标题，可留空"),
                    "content" to prop("string", "正文，最多 5000 字"),
                ),
                required = listOf("guildId", "channelId", "content"),
            ),
            writeTool(
                "comment_channel_post",
                "评论一条频道帖子。",
                mapOf(
                    "guildId" to prop("string", "频道 id"),
                    "channelId" to prop("string", "子频道 id"),
                    "feedId" to prop("string", "帖子 id"),
                    "content" to prop("string", "评论内容，最多 5000 字"),
                ),
                required = listOf("guildId", "channelId", "feedId", "content"),
            ),
            writeTool(
                "like_channel_post",
                "给频道帖子、评论或回复点赞/取消点赞。只给 feedId 是帖子；再给 commentId 是评论；" +
                    "连 replyId 一起给是回复。",
                mapOf(
                    "guildId" to prop("string", "频道 id"),
                    "channelId" to prop("string", "子频道 id"),
                    "feedId" to prop("string", "帖子 id"),
                    "like" to prop("boolean", "true = 点赞，false = 取消"),
                    "commentId" to prop("string", "评论 id；不给则是给帖子点赞"),
                    "replyId" to prop("string", "回复 id；给了还要同时给 commentId"),
                ),
                required = listOf("guildId", "channelId", "feedId"),
            ),
        ),
        system = """
            【本次技能：QQ 频道】
            1. 频道内容必须先用 search_channel_posts / read_channel_post 取事实，不要凭印象说频道里有什么。
            2. 发帖、评论、点赞都要先说明「将要发什么」，等学生在确认卡上点确认。
            3. guildId / channelId 必须来自工具返回，**不要自己编**。搜索结果里就有。
            4. 不发图片、不删除、不置顶、不加入或退出频道 —— 本端不支持。
            5. 未授权时直接说「请先在 QQ 频道页授权」，不要尝试绕过。
        """.trimIndent(),
        hint = "查 QQ 频道帖子、发帖、评论、点赞",
    )

    /** 频道通知（2.2.15 新增）：只读，与 CHANNEL 分开是因为关键词差异大。 */
    private fun noticeSkill(t: Tools) = AiSkill(
        id = SkillId.NOTICE,
        label = "频道消息",
        summary = "查 QQ 频道的系统通知与被回复提醒",
        keywords = listOf(
            Regex("通知"), Regex("公告"), Regex("审核"), Regex("系统消息"),
            Regex("有人.{0,4}回复"), Regex("谁.{0,4}回复我"), Regex("消息"),
        ),
        tools = listOf(
            readTool(
                "read_channel_notices",
                "读取 QQ 频道的互动通知（被回复、审核结果等）。需要先在「QQ 频道」页授权。",
                mapOf(
                    "guildId" to prop("string", "频道 id；不填用第一个已加入的频道"),
                    "pageNum" to prop("integer", "第几页，默认 1", minimum = 1, maximum = 20),
                ),
                activity = "正在读取频道通知…",
            ) { args -> t.readChannelNotices(args) },
        ),
        system = """
            【本次技能：频道消息】
            1. 通知内容只能来自工具返回，不要编。
            2. 你只能读，不能替学生回复、不能标记已读。
            3. 学生问「有人回复我了吗」，读回来之后按时间从新到旧说。
        """.trimIndent(),
        hint = "查 QQ 频道通知、被回复提醒、审核结果",
    )

    /** 取件码（2.2.15 新增）：只读本机记录，不联网。 */
    private fun pickupSkill(t: Tools) = AiSkill(
        id = SkillId.PICKUP,
        label = "取件码",
        summary = "查本机记着的快递取件码",
        keywords = listOf(
            Regex("取件码"), Regex("拿快递"), Regex("取快递"), Regex("驿站"), Regex("快递"),
            Regex("丰巢"), Regex("菜鸟"),
        ),
        tools = listOf(
            readTool(
                "list_pickup_codes",
                "列出本机记录里的快递取件码（驿站短信自动记的 + 自己手动记的），按时间从新到旧。",
                mapOf("platform" to prop("string", "只看某个驿站，例如「菜鸟驿站」")),
                activity = "正在查找取件码…",
            ) { args -> t.listPickupCodes(args) },
        ),
        system = """
            【本次技能：取件码】
            1. 取件码只能来自工具返回，**绝对不要编**。编错一个学生就跑一趟。
            2. 本机没有就直说没有，并说清楚「驿站短信来的时候会自动记下来」。
            3. 取件码是用一次就失效的东西；学生说已经取到了，就提醒他可以清掉。
            4. 不要替学生念完整的手机号或尾号 —— 那是他自己的信息，这里不需要。
        """.trimIndent(),
        hint = "查快递取件码、驿站取件",
    )

    /** 全校公共课表快照（2.2.15）：读本机缓存的那一份，不在对话里联网。 */
    private fun schoolTimetableSkill(t: Tools) = AiSkill(
        id = SkillId.SCHOOL_TIMETABLE,
        label = "全校课表",
        summary = "查这学期全校开了哪些课（管理员每月上传的公共课表）",
        keywords = listOf(
            Regex("全校.{0,4}课表"), Regex("这学期.{0,4}开.{0,4}课"), Regex("有没有.{0,6}这门课"),
            Regex("开.{0,2}了哪些课"), Regex("公共课表"),
        ),
        tools = listOf(
            readTool(
                "read_school_timetable",
                "读取管理员上传的全校公共课表快照，可按课名/班级/教师/地点检索。",
                mapOf(
                    "query" to prop("string", "关键词，例如课名或专业名；不填则返回概览"),
                    "limit" to prop("integer", "最多返回几条，默认 30", minimum = 1, maximum = 100),
                ),
                activity = "正在查全校课表…",
            ) { args -> t.readSchoolTimetable(args) },
        ),
        system = """
            【本次技能：全校课表】
            1. 这份数据是**管理员上传的全校公共课表**，不是你这位学生自己的课表。
               学生问「我今天有什么课」时，该用课程/课表那个技能，不是这个。
            2. 课表快照每月更新一次，可能不是最新的；学生问「这周新开的课」要说明这一点。
            3. 读不到就说「管理员还没上传这一学期的课表」，不要编课程名。
        """.trimIndent(),
        hint = "查全校开了哪些课、某门课是不是这学期开",
    )

    /**
     * 钱包余额（2.2.18）：只读本机快照，不联网。
     *
     * 关键词要成对收窄：「还剩多少」是泛词，单靠它会跟「绩点多少」抢；
     * 这里配「电费 / 水费 / 热水 / 淋浴 / 一卡通 / 余额 / 欠费」这些明确词。
     */
    private fun walletSkill(t: Tools) = AiSkill(
        id = SkillId.WALLET,
        label = "钱包余额",
        summary = "查电费、热水钱包、一卡通、饮水账户还剩多少钱（本机缓存）",
        keywords = listOf(
            Regex("电费"), Regex("水费"), Regex("热水"), Regex("淋浴"), Regex("洗澡"),
            Regex("一卡通"), Regex("校园卡"), Regex("余额"), Regex("欠费"),
            Regex("还剩多?少(钱|电|水)?"), Regex("充.{0,3}(钱|值|电|水)"),
        ),
        tools = listOf(
            readTool(
                "read_wallet_balances",
                "读取本机保存的钱包余额快照：电费账户、淋浴热水钱包、一卡通、饮水账户。" +
                    "只读本机，不会联网刷新。",
                mapOf(
                    "kind" to prop(
                        "string",
                        "只看某一类：electric（电费）/ shower（淋浴热水）/ vcard（一卡通）/ " +
                            "water（饮水）；不填返回全部",
                    ),
                ),
                activity = "正在查余额…",
            ) { args -> t.readWalletBalances(args) },
        ),
        system = """
            【本次技能：钱包余额】
            1. 学生说的「水费」默认指**淋浴热水钱包**的余额（趣智校园/凯路水控那个账户）。
               本机没有宿舍水费账单，别把它说成水费单。
            2. 数字只能来自工具返回，**绝对不要编**。读不到就直说「你还没打开过电费页 /
               淋浴页，余额还没存到本机」，并告诉他在哪打开一次。
            3. 每笔都带 ageHours（几小时前读到的）与 stale。stale=true 或 ageHours 超过 24
               时，回答里要说明「这是 X 号的读数，可能已经不是最新的」。
            4. 电费通常有多个账户（宿舍 / 门面），分开念，别加总。
            5. 不要报完整手机号、户号之类的身份信息，学生问的是余额，不是账号。
        """.trimIndent(),
        hint = "查电费、热水钱包、一卡通余额、饮水余额还剩多少",
    )

    private fun generalSkill() = AiSkill(
        id = SkillId.GENERAL,
        label = "综合",
        summary = "其它问题：学习方法、专业选择、排课建议",
        // 空 tools = 「给全部工具」（见 AiSkill 的说明），不是「没有工具」
        keywords = emptyList(),
        tools = emptyList(),
        system = "",
        hint = "其它问题：学习方法、专业选择、排课建议、闲聊或综合问题",
    )

    /** 全部技能，顺序即分类提示词里的顺序。 */
    fun all(tools: Tools): List<AiSkill> = listOf(
        coursesSkill(tools),
        todoSkill(tools),
        academicsSkill(tools),
        examSkill(tools),
        planSkill(tools),
        competitionSkill(tools),
        schoolSkill(tools),
        librarySkill(tools),
        classroomSkill(tools),
        channelSkill(tools),
        noticeSkill(tools),
        pickupSkill(tools),
        schoolTimetableSkill(tools),
        walletSkill(tools),
        generalSkill(),
    )

    fun byId(skills: List<AiSkill>, id: SkillId): AiSkill =
        skills.firstOrNull { it.id == id } ?: skills.last()
}
