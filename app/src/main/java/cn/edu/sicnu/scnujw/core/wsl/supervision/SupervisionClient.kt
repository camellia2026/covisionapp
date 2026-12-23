package cn.edu.sicnu.scnujw.core.wsl.supervision

import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** 服务监督网关的业务失败（HTTP 恒 200，看 `Code`）。 */
class SupervisionException(
    val code: Int,
    message: String,
    val needReauth: Boolean = false,
) : Exception(message)

data class SupervisionUser(val userId: Int, val name: String, val avatar: String)

data class SupervisionType(val id: Int, val name: String, val children: List<SupervisionType>)

data class SupervisionPost(
    val id: Int,
    val time: String,
    val author: String,
    val content: String,
    val statusDesc: String,
    val status: Int,
    val kind: String,
    val topType: String,
    val typeName: String,
    val comments: Int,
    val images: List<String>,
)

data class SupervisionReply(
    val id: Int,
    val content: String,
    val name: String,
    val isAdmin: Boolean,
    val time: String,
    val images: List<String>,
)

data class SupervisionDetail(
    val post: SupervisionPost,
    val replies: List<SupervisionReply>,
)

/**
 * 服务监督（后勤投诉建议信息流）客户端，只读。
 *
 * 与报修同构：`POST /webapi/api/wechat/<action>` + `wxopenid`/`wxuserid` 双字段，无 token。
 * 分页有个坑：`page` 超过末页会被**钳制到末页**（返回同一页而不是空数组），所以翻页终止
 * 要靠「这一页的第一条 id 和上一页一样」来判断，不能靠「空数组」。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/supervision/API.md`。
 */
object SupervisionClient {
    private const val BASE = "https://bus-appointment-wap.sicnu.edu.cn/webapi/api/wechat/"

    suspend fun login(tenantCode: String, openId: String): SupervisionUser {
        val result = callObject(
            action = "userauthlogin",
            openId = openId,
            userId = null,
            extra = mapOf("userCode" to openId, "tenantCode" to tenantCode, "ignoreUserID" to "1"),
        )
        val code = result.optInt("errorCode", 200)
        if (code != 200) {
            val msg = when (code) {
                -1 -> "还没在服务监督里注册（需要先在微信里打开一次）"
                -2 -> "还没完成身份认证"
                500 -> "租户配置不正确"
                else -> result.optString("errorMsg").ifBlank { "登录失败（$code）" }
            }
            throw SupervisionException(code, msg, needReauth = true)
        }
        val userId = result.optInt("user_id", 0)
        if (userId <= 0) throw SupervisionException(0, "登录信息为空", needReauth = true)
        // 用户资料失败不阻塞列表：头像/姓名只是装饰
        val info = runCatching { callObject("getloginuserinfo", openId, userId) }.getOrNull()
        return SupervisionUser(
            userId = userId,
            name = info?.optString("name").orEmpty(),
            avatar = info?.optString("avatar").orEmpty(),
        )
    }

    suspend fun types(openId: String, userId: Int): List<SupervisionType> {
        val arr = callArray("gettypes", openId, userId)
        return parseTypes(arr)
    }

    private fun parseTypes(arr: JSONArray): List<SupervisionType> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val childrenArr = o.optJSONArray("children") ?: JSONArray()
            add(
                SupervisionType(
                    id = o.optInt("id"),
                    name = o.optString("name"),
                    children = parseTypes(childrenArr),
                )
            )
        }
    }

    suspend fun posts(
        openId: String,
        userId: Int,
        typeId: Int,
        page: Int,
        pageSize: Int = 20,
        mine: Boolean = false,
    ): List<SupervisionPost> {
        val extra = buildMap {
            put("serviceTypeID", typeId.toString())
            put("page", page.toString())
            put("pageSize", pageSize.toString())
            if (mine) put("IsMyPublish", "1")
        }
        val arr = callArray("getservices", openId, userId, extra)
        return parsePosts(arr)
    }

    private fun parsePosts(arr: JSONArray): List<SupervisionPost> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(parsePost(o))
        }
    }

    fun parsePost(o: JSONObject) = SupervisionPost(
        id = o.optInt("id"),
        time = o.optString("addTime"),
        author = o.optString("addUserName").ifBlank { "匿名用户" },
        content = o.optString("content"),
        statusDesc = o.optString("statusDesc"),
        status = o.optInt("status"),
        kind = o.optString("TypeCategoryName"),
        topType = o.optString("topTypeName"),
        typeName = o.optString("typeName"),
        comments = o.optInt("commentCount"),
        images = fileUrls(o.optJSONArray("fileList")),
    )

    suspend fun detail(openId: String, userId: Int, postId: Int): SupervisionDetail {
        val obj = callObject("getservicedetail", openId, userId, mapOf("id" to postId.toString()))
            .takeIf { it.length() > 0 } ?: throw SupervisionException(0, "内容不存在")
        val post = parsePost(obj)
        val list = obj.optJSONArray("processList") ?: JSONArray()
        val replies = buildList {
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                add(
                    SupervisionReply(
                        id = o.optInt("id"),
                        content = o.optString("content"),
                        name = o.optString("name"),
                        isAdmin = o.optBoolean("isAdmin"),
                        time = o.optString("time"),
                        images = fileUrls(o.optJSONArray("fileList")),
                    )
                )
            }
        }
        return SupervisionDetail(post, replies)
    }

    private fun fileUrls(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("filePath").replaceFirst("http://", "https://")
                if (url.isNotBlank()) add(url)
            }
        }
    }

    /**
     * 发帖（写，纯文字）。
     *
     * 字段照 `publishAddorEdit.js`：`id=0` 新建、`CategoryID`（1 投诉 / 2 建议，H5 只硬编码这两个）、
     * `typeId`+`secondTypeId` 两级分类、`content` ≤300 字、`mediaids` 用 `"[]"`（不带图）、
     * `IsAnonymous` 匿名开关。
     *
     * 带图做不了：H5 的图走 `wx.chooseImage → wx.uploadImage` 拿微信素材 serverId，
     * 普通 WebView/原生都调不到 `wx.uploadImage`。
     */
    suspend fun post(
        openId: String,
        userId: Int,
        categoryId: Int,
        typeId: Int,
        secondTypeId: Int,
        content: String,
        anonymous: Boolean,
    ) {
        callObject(
            "postservice",
            openId,
            userId,
            buildMap {
                put("id", "0")
                put("CategoryID", categoryId.toString())
                put("typeId", typeId.toString())
                put("secondTypeId", secondTypeId.toString())
                put("content", content)
                put("mediaids", "[]")
                put("IsAnonymous", if (anonymous) "true" else "false")
            },
        )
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
                throw SupervisionException(
                    code,
                    json.optString("Error").ifBlank { "服务返回 $code" },
                    needReauth = code == -100,
                )
            }
            json.opt("Result") ?: JSONObject()
        }
    }
}
