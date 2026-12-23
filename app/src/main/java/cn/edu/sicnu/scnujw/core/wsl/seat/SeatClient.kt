package cn.edu.sicnu.scnujw.core.wsl.seat

import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** 座位预约网关的业务失败（HTTP 恒 200，看 `Status`）。`needReauth` = token 失效，重认证一次即可。 */
class SeatException(
    val status: Int,
    message: String,
    val needReauth: Boolean = false,
) : Exception(message)

data class SeatUser(
    val id: Int,
    val name: String,
    val studentCode: String,
    val token: String,
)

data class SeatSetting(
    val openStart: String,
    val openEnd: String,
    val allowedMaxMinutes: Int,
    val dayNum: Int,
    val positionSign: Boolean,
)

data class SeatBuilding(
    val id: Int,
    val parentId: Int,
    val level: String,
    val name: String,
    val children: List<SeatBuilding>,
)

data class SeatRoom(
    val id: Int,
    val code: String,
    val buildingName: String,
    val openTime: String,
    val closeTime: String,
    val seatNum: Int,
    val orderedSeats: Int,
    val orderedMinutes: Int,
    val remark: String,
)

data class Seat(
    val id: String,
    val no: String,
    val busy: Boolean,
    val busyMinutes: Int,
)

data class SeatRow(val rowNo: Int, val seats: List<Seat>)

data class SeatSlots(
    /** 可约开始时间，按服务端顺序（严格递增） */
    val starts: List<String>,
    /** 开始时间 → 可选结束时间 */
    val endsByStart: Map<String, List<String>>,
    /** 非空表示该用户当天在黑名单、不可约 */
    val blacklistDate: String,
    val notice: String,
)

data class SeatOrder(
    /** 预约单主键：实测是 32 位 GUID 字符串（不是文档里推的 int），取消/签到都拿它当不透明串用 */
    val id: String,
    val building: String,
    val room: String,
    val seatNo: String,
    val start: String,
    val end: String,
    val signedIn: Boolean,
    val signedOut: Boolean,
    val canSignIn: Boolean,
    val canSignOut: Boolean,
    /** 0 待签到 / 1 未签退 / 2 已完成 / -1 已取消 / -2 过期未签到 */
    val status: Int,
    val positionSign: Boolean,
    /** 座位坐标（签到算距离用；`PositionSign=0` 时可能为空串） */
    val lat: Double,
    val lng: Double,
)

/**
 * 图书馆座位预约客户端。
 *
 * 网关把所有业务压在一个 POST 端点上（`AjaxService.ashx`），靠 `TransCode` 分流；没有签名、
 * 没有时间戳。认证 = 用微信 openid 换一个不透明 `Token`，之后每个请求放 `userToken` 头。
 * **本客户端只调用只读接口**：不预约、不取消、不签到/签退。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/seat/API.md`。
 */
object SeatClient {
    private const val URL = "https://library-reservation.sicnu.edu.cn/AjaxService.ashx"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    suspend fun auth(openId: String): SeatUser {
        val data = call(
            transCode = "User_authentication",
            content = JSONObject().put("Condition", JSONObject().put("OpenID", openId)),
            token = null,
        )
        val record = data.optJSONObject("Record")
            ?: throw SeatException(0, "登录信息为空", needReauth = true)
        val token = record.optString("Token")
        if (token.isBlank()) throw SeatException(0, "登录令牌为空", needReauth = true)
        return SeatUser(
            id = record.optInt("ID"),
            name = record.optString("NickName"),
            studentCode = record.optString("UserCode"),
            token = token,
        )
    }

    suspend fun setting(token: String): SeatSetting {
        val record = call("ResBaseSetting_info", JSONObject(), token).optJSONObject("Record")
            ?: return SeatSetting("06:00", "23:30", 240, 3, false)
        return SeatSetting(
            openStart = record.optString("MorningOrderTime", "11:00"),
            openEnd = record.optString("MorningOrderEndTime", "14:00"),
            allowedMaxMinutes = record.optInt("AllowedMaxMinute", 240),
            dayNum = record.optInt("DayNum", 3).coerceIn(1, 7),
            positionSign = record.optInt("PositionSign", 0) == 1,
        )
    }

    /** 校区 → 苑区 → 楼栋 三级树（叶子才是可查询的楼栋） */
    suspend fun buildings(token: String): List<SeatBuilding> {
        val arr = call("ResBuilding_selectlist", JSONObject(), token).opt("Record") as? JSONArray ?: return emptyList()
        return buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(node(it)) } }
    }

    private fun node(o: JSONObject): SeatBuilding {
        val childrenArr = o.optJSONArray("Children")
        val children = buildList {
            if (childrenArr != null) {
                for (i in 0 until childrenArr.length()) childrenArr.optJSONObject(i)?.let { add(node(it)) }
            }
        }
        return SeatBuilding(
            id = o.optInt("ID"),
            parentId = o.optInt("ParentID"),
            level = o.optString("Level"),
            name = o.optString("BuildingName"),
            children = children,
        )
    }

    /** 某楼栋某日开放的自习室（`level` 是叶子楼栋的 `Level`，不是 ID） */
    suspend fun rooms(token: String, level: String, date: String): List<SeatRoom> {
        val content = JSONObject()
            .put(
                "Condition",
                JSONObject()
                    .put("Key", "")
                    .put("Date", date)
                    // 官方拼写就是 BuidingLev（少一个 l），别"修正"
                    .put("BuidingLev", level),
            )
            .put("Page", JSONObject().put("PageNo", 1).put("PageSize", 50))
        val arr = call("ResClassRoom_enabledlist", content, token).opt("Record") as? JSONArray ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    SeatRoom(
                        id = o.optInt("ID"),
                        code = o.optString("RoomCode"),
                        buildingName = o.optString("BuildingName"),
                        openTime = o.optString("OpenTime"),
                        closeTime = o.optString("CloseTime"),
                        seatNum = o.optInt("SeatNum"),
                        orderedSeats = o.optJSONObject("OrderData")?.optInt("OrderSeatNum") ?: 0,
                        orderedMinutes = o.optJSONObject("OrderData")?.optInt("OrderTimeNum") ?: 0,
                        remark = o.optString("Remark"),
                    )
                )
            }
        }
    }

    /** 某自习室某日的座位网格（按物理行分组）；自动翻页直到取满或空页 */
    suspend fun seats(token: String, roomId: Int, date: String, expect: Int = 0): List<SeatRow> {
        val rows = mutableListOf<SeatRow>()
        var page = 1
        while (page <= 20) {
            val content = JSONObject()
                .put("Condition", JSONObject().put("Date", date).put("ClassRoomID", roomId))
                .put("Page", JSONObject().put("PageNo", page).put("PageSize", 50))
            val arr = call("ResSeat_listinfo", content, token).opt("Record") as? JSONArray ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val list = o.optJSONArray("List") ?: continue
                rows += SeatRow(
                    rowNo = o.optInt("RowNo", rows.size),
                    seats = buildList {
                        for (j in 0 until list.length()) {
                            val s = list.optJSONObject(j) ?: continue
                            val busy = s.optJSONObject("OrderInfo") != null
                            add(
                                Seat(
                                    id = s.optString("ID"),
                                    no = s.optString("SeatNo"),
                                    busy = busy,
                                    busyMinutes = s.optJSONObject("OrderInfo")?.optInt("OrderTimeNum") ?: 0,
                                )
                            )
                        }
                    },
                )
            }
            if (expect > 0 && rows.sumOf { it.seats.size } >= expect) break
            page++
        }
        return rows.sortedBy { it.rowNo }
    }

    suspend fun slots(token: String, roomId: Int, seatId: String, date: String): SeatSlots {
        val content = JSONObject()
            .put(
                "Condition",
                JSONObject().put("Date", date).put("RoomID", roomId).put("SeatID", seatId),
            )
        val json = call("ResSeat_enabletime", content, token)
        val record = json.optJSONObject("Record")
        val listTime = record?.optJSONObject("ListTime")
        val starts = mutableListOf<String>()
        val ends = mutableMapOf<String, List<String>>()
        if (listTime != null) {
            // 服务端返回的顺序即渲染顺序（严格递增），不要重排
            listTime.keys().forEach { start ->
                val arr = listTime.optJSONArray(start) ?: return@forEach
                starts += start
                ends[start] = buildList {
                    for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        return SeatSlots(
            starts = starts,
            endsByStart = ends,
            blacklistDate = record?.optString("BlackListDate").orEmpty(),
            notice = json.optJSONObject("OtherInfo")?.optString("NoticeNoSign").orEmpty(),
        )
    }

    /** 我的预约记录（区间含首尾，`date` 用 `yyyy-MM-dd`） */
    suspend fun myOrders(token: String, startDate: String, endDate: String, page: Int, pageSize: Int = 20): List<SeatOrder> {
        val content = JSONObject()
            .put("Condition", JSONObject().put("StartTime", startDate).put("EndTime", endDate))
            .put("Page", JSONObject().put("PageNo", page).put("PageSize", pageSize))
        val arr = call("ResOrder_minelist", content, token).opt("Record") as? JSONArray ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    SeatOrder(
                        id = o.optString("ID"),
                        building = o.optString("BuildingName"),
                        room = o.optString("ClassRoomCode"),
                        seatNo = o.optString("SeatNo"),
                        start = o.optString("StartTime"),
                        end = o.optString("EndTime"),
                        signedIn = o.optInt("BeginStatus") == 1,
                        signedOut = o.optInt("FinishStatus") == 1,
                        canSignIn = o.optBoolean("AllowedSignIn"),
                        canSignOut = o.optBoolean("AllowedFinish"),
                        status = o.optInt("Status", Int.MIN_VALUE),
                        positionSign = o.optInt("PositionSign", 0) == 1,
                        lat = o.optString("Latitude").toDoubleOrNull() ?: 0.0,
                        lng = o.optString("Longitude").toDoubleOrNull() ?: 0.0,
                    )
                )
            }
        }
    }

    /**
     * 预约座位。字段与取值来源见 `apps/seat/API.md §3.7.1`：`RoomID` 不传（服务端由 SeatID 反查），
     * `StartTime/EndTime` 必须是 `ResSeat_enabletime` 网格里的原字符串。
     */
    suspend fun reserve(token: String, date: String, seatId: String, start: String, end: String) {
        val content = JSONObject().put(
            "Condition",
            JSONObject()
                .put("Date", date)
                .put("SeatID", seatId)
                .put("StartTime", start)
                .put("EndTime", end),
        )
        call("ResOrder_add", content, token)
    }

    /** 取消预约：只有 `{Condition:{ID}}` 一个字段（注意是 `ID`，不是 `OrderID`） */
    suspend fun cancel(token: String, orderId: String) {
        call("ResOrder_cancel", JSONObject().put("Condition", JSONObject().put("ID", orderId)), token)
    }

    /**
     * 签到 / 签退**是同一个接口**：客户端不传操作类型，服务端按预约单状态机 + 时间窗判断。
     *
     * `range` 是「人 ↔ 座位」的**真实距离（米）**。接口里没有经纬度字段——官方 H5 首页写死 10、
     * 签退写死哨兵 1111，等于跳过校验；这里按接口语义如实上报，超过 `Range`(200) 时由服务端拒绝。
     */
    suspend fun check(token: String, orderId: String, rangeMeters: Int) {
        val content = JSONObject().put(
            "Condition",
            JSONObject().put("OrderID", orderId).put("Range", rangeMeters),
        )
        call("ResOrder_check", content, token)
    }

    private suspend fun call(transCode: String, content: JSONObject, token: String?): JSONObject =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("TransCode", transCode).put("Content", content)
            val req = Request.Builder()
                .url(URL)
                .post(body.toString().toRequestBody(JSON_TYPE))
                .header("Accept", "application/json")
                .apply { if (!token.isNullOrBlank()) header("userToken", token) }
                .build()
            SessionManager.followClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
                val status = json.optInt("Status", -1)
                if (status != 0) {
                    val msg = json.optString("Msg").ifBlank { "服务返回 $status" }
                    throw SeatException(status, msg, needReauth = status == 3002)
                }
                json.optJSONObject("Data") ?: JSONObject()
            }
        }
}
