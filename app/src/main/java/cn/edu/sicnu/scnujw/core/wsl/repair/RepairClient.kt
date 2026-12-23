package cn.edu.sicnu.scnujw.core.wsl.repair

import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** 报修网关的业务失败（HTTP 恒 200，看 `Code`）。 */
class RepairException(
    val code: Int,
    message: String,
    val needReauth: Boolean = false,
) : Exception(message)

data class RepairUser(val userId: Int)

data class RepairOrder(
    val id: Int,
    val number: String,
    val statusDesc: String,
    val status: Int,
    val typeName: String,
    val areaName: String,
    val address: String,
    val content: String,
    val updateTime: String,
    val fee: Double,
    val closed: Boolean,
)

data class RepairImage(val id: Int, val url: String)

data class RepairStep(
    val name: String,
    val content: String,
    val operator: String,
    val time: String,
)

data class RepairAreaOption(val id: String, val name: String, val path: String)

data class RepairTypeOption(val id: String, val name: String, val path: String)

data class RepairFormDefaults(
    val name: String,
    val phone: String,
    val areaId: Int,
    val areaName: String,
    val areaType: Int,
    val address: String,
    val canChangeArea: Boolean,
)

data class UploadedFile(val fileId: String, val filePath: String)

data class RepairSubmission(
    val name: String,
    val phone: String,
    val areaType: Int,
    val areaTypeName: String,
    val areaId: String,
    val areaName: String,
    val typeId: String,
    val typeName: String,
    val address: String,
    val content: String,
    val fileIds: List<String>,
    val fee: Double = 0.0,
    val feeName: String = "",
    val payCreateType: Int = 1,
)

data class RepairDetail(
    val id: Int,
    val typeName: String,
    val areaName: String,
    val address: String,
    val content: String,
    val createTime: String,
    val reporter: String,
    val fee: Double,
    val closed: Boolean,
    val images: List<RepairImage>,
    val steps: List<RepairStep>,
    val rated: Boolean,
)

/**
 * 智能报修客户端：列表/详情为只读；提交报修（`saveservice` + `upload`）已实现但**未实测**。
 *
 * 后端就是 H5 同域：`POST /api/wechat/<action>`，**form-urlencoded**（传 JSON 会直接 -100 未登录），
 * 身份 = `wxopenid`（微信 openid）+ `wxuserid`（`userauthlogin` 返回的整数）。没有 token/签名。
 *
 * 已知服务端缺陷：身份对不上时 `getstuservicelist` 会返回**全租户工单**，详情也不校验归属——
 * 所以这里必须用列表里的 ID，且始终带精确身份。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/repair/API.md`。
 */
object RepairClient {
    private const val BASE = "https://intelligent-maintenance.sicnu.edu.cn/api/wechat/"

    suspend fun login(tenantCode: String, openId: String): RepairUser {
        val result = callObject(
            action = "userauthlogin",
            openId = openId,
            userId = null,
            extra = mapOf("userCode" to openId, "tenantCode" to tenantCode, "ignoreUserID" to "1"),
        )
        // 注意：这个接口的业务错误放在 Result.errorCode 里，Code 仍是 0
        val code = result.optInt("errorCode", 200)
        if (code != 200) {
            val msg = when (code) {
                -1 -> "还没在报修系统里注册（需要先在微信里打开一次报修服务）"
                -2 -> "还没完成身份认证"
                500 -> "租户配置不正确"
                else -> result.optString("errorMsg").ifBlank { "登录失败（$code）" }
            }
            throw RepairException(code, msg, needReauth = true)
        }
        val userId = result.optInt("user_id", 0)
        if (userId <= 0) throw RepairException(0, "登录信息为空", needReauth = true)
        return RepairUser(userId)
    }

    suspend fun orders(openId: String, userId: Int): List<RepairOrder> {
        val arr = callArray("getstuservicelist", openId, userId)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    RepairOrder(
                        id = o.optInt("ID"),
                        number = o.optString("ServiceNumber"),
                        statusDesc = o.optString("ServiceStatusDesc").ifBlank { "处理中" },
                        status = o.optInt("ServiceStatus"),
                        typeName = o.optString("ServiceTypeName"),
                        areaName = o.optString("RepairAreaName"),
                        address = o.optString("Address"),
                        content = o.optString("ServiceContent"),
                        updateTime = o.optString("UpdateTime"),
                        fee = o.optDouble("PayFeeAmount", 0.0),
                        closed = o.optBoolean("IsClosed"),
                    )
                )
            }
        }
    }

    suspend fun detail(openId: String, userId: Int, orderId: Int): RepairDetail {
        val result = callObject(
            action = "getservicedetail",
            openId = openId,
            userId = userId,
            extra = mapOf("ID" to orderId.toString(), "fromType" to "1"),
        )
        val data = result.optJSONObject("data")
            ?: throw RepairException(0, "维修信息不存在")
        return RepairDetail(
            id = data.optInt("ID", orderId),
            typeName = data.optString("ServiceTypeName"),
            areaName = data.optString("RepairAreaName"),
            address = data.optString("Address"),
            content = data.optString("ServiceContent"),
            createTime = data.optString("CreateTime"),
            reporter = data.optString("AddCustomerName"),
            fee = data.optDouble("PayFeeAmount", 0.0),
            closed = data.optBoolean("IsClosed"),
            images = parseImages(result.optJSONArray("serviceImageList")),
            steps = parseSteps(result.optJSONArray("processList")),
            rated = (result.optJSONArray("rateList")?.length() ?: 0) > 0,
        )
    }

    private fun parseImages(arr: JSONArray?): List<RepairImage> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                // FilePath 是绝对地址；统一升到 https，免得被混合内容策略挡
                val url = o.optString("FilePath").replaceFirst("http://", "https://")
                if (url.isNotBlank()) add(RepairImage(o.optInt("ID"), url))
            }
        }
    }

    private fun parseSteps(arr: JSONArray?): List<RepairStep> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    RepairStep(
                        name = o.optString("LifeName"),
                        content = o.optString("LifeContent"),
                        operator = o.optString("CreateUserName"),
                        time = o.optString("CreateTime"),
                    )
                )
            }
        }
    }

    /* ────────── 提交报修用的字典 / 上传 / 提交 ────────── */

    /** 楼栋叶子（只用 canSelect=true 的节点）；path 是「校区 / 苑 / 楼栋」，界面直接展示 */
    suspend fun areaOptions(openId: String, userId: Int, areaType: Int): List<RepairAreaOption> {
        val arr = callArray("getareatree", openId, userId, mapOf("AreaType" to areaType.toString()))
        return buildList { collectAreas(arr, "", this) }
    }

    private fun collectAreas(arr: JSONArray, prefix: String, out: MutableList<RepairAreaOption>) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("isHidden")) continue
            val name = o.optString("name")
            val id = o.optString("id")
            val path = if (prefix.isEmpty()) name else "$prefix / $name"
            val children = o.optJSONArray("children") ?: JSONArray()
            if (children.length() == 0) {
                if (o.optBoolean("canSelect") && id.isNotBlank()) {
                    out += RepairAreaOption(id, name, path)
                }
            } else {
                collectAreas(children, path, out)
            }
        }
    }

    /** 类别叶子（children 为空的节点才是可提交项） */
    suspend fun typeOptions(openId: String, userId: Int, categoryId: Int = 1): List<RepairTypeOption> {
        val arr = callArray(
            "gettypetree", openId, userId, mapOf("TypeCategoryID" to categoryId.toString()),
        )
        return buildList { collectTypes(arr, "", this) }
    }

    private fun collectTypes(arr: JSONArray, prefix: String, out: MutableList<RepairTypeOption>) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("isHidden")) continue
            val name = o.optString("name")
            val id = o.optString("id")
            val path = if (prefix.isEmpty()) name else "$prefix / $name"
            val children = o.optJSONArray("children") ?: JSONArray()
            if (children.length() == 0) {
                if (id.isNotBlank()) out += RepairTypeOption(id, name, path)
            } else {
                collectTypes(children, path, out)
            }
        }
    }

    /** 新建表单的默认值（上次报修的姓名/电话/地址）——含真实个人信息，只用于预填，不落日志 */
    suspend fun formDefaults(openId: String, userId: Int): RepairFormDefaults {
        val o = callObject(
            "getserviceedit", openId, userId, mapOf("ID" to "0", "RepairAreaID" to "0"),
        )
        return RepairFormDefaults(
            name = o.optString("AddCustomerName"),
            phone = o.optString("AddCustomerPhone"),
            areaId = o.optInt("RepairAreaID"),
            areaName = o.optString("RepairAreaName"),
            areaType = o.optInt("AreaType", 1),
            address = o.optString("Address"),
            canChangeArea = o.optBoolean("canChangeArea", true),
        )
    }

    /** 图片上传（multipart）。返回 fileId —— 提交时必须至少带一张，这是服务端硬要求。 */
    suspend fun upload(
        openId: String,
        userId: Int,
        fileName: String,
        mime: String,
        bytes: ByteArray,
    ): UploadedFile = withContext(Dispatchers.IO) {
        val body = okhttp3.MultipartBody.Builder()
            .setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart("action", "upload")
            .addFormDataPart("wxopenid", openId)
            .addFormDataPart("wxuserid", userId.toString())
            .addFormDataPart(
                "file", fileName,
                bytes.toRequestBody((mime.ifBlank { "image/jpeg" }).toMediaType()),
            )
            .build()
        val req = Request.Builder().url(BASE + "upload").post(body).build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("上传响应不是 JSON") }
            if (json.optInt("Code", -1) != 0) {
                throw RepairException(-1, json.optString("Error").ifBlank { "图片上传失败" })
            }
            val r = json.optJSONObject("Result") ?: throw RepairException(-1, "上传结果为空")
            val fileId = r.optString("fileId")
            if (fileId.isBlank()) throw RepairException(-1, "上传未返回 fileId")
            UploadedFile(fileId, r.optString("filePath"))
        }
    }

    /**
     * 提交报修（写）。字段与校验顺序照官方前端：姓名 → 电话 → 区域 → 类别 → 地址 → 描述 → 至少一张图。
     * 返回新工单 ID（`Result.ID`）。
     */
    suspend fun submit(openId: String, userId: Int, form: RepairSubmission): Int {
        require(form.fileIds.isNotEmpty()) { "至少需要一张现场照片" }
        val extra = buildMap {
            put("ID", "0")
            put("TypeCategoryID", "1")
            put("AddCustomerName", form.name)
            put("AddCustomerPhone", form.phone)
            put("AreaType", form.areaType.toString())
            put("AreaTypeName", form.areaTypeName)
            put("RepairAreaID", form.areaId)
            put("RepairAreaName", form.areaName)
            put("ServiceTypeID", form.typeId)
            put("ServiceTypeName", form.typeName)
            put("Address", form.address)
            put("ServiceContent", form.content)
            put("PayFeeAmount", form.fee.toString())
            put("PayFeeName", form.feeName)
            put("PayCreateType", form.payCreateType.toString())
            put("PaymentID", "0")
            put("fileIds", form.fileIds.joinToString(","))
            put("mediaids", "[]")
        }
        val result = callObject("saveservice", openId, userId, extra)
        return result.optInt("ID")
    }

    private suspend fun callObject(
        action: String,
        openId: String,
        userId: Int?,
        extra: Map<String, String> = emptyMap(),
    ): JSONObject = rawCall(action, openId, userId, extra) as? JSONObject ?: JSONObject()

    private suspend fun callArray(
        action: String,
        openId: String,
        userId: Int?,
        extra: Map<String, String> = emptyMap(),
    ): JSONArray = rawCall(action, openId, userId, extra) as? JSONArray ?: JSONArray()

    private suspend fun rawCall(
        action: String,
        openId: String,
        userId: Int?,
        extra: Map<String, String> = emptyMap(),
    ): Any = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("action", action)
            .add("wxopenid", openId)
            .apply { if (userId != null) add("wxuserid", userId.toString()) }
            .apply { extra.forEach { (k, v) -> add(k, v) } }
            .build()
        val req = Request.Builder().url(BASE + action).post(form)
            .header("Accept", "application/json")
            .build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val json = runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
            val code = json.optInt("Code", -1)
            if (code != 0) {
                throw RepairException(code, json.optString("Error").ifBlank { "服务返回 $code" }, needReauth = code == -100)
            }
            // login 返回对象（业务码在 Result.errorCode），其余返回数组/对象
            json.opt("Result") ?: JSONObject()
        }
    }
}
