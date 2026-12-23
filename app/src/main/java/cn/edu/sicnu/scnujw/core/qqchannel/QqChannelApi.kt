package cn.edu.sicnu.scnujw.core.qqchannel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** QQ Open Platform read-only calls. No school CookieJar is attached and tokens are never logged. */
object QqChannelApi {
    private const val MCP_URL = "https://graph.qq.com/mcp_gateway/open_platform_agent_mcp/mcp"
    private const val TRPC_BASE = "https://connect.qq.com/http2rpc/gotrpc/noauth/trpc.group_pro.open_developer_console.OpenDeveloperConsoleV2Trpc/"
    private const val USER_AGENT = "AFP-Android/2.2.0"
    private const val MIN_REQUEST_GAP_MS = 1_000L

    /** 正文上限：参考实现的帖子正文上限是 5000 字，评论 5000 字，这里统一收口。 */
    private const val MAX_BODY = 5_000
    private const val MAX_TITLE = 150
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestMutex = Mutex()
    private var lastRequestAt = 0L
    private val http = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun requestDeviceCode(deviceId: String): QqDeviceCode {
        require(deviceId.isNotBlank())
        val response = postTrpc(
            "RequestDeviceCode",
            "0x995b",
            JSONObject().put("device_id", deviceId),
        )
        return QqChannelParser.deviceCode(response, deviceId, System.currentTimeMillis())
    }

    suspend fun pollDeviceToken(deviceId: String, deviceCode: String): QqDevicePoll {
        require(deviceId.isNotBlank() && deviceCode.isNotBlank())
        val response = postTrpc(
            "PollDeviceToken",
            "0x995d",
            JSONObject().put("device_code", deviceCode).put("device_id", deviceId),
        )
        return QqChannelParser.devicePoll(response)
    }

    suspend fun listMyGuilds(token: String): List<QqGuild> {
        val structured = callTool(
            token,
            "get_my_join_guild_info",
            JSONObject()
                .put("bytesCookie", "")
                .put(
                    "filter",
                    JSONObject()
                        .put("filter", JSONObject().put("uint32GuildName", 1).put("uint32GuildNumber", 1))
                        .put("userFilter", JSONObject().put("uint32Role", 1)),
                ),
        )
        return QqChannelParser.guilds(structured)
    }

    suspend fun userInfo(token: String): String {
        val structured = callTool(
            token,
            "get_user_info",
            JSONObject().put("msgFilter", JSONObject().put("uint32NickName", 1)),
        )
        return QqChannelParser.nickName(structured) ?: "已授权"
    }

    suspend fun listChannels(token: String, guildId: String): List<QqChannelRef> {
        require(guildId.isNotBlank())
        return QqChannelParser.channels(
            callTool(token, "get_guild_channel_list", JSONObject().put("guildIds", listOf(guildId))),
        )
    }

    /** 广场 / 版块信息：只读，用于展示频道规模与简介。 */
    suspend fun guildInfo(token: String, guildId: String): String {
        val structured = callTool(
            token,
            "get_guild_info",
            JSONObject()
                .put(
                    "filter",
                    JSONObject().put(
                        "info",
                        JSONObject()
                            .put("uint32GuildName", 1)
                            .put("uint32MemberNum", 1)
                            .put("uint32Profile", 1),
                    ),
                )
                .put("reqGuildInfos", listOf(JSONObject().put("guildId", guildId))),
        )
        return QqChannelParser.posts(structured).firstOrNull()?.excerpt.orEmpty()
    }

    suspend fun timeline(
        token: String,
        guildId: String,
        channelId: String,
        from: Int = 0,
        count: Int = 20,
    ): List<QqPost> {
        require(guildId.isNotBlank() && channelId.isNotBlank())
        val structured = callTool(
            token,
            "get_channel_timeline_feeds",
            JSONObject()
                .put(
                    "channelSign",
                    JSONObject().put("channelId", channelId).put("guildId", guildId),
                )
                .put("count", count.coerceIn(1, 50))
                .put("from", from)
                .put("renderSticker", true)
                .put("sortOption", 0),
        )
        return QqChannelParser.posts(structured)
    }

    suspend fun feedDetail(token: String, guildId: String, feedId: String): QqPost? {
        require(guildId.isNotBlank() && feedId.isNotBlank())
        return QqChannelParser.feedDetail(
            callTool(
                token,
                "get_feed_detail",
                JSONObject().put("guildId", guildId).put("feedId", feedId),
            ),
        )
    }

    suspend fun comments(token: String, guildId: String, feedId: String): List<QqComment> {
        require(guildId.isNotBlank() && feedId.isNotBlank())
        return QqChannelParser.comments(
            callTool(
                token,
                "get_feed_comments",
                JSONObject()
                    .put(
                        "channelSign",
                        JSONObject().put("channel_id", "0").put("guild_id", guildId),
                    )
                    .put("feedId", feedId)
                    .put("listNum", 20)
                    .put("rankingType", 0)
                    .put("render_sticker", true)
                    .put("replyListNum", 3),
            ),
        )
    }

    suspend fun notices(token: String, guildId: String, pageNum: Int = 1): List<QqNotice> {
        require(guildId.isNotBlank())
        return QqChannelParser.notices(
            callTool(
                token,
                "get_interact_notice",
                JSONObject().put("guildId", guildId).put("pageNum", pageNum.coerceIn(1, 20)),
            ),
        )
    }

    /** 只读加入方式说明（不执行加入）。 */
    suspend fun joinSetting(token: String, guildId: String): String {
        require(guildId.isNotBlank())
        val structured = callTool(
            token,
            "get_join_guild_setting",
            JSONObject().put("guildId", guildId),
        )
        return QqChannelParser.posts(structured).firstOrNull()?.title.orEmpty()
    }

    suspend fun shareUrl(token: String, guildId: String, feedId: String): String? {
        require(guildId.isNotBlank() && feedId.isNotBlank())
        val structured = callTool(
            token,
            "get_share_url",
            JSONObject()
                .put("guildId", guildId)
                .put("isShortLink", true)
                .put("businessParam", QqBusinessParam.of(feedId)),
        )
        return QqChannelParser.shareUrl(structured)
    }

    suspend fun search(token: String, guildId: String, query: String): List<QqPost> {
        require(guildId.isNotBlank())
        val normalized = query.trim().take(80)
        require(normalized.isNotBlank())
        val structured = callTool(
            token,
            "get_search_guild_feed",
            JSONObject()
                .put("guildId", guildId)
                .put("query", normalized)
                .put("searchType", JSONObject().put("type", 0).put("feedType", 0)),
        )
        return QqChannelParser.posts(structured)
    }

    /* ─────────────────────────── 写（2.2.9） ─────────────────────────── */

    /**
     * 本人在频道的成员资料（tinyid）。
     *
     * 写操作都要带「我是谁」。取不到就抛，**不猜** —— 猜错的 tinyid 不会报错，
     * 只会把内容记到别人名下。
     */
    suspend fun member(token: String): QqMember {
        val structured = callTool(
            token,
            "get_user_info",
            JSONObject().put("msgFilter", JSONObject().put("uint32NickName", 1)),
        )
        return QqMemberParser.parse(structured)
            ?: throw QqChannelException("无法核实本人在该频道的成员资料，暂时不能发帖或评论")
    }

    /**
     * 六个写操作的**唯一**入口（2.2.10）。
     *
     * 2.2.9 是四条各自成形的 `publishFeed/comment/reply/likeFeed`，参数构造散在四处，
     * 与 `QqWritePlanner.argumentsOf` 并存成两条真相 —— 界面走前者、AI 走后者，
     * 修一处漏一处。现在界面与 AI 都只调这里：先取 tinyid（需要身份的三种），
     * 再统一交给 [QqWritePlanner.argumentsOf]。
     */
    suspend fun execute(token: String, request: QqWriteRequest) {
        val text = when (request) {
            is QqWriteRequest.Publish -> request.content.trim().also {
                if (it.isEmpty()) throw QqChannelException("帖子正文不能为空")
                if (it.length > MAX_BODY) throw QqChannelException("帖子正文最多 $MAX_BODY 字")
            }

            is QqWriteRequest.Comment -> request.content.trim().also {
                if (it.isEmpty()) throw QqChannelException("评论内容不能为空")
                if (it.length > MAX_BODY) throw QqChannelException("评论最多 $MAX_BODY 字")
            }

            is QqWriteRequest.Reply -> request.content.trim().also {
                if (it.isEmpty()) throw QqChannelException("回复内容不能为空")
                if (it.length > MAX_BODY) throw QqChannelException("回复最多 $MAX_BODY 字")
            }

            is QqWriteRequest.LikeFeed, is QqWriteRequest.LikeComment, is QqWriteRequest.LikeReply -> ""
        }
        // 校验与 trim 后的正文保持一致：界面上多敲了空格不该被判成空
        val normalized = when (request) {
            is QqWriteRequest.Publish -> request.copy(content = text, title = request.title.trim().take(MAX_TITLE))
            is QqWriteRequest.Comment -> request.copy(content = text)
            is QqWriteRequest.Reply -> request.copy(content = text)
            else -> request
        }
        QqWritePlanner.validate(normalized)?.let { throw QqChannelException(it) }
        val self = if (QqWritePlanner.needsIdentity(normalized)) member(token).tinyId else ""
        callWrite(
            token,
            QqWritePlanner.toolOf(normalized),
            QqWritePlanner.argumentsOf(normalized, self),
        )
    }

    /**
     * 写操作的收口。
     *
     * 与 [callTool] 的唯一差别是**校验返回**：写工具的响应体结构各家网关不一致，
     * 只要求「不是错误」即可，不解析 `structuredContent`（它可能是空的）。
     */
    private suspend fun callWrite(token: String, name: String, arguments: JSONObject) {
        if (token.isBlank() || token.length > 8_192) {
            throw QqChannelException("请先授权 QQ 频道", authorizationRequired = true)
        }
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", arguments))
        val root = postJson(
            MCP_URL,
            body,
            mapOf(
                "Authorization" to "Bearer $token",
                "X-Forwarded-Method" to "POST",
            ),
        )
        QqChannelParser.mcpStructuredOrEmpty(root)
    }

    private suspend fun callTool(token: String, name: String, arguments: JSONObject): JSONObject {
        if (token.isBlank() || token.length > 8_192) {
            throw QqChannelException("请先授权 QQ 频道", authorizationRequired = true)
        }
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", arguments))
        val root = postJson(
            MCP_URL,
            body,
            mapOf(
                "Authorization" to "Bearer $token",
                "X-Forwarded-Method" to "POST",
            ),
        )
        return QqChannelParser.mcpStructured(root)
    }

    private suspend fun postTrpc(method: String, oidb: String, body: JSONObject): JSONObject =
        postJson(
            TRPC_BASE + method,
            body,
            mapOf("X-Oidb" to "{\"uint32_command\":\"$oidb\",\"uint32_service_type\":\"1\"}"),
        )

    private suspend fun postJson(
        url: String,
        body: JSONObject,
        headers: Map<String, String>,
    ): JSONObject = requestMutex.withLock {
        val waitMs = MIN_REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAt)
        if (waitMs > 0) delay(waitMs)
        lastRequestAt = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val requestBody = body.toString().toRequestBody(jsonMediaType)
            val builder = Request.Builder()
                .url(url)
                .post(requestBody)
                .header("Content-Type", "application/json")
                .header("User-Agent", USER_AGENT)
            headers.forEach { (name, value) -> builder.header(name, value) }
            http.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw QqChannelException("QQ 频道服务暂不可用（HTTP ${response.code}）")
                }
                val raw = response.body?.string().orEmpty()
                runCatching { JSONObject(raw) }.getOrElse {
                    throw QqChannelException("QQ 频道返回格式不支持")
                }
            }
        }
    }
}
