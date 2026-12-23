package cn.edu.sicnu.scnujw.ui.roomfree

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.jwcxk.Building
import cn.edu.sicnu.scnujw.core.jwcxk.Campus
import cn.edu.sicnu.scnujw.core.jwcxk.FreeListParam
import cn.edu.sicnu.scnujw.core.jwcxk.FreeRoom
import cn.edu.sicnu.scnujw.core.jwcxk.JwcxkClient
import cn.edu.sicnu.scnujw.core.jwcxk.RoomSimple
import cn.edu.sicnu.scnujw.core.jwcxk.RoomType
import cn.edu.sicnu.scnujw.core.jwcxk.TimeUnit
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuPaneDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuUnitTick
import cn.edu.sicnu.scnujw.ui.common.ScnuUnitTrack
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.picker.WheelPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// ── ViewModel ─────────────────────────────────────────────────────
//
// 查询语义（参数校验、取数、缓存）保持不变；本轮只补三类 UI 需要的只读派生状态：
//  ① issue / issueSubject：把异常归到 DataIssue，供 issueCopy 统一错误文案；
//  ② conditionSummary / weekdaySummary / facilitySummary：页头副标题与筛选摘要；
//  ③ periodSummary / rangeSummary：日期、周次、节次、钟点的一句话摘要。

class RoomFreeViewModel : ViewModel() {
    // 下拉数据
    var campuses by mutableStateOf<List<Campus>>(emptyList())
    var buildings by mutableStateOf<List<Building>>(emptyList())
    var rooms by mutableStateOf<List<RoomSimple>>(emptyList())
    var roomTypes by mutableStateOf<List<RoomType>>(emptyList())
    var units by mutableStateOf<List<TimeUnit>>(emptyList())

    // 选中值
    var selectedCampusId by mutableStateOf("")
    var selectedBuildingId by mutableStateOf("")
    var selectedRoomId by mutableStateOf("")
    var selectedRoomType by mutableStateOf<Int?>(null)
    var seatsGte by mutableStateOf("")

    // 时间模式
    var byWeek by mutableStateOf(false)
    var byTime by mutableStateOf(false)

    // 按教学周
    var selectedWeeks by mutableStateOf<List<String>>(emptyList())
    // 星期几默认选中今天（避免进页面就因缺星期几查询失败）
    var selectedWeekdays by mutableStateOf(listOf(LocalDate.now().dayOfWeek.value.toString()))

    // 按日期（默认今天）
    var startDate by mutableStateOf(LocalDate.now().toString())
    var endDate by mutableStateOf(LocalDate.now().toString())

    // 按节次
    var selectedUnits by mutableStateOf<List<String>>(emptyList())

    // 按时间
    var startTime by mutableStateOf("")
    var endTime by mutableStateOf("")

    // 结果
    var freeRooms by mutableStateOf<List<FreeRoom>>(emptyList())
    var searched by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var initialLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
        private set
    /** 表单校验提示（与网络/会话错误分开，不要画成「加载失败」） */
    var formError by mutableStateOf<String?>(null)

    /** 每成功查询一次 +1：UI 用它触发「筛选自动收起」，不依赖 loading/searched 的瞬时组合。 */
    var resultEpoch by mutableIntStateOf(0)
        private set
    /** 结果对应的条件签名：条件一改，屏幕上的旧结果就不再冒充当前查询。 */
    var resultSignature by mutableStateOf<String?>(null)
        private set

    /** 最近一次失败的分类；error != null 时与 [errorSubject] 一起交给 issueCopy。 */
    var issue by mutableStateOf<DataIssue?>(null)
        private set
    var issueSubject by mutableStateOf("空闲教室")
        private set

    // 学期信息
    var semesterStart by mutableStateOf<String?>(null)
    var totalWeeks by mutableIntStateOf(20)

    fun loadInitial() {
        if (initialLoading) return
        initialLoading = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 从 room-free 页面提取校区列表和教室类型（内嵌变量）
                val html = try {
                    JwcxkClient.fetchRenderedPage(JwcxkClient.ROUTE_ROOM_FREE).html()
                } catch (e: Exception) {
                    fail("校区与教室类型", e)
                    return@launch
                }

                campuses = extractCampuses(html)
                roomTypes = extractRoomTypes(html)
                // 页面没给出可用选项（多为会话过期或结构变化）：直接报错，不拿编造的选项顶替，
                // 否则用户看到「查询成功但没有结果」，真实原因被掩盖。
                if (campuses.isEmpty() || roomTypes.isEmpty()) {
                    fail("校区与教室类型", IllegalStateException("页面未返回校区/教室类型"))
                    return@launch
                }

                // 校区优先取登录信息里的校区（课表页出现的校区名），取不到再退回第一个
                val detected = detectCampusFromLogin(campuses)
                selectedCampusId = (detected ?: campuses.first()).id
                onCampusSelected()
            } catch (e: Exception) {
                fail("校区与教室类型", e)
            } finally {
                initialLoading = false
            }
        }
    }

    /** 从登录后的课表页（Ams 缓存）里统计校区名出现次数，出现最多的即本人所在校区。
     *  课表只含本人课程，因此校区分布天然收敛到 1 个（实测：成龙校区 40 次、其余 0 次）。 */
    private fun detectCampusFromLogin(campuses: List<Campus>): Campus? {
        val html = cn.edu.sicnu.scnujw.core.net.SessionManager
            .getJwcxkPage(JwcxkClient.ROUTE_COURSE_TABLE) ?: return null
        return campuses
            .map { it to html.windowed(it.nameZh.length).count { w -> w == it.nameZh } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    fun onCampusSelected() {
        if (selectedCampusId.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                buildings = JwcxkClient.fetchBuildings(selectedCampusId)
                units = JwcxkClient.fetchUnitCampus(selectedCampusId)
                semesterStart = JwcxkClient.fetchTableLayoutCampus(selectedCampusId)
                // 重置下游选择
                selectedBuildingId = ""
                rooms = emptyList()
                selectedRoomId = ""
                // 节次默认全选（全天），进来即可直接查询
                selectedUnits = units.map { it.value }
                error = null
                issue = null
            } catch (e: JwcxkClient.JwcxkSessionExpiredException) {
                android.util.Log.w("RoomFree", "jwcxk session expired", e)
                buildings = emptyList()
                units = emptyList()
                fail("校区与教学楼", e)
            } catch (e: Exception) {
                android.util.Log.e("RoomFree", "onCampusSelected failed", e)
                buildings = emptyList()
                units = emptyList()
                fail("校区与教学楼", e)
            }
        }
    }

    /**
     * 选教学楼后拉教室列表。失败时清空旧教室并给出提示——
     * 否则「新教学楼 + 上一栋楼的教室」会拼出一次不匹配的查询。
     */
    fun onBuildingSelected() {
        val building = selectedBuildingId
        if (building.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val list = JwcxkClient.fetchRooms(building)
                if (selectedBuildingId == building) {
                    rooms = list
                    selectedRoomId = ""
                    error = null
                    issue = null
                }
            } catch (e: Exception) {
                android.util.Log.w("RoomFree", "fetchRooms failed: ${e.javaClass.simpleName}")
                if (selectedBuildingId == building) {
                    rooms = emptyList()
                    selectedRoomId = ""
                    fail("教室列表", e)
                }
            }
        }
    }

    /** 快捷选日：起止日期同一天，星期几同步为该天的星期 */
    fun applyDay(day: LocalDate) {
        startDate = day.format(DATE_FMT)
        endDate = startDate
        selectedWeekdays = listOf(day.dayOfWeek.value.toString())
    }

    fun query() {
        // 校验提示走 formError，不占用 error（error 只表示请求失败）
        formError = null
        if (selectedCampusId.isEmpty()) { formError = "先选择校区再查询"; return }
        if (!byWeek && startDate.isEmpty()) { formError = "先填写起始日期再查询"; return }
        if (byWeek && selectedWeeks.isEmpty()) { formError = "先选择周次再查询"; return }
        if (byWeek && selectedWeekdays.isEmpty()) { formError = "先选择星期几再查询"; return }
        if (!byTime && selectedUnits.isEmpty()) { formError = "先选择节次再查询"; return }
        if (byTime && (startTime.isEmpty() || endTime.isEmpty())) { formError = "先填写起止时间再查询"; return }

        loading = true
        error = null
        issue = null
        searched = false

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val param = FreeListParam(
                    campusId = selectedCampusId,
                    buildingId = selectedBuildingId,
                    roomId = selectedRoomId,
                    roomType = selectedRoomType,
                    seatsForLessonGte = seatsGte.toIntOrNull(),
                    byWeek = byWeek,
                    byTime = byTime,
                    weeks = selectedWeeks,
                    startDateTime = if (byWeek) "" else startDate,
                    endDateTime = if (byWeek) "" else endDate,
                    units = selectedUnits,
                    startTime = startTime,
                    endTime = endTime,
                    weekdays = selectedWeekdays,
                )
                freeRooms = JwcxkClient.fetchRoomFreeList(param)
                searched = true
                resultSignature = conditionSignature()
                resultEpoch++
            } catch (e: Exception) {
                android.util.Log.w("RoomFree", "query failed: ${e.javaClass.simpleName}")
                fail("空闲教室", e)
            } finally {
                loading = false
            }
        }
    }

    fun clearError() {
        error = null
        issue = null
    }

    /** 统一记录失败：保留原 error 判定（error != null 即失败），分类与主语供 issueCopy 取文案。 */
    private fun fail(subject: String, e: Throwable) {
        issueSubject = subject
        issue = dataIssueOf(e)
        error = when (val it = issue) {
            DataIssue.AUTH_EXPIRED -> "登录状态已失效"
            DataIssue.NO_NETWORK -> "设备没有可用网络"
            DataIssue.NO_CAMPUS -> "无法连接校园网"
            else -> "教务系统没有正常响应"
        }
    }

    // ── 只读派生：摘要（不参与取数） ──

    val campusName: String
        get() = campuses.find { it.id == selectedCampusId }?.nameZh ?: "未选校区"

    val buildingName: String
        get() = buildings.find { it.id == selectedBuildingId }?.nameZh ?: "全部"

    val roomName: String
        get() = rooms.find { it.id == selectedRoomId }?.nameZh ?: "全部"

    /** 页头副标题：校区 + 地点 + 时间 + 星期，单行由页头自行省略。 */
    val conditionSummary: String
        get() = buildList {
            add(campusName)
            if (selectedBuildingId.isNotEmpty()) add(buildingName)
            if (selectedRoomId.isNotEmpty()) add(roomName)
            add(periodSummary)
            add(rangeSummary)
            // 单日查询时日期已经说明了星期，不再重复
            val sameDay = !byWeek && startDate.isNotEmpty() && startDate == endDate
            if (!sameDay && selectedWeekdays.size < 7) add(weekdaySummary)
        }.joinToString(" ")

    val periodSummary: String
        get() = if (byWeek) {
            val picked = selectedWeeks.mapNotNull { it.toIntOrNull() }.sorted()
            when {
                picked.isEmpty() -> "未选周次"
                picked.size == totalWeeks && picked.first() == 1 && picked.last() == totalWeeks ->
                    "第 1–$totalWeeks 周"
                picked.size == 1 -> "第 ${picked.first()} 周"
                picked.all { it % 2 == 1 } -> "单周"
                picked.all { it % 2 == 0 } -> "双周"
                else -> "已选 ${picked.size} 周"
            }
        } else {
            when {
                startDate.isEmpty() -> "未选日期"
                startDate == endDate -> friendlyDay(startDate)
                else -> "${mmdd(startDate)} ~ ${mmdd(endDate)}"
            }
        }

    val rangeSummary: String
        get() = if (byTime) {
            if (startTime.isEmpty() || endTime.isEmpty()) "未设时间" else "$startTime–$endTime"
        } else {
            val picked = selectedUnits.toSet()
            when {
                picked.isEmpty() -> "未选节次"
                units.isNotEmpty() && picked.size == units.size -> "全天"
                else -> {
                    val exactPart = units.groupBy { it.dayPart }
                        .entries.firstOrNull { (_, list) -> list.map { it.value }.toSet() == picked }
                    val parts = units.filter { it.value in picked }.map { it.dayPart }.distinct()
                    when {
                        exactPart != null -> partName(exactPart.key)
                        parts.size == 1 -> partName(parts.first())
                        else -> "已选 ${picked.size} 节"
                    }
                }
            }
        }

    val weekdaySummary: String
        get() {
            val days = selectedWeekdays.mapNotNull { it.toIntOrNull() }.sorted()
            return when {
                days.isEmpty() -> "未选"
                days.size == 7 -> "每天"
                days.size <= 2 -> days.joinToString("、") { weekdayName(it) }
                else -> "已选 ${days.size} 天"
            }
        }

    /** 「座位与类型」入口显示当前值，避免次要条件被折叠后不可见（§5.3）。 */
    val facilitySummary: String
        get() = buildList {
            seatsGte.toIntOrNull()?.let { add("≥ $it 座") }
            roomTypes.find { it.id == selectedRoomType }?.let { add(it.nameZh) }
        }.joinToString("、").ifEmpty { "不限" }

    /**
     * 结果是否对应当前条件。任何查询参数改变都会让签名变化：
     * 屏幕上的旧结果不再显示，避免「换了校区 / 改了日期，还留着上一批教室」。
     */
    val resultsCurrent: Boolean
        get() = resultSignature != null && resultSignature == conditionSignature()

    /** 查询条件的完整指纹（只读派生，不参与取数；与 FreeListParam 的字段一一对应）。 */
    private fun conditionSignature(): String = listOf(
        selectedCampusId,
        selectedBuildingId,
        selectedRoomId,
        selectedRoomType?.toString().orEmpty(),
        seatsGte,
        byWeek.toString(),
        byTime.toString(),
        selectedWeeks.joinToString(","),
        selectedWeekdays.joinToString(","),
        startDate,
        endDate,
        selectedUnits.joinToString(","),
        startTime,
        endTime,
    ).joinToString("|")

    // ── 辅助 ──

    private fun extractCampuses(html: String): List<Campus> {
        // 解析 _campusList = [{'text':'狮子山校区','value':1},...]
        // 注意：页面 JS 里中文是 \uXXXX 转义形式，且页面上有多组同形数组
        // （_roomTypeList/_units 等），必须按变量名分段，否则会混入其他列表
        val m = Regex("""_campusList\s*=\s*\[(.*?)\]\s*;""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: return emptyList()
        val itemRegex = """\{'text':'([^']+)','value':(\d+)\}""".toRegex()
        return itemRegex.findAll(m.groupValues[1]).map {
            Campus(it.groupValues[2], unicodeUnescape(it.groupValues[1]))
        }.toList()
    }

    private fun extractRoomTypes(html: String): List<RoomType> {
        // 解析 _roomTypeList = [{'text':'普通教室','value':2},...]（同样需解码 \uXXXX）
        val m = Regex("""_roomTypeList\s*=\s*\[(.*?)\]\s*;""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: return emptyList()
        val itemRegex = """\{'text':'([^']+)','value':(\d+)\}""".toRegex()
        return itemRegex.findAll(m.groupValues[1]).map {
            RoomType(it.groupValues[2].toInt(), unicodeUnescape(it.groupValues[1]))
        }.toList()
    }

    /** 解码页面内嵌 JS 里的 \uXXXX 转义（服务端输出中文为转义形式） */
    private fun unicodeUnescape(s: String): String {
        if (!s.contains("\\u")) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 5 < s.length && s[i + 1] == 'u') {
                val hex = s.substring(i + 2, i + 6)
                val code = hex.toIntOrNull(16)
                if (code != null) { sb.append(code.toChar()); i += 6; continue }
            }
            sb.append(s[i]); i++
        }
        return sb.toString()
    }
}

// ── Screen ────────────────────────────────────────────────────────

/** 星期写法全 App 统一用「周一…周日」（不用「星期一」） */
private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val MD_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

private fun weekdayName(value: Int): String = WEEKDAYS.getOrElse(value - 1) { "" }

private fun mmdd(iso: String): String =
    runCatching { LocalDate.parse(iso, DATE_FMT).format(MD_FMT) }.getOrDefault(iso)

private fun friendlyDay(iso: String): String {
    val day = runCatching { LocalDate.parse(iso, DATE_FMT) }.getOrNull() ?: return iso
    val today = LocalDate.now()
    return when (day) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> day.format(MD_FMT)
    }
}

private fun partName(dayPart: String): String = when (dayPart) {
    "MORNING" -> "上午"
    "NOON" -> "中午"
    "AFTERNOON" -> "下午"
    "EVENING" -> "晚上"
    else -> dayPart
}

/** 底部弹层种类：时间与座位/类型（多选与键盘输入）共用一套 ModalBottomSheet 宿主；
 *  教学楼 / 教室是长列表单选，直接走 [ScnuOptionDialog]，不经过这里。 */
private enum class RoomSheet { Time, More }

@Composable
fun RoomFreeScreen(vm: RoomFreeViewModel = viewModel(), nav: NavController? = null) {
    LaunchedEffect(Unit) { vm.loadInitial() }

    var filtersExpanded by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf<RoomSheet?>(null) }
    // 教学楼 / 教室是长列表单选：与时间、座位与类型弹层分开，直接交给 ScnuOptionDialog
    var buildingSheet by remember { mutableStateOf(false) }
    var roomSheet by remember { mutableStateOf(false) }

    val onVerify: () -> Unit = {
        nav?.navigate(
            "webauth?url=" + android.net.Uri.encode(
                "https://jwcxk.sicnu.edu.cn/student/sso/login"
            ) + "&ret=roomfree"
        )
        Unit
    }

    // 查询成功 → 自动收起筛选：结果回到第一屏，不必再滑过整张表单。
    // 用每次成功 +1 的 resultEpoch 触发，快速返回（loading 来不及变化）时也能收起。
    LaunchedEffect(vm.resultEpoch) {
        if (vm.resultEpoch > 0) filtersExpanded = false
    }

    // 结果按楼分组：一组一卡，房间行不再重复楼层以上信息
    val roomGroups = remember(vm.freeRooms) {
        vm.freeRooms.groupBy {
            it.buildingName.ifBlank { it.campusName }.ifBlank { "其他" }
        }
    }

    ScnuPage(
        title = "空闲教室",
        wideMaxWidth = 1200.dp,
        subtitle = vm.conditionSummary.takeIf { vm.campuses.isNotEmpty() },
        onBack = nav?.let { n -> { n.navigateUp() } },
        largeTitle = false,
        actions = {
            // 0 间不画徽章：空态已经说明「没有空教室」，徽章只做有结果时的计数
            if (vm.resultsCurrent && vm.freeRooms.isNotEmpty()) {
                ScnuBadge("${vm.freeRooms.size} 间")
            }
        },
    ) { padding ->
        // 页面底色由 ScnuPage 的容器铺，这里不再叠第二层 background
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.initialLoading -> ScnuStateView(
                    title = "正在读取校区与教室类型",
                    body = "首次进入需要从课表系统取一次基础数据。",
                    loading = true,
                )

                vm.campuses.isEmpty() -> InitPanel(vm = vm, onRetry = vm::loadInitial, onVerify = nav?.let { onVerify })

                // 平板：筛选常驻左栏，结果在右栏 —— 不用先滑过整张表单才看到教室。
                rememberTwoPane() -> ScnuResizableSplit(
                    id = "roomfree",
                    defaultFraction = 0.34f,
                    minFraction = 0.24f,
                    maxFraction = 0.55f,
                    left = {
                    // 左栏按比例分（约 1/3）：固定 380dp 在 800dp 竖屏平板上会把结果栏
                    // 挤到不足 340dp，楼名 + 教室名一换行就断得很难看。
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        ScnuDataCard(
                            modifier = Modifier.padding(
                                horizontal = ScnuSpace.m,
                                vertical = ScnuSpace.xs,
                            ),
                        ) {
                            FilterBlock(
                                vm = vm,
                                onPickBuilding = { buildingSheet = true },
                                onPickRoom = { roomSheet = true },
                                onPickTime = { sheet = RoomSheet.Time },
                                onPickMore = { sheet = RoomSheet.More },
                            )
                        }
                    }
                    },
                    right = {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = ScnuSpace.l),
                    ) {
                        roomFreeResults(
                            vm = vm,
                            roomGroups = roomGroups,
                            onVerify = nav?.let { onVerify },
                        )
                    }
                    },
                )

                // 底栏是浮层：末行要能滚出栏下，否则空教室结果永远被胶囊压住最后一行。
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = ScnuSpace.xl + LocalScnuNavBarInset.current),
                ) {
                    item(key = "filters") {
                        if (filtersExpanded) {
                            ScnuDataCard(
                                modifier = Modifier.padding(
                                    horizontal = ScnuSpace.m,
                                    vertical = ScnuSpace.xs,
                                ),
                            ) {
                                FilterBlock(
                                    vm = vm,
                                    onPickBuilding = { buildingSheet = true },
                                    onPickRoom = { roomSheet = true },
                                    onPickTime = { sheet = RoomSheet.Time },
                                    onPickMore = { sheet = RoomSheet.More },
                                )
                            }
                        } else {
                            CollapsedFilterBar { filtersExpanded = true }
                        }
                    }

                    roomFreeResults(
                        vm = vm,
                        roomGroups = roomGroups,
                        onVerify = nav?.let { onVerify },
                    )
                }
            }
        }
    }

    if (buildingSheet) {
        ScnuOptionDialog(
            visible = true,
            title = "选择教学楼",
            // 「全部教学楼」是默认项，id 用空串与 VM 的 selectedBuildingId 同一约定
            options = listOf(ScnuOption(id = "", label = "全部教学楼")) +
                vm.buildings.map { ScnuOption(id = it.id, label = it.nameZh) },
            selected = vm.selectedBuildingId,
            onSelect = { id ->
                vm.selectedBuildingId = id
                if (id.isEmpty()) {
                    // 回到「全部教学楼」等于清空教室链路：VM 的 onBuildingSelected 对空值不取数
                    vm.rooms = emptyList()
                    vm.selectedRoomId = ""
                    vm.clearError()
                } else {
                    vm.onBuildingSelected()
                }
            },
            onDismissRequest = { buildingSheet = false },
        )
    }

    if (roomSheet) {
        ScnuOptionDialog(
            visible = true,
            title = "选择教室",
            options = listOf(ScnuOption(id = "", label = "全部教室")) +
                vm.rooms.map { ScnuOption(id = it.id, label = it.nameZh) },
            selected = vm.selectedRoomId,
            onSelect = { vm.selectedRoomId = it },
            onDismissRequest = { roomSheet = false },
        )
    }

    sheet?.let { which ->
        RoomSheetHost(
            which = which,
            vm = vm,
            onDismiss = { sheet = null },
        )
    }
}

/**
 * 查询结果：错误 / 加载 / 空态 + 按楼分组。
 *
 * 抽成 [LazyListScope] 扩展是为了手机（筛选在列表里）与平板（筛选在左栏）共用同一份，
 * 两边的空态与重试口径不会漂。
 */
private fun LazyListScope.roomFreeResults(
    vm: RoomFreeViewModel,
    roomGroups: Map<String, List<FreeRoom>>,
    onVerify: (() -> Unit)?,
) {
                    when {
                        vm.error != null -> item(key = "error") {
                            IssuePanel(
                                vm = vm,
                                onRetry = { vm.query() },
                                onVerify = onVerify,
                            )
                        }

                        vm.loading && vm.freeRooms.isEmpty() -> item(key = "loading") {
                            ScnuStateView(
                                title = "正在查询空闲教室",
                                body = "正在比对课表占用情况。",
                                loading = true,
                            )
                        }

                        vm.resultsCurrent && vm.freeRooms.isEmpty() -> item(key = "empty") {
                            ScnuStateView(
                                title = "这段时间没有空教室",
                                body = "换一天，或把节次放宽到全天。",
                                actionLabel = "按今天全天再查",
                                onAction = {
                                    // 让按钮承诺成立：回到「今天 + 按节次全天」，而不是沿用当前周次/钟点模式
                                    vm.byWeek = false
                                    vm.byTime = false
                                    vm.applyDay(LocalDate.now())
                                    vm.selectedUnits = vm.units.map { it.value }
                                    vm.query()
                                },
                            )
                        }

                        vm.resultsCurrent && vm.freeRooms.isNotEmpty() -> {
                            if (vm.loading) {
                                item(key = "refreshing") {
                                    ScnuNotice(
                                        "正在查询空闲教室",
                                        modifier = Modifier.padding(
                                            horizontal = ScnuSpace.m,
                                            vertical = ScnuSpace.xxs,
                                        ),
                                        tone = ScnuNoticeTone.Info,
                                    )
                                }
                            }
                            roomGroups.forEach { (building, rooms) ->
                                item(key = "building-$building") {
                                    ScnuGroup(pageMargin = true, title = building) {
                                        rooms.forEachIndexed { index, room ->
                                            if (index > 0) ScnuDivider()
                                            RoomRow(room)
                                        }
                                    }
                                }
                            }
                            item(key = "bottom-space") { Spacer(Modifier.height(ScnuSpace.xl)) }
                        }
                    }
}

// ── 筛选区 ───────────────────────────────────────────────────────

/**
 * 筛选卡内容：两段（教室 / 时间）。
 *  ① 外露（常用）：校区 chip、教学楼 / 教室、时间模式（按日期 / 按教学周）、
 *     范围模式（按节次 / 按时间）、座位与类型入口、查询按钮；
 *  ② 弹层（多选、长列表、键盘输入）：周次、节次、具体日期 / 钟点、座位数、教室类型。
 * 只在本地改状态，点「查询」才发请求（与改动前一致）。
 */
@Composable
private fun FilterBlock(
    vm: RoomFreeViewModel,
    onPickBuilding: () -> Unit,
    onPickRoom: () -> Unit,
    onPickTime: () -> Unit,
    onPickMore: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        FilterLabel("教室")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            vm.campuses.forEach { campus ->
                ScnuChip(
                    selected = campus.id == vm.selectedCampusId,
                    onClick = {
                        if (campus.id != vm.selectedCampusId) {
                            vm.selectedCampusId = campus.id
                            vm.onCampusSelected()
                        }
                    },
                    label = campus.nameZh,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            Box(Modifier.weight(1f)) {
                ScnuPickerChip(
                    label = "教学楼",
                    value = vm.buildingName,
                    onClick = onPickBuilding,
                    enabled = vm.buildings.isNotEmpty(),
                )
            }
            Box(Modifier.weight(1f)) {
                ScnuPickerChip(
                    label = "教室",
                    value = vm.roomName,
                    onClick = onPickRoom,
                    enabled = vm.rooms.isNotEmpty(),
                )
            }
        }
        Box(Modifier.fillMaxWidth()) {
            ScnuPickerChip(
                label = "座位与类型",
                value = vm.facilitySummary,
                onClick = onPickMore,
            )
        }

        Spacer(Modifier.height(ScnuSpace.xxs))
        FilterLabel("时间")
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            ScnuChip(selected = !vm.byWeek, onClick = { vm.byWeek = false }, label = "按日期")
            ScnuChip(selected = vm.byWeek, onClick = { vm.byWeek = true }, label = "按教学周")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            Box(Modifier.weight(1f)) {
                ScnuPickerChip(
                    label = if (vm.byWeek) "周次" else "日期",
                    value = vm.periodSummary,
                    onClick = onPickTime,
                )
            }
            Box(Modifier.weight(1f)) {
                ScnuPickerChip(
                    label = "星期",
                    value = vm.weekdaySummary,
                    onClick = onPickTime,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            ScnuChip(selected = !vm.byTime, onClick = { vm.byTime = false }, label = "按节次")
            ScnuChip(
                selected = vm.byTime,
                onClick = {
                    // 切到时间模式就补齐默认时段：否则查询校验会拦下「空串」，
                    // 而滚轮上已经显示 08:00 / 18:00，屏上与参数不一致。
                    if (!vm.byTime) {
                        val start = parseClock(vm.startTime)?.snapToMinuteStep() ?: DefaultStartTime
                        val end = (parseClock(vm.endTime)?.snapToMinuteStep() ?: DefaultEndTime)
                            .coerceAtLeast(start)
                        vm.startTime = formatClock(start)
                        vm.endTime = formatClock(end)
                    }
                    vm.byTime = true
                },
                label = "按时间",
            )
        }
        Box(Modifier.fillMaxWidth()) {
            ScnuPickerChip(
                label = if (vm.byTime) "时间" else "节次",
                value = vm.rangeSummary,
                onClick = onPickTime,
            )
        }

        Spacer(Modifier.height(ScnuSpace.xxs))
        ScnuPrimaryButton(
            text = if (vm.loading) "查询中…" else "查询",
            onClick = vm::query,
            modifier = Modifier.fillMaxWidth(),
            enabled = !vm.loading,
        )
        // 表单校验提示：跟在按钮下方，不画成整页「加载失败」
        vm.formError?.let {
            Text(it, style = ScnuType.Description, color = cs.error)
        }
    }
}

/** 卡内小节标题：12sp 组标题，与分组页同一档。 */
@Composable
private fun FilterLabel(
    text: String,
    modifier: Modifier = Modifier.padding(top = ScnuSpace.xxs),
) {
    Text(
        text,
        style = ScnuType.GroupTitle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** 收起态：只留一个「修改条件」入口，条件摘要由页头副标题承担（同一信息不重复）。 */
@Composable
private fun CollapsedFilterBar(onExpand: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScnuPrimaryButton(
            text = "修改条件",
            onClick = onExpand,
            variant = ScnuButtonVariant.Secondary,
        )
    }
}

// ── 结果区 ───────────────────────────────────────────────────────

/**
 * 结果行：房间名 16 + 楼层 / 座位 13；备注并入次行，教室类型做尾部中性徽章。
 * 楼栋名由分组标题承担，行内不再重复。
 */
@Composable
private fun RoomRow(room: FreeRoom) {
    val summary = listOf(
        room.floor.takeIf { it > 0 }?.let { "${it} 楼" }.orEmpty(),
        room.seatsForLesson.takeIf { it > 0 }?.let { "${it} 座" }.orEmpty(),
        room.remark,
    ).filter { it.isNotBlank() }.joinToString("  ")
    val trailing: (@Composable () -> Unit)? = if (room.roomTypeName.isNotBlank()) {
        { ScnuBadge(room.roomTypeName, tone = ScnuBadgeTone.Neutral) }
    } else {
        null
    }
    ScnuRow(
        title = room.nameZh,
        summary = summary.ifBlank { null },
        trailing = trailing,
    )
}

/**
 * 页面级失败：无缓存可降级，因此整块替换为状态面板；
 * 文案统一走 [issueCopy]，登录失效给「去验证」，其它给 [RETRY]。
 */
@Composable
private fun IssuePanel(
    vm: RoomFreeViewModel,
    onRetry: () -> Unit,
    onVerify: (() -> Unit)?,
) {
    val issue = vm.issue ?: DataIssue.SERVER
    val copy = issueCopy(issue, vm.issueSubject, retryLabel = RETRY)
    val authExpired = issue == DataIssue.AUTH_EXPIRED
    ScnuStateView(
        title = copy.title,
        body = copy.body,
        isError = copy.isError,
        actionLabel = copy.action,
        onAction = if (authExpired) onVerify else onRetry,
        secondaryLabel = if (authExpired) RETRY else null,
        onSecondaryAction = if (authExpired) onRetry else null,
    )
}

/** 首次进入没有校区数据：区分「没登录」与「读取失败」两种原因。 */
@Composable
private fun InitPanel(vm: RoomFreeViewModel, onRetry: () -> Unit, onVerify: (() -> Unit)?) {
    if (vm.error != null) {
        IssuePanel(
            vm = vm,
            onRetry = {
                vm.clearError()
                onRetry()
            },
            onVerify = onVerify,
        )
    } else {
        ScnuStateView(
            title = "需要先登录课表系统",
            body = "登录后自动加载校区与教室类型。",
            actionLabel = if (onVerify != null) "去完成课表登录" else null,
            onAction = onVerify,
            secondaryLabel = RETRY,
            onSecondaryAction = onRetry,
        )
    }
}

// ── 弹层 ─────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoomSheetHost(
    which: RoomSheet,
    vm: RoomFreeViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        when (which) {
            RoomSheet.Time -> TimeSheet(vm = vm, onDismiss = onDismiss)
            RoomSheet.More -> MoreSheet(vm = vm, onDismiss = onDismiss)
        }
    }
}

/** 时间弹层：周次 / 日期 / 星期 / 节次 / 钟点，全部是当前查询要用的多选与输入。 */
@Composable
private fun TimeSheet(vm: RoomFreeViewModel, onDismiss: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .padding(horizontal = ScnuSpace.l),
    ) {
        Text(
            "时间",
            style = ScnuType.DialogTitle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        // 明细在弹层内滚动，「完成」固定在底部：节次多选有 20 项，按钮不能跟着沉到底
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            FilterLabel(
                if (vm.byWeek) "周次" else "日期",
                modifier = Modifier.padding(top = ScnuSpace.m, bottom = ScnuSpace.xs),
            )
            if (vm.byWeek) WeekPicker(vm) else DateFields(vm)

            FilterLabel(
                "星期",
                modifier = Modifier.padding(top = ScnuSpace.l, bottom = ScnuSpace.xs),
            )
            WeekdayPicker(vm)

            FilterLabel(
                if (vm.byTime) "钟点" else "节次",
                modifier = Modifier.padding(top = ScnuSpace.l, bottom = ScnuSpace.xs),
            )
            if (vm.byTime) TimeFields(vm) else UnitPicker(vm)
        }
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuPrimaryButton("完成", onDismiss, Modifier.fillMaxWidth())
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

/** 座位与类型弹层：两个次要条件，含键盘输入与互斥 chip。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreSheet(vm: RoomFreeViewModel, onDismiss: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 620.dp)
            .padding(horizontal = ScnuSpace.l),
    ) {
        Text(
            "座位与类型",
            style = ScnuType.DialogTitle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuTextField(
                value = vm.seatsGte,
                onValueChange = { vm.seatsGte = it.filter { c -> c.isDigit() } },
                label = "座位数 ≥",
                placeholder = "不限",
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            FilterLabel(
                "教室类型",
                modifier = Modifier.padding(top = ScnuSpace.l, bottom = ScnuSpace.xs),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                ScnuChip(
                    selected = vm.selectedRoomType == null,
                    onClick = { vm.selectedRoomType = null },
                    label = "不限",
                )
                vm.roomTypes.forEach { type ->
                    ScnuChip(
                        selected = vm.selectedRoomType == type.id,
                        onClick = { vm.selectedRoomType = if (vm.selectedRoomType == type.id) null else type.id },
                        label = type.nameZh,
                    )
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.s))
        ScnuPrimaryButton("完成", onDismiss, Modifier.fillMaxWidth())
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

// ── 弹层内的具体控件（均与 VM 字段一一对应，不新增查询参数） ────────

@Composable
private fun DateFields(vm: RoomFreeViewModel) {
    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        ScnuTextField(
            value = vm.startDate,
            onValueChange = { vm.startDate = it },
            label = "起始日期",
            placeholder = "yyyy-MM-dd",
            modifier = Modifier.weight(1f),
        )
        ScnuTextField(
            value = vm.endDate,
            onValueChange = { vm.endDate = it },
            label = "结束日期",
            placeholder = "yyyy-MM-dd",
            modifier = Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        QuickAction("今天") { vm.applyDay(LocalDate.now()) }
        QuickAction("明天") { vm.applyDay(LocalDate.now().plusDays(1)) }
    }
}

/** 钟点滚轮的分钟档位数：0..11 对应 00..55，步长 5 分钟。 */
private const val MINUTE_STEPS = 12

/** COUI 滚轮没有单位参数，列宽固定成库默认的 62dp，时/分两列才会像一对表盘。 */
private val ClockWheelWidth = 62.dp

/** 顶层常量 lambda：避免每次重组都换 formatter 实例，滚轮内部缓存不会被打断。 */
private val HourWheelFormatter: (Int) -> String = { "%02d".format(it) }
private val MinuteWheelFormatter: (Int) -> String = { "%02d".format(it * 5) }

private data class ClockTime(val hour: Int, val minute: Int) {
    val minutes: Int get() = hour * 60 + minute
}

private val DefaultStartTime = ClockTime(8, 0)
private val DefaultEndTime = ClockTime(18, 0)

/** `HH:mm` → 时刻；空串或非法返回 null，由界面决定兜底值。 */
private fun parseClock(raw: String): ClockTime? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return ClockTime(hour, minute)
}

/** 保持 ViewModel 的 `HH:mm` 字符串契约，下游查询代码不用改。 */
private fun formatClock(time: ClockTime): String = "%02d:%02d".format(time.hour, time.minute)

/** 滚轮只支持 5 分钟档；旧值落在档位之间时向下取整，避免显示与参数不一致。 */
private fun ClockTime.snapToMinuteStep(): ClockTime =
    ClockTime(hour, (minute / 5).coerceIn(0, MINUTE_STEPS - 1) * 5)

private fun ClockTime.coerceAtLeast(min: ClockTime): ClockTime =
    if (minutes < min.minutes) min else this

/**
 * 时间模式：两组「时 + 分」滚轮。库的 `WheelPicker` 没有单位参数，
 * 所以「时 / 分」与「开始 / 结束」都由页面自己画。
 */
@Composable
private fun TimeFields(vm: RoomFreeViewModel) {
    val start = (parseClock(vm.startTime) ?: DefaultStartTime).snapToMinuteStep()
    val end = (parseClock(vm.endTime) ?: DefaultEndTime).snapToMinuteStep().coerceAtLeast(start)

    // 滚轮显示的是规范化后的值；写回 ViewModel，屏上与查询参数才一致
    LaunchedEffect(start, end) {
        val s = formatClock(start)
        if (vm.startTime != s) vm.startTime = s
        val e = formatClock(end)
        if (vm.endTime != e) vm.endTime = e
    }

    Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        ClockWheelRow(
            label = "开始",
            accessibilityPrefix = "开始时间",
            time = start,
            onChange = { next ->
                vm.startTime = formatClock(next)
                // 结束不早于开始：只调开始时，把落在前面的结束一起钳到开始
                val currentEnd = parseClock(vm.endTime) ?: DefaultEndTime
                if (currentEnd.minutes < next.minutes) vm.endTime = formatClock(next)
            },
        )
        ClockWheelRow(
            label = "结束",
            accessibilityPrefix = "结束时间",
            time = end,
            onChange = { next ->
                val floor = parseClock(vm.startTime) ?: DefaultStartTime
                vm.endTime = formatClock(next.coerceAtLeast(floor))
            },
        )
    }
}

@Composable
private fun ClockWheelRow(
    label: String,
    accessibilityPrefix: String,
    time: ClockTime,
    onChange: (ClockTime) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ClockWheel(
            caption = "时",
            accessibilityLabel = "$accessibilityPrefix 小时",
            value = time.hour,
            valueRange = 0..23,
            formatter = HourWheelFormatter,
            onValueChange = { onChange(time.copy(hour = it)) },
        )
        ClockWheel(
            caption = "分",
            accessibilityLabel = "$accessibilityPrefix 分钟",
            value = time.minute / 5,
            valueRange = 0 until MINUTE_STEPS,
            formatter = MinuteWheelFormatter,
            onValueChange = { onChange(time.copy(minute = it * 5)) },
        )
    }
}

@Composable
private fun ClockWheel(
    caption: String,
    accessibilityLabel: String,
    value: Int,
    valueRange: IntRange,
    formatter: (Int) -> String,
    onValueChange: (Int) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            caption,
            style = ScnuType.Description,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WheelPicker(
            modifier = Modifier.width(ClockWheelWidth),
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            label = accessibilityLabel,
            clockTypeface = true,
            formatter = formatter,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekPicker(vm: RoomFreeViewModel) {
    val weeks = remember(vm.totalWeeks) { (1..vm.totalWeeks).map { it.toString() } }
    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        QuickAction("单周") { vm.selectedWeeks = weeks.filter { it.toInt() % 2 == 1 } }
        QuickAction("双周") { vm.selectedWeeks = weeks.filter { it.toInt() % 2 == 0 } }
        QuickAction("全部") { vm.selectedWeeks = weeks }
        QuickAction("清空") { vm.selectedWeeks = emptyList() }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        weeks.forEach { w ->
            val selected = w in vm.selectedWeeks
            ScnuChip(
                selected = selected,
                onClick = {
                    vm.selectedWeeks = if (selected) vm.selectedWeeks - w else vm.selectedWeeks + w
                },
                label = "第${w}周",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekdayPicker(vm: RoomFreeViewModel) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        WEEKDAYS.forEachIndexed { idx, name ->
            val value = (idx + 1).toString()
            val selected = value in vm.selectedWeekdays
            ScnuChip(
                selected = selected,
                onClick = {
                    vm.selectedWeekdays = if (selected) vm.selectedWeekdays - value
                    else vm.selectedWeekdays + value
                },
                label = name,
            )
        }
    }
}

@Composable
private fun UnitPicker(vm: RoomFreeViewModel) {
    val dayParts = remember(vm.units) { vm.units.groupBy { it.dayPart } }
    // 按 units 记忆：轨道手势以它为 key，选中集合变化不能重建这个列表
    val ticks = remember(vm.units) {
        vm.units.map { ScnuUnitTick(key = it.value, label = it.value, group = it.dayPart) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        dayParts.forEach { (part, list) ->
            QuickAction(partName(part)) { vm.selectedUnits = list.map { it.value } }
        }
        QuickAction("全天") { vm.selectedUnits = vm.units.map { it.value } }
    }
    Spacer(Modifier.height(ScnuSpace.xs))
    ScnuUnitTrack(
        ticks = ticks,
        selected = vm.selectedUnits.toSet(),
        onChange = { vm.selectedUnits = orderedUnitValues(vm.units, it) },
    )
    Text(
        unitSelectionSummary(vm.units, vm.selectedUnits.toSet()),
        style = ScnuType.Description,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        modifier = Modifier.padding(top = ScnuSpace.xs),
    )
    Text(
        "滑动多选",
        style = ScnuType.Caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = ScnuSpace.xxs),
    )
}

/** 快捷选择按钮：文字动作，48dp 触控区由 TextButton 保证（与筛选 chip 区分：它不是「选中态」）。 */
@Composable
private fun QuickAction(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        shape = ScnuGeometry.CapsuleShape,
        contentPadding = PaddingValues(horizontal = ScnuSpace.s, vertical = ScnuSpace.xxs),
    ) {
        Text(label, style = ScnuType.Label)
    }
}
