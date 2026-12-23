package cn.edu.sicnu.scnujw.core.wsl.libic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * libic（四川师范大学「空间座位管理系统」）数据模型：登录挑战与只读查询的结果。
 *
 * 字段与可空性来自工作区 `scnu-wsl/apps/library-ic/SCHEMA.md`（2026-11-06 实测）。
 * 服务端元素的键数远多于本文件（`/reserve` 元素 42 键、`resvRule` 44 键），多余键在
 * [LibicClient] 解析时静默丢弃；这里不是逐字段 DTO 镜像，而是只保留能用的字段。
 *
 * **隐私**：`ResvInfo` / `DeviceRecord` 里的 `trueName`/`logonName` 是**别人**的姓名
 * （`/reserve` 会把同设备上他人的预约一起返回）。按 SCHEMA §16.1 的要求，这两个字段
 * 根本不出现在模型里——只保留一个 `isMine` 布尔值，调用方拿不到姓名，也就不可能写日志
 * 或展示到列表。`UserInfo` 是本账号资料，字段标了 [敏感] 的不要入库/打日志。
 */

// ═══════════════════════════════════════════════════════════════════
// 登录
// ═══════════════════════════════════════════════════════════════════

/** `GET /login/publicKey`：RSA 公钥（X.509/PKCS#8 Base64 体）+ 一次性 `nonceStr`。 */
data class LibicPublicKey(
    val publicKey: String,
    /** 必须与公钥同批使用：明文按 `密码 + ";" + nonceStr` 拼接后再加密 */
    val nonceStr: String,
)

/**
 * 一次登录挑战：公钥 + nonce + 图形验证码图片。
 *
 * [captchaJpeg] 是 `GET /captcha` 原样的 `image/jpeg` 字节（实测 104×38），
 * 交给 `BitmapFactory.decodeByteArray` 即可显示。
 */
data class LibicLoginChallenge(
    val publicKey: String,
    val nonceStr: String,
    val captchaJpeg: ByteArray,
)

/**
 * `POST /login/user` 成功后的结果。
 *
 * 服务端返回的 `data` 就是 [UserInfo]（32 键）再加一个 `token`。两者同时写入
 * [LibicSession]：后续请求默认用内存里的 token，`ic-cookie` 由 CookieJar 自动携带。
 */
data class LibicLoginResult(
    val token: String,
    val user: UserInfo,
)

// ═══════════════════════════════════════════════════════════════════
// 通用
// ═══════════════════════════════════════════════════════════════════

/** `/sysConfig/public` 的一条配置。`sysValue` 一律是字符串（布尔是 "0"/"1"）。 */
data class SysConfig(
    val uuid: String,
    val sid: Int,
    val sysKind: Int,
    val sysKey: String,
    val sysValue: String?,
    val memo: String?,
)

/** `/seatDevice/resvStatus`：全馆实时座位状态（分钟级变化，免登录）。 */
data class GlobalStatus(
    val available: Int,
    val used: Int,
)

/**
 * `/news`、`/news/questions` 的一条通知。
 *
 * [content] 已在解析时用 [decodeNoticeHtml] 解码（对纯 HTML 幂等）。
 * 发布者字段（accno/logonname/truename）实测恒 null，不建模。
 */
data class Notice(
    val uuid: String,
    val sid: Int,
    val title: String,
    val content: String,
    val gmtCreate: Long,
    val gmtModified: Long,
    val isDel: Int,
    val status: Int,
    /** 1=通知公告，2=常见问题 */
    val kind: Int,
    val sort: Int,
    val top: Boolean,
)

private val NOTICE_TOKENS = mapOf(
    "PA==" to "<",
    "Pg==" to ">",
    "Ig==" to "\"",
    "Jg==" to "&",
)

/**
 * 解码通知正文里被转义的 4 个 HTML 字符。
 *
 * **不要**用正则去逐段 base64 解码：实测会吞掉相邻字符。对本来就是正常 HTML 的
 * 条目（2025 及更早）跑这个函数是无害的（幂等）。空串返回空串。
 */
fun decodeNoticeHtml(raw: String): String =
    NOTICE_TOKENS.entries.fold(raw) { acc, (token, ch) -> acc.replace(token, ch) }

// ═══════════════════════════════════════════════════════════════════
// 菜单树 / 空间类型
// ═══════════════════════════════════════════════════════════════════

/** `/homeCampus?sysKind=8`：校区。顺序即服务端返回顺序（无排序字段）。 */
data class Campus(
    val id: Int,
    val name: String,
    val spanDay: Boolean,
    val onlyUsedByDept: Boolean,
)

/**
 * 菜单树节点。`seatMenu` / `homeMenu/seatTree` / `psgSeatMenu` / `borrowMenu` 共用。
 *
 * 层级差异（实测）：campus 无 `deptId`；floor 有 `deptId` 无 `property`；叶子有
 * `property` 无 `deptId`；`borrowMenu` 根/叶都没有 `totalCount/remainCount`。
 * 所以这些字段全部可空，一套类型递归即可。**叶子 `id` 就是 `/reserve` 的 `roomIds`**。
 */
data class MenuNode(
    val id: Int,
    val name: String,
    val totalCount: Int? = null,
    val remainCount: Int? = null,
    val spanDay: Boolean = false,
    /** [敏感] 仅楼层节点带：院系限制 */
    val deptId: Int? = null,
    /** 仅房间叶子带，值域未验证 */
    val property: Int? = null,
    val onlyUsedByDept: Boolean = false,
    val children: List<MenuNode> = emptyList(),
)

/**
 * `/roomMenu`、`/activityMenu`（两者响应逐字段相同）。
 *
 * `kindId` 是「空间/馆别」类型 id，**不是** `/reserve` 的 `kindIds`（那是设备类型）。
 */
data class SpaceKind(
    val uuid: String,
    val kindId: Int,
    val kindName: String,
    val kindClass: Int,
    /** 16=物理空间类；未来学习中心为 0 */
    val kindProp: Int,
    val kindUrl: String?,
    val kindInfo: String?,
    val gmtCreate: Long,
    val gmtModified: Long,
    val orderNum: Int,
    val isDel: Int,
    val memo: String?,
    /** 预约须知文案 */
    val resvMemo: String?,
    val spanDay: Boolean,
    val kindResvLimitNum: Int?,
    val campusId: Int?,
)

/**
 * `/home/page/room/idle`：按空间类型聚合的余位。
 *
 * 服务端字段拼写就是 `idelQuantity`（少一个 d），[LibicClient] 解析时读的就是这个键；
 * 若照常规写成 `idleQuantity` 会恒为 0。
 */
data class SpaceIdle(
    val name: String,
    val idleQuantity: Int,
    val totalQuantity: Int,
)

// ═══════════════════════════════════════════════════════════════════
// 预约列表 /reserve
// ═══════════════════════════════════════════════════════════════════

/**
 * `/reserve` 的一条设备（座位/空间）。
 *
 * 服务端还有 11 个恒为 null 的键（icon/endDayOpenInfo/addServices/deviceAttributes/
 * usePersonType/maintenanceTime/startDayOfWeek/deadlineTime/timeScopeOpenInfo/resvMemo/
 * msideCoordinate），不建模。
 */
data class ReserveDevice(
    val devId: Int,
    val devSn: Int,
    val devName: String,
    val minUser: Int,
    val maxUser: Int,
    val devStatus: Int,
    val devProp: Int,
    /** 座位图坐标，"x,y" */
    val coordinate: String,
    /** **设备类型** id（不是 roomMenu.kindId） */
    val kindId: Int,
    val kindName: String,
    val roomId: Int,
    /** 房间物理编号（座位类为 "1"，空间类为 "104"）→ `/roomDevice/devInfo` 入参 */
    val roomSn: String,
    val openRulesn: Int,
    val openState: Int,
    val roomName: String,
    val roomProp: Int,
    val labId: Int,
    val labName: String,
    val labProp: Int,
    /** "08:00"（带冒号，与 `/room/openTimes` 的 "0800" 不同） */
    val openStart: String,
    val openEnd: String,
    val resvRule: ResvRule?,
    val kindUrl: String?,
    val kindProp: Int,
    val openTimes: List<OpenTime>,
    /** 该设备当日的占用，**含他人记录**；模型已丢弃他人姓名 */
    val resvInfo: List<ResvInfo>,
    /** 键 "1"/"2"/"4" → 座位图点大小（是字符串键，不是数字） */
    val pointSize: Map<String, Int>,
    /** 键 "1"/"2"/"4" → 字号 */
    val textSize: Map<String, Int>,
    /** true=只读（不可约） */
    val onlyView: Boolean,
    val pointProperty: Int,
    val campusId: Int,
)

/** `/reserve.openTimes[]`；这里的时间是 "08:00"（与 `/room/openTimes` 的 "0800" 不能共用解析）。 */
data class OpenTime(
    val openStartTime: String,
    val openEndTime: String,
    val openLimit: Int?,
)

/**
 * `/reserve.resvInfo[]`：某设备当日的占用记录（含他人）。
 *
 * 刻意**不含** `trueName`/`logonName`：服务端返回的是别人的姓名，按项目约定不入模型。
 * [isMine] 是解析时把 `logonName` 与当前登录账号比对出来的布尔值，姓名读完即丢。
 */
data class ResvInfo(
    val uuid: String,
    val resvId: Long,
    val startTime: String,
    val endTime: String,
    val title: String?,
    val resvStatus: Int,
    val resvEndRealTime: String?,
    val devId: Int,
    /** 是否是当前登录账号的预约（未登录 / 无法比对时为 false） */
    val isMine: Boolean = false,
)

/**
 * `/reserve.resvRule`。44 键里只建了交互会用到的 17 个，其余忽略。
 *
 * 注意 [devId] 是 **String**（同一份响应里 [ReserveDevice.devId] 是 Int）。
 */
data class ResvRule(
    val ruleId: Int,
    val ruleName: String,
    val classKind: Int,
    val minResvTime: Int,
    val maxResvTime: Int,
    val timeInterval: Int,
    val cancelTime: Int,
    val resvEndNewTime: Int,
    val earliestResvTime: Int,
    val latestResvTime: Int,
    val freezingTime: Int,
    val endMode: Int,
    val rangeNum: Int,
    val devId: String,
    val devKindList: String,
    val devRoomList: String,
    val uuid: String,
)

// ═══════════════════════════════════════════════════════════════════
// 预约周边
// ═══════════════════════════════════════════════════════════════════

/**
 * `/reserve/record`：**某台设备**的预约记录（不是「我的」）。时间格式 `yyyy-MM-dd HH:mm:ss`。
 *
 * 同样丢弃他人姓名；[isMine] 由 `logonName` 与当前登录账号比对得出。
 */
data class DeviceRecord(
    val uuid: String,
    val resvId: Long,
    val startTime: String,
    val endTime: String,
    val title: String?,
    val resvStatus: Int,
    val resvEndRealTime: String?,
    val devId: Int,
    /** 是否是当前登录账号的预约（未登录 / 无法比对时为 false） */
    val isMine: Boolean = false,
)

/**
 * `/reserve/endList` 的元素。
 *
 * ⚠ 本账号无已结束记录，字段形状来自前端模板推断（SCHEMA §11），全部给默认值兜底。
 */
data class EndListItem(
    val resvId: Long = 0,
    val uuid: String = "",
    val resvStatus: Int = 0,
    val resvBeginTime: String = "",
    val resvEndTime: String = "",
    val devName: String = "",
    val roomName: String = "",
    val labName: String = "",
    val classKind: Int = 0,
    val myStatus: String = "",
    val statusList: List<String> = emptyList(),
)

/** `/reserve/entrance`：入馆**名额**（不是门禁流水）。 */
data class EntranceInfo(
    val groupTimesReserveInfo: List<EntranceSlot> = emptyList(),
    val openGroups: List<EntranceDay> = emptyList(),
)

data class EntranceSlot(
    val ruleGroupTime: EntranceRange?,
    val openNum: Int,
    val useNum: Int,
)

data class EntranceRange(
    val startTime: String,
    val endTime: String,
    val openLimit: Int?,
)

data class EntranceDay(
    val resvDate: String,
    val openState: Boolean,
)

// ═══════════════════════════════════════════════════════════════════
// 房间 / 设备 / 开放时段
// ═══════════════════════════════════════════════════════════════════

/** `/room/openTimes`：按天展开。 */
data class DayOpenTimes(
    val fixedDay: String,
    val openTimes: List<RoomOpenTime> = emptyList(),
)

/** `/room/openTimes[].openTimes[]`；时间是 **"0800"（无冒号）**。 */
data class RoomOpenTime(
    val openStartTime: String,
    val openEndTime: String,
    val openLimit: Int?,
)

/** `/roomDevice/devInfo`：一个 roomSn 可能对应多台设备。 */
data class DeviceInRoom(
    val devName: String,
    val devId: Int,
    val labId: Int,
    val labName: String,
    val roomId: Int,
    val roomName: String,
    val kindId: Int,
    val kindName: String,
    val kindProp: Int,
    val spanDay: Boolean,
    val menuType: Int,
)

/** `/seatRoom/open`、`/psgSeat/open`：0=周日 … 6=周六，只表示「这天开不开放」。 */
data class WeekOpen(
    val week: List<Int> = emptyList(),
)

/**
 * `/seatRoom/openScope`：每天的首末时段。
 *
 * `firstTime[0] == firstTime[1]`（如 `["00:00","00:00"]`）表示**当天不开放**（前端就是这么判的）。
 */
data class DayScope(
    val firstTime: List<String> = emptyList(),
    val dayOfWeek: Int = 0,
)

// ═══════════════════════════════════════════════════════════════════
// 设备外借
// ═══════════════════════════════════════════════════════════════════

/** `/borrow/reserve/kind`：当前可借库存。 */
data class BorrowKind(
    val remainingAmount: Int,
    val kindName: String,
    val kindId: Int,
    val kindProp: Int,
)

/** `/borrow/reserve/timeScope`：HHmm 整数（700 = 07:00）。 */
data class BorrowTimeScope(
    val beginTime: Int,
    val endTime: Int,
)

/**
 * `/borrow/reserve/own` 的元素。
 *
 * ⚠ 本账号无记录，形状来自模板推断（SCHEMA §13），全部给默认值兜底。
 */
data class BorrowOwnItem(
    val resvId: Long = 0,
    val uuid: String = "",
    val devName: String = "",
    val beginDate: String = "",
    val endDate: String = "",
    val myStatus: String = "",
    val statusList: List<String> = emptyList(),
)

// ═══════════════════════════════════════════════════════════════════
// 信用 / 留言 / 活动
// ═══════════════════════════════════════════════════════════════════

/**
 * `/feedback/open`、`/feedback/own` 的元素。
 *
 * 丢弃 `logonName`/`applyName`（[敏感]）。
 */
data class FeedbackItem(
    val uuid: String = "",
    val resvStatus: Int = 0,
    val myStatus: String = "",
    val statusList: List<String> = emptyList(),
    val resvBeginTime: String = "",
    val resvEndTime: String = "",
    val devName: String = "",
    val roomName: String = "",
    val labName: String = "",
    val testName: String = "",
)

/**
 * `/creditPunishRec/surPlus`：剩余信用分（不是停用天数）。
 *
 * 服务端同时下发 `total1` 与纯类型号 `"1"` 两个重复语义的键；这里两套都保留。
 * 座位/空间满分 300，考研座位 100。
 */
data class CreditSurplus(
    val totalSpace: Int,
    val space: Int,
    val totalSeat: Int,
    val seat: Int,
    val totalPsg: Int,
    val psg: Int,
)

/**
 * `/activityReview/all` 的元素。
 *
 * ⚠ 该馆 `data=null`，全部字段来自模板推断（SCHEMA §14）。
 */
data class ActivityReview(
    val uuid: String = "",
    val title: String = "",
    val image: String = "",
    val time: String = "",
    val reviewTitle: String = "",
    val testName: String = "",
    val resvBeginTime: String = "",
)

// ═══════════════════════════════════════════════════════════════════
// 当前用户
// ═══════════════════════════════════════════════════════════════════

/**
 * `/auth/userInfo`：本账号资料（32 键，实测）。
 *
 * 标 [敏感] 的字段不要打日志、不要入库、不要进公共列表。`token` 故意不建模：
 * 它是冗余凭据，且客户端调用时本来就由调用方传入，放进模型只会增加泄露面。
 *
 * 空串与 null 都可能出现（`idCard`、`email` 实测空串），判断请用 `isBlank()`。
 */
data class UserInfo(
    /** [敏感] 用户唯一 id */
    val uuid: String,
    /** [敏感] 账号数字 id */
    val accNo: Int,
    /** [敏感] 学号/工号 */
    val pid: String,
    /** [敏感] 登录名 */
    val logonName: String,
    /** [敏感] 一卡通卡号 */
    val cardNo: String,
    /** [敏感] 卡物理 id（可能是负数串） */
    val cardId: String,
    /** [敏感] 身份证号（实测空串） */
    val idCard: String,
    /** [敏感] 真实姓名 */
    val trueName: String,
    /** 1=学生（其余值域未验证） */
    val kind: Int,
    val ident: Int,
    val status: Int,
    val localstatus: Int,
    /** [敏感] 班级 id */
    val classId: Int,
    /** [敏感] 学院+年级+班级全名 */
    val className: String,
    val subsidy: Int,
    /** 1=男（未穷举） */
    val sex: Int,
    /** [敏感] 手机号 */
    val handPhone: String,
    /** [敏感] 邮箱（可能为空串） */
    val email: String,
    /** [敏感] 院系 id */
    val deptId: Int,
    /** [敏感] 院系名 */
    val deptName: String,
    /** [敏感] 生日 epoch ms */
    val birthday: Long,
    val balance: Int,
    val freeTime: Int,
    val manager: Int,
    val property: Int,
    /** 推测为账号/密码过期时间（epoch ms） */
    val expiredDate: Long,
    /** 推测「是否有考研座位资格」 */
    val psgSeatUser: Boolean,
    val useQuota: Int? = null,
    val roleId: Int? = null,
    val roleLevel: Int? = null,
    /** 权限集；学生为空数组 */
    val permsSet: List<String> = emptyList(),
)

// ═══════════════════════════════════════════════════════════════════
// 位掩码
// ═══════════════════════════════════════════════════════════════════

/**
 * `resvStatus` / `myStatus` 的位掩码常量（来自前端 i18n 映射）。
 *
 * **不要改成 enum**：值域没有穷举过，实测出现过 1093 = 1024+64+4+1 这种含未知位的值。
 */
object ResvStatus {
    const val BOOKED = 1
    const val CHECKED_IN = 4
    const val TEMP_LEAVE = 8
    const val VIOLATION = 16
    const val FINISHED = 128
    const val AUDITING = 256
    const val AUDIT_FAILED = 512
    const val AUDIT_PASSED = 1024
    const val CHECKED_OUT = 4096
    const val REPORTED = 16384

    /**
     * 历史位：已结束 / 已签退 / 违约 / 被举报 / 审核失败。
     *
     * 这些记录只进「最近预约历史」，不算仍存在的预约。首页条与图书馆页共用这一份掩码。
     */
    const val INACTIVE_MASK = FINISHED or CHECKED_OUT or VIOLATION or REPORTED or AUDIT_FAILED
}

private val LIBIC_DATE_TIME_FORMATS = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    DateTimeFormatter.ISO_LOCAL_DATE_TIME,
)

/** libic 时间字段统一解析；解析失败返回 null（调用方不要把失败当「已过期」）。 */
internal fun parseLibicDateTime(raw: String): LocalDateTime? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    LIBIC_DATE_TIME_FORMATS.forEach { fmt ->
        runCatching { return LocalDateTime.parse(text, fmt) }
    }
    return runCatching { LocalDate.parse(text.take(10)).atStartOfDay() }.getOrNull()
}

/** 状态仍是「进行中/待开始」且结束时间还没到。 */
fun MyReservation.isActiveAt(now: LocalDateTime): Boolean {
    if (resvStatus and ResvStatus.INACTIVE_MASK != 0) return false
    val end = parseLibicDateTime(endTime) ?: return true
    return end.isAfter(now)
}

/** 已经开始但还没结束（用于「进行中 / 待开始」文案）。 */
fun MyReservation.isOngoingAt(now: LocalDateTime): Boolean {
    if (!isActiveAt(now)) return false
    val start = parseLibicDateTime(startTime) ?: return true
    return !start.isAfter(now)
}

/**
 * 首页预约条的数据：待开始 + 今日/未来进行中的预约，按开始时间排序。
 *
 * 「今日」不是单独条件——今天待开始、今天进行中、明天待开始都算；已结束/违约不算。
 */
fun activeReservationsAt(
    reservations: List<MyReservation>,
    now: LocalDateTime,
): List<MyReservation> = reservations
    .filter { it.isActiveAt(now) }
    .sortedBy { it.startTime }

/** 把状态位翻译成可展示的中文；未知位（如 64）不显示。 */
fun Int.resvStatusLabel(): String = buildList {
    if (this@resvStatusLabel and ResvStatus.BOOKED != 0) add("已预约")
    if (this@resvStatusLabel and ResvStatus.CHECKED_IN != 0) add("已签到")
    if (this@resvStatusLabel and ResvStatus.TEMP_LEAVE != 0) add("暂离")
    if (this@resvStatusLabel and ResvStatus.VIOLATION != 0) add("违约")
    if (this@resvStatusLabel and ResvStatus.FINISHED != 0) add("已结束")
    if (this@resvStatusLabel and ResvStatus.AUDITING != 0) add("审核中")
    if (this@resvStatusLabel and ResvStatus.AUDIT_FAILED != 0) add("审核失败")
    if (this@resvStatusLabel and ResvStatus.AUDIT_PASSED != 0) add("审核通过")
    if (this@resvStatusLabel and ResvStatus.CHECKED_OUT != 0) add("已签退")
    if (this@resvStatusLabel and ResvStatus.REPORTED != 0) add("被举报")
}.joinToString(" / ")

/**
 * 「我的预约」条目（`GET /reserve/resvInfo` 的 `data[]`）。
 *
 * 与 [ResvInfo] 不同：这里的记录**就是本人的**，服务端已按登录态过滤，
 * 不需要再比对 logonName；也**不含**他人姓名。
 * 字段名按前端「预约管理」模板取值（resvBeginTime/EndTime + devName/roomName）。
 */
data class MyReservation(
    val resvId: Long,
    val uuid: String,
    val deviceName: String,
    val roomName: String,
    val labName: String = "",
    val campusId: Int = 0,
    val kindName: String = "",
    val startTime: String,
    val endTime: String,
    val resvStatus: Int,
    val statusText: String? = null,
    /**
     * `resvCheckTime`：**下单/校验时间**（实测等于创建预约的时刻），不是签到时间。
     * 真正的签到时间是 `signTime`（未签到为 null）。
     */
    val checkTime: String? = null,
    /** 最晚应签到时间 */
    val latestCheckInTime: String? = null,
    /** 暂离截止时间 */
    val tempLeaveEndTime: String? = null,
    /** 备注 */
    val memo: String = "",
)

/** `/creditRec/getOwn` 的一条：违约/扣分记录。 */
data class CreditRecord(
    val kindName: String,
    val score: Int,
    val deviceName: String,
    /** epoch 毫秒（接口原样） */
    val createdAt: Long,
    val memo: String = "",
)

/** `/reserve/operate/rec` 的一条：预约操作流水（1 预约、2 生效、32 迟到签到、128 结束）。 */
data class OperateRecord(
    val kind: Int,
    val createdAt: Long,
    val deviceName: String,
    val roomName: String,
    val labName: String,
)
