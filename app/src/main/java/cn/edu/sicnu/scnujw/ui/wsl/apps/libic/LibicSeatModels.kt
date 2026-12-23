package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import cn.edu.sicnu.scnujw.core.wsl.libic.MenuNode
import cn.edu.sicnu.scnujw.core.wsl.libic.ReserveDevice
import cn.edu.sicnu.scnujw.core.wsl.libic.ResvInfo
import cn.edu.sicnu.scnujw.core.wsl.libic.ResvStatus
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 时间选择粒度。`resvRule.timeInterval` 实测是 10 分钟；直接按 10 分钟铺 84 个选项没法用，
 * 这里固定 30 分钟（10/15/30 分钟粒度的公倍数），服务端仍按它自己的间隔规则校验。
 */
internal const val LIBIC_SLOT_STEP_MINUTES = 30

/**
 * 官方取消规则原文（API.md §2.5）：
 * 当日座位**必须到场签到后**才能取消；次日座位可在次日 8:00 前在线取消。
 * 页面必须原样展示，不能让用户以为随时可以退。
 */
internal const val LIBIC_CANCEL_RULE =
    "当天预约必须到馆签到后才能取消，次日预约可在次日 8:00 前在线取消。"

internal val COMPACT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.CHINA)
internal val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)
internal val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.CHINA)
internal val HOUR_MINUTE: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

/** 座位树的叶子（房间）。[path] 用于选择菜单，[name] 用于按钮上的短名。 */
data class LibicRoomLeaf(
    val id: Int,
    val name: String,
    val path: String,
    val remain: Int?,
    val total: Int?,
)

/**
 * 把 `seatMenu` / `homeMenu/seatTree` 的三层树压平成房间列表。
 *
 * 叶子 `id` 就是 `/reserve` 的 `roomIds`；`totalCount/remainCount` 只有叶子可靠（楼层/校区是子树汇总）。
 */
internal fun flattenRooms(nodes: List<MenuNode>, prefix: String = ""): List<LibicRoomLeaf> {
    val result = mutableListOf<LibicRoomLeaf>()
    nodes.forEach { node ->
        val path = if (prefix.isBlank()) node.name else "$prefix / ${node.name}"
        if (node.children.isEmpty()) {
            result += LibicRoomLeaf(
                id = node.id,
                name = node.name,
                path = path,
                remain = node.remainCount,
                total = node.totalCount,
            )
        } else {
            result += flattenRooms(node.children, path)
        }
    }
    return result
}

/**
 * 楼层（seatMenu 的中间层）及其下的房间。
 *
 * [path] 是父路径（如 `成龙校区 / 3楼`），用于唯一标识；[name] 只取最后一段给按钮用。
 */
data class LibicFloor(
    val path: String,
    val name: String,
    val rooms: List<LibicRoomLeaf>,
)

/**
 * 把压平后的房间按父路径分组：`seatMenu` 是 campus → floor → room 三层，
 * 但考研/外借菜单只有两层。按「房间路径的父路径」分组对两种形状都成立，不写死层级。
 */
internal fun groupFloors(rooms: List<LibicRoomLeaf>): List<LibicFloor> {
    val grouped = LinkedHashMap<String, MutableList<LibicRoomLeaf>>()
    rooms.forEach { room ->
        val parent = room.path.substringBeforeLast(" / ", "")
        grouped.getOrPut(parent) { mutableListOf() } += room
    }
    return grouped.map { (path, list) ->
        LibicFloor(
            path = path,
            name = path.substringAfterLast(" / ", path).ifBlank { "全部座位" },
            rooms = list,
        )
    }
}

/** 座位网格里的三种状态；「我的」预约也归入 [Occupied]，详情去「我的预约」页看。 */
enum class LibicSeatState { Free, Occupied, Unavailable }

/**
 * 单台设备在所选日期的状态。
 *
 * `/reserve.resvInfo` 是**当天全部**占用（含他人，已在上层解析时去掉姓名），
 * 因此「有任意一段记录」就按 [LibicSeatState.Occupied] 展示；`onlyView` 的设备只读，
 * 归为 [LibicSeatState.Unavailable]。真实的时段冲突仍由服务端在提交预约时裁决。
 */
internal fun seatStateOf(device: ReserveDevice): LibicSeatState = when {
    device.onlyView -> LibicSeatState.Unavailable
    device.resvInfo.isNotEmpty() -> LibicSeatState.Occupied
    else -> LibicSeatState.Free
}

/** 网格顺序：按设备序号（座位号）排，避免服务端返回顺序每天漂移。 */
internal fun sortedSeats(devices: List<ReserveDevice>): List<ReserveDevice> =
    devices.sortedWith(compareBy({ it.devSn }, { it.devId }))

/**
 * `"08:00"` / `"0800"` → 当天分钟数；解析失败返回 null。
 *
 * 服务端两种格式都有：`/reserve.openStart` 是 `"08:00"`，`/room/openTimes` 是 `"0800"`。
 */
internal fun minutesOfDay(value: String): Int? {
    val match = Regex("""^(\d{1,2}):?(\d{2})$""").find(value.trim()) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

internal fun formatMinutesOfDay(total: Int): String = "%02d:%02d".format(total / 60, total % 60)

/** 在 `openStart..openEnd` 内按 [stepMinutes] 生成开始时间（不含 openEnd 本身）。 */
internal fun timeSlots(
    openStart: String,
    openEnd: String,
    stepMinutes: Int = LIBIC_SLOT_STEP_MINUTES,
): List<String> {
    val start = minutesOfDay(openStart) ?: return emptyList()
    val end = minutesOfDay(openEnd) ?: return emptyList()
    val step = stepMinutes.coerceAtLeast(1)
    if (end <= start) return emptyList()
    return generateSequence(start) { it + step }
        .takeWhile { it < end }
        .map(::formatMinutesOfDay)
        .toList()
}

/**
 * 从 [start] 出发、不超过 `openEnd` 且落在 `minMinutes..maxMinutes` 内的时长选项。
 *
 * 只按 [stepMinutes] 的整数倍给值；一个都没有（剩余时间不足最短时长）时返回空列表。
 */
internal fun durationOptions(
    start: String,
    openEnd: String,
    minMinutes: Int,
    maxMinutes: Int,
    stepMinutes: Int = LIBIC_SLOT_STEP_MINUTES,
): List<Int> {
    val from = minutesOfDay(start) ?: return emptyList()
    val end = minutesOfDay(openEnd) ?: return emptyList()
    val step = stepMinutes.coerceAtLeast(1)
    val low = maxOf(minMinutes, step)
    val high = minOf(maxMinutes, end - from)
    if (high < low) return emptyList()
    val first = ((low + step - 1) / step) * step
    return generateSequence(first) { it + step }.takeWhile { it <= high }.toList()
}

internal fun addMinutes(start: String, minutes: Int): String? {
    val from = minutesOfDay(start) ?: return null
    val total = from + minutes
    if (total !in 0 until 24 * 60) return null
    return formatMinutesOfDay(total)
}

/**
 * 从 [start] 出发的结束时间选项：与 [durationOptions] 同一套上下限，保证
 * 「开始/结束」两端都落在 30 分钟粒度上，且时长满足 `resvRule.minResvTime/maxResvTime`。
 */
internal fun endSlots(
    start: String,
    openEnd: String,
    minMinutes: Int = LIBIC_SLOT_STEP_MINUTES,
    maxMinutes: Int = 240,
    stepMinutes: Int = LIBIC_SLOT_STEP_MINUTES,
): List<String> = durationOptions(start, openEnd, minMinutes, maxMinutes, stepMinutes)
    .mapNotNull { addMinutes(start, it) }

/** `"2026-11-06 09:00:00"` → `"09:00"`；不是这个格式就原样返回。 */
internal fun shortTime(value: String): String =
    if (value.length >= 16 && value[10] == ' ') value.substring(11, 16) else value

internal fun shortRange(start: String, end: String): String {
    val from = shortTime(start)
    val to = shortTime(end)
    return if (from.isBlank() || to.isBlank()) "" else "$from-$to"
}

/** `"2026-11-07 09:00:00"` → `"11-07 09:00"`；不是这个格式就原样返回。 */
internal fun shortDateTime(value: String): String =
    if (value.length >= 16 && value[4] == '-' && value[10] == ' ') value.substring(5, 16) else value

/**
 * 是否还值得显示「取消」：已结束 / 已签退的记录没有取消入口；其余交给服务端按
 * [LIBIC_CANCEL_RULE] 裁决（当日未签到会被拒绝，reason 原样展示）。
 */
internal fun canCancelReservation(resvStatus: Int): Boolean =
    resvStatus and (ResvStatus.FINISHED or ResvStatus.CHECKED_OUT) == 0

/** 当前登录账号在已加载设备上的预约（`resvInfo` 里 `isMine=true` 的那些）。 */
data class LibicMyReservation(
    val resvId: Long,
    val uuid: String,
    val deviceName: String,
    val roomName: String,
    val labName: String = "",
    val kindName: String = "",
    val startTime: String,
    val endTime: String,
    val resvStatus: Int,
    val checkTime: String? = null,
    val latestCheckInTime: String? = null,
    val tempLeaveEndTime: String? = null,
    val memo: String = "",
)
