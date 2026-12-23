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

/** QQ Open Platform read-only calls. This client has no school CookieJar and never logs tokens/content. */
class QqChannelClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    private val requestMutex = Mutex()
    private var lastRequestAt = 0L

    suspend fun requestDeviceCode(deviceId: String): QqDeviceCode {
        require(deviceId.isNotBlank())
        val response = postTrpc(
            method = "RequestDeviceCode",
            oidb = "0x995b",
            body = JSONObject().put("device_id", deviceId),
        )
        return QqChannelParser.deviceCode(response, deviceId, System.currentTimeMillis())
    }

    suspend fun pollDeviceToken(deviceId: String, deviceCode: String): QqDevicePoll {
        require(deviceId.isNotBlank() && deviceCode.isNotBlank())
        val response = postTrpc(
            method = "PollDeviceToken",
            oidb = "0x995d",
            body = JSONObject().put("device_code", deviceCode).put("device_id", deviceId),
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

    private suspend fun callTool(token: String, name: String, arguments: JSONObject): JSONObject {
        if (token.isBlank()) throw QqChannelException("请先授权 QQ 频道", authorizationRequired = true)
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", name).put("arguments", arguments))
        val root = postJson(
            url = MCP_URL,
            body = body,
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "X-Forwarded-Method" to "POST",
            ),
        )
        return QqChannelParser.mcpStructured(root)
    }

    private suspend fun postTrpc(method: String, oidb: String, body: JSONObject): JSONObject {
        return postJson(
            url = TRPC_BASE + method,
            body = body,
            headers = mapOf(
                "X-Oidb" to "{\"uint32_command\":\"$oidb\",\"uint32_service_type\":\"1\"}",
            ),
        )
    }

    private suspend fun postJson(url: String, body: JSONObject, headers: Map<String, String>): JSONObject =
        requestMutex.withLock {
            val waitMs = MIN_REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAt)
            if (waitMs > 0) delay(waitMs)
            lastRequestAt = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                val requestBody = body.toString().toRequestBody(JSON_MEDIA_TYPE)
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

    private companion object {
        const val MCP_URL = "https://graph.qq.com/mcp_gateway/open_platform_agent_mcp/mcp"
        const val TRPC_BASE = "https://connect.qq.com/http2rpc/gotrpc/noauth/trpc.group_pro.open_developer_console.OpenDeveloperConsoleV2Trpc/"
        const val USER_AGENT = "AFP-Android/2.2.0"
        const val MIN_REQUEST_GAP_MS = 1_000L
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
