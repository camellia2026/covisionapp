package cn.edu.sicnu.scnujw.ui.classtable

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.jwcxk.AdminClass
import cn.edu.sicnu.scnujw.core.jwcxk.BuildingInfo
import cn.edu.sicnu.scnujw.core.jwcxk.ClassTableApi
import cn.edu.sicnu.scnujw.core.jwcxk.ClassTimetable
import cn.edu.sicnu.scnujw.core.jwcxk.ClassTimetableBuilder
import cn.edu.sicnu.scnujw.core.jwcxk.CurrentWeek
import cn.edu.sicnu.scnujw.core.jwcxk.JwcxkPublicCache
import cn.edu.sicnu.scnujw.core.jwcxk.RoomInfo
import cn.edu.sicnu.scnujw.core.jwcxk.RoomOccupancy
import cn.edu.sicnu.scnujw.core.jwcxk.RoomOccupancyBuilder
import cn.edu.sicnu.scnujw.core.jwcxk.SemesterOption
import cn.edu.sicnu.scnujw.ui.common.DATA_SOURCE_LIVE
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 全校班级课表 / 教室占用状态机。
 *
 * 与个人课表同口径：缓存先上屏 → TTL 内不联网 → 失败保留旧数据 + 行内提示。
 * 每个 pane 只保留一个在途 job，新一次加载取消旧的。
 */
class ClassTableViewModel : ViewModel() {

    data class CampusOption(val id: String, val name: String)

    companion object {
        const val DEFAULT_CAMPUS_ID = "3"

        val CAMPUSES = listOf(
            CampusOption("1", "狮子山校区"),
            CampusOption("3", "成龙校区"),
            CampusOption("9", "遂宁校区"),
        )

        /** 教室占用只查有数据的两校区：遂宁校区本学期没有教室排课（2026-11-04 确认）。 */
        val ROOM_CAMPUSES = CAMPUSES.filterNot { it.id == "9" }
    }

    // ── 学期上下文 ──
    var semesters by mutableStateOf<List<SemesterOption>>(emptyList())
        private set
    var currentSemesterName by mutableStateOf("")
        private set
    var selectedSemesterId by mutableStateOf("")
        private set
    var currentWeek by mutableIntStateOf(1)
        private set
    var initialized by mutableStateOf(false)
        private set

    val selectedSemesterName: String
        get() = semesters.firstOrNull { it.id == selectedSemesterId }?.name.orEmpty()

    /** 当前选中的是否为本学期（决定默认周、今天高亮、「本周」按钮） */
    val isCurrentSemester: Boolean
        get() = selectedSemesterName.isNotBlank() &&
            selectedSemesterName.trim() == currentSemesterName.trim()

    // ── 班级列表 ──
    var classes by mutableStateOf<List<AdminClass>>(emptyList())
        private set
    var listLoaded by mutableStateOf(false)
        private set
    var listSource by mutableStateOf("")
        private set
    var listRefreshing by mutableStateOf(false)
        private set
    var listRefreshOk by mutableStateOf<Boolean?>(null)
        private set
    var listIssue by mutableStateOf<DataIssue?>(null)
        private set
    var listNotice by mutableStateOf<String?>(null)
        private set

    // ── 选中班 + 周课表 ──
    var selectedClass by mutableStateOf<AdminClass?>(null)
        private set
    var timetable by mutableStateOf<ClassTimetable?>(null)
        private set
    var ttSource by mutableStateOf("")
        private set
    var ttRefreshing by mutableStateOf(false)
        private set
    var ttRefreshOk by mutableStateOf<Boolean?>(null)
        private set
    var ttIssue by mutableStateOf<DataIssue?>(null)
        private set
    var ttNotice by mutableStateOf<String?>(null)
        private set
    var selectedWeek by mutableIntStateOf(1)

    // ── 教室占用 ──
    var campusId by mutableStateOf(DEFAULT_CAMPUS_ID)
        private set
    var buildings by mutableStateOf<List<BuildingInfo>>(emptyList())
        private set
    var buildingsLoading by mutableStateOf(false)
        private set
    var buildingsIssue by mutableStateOf<DataIssue?>(null)
        private set
    var selectedBuilding by mutableStateOf<BuildingInfo?>(null)
        private set
    var rooms by mutableStateOf<List<RoomInfo>>(emptyList())
        private set
    var roomsLoading by mutableStateOf(false)
        private set
    var roomsIssue by mutableStateOf<DataIssue?>(null)
        private set
    var selectedRoom by mutableStateOf<String?>(null)
        private set
    var occupancy by mutableStateOf<RoomOccupancy?>(null)
        private set
    var occSource by mutableStateOf("")
        private set
    var occRefreshing by mutableStateOf(false)
        private set
    var occRefreshOk by mutableStateOf<Boolean?>(null)
        private set
    var occIssue by mutableStateOf<DataIssue?>(null)
        private set
    var occNotice by mutableStateOf<String?>(null)
        private set

    private var initJob: Job? = null
    private var listJob: Job? = null
    private var ttJob: Job? = null
    private var buildingsJob: Job? = null
    private var roomJob: Job? = null

    // ── 角标 / 提示语义 ──
    // 班级课表页与教室占用页是两个目的地、各自一份 VM，所以两组派生只读互不覆盖：
    // 班级页看「班级列表 / 班级周课表」，教室页看「教学楼 / 教室字典 / 本楼排课」。

    val classSource: String
        get() = if (selectedClass != null) ttSource else listSource

    val classRefreshing: Boolean
        get() = if (selectedClass != null) ttRefreshing else listRefreshing

    val classRefreshOk: Boolean
        get() = if (selectedClass != null) ttRefreshOk == true else listRefreshOk == true

    val classIssue: DataIssue?
        get() = if (selectedClass != null) ttIssue else listIssue

    val classNotice: String?
        get() = if (selectedClass != null) ttNotice else listNotice

    val roomSource: String
        get() = occSource

    val roomRefreshing: Boolean
        get() = occRefreshing || buildingsLoading || roomsLoading

    val roomRefreshOk: Boolean
        get() = occRefreshOk == true

    val roomIssue: DataIssue?
        get() = occIssue ?: buildingsIssue ?: roomsIssue

    val roomNotice: String?
        get() = occNotice

    // ── 首屏：学期 + 当前周 ──

    /**
     * [withClassList] = false 时只准备学期上下文与当前周，不拉整学期班级列表
     * （教室占用页只用到学期，实测该列表有上千条）。
     */
    fun loadInitial(ctx: Context, force: Boolean = false, withClassList: Boolean = true) {
        initJob?.cancel()
        initJob = viewModelScope.launch(Dispatchers.IO) {
            val cachedSemesters = JwcxkPublicCache.readSemesters(ctx)
            val cachedWeek = JwcxkPublicCache.readCurrentWeek(ctx)
            var options = cachedSemesters?.data.orEmpty()
            if (options.isNotEmpty()) {
                semesters = options
                currentSemesterName = resolveSemesterName(
                    options,
                    cachedWeek?.data?.semesterName.orEmpty(),
                )
                currentWeek = cachedWeek?.data?.weekIndex?.takeIf { it in 1..30 } ?: 1
                if (selectedSemesterId.isEmpty() ||
                    options.none { it.id == selectedSemesterId }
                ) {
                    selectedSemesterId = pickSemesterId(options, currentSemesterName)
                    selectedWeek = if (isCurrentSemester) currentWeek else 1
                }
            }

            val needNet = force ||
                cachedSemesters == null || !JwcxkPublicCache.isDailyFresh(cachedSemesters.fetchedAt) ||
                cachedWeek == null || !JwcxkPublicCache.isDailyFresh(cachedWeek.fetchedAt)

            if (needNet) {
                try {
                    val bundle = ClassTableApi.fetchSemesterBundle()
                    if (!isActive) return@launch
                    options = bundle.options
                    semesters = options
                    currentSemesterName = resolveSemesterName(
                        options,
                        bundle.currentSemesterName,
                    )
                    // 当前周接口失败时 bundle.currentSemesterName 为空：优先沿用旧缓存，
                    // 不要用一个默认的「第 1 周」覆盖掉本来可用的缓存周次。
                    val netWeek = if (bundle.currentSemesterName.isBlank()) {
                        cachedWeek?.data?.weekIndex
                    } else {
                        bundle.currentWeek
                    }
                    currentWeek = netWeek?.takeIf { it in 1..30 } ?: 1
                    JwcxkPublicCache.writeSemesters(ctx, options)
                    JwcxkPublicCache.writeCurrentWeek(
                        ctx,
                        CurrentWeek(currentSemesterName, currentWeek),
                    )
                    if (selectedSemesterId.isEmpty() ||
                        options.none { it.id == selectedSemesterId }
                    ) {
                        selectedSemesterId = pickSemesterId(options, currentSemesterName)
                    }
                    selectedWeek = if (isCurrentSemester) currentWeek else 1
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ClassTable", "学期读取失败: ${e.javaClass.simpleName}: ${e.message}")
                    if (options.isEmpty()) {
                        initialized = true
                        listLoaded = true
                        listIssue = dataIssueOf(e)
                        return@launch
                    }
                }
            }

            initialized = true
            if (options.isEmpty()) {
                listLoaded = true
                listIssue = DataIssue.SERVER
                return@launch
            }
            if (selectedSemesterId.isEmpty()) {
                selectedSemesterId = pickSemesterId(options, currentSemesterName)
            }
            if (withClassList) loadClassList(ctx, force = force)
        }
    }

    fun selectSemester(ctx: Context, semesterId: String, withClassList: Boolean = true) {
        if (semesterId == selectedSemesterId) return
        selectedSemesterId = semesterId
        selectedClass = null
        timetable = null
        ttSource = ""
        ttIssue = null
        ttNotice = null
        ttRefreshing = false
        classes = emptyList()
        listLoaded = false
        listSource = ""
        listIssue = null
        listNotice = null
        listRefreshOk = null
        ttRefreshOk = null
        occRefreshOk = null
        // 教室占用是学期级数据：切学期必须清空，避免旧学期排课残留
        roomJob?.cancel()
        selectedBuilding = null
        rooms = emptyList()
        roomsIssue = null
        selectedRoom = null
        occupancy = null
        occSource = ""
        occIssue = null
        occNotice = null
        occRefreshing = false
        roomsLoading = false
        selectedWeek = if (isCurrentSemester) currentWeek else 1
        // 教室占用页只切学期上下文，不白拉班级列表
        if (withClassList) loadClassList(ctx, force = false)
    }

    /**
     * 服务端当前学期名按 trim 匹配 option；匹配不到就取第一个 option
     * （plan §2.2：第一个 option 即当前学期）。返回 option 里的标准名，
     * 保证「本周」/今天高亮只押在真正的当前学期上。
     */
    private fun resolveSemesterName(options: List<SemesterOption>, rawName: String): String {
        val name = rawName.trim()
        return options.firstOrNull { it.name.trim() == name }?.name
            ?: options.firstOrNull()?.name
            ?: ""
    }

    private fun pickSemesterId(options: List<SemesterOption>, currentName: String): String {
        val name = currentName.trim()
        return options.firstOrNull { it.name.trim() == name }?.id
            ?: options.firstOrNull()?.id
            ?: ""
    }

    // ── 班级列表 ──

    fun loadClassList(ctx: Context, force: Boolean = false) {
        val sid = selectedSemesterId
        if (sid.isEmpty()) return
        listJob?.cancel()
        listRefreshing = false
        listIssue = null
        listNotice = null
        listJob = viewModelScope.launch(Dispatchers.IO) {
            val cached = JwcxkPublicCache.readClassList(ctx, sid)
            if (!isActive || selectedSemesterId != sid) return@launch
            if (cached != null) {
                classes = cached.data
                listSource = ScoreCache.dailyLabel(cached.fetchedAt)
                listLoaded = true
            }
            if (!force && cached != null &&
                JwcxkPublicCache.isWeeklyFresh(cached.fetchedAt)
            ) {
                listRefreshOk = null
                return@launch
            }

            listRefreshing = true
            listRefreshOk = null
            try {
                val page = ClassTableApi.fetchClassList(sid)
                if (!isActive || selectedSemesterId != sid) return@launch
                if (page.totalRows == 0) {
                    // 老学期 3/1 返回 0 班是正常空态：写空列表按周缓存，避免旧列表反复回放
                    JwcxkPublicCache.writeClassList(ctx, sid, emptyList())
                    classes = emptyList()
                    listSource = DATA_SOURCE_LIVE
                    listIssue = null
                    listNotice = null
                    listLoaded = true
                    listRefreshOk = true
                    return@launch
                }
                JwcxkPublicCache.writeClassList(ctx, sid, page.classes)
                classes = page.classes
                listSource = DATA_SOURCE_LIVE
                listIssue = null
                listNotice = null
                listLoaded = true
                listRefreshOk = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive || selectedSemesterId != sid) return@launch
                val issue = dataIssueOf(e)
                if (cached == null) {
                    listIssue = issue
                    listSource = ""
                } else {
                    listIssue = issue
                    listNotice = staleNotice(dataIssueShort(issue))
                }
                listLoaded = true
                listRefreshOk = false
            } finally {
                if (isActive && selectedSemesterId == sid) listRefreshing = false
            }
        }
    }

    // ── 班级周课表 ──

    fun selectClass(ctx: Context, cls: AdminClass) {
        selectedClass = cls
        timetable = null
        ttSource = ""
        ttIssue = null
        ttNotice = null
        ttRefreshing = false
        selectedWeek = if (isCurrentSemester) currentWeek else 1
        loadTimetable(ctx, force = false)
    }

    fun clearSelectedClass() {
        ttJob?.cancel()
        selectedClass = null
        timetable = null
        ttSource = ""
        ttIssue = null
        ttNotice = null
        ttRefreshing = false
        ttRefreshOk = null
    }

    fun loadTimetable(ctx: Context, force: Boolean = false) {
        val cls = selectedClass ?: return
        val sid = selectedSemesterId
        ttJob?.cancel()
        ttRefreshing = false
        ttIssue = null
        ttNotice = null
        ttJob = viewModelScope.launch(Dispatchers.IO) {
            val cached = JwcxkPublicCache.readClassTimetable(ctx, sid, cls.id)
            if (!isActive || selectedClass?.id != cls.id || selectedSemesterId != sid) {
                return@launch
            }
            if (cached != null) {
                timetable = cached.data
                ttSource = ScoreCache.dailyLabel(cached.fetchedAt)
            }
            if (!force && cached != null &&
                JwcxkPublicCache.isWeeklyFresh(cached.fetchedAt)
            ) {
                ttRefreshOk = null
                return@launch
            }

            ttRefreshing = true
            ttRefreshOk = null
            try {
                val searchId = searchIdIfFresh(ctx)
                val result = ClassTableApi.fetchClassTimetable(sid, cls.id, searchId)
                if (!isActive || selectedClass?.id != cls.id ||
                    selectedSemesterId != sid
                ) {
                    return@launch
                }
                JwcxkPublicCache.writeSearchId(ctx, result.searchId)
                val built = ClassTimetableBuilder.build(result.rows, cls)
                if (built.rowCount == 0) {
                    // 正常空态；空结果不写缓存，避免把「瞬时为空」固化 7 天
                    timetable = built
                    ttSource = DATA_SOURCE_LIVE
                    ttIssue = null
                    ttNotice = null
                    ttRefreshOk = true
                    return@launch
                }
                if (built.entryCount == 0 && built.parseErrors > 0) {
                    ttIssue = DataIssue.SERVER
                    if (cached == null) {
                        timetable = null
                        ttSource = ""
                    } else {
                        // 窄条横幅只给结论；「课表文本全部无法解析」由 ttIssue 的错误面板承载
                        ttNotice = staleNotice("", shown = "上次课表")
                    }
                    ttRefreshOk = false
                    return@launch
                }
                JwcxkPublicCache.writeClassTimetable(ctx, sid, built)
                timetable = built
                ttSource = DATA_SOURCE_LIVE
                ttIssue = null
                ttNotice = if (built.parseErrors > 0) {
                    "有 ${built.parseErrors} 行课表文本无法解析，课表可能不完整"
                } else {
                    null
                }
                ttRefreshOk = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive || selectedClass?.id != cls.id ||
                    selectedSemesterId != sid
                ) {
                    return@launch
                }
                val issue = dataIssueOf(e)
                if (cached == null) {
                    ttIssue = issue
                    ttSource = ""
                } else {
                    ttIssue = issue
                    ttNotice = staleNotice(dataIssueShort(issue))
                }
                ttRefreshOk = false
            } finally {
                if (isActive && selectedClass?.id == cls.id &&
                    selectedSemesterId == sid
                ) {
                    ttRefreshing = false
                }
            }
        }
    }

    // ── 教室占用 ──

    fun selectCampus(ctx: Context, newCampusId: String) {
        if (newCampusId == campusId) return
        campusId = newCampusId
        roomJob?.cancel()
        occRefreshing = false
        roomsLoading = false
        selectedBuilding = null
        rooms = emptyList()
        roomsIssue = null
        selectedRoom = null
        occupancy = null
        occSource = ""
        occIssue = null
        occNotice = null
        buildings = emptyList()
        buildingsIssue = null
        loadBuildings(ctx, force = false)
    }

    /** 切到教室 tab 时调用；已有列表则不重复联网。遂宁校区没有教室排课，切到教室 tab 时回落成龙。 */
    fun ensureRoomData(ctx: Context) {
        if (campusId == "9") {
            selectCampus(ctx, DEFAULT_CAMPUS_ID)
            return
        }
        if (buildings.isEmpty() && !buildingsLoading && buildingsIssue == null) {
            loadBuildings(ctx, force = false)
        }
    }

    fun loadBuildings(ctx: Context, force: Boolean = false) {
        val cid = campusId
        buildingsJob?.cancel()
        buildingsLoading = false
        buildingsJob = viewModelScope.launch(Dispatchers.IO) {
            val cached = JwcxkPublicCache.readBuildings(ctx, cid)
            if (!isActive) return@launch
            if (cached != null) {
                buildings = cached.data
                buildingsIssue = null
            }
            if (!force && cached != null &&
                JwcxkPublicCache.isFresh(cached.fetchedAt, JwcxkPublicCache.TTL_30_DAYS_MS)
            ) {
                return@launch
            }
            buildingsLoading = true
            try {
                val list = ClassTableApi.fetchBuildings(cid)
                if (!isActive || campusId != cid) return@launch
                if (list.isNotEmpty()) {
                    JwcxkPublicCache.writeBuildings(ctx, cid, list)
                    buildings = list
                }
                buildingsIssue = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive || campusId != cid) return@launch
                // 字典失败：有旧字典继续用，不报错；无旧字典才让页面显示错误
                if (cached == null) {
                    buildings = emptyList()
                    buildingsIssue = dataIssueOf(e)
                }
            } finally {
                if (isActive && campusId == cid) buildingsLoading = false
            }
        }
    }

    fun selectBuilding(ctx: Context, building: BuildingInfo) {
        selectedBuilding = building
        rooms = emptyList()
        roomsIssue = null
        selectedRoom = null
        occupancy = null
        occSource = ""
        occIssue = null
        occNotice = null
        loadRoomsAndOccupancy(ctx, force = false)
    }

    fun selectRoom(roomName: String?) {
        selectedRoom = roomName
    }

    fun loadRoomsAndOccupancy(ctx: Context, force: Boolean = false) {
        val building = selectedBuilding ?: return
        val sid = selectedSemesterId
        // 学期未就绪时 sid 为空：请求与缓存 key 都不可用，直接早退等首屏完成
        if (sid.isEmpty()) return
        roomJob?.cancel()
        occRefreshing = false
        roomsLoading = false
        occIssue = null
        occNotice = null
        roomJob = viewModelScope.launch(Dispatchers.IO) {
            val cachedRooms = JwcxkPublicCache.readRooms(ctx, building.id)
            var roomList = cachedRooms?.data.orEmpty()
            val roomsStale = cachedRooms == null ||
                !JwcxkPublicCache.isFresh(
                    cachedRooms.fetchedAt,
                    JwcxkPublicCache.TTL_30_DAYS_MS,
                )
            val cached = JwcxkPublicCache.readRoomOccupancy(ctx, sid, building.id)
            if (!isActive || selectedBuilding?.id != building.id ||
                selectedSemesterId != sid
            ) {
                return@launch
            }
            // 字典文件被清掉但占用缓存还在时，用缓存里的 rooms 继续展示
            if (roomList.isEmpty() && cached != null) roomList = cached.data.rooms
            if (roomList.isEmpty() || force || roomsStale) {
                roomsLoading = true
                try {
                    val fetched = ClassTableApi.fetchRooms(building.id)
                    if (!isActive || selectedBuilding?.id != building.id ||
                        selectedSemesterId != sid
                    ) {
                        return@launch
                    }
                    if (fetched.isNotEmpty()) {
                        JwcxkPublicCache.writeRooms(ctx, building.id, fetched)
                        roomList = fetched
                    }
                    roomsIssue = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!isActive || selectedBuilding?.id != building.id ||
                        selectedSemesterId != sid
                    ) {
                        return@launch
                    }
                    if (roomList.isEmpty()) roomsIssue = dataIssueOf(e)
                } finally {
                    if (isActive && selectedBuilding?.id == building.id &&
                        selectedSemesterId == sid
                    ) {
                        roomsLoading = false
                    }
                }
            }
            if (!isActive || selectedBuilding?.id != building.id ||
                selectedSemesterId != sid
            ) {
                return@launch
            }
            rooms = roomList
            if (roomList.isEmpty()) {
                // 该楼没有教室字典：不拉 4 MB 排课也画不出任何格子
                occupancy = cached?.data ?: RoomOccupancy.empty(building.id, building.name)
                if (cached != null) occSource = ScoreCache.dailyLabel(cached.fetchedAt)
                if (roomsIssue != null) occIssue = roomsIssue
                return@launch
            }

            if (cached != null) {
                occupancy = cached.data
                occSource = ScoreCache.dailyLabel(cached.fetchedAt)
            }
            if (!force && cached != null &&
                JwcxkPublicCache.isDailyFresh(cached.fetchedAt)
            ) {
                occRefreshOk = null
                return@launch
            }

            occRefreshing = true
            occRefreshOk = null
            try {
                val searchId = searchIdIfFresh(ctx)
                val result = ClassTableApi.fetchRoomLessonRows(sid, building.id, searchId)
                if (!isActive || selectedBuilding?.id != building.id ||
                    selectedSemesterId != sid
                ) {
                    return@launch
                }
                JwcxkPublicCache.writeSearchId(ctx, result.searchId)
                val built = RoomOccupancyBuilder.build(
                    rows = result.rows,
                    rooms = roomList,
                    buildingId = building.id,
                    buildingName = building.name,
                )
                // 0 行也写空缓存（小文件，当天有效）：该楼本学期确实无排课
                JwcxkPublicCache.writeRoomOccupancy(ctx, sid, built)
                occupancy = built
                occSource = DATA_SOURCE_LIVE
                occIssue = null
                occNotice = if (built.parseErrors > 0) {
                    "有 ${built.parseErrors} 行课表文本无法解析，占用信息可能不完整"
                } else {
                    null
                }
                occRefreshOk = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive || selectedBuilding?.id != building.id ||
                    selectedSemesterId != sid
                ) {
                    return@launch
                }
                val issue = dataIssueOf(e)
                if (cached == null) {
                    occIssue = issue
                    occSource = ""
                } else {
                    occIssue = issue
                    occNotice = staleNotice(dataIssueShort(issue))
                }
                occRefreshOk = false
            } finally {
                if (isActive && selectedBuilding?.id == building.id &&
                    selectedSemesterId == sid
                ) {
                    occRefreshing = false
                }
            }
        }
    }

    // ── 刷新 / 周导航 / 回前台 ──

    // 两页各自调用自己那一支（同一份 VM 类型，不同目的地各一份实例）

    fun refreshClass(ctx: Context) {
        if (selectedClass != null) loadTimetable(ctx, force = true)
        else loadClassList(ctx, force = true)
    }

    fun onClassResume(ctx: Context) {
        if (selectedClass != null) loadTimetable(ctx, force = false)
        else loadInitial(ctx, force = false)
    }

    fun refreshRooms(ctx: Context) {
        if (selectedBuilding == null) loadBuildings(ctx, force = true)
        else {
            loadBuildings(ctx, force = true)
            loadRoomsAndOccupancy(ctx, force = true)
        }
    }

    fun onRoomResume(ctx: Context) {
        if (selectedBuilding == null) loadBuildings(ctx, force = false)
        else loadRoomsAndOccupancy(ctx, force = false)
    }

    fun prevWeek() {
        if (selectedWeek > 1) selectedWeek--
    }

    fun nextWeek() {
        if (selectedWeek < 30) selectedWeek++
    }

    fun thisWeek() {
        selectedWeek = currentWeek
    }

    /** search_view 按天有效；过期交给 API 重新解析入口（失败时 API 还有兜底常量） */
    private fun searchIdIfFresh(ctx: Context): String? {
        val cached = JwcxkPublicCache.readSearchId(ctx) ?: return null
        return cached.data.takeIf { JwcxkPublicCache.isDailyFresh(cached.fetchedAt) }
    }
}
