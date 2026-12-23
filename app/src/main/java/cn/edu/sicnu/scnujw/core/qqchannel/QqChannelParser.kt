package cn.edu.sicnu.scnujw.core.qqchannel

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Small, tolerant parsers for the authorized device-code and read-only MCP responses. */
object QqChannelParser {
    private const val DEVICE_BIND = "https://connect.qq.com/open-platform/device-bind?device_code="

    fun deviceCode(root: JSONObject, deviceId: String, nowMillis: Long): QqDeviceCode {
        if (root.optInt("retcode", 0) != 0) {
            throw QqChannelException("QQ 授权暂不可用")
        }
        val data = nestedData(root)
        val code = text(data, "device_code", "deviceCode")
            ?: throw QqChannelException("QQ 授权没有返回设备码")
        val candidate = text(data, "verification_uri", "verificationUri").orEmpty()
        val uri = safeVerificationUri(candidate)
            ?: DEVICE_BIND + URLEncoder.encode(code, StandardCharsets.UTF_8.name())
        val interval = number(data, "interval")?.toInt()?.coerceIn(5, 30) ?: 5
        val lifetime = number(data, "expires_in_s", "expiresInSeconds")?.toLong()?.coerceIn(60, 1800) ?: 600L
        return QqDeviceCode(
            deviceId = deviceId,
            deviceCode = code,
            verificationUri = uri,
            intervalSeconds = interval,
            expiresAtMillis = nowMillis + lifetime * 1000L,
        )
    }

    fun devicePoll(root: JSONObject): QqDevicePoll {
        if (root.optInt("retcode", 0) != 0) {
            throw QqChannelException("QQ 授权状态读取失败")
        }
        val data = nestedData(root)
        val token = text(data, "token", "access_token", "accessToken")
            ?.takeIf { it.length >= 32 }
        return QqDevicePoll(token = token, status = text(data, "status") ?: if (token != null) "authorized" else "pending")
    }

    /** Validate the host before allowing an external browser to open a server-provided URL. */
    fun safeVerificationUri(raw: String): String? = runCatching {
        val uri = URI(raw)
        if (
            uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("connect.qq.com", ignoreCase = true) &&
            uri.path == "/open-platform/device-bind"
        ) raw else null
    }.getOrNull()

    /** `get_user_info` 的昵称；取不到时返回 null（页面显示「已授权」）。 */
    fun nickName(structured: JSONObject): String? =
        text(structured, "nickName", "nickname", "cardName", "name")?.take(40)

    fun mcpStructured(root: JSONObject): JSONObject {
        val result = root.optJSONObject("result")
            ?: throw QqChannelException("QQ 返回格式不完整")
        val meta = result.optJSONObject("_meta")
            ?.optJSONObject("AdditionalFields")
        val retCode = meta?.optInt("retCode", 0) ?: 0
        val message = meta?.optString("errMsg").orEmpty()
        val invalidToken = isAuthorizationFailure(retCode, message)
        if (result.optBoolean("isError") || retCode != 0) {
            throw QqChannelException(
                if (invalidToken) "QQ 授权已失效，请重新授权" else "QQ 频道查询失败",
                authorizationRequired = invalidToken,
            )
        }
        return result.optJSONObject("structuredContent")
            ?: throw QqChannelException("QQ 返回内容暂不支持显示")
    }

    /**
     * 写工具的成功判定（2.2.9）。
     *
     * 与 [mcpStructured] 的区别：写工具的 `structuredContent` 可能是空的（服务端只回一个
     * 状态码），所以**不要求**这个字段存在；但 `isError` / `retCode` / `errMsg` 一样要判 ——
     * 非零 retCode 往往就是「没权限」「帖子不存在」这类真实失败。
     */
    /**
     * 这次的错误是不是「授权失效」（2.2.17 收紧）。
     *
     * 原来是 `retCode == 8011 || 含 "token" || 含 "未登录"`。裸的 `contains("token")`
     * 太宽：限流、`csrftoken invalid`、上游「token not enough」这类与被拒授权无关的
     * 失败都会被认成授权失效，而 [QqChannelViewModel.handleError] 一旦看到这个标记就
     * `QqChannelStore.clear(ctx)` —— 把本来好端端的令牌删掉，逼用户重新走一遍设备码授权。
     *
     * 现在只认两种确定性信号：服务端的授权类错误码，以及原文里明确指向 AI 令牌的措辞。
     * 判不准时当普通失败处理 —— 少让用户重授权一次，远好过多清一次令牌。
     */
    internal fun isAuthorizationFailure(retCode: Int, message: String): Boolean {
        if (retCode == RET_CODE_INVALID_TOKEN) return true
        if (retCode in AUTH_RET_CODES) return true
        val text = message.lowercase()
        if (text.contains("invalid ai token")) return true
        if (message.contains("未登录")) return true
        // 「令牌过期」这类：要求同时出现 token 与过期/失效语义，避免误伤 csrftoken 之类
        val saysToken = text.contains("token")
        val saysExpired = text.contains("expire") || text.contains("invalid") || text.contains("expired")
        return saysToken && saysExpired
    }

    /** 服务端明确表示 AI 令牌无效。 */
    private const val RET_CODE_INVALID_TOKEN = 8011

    /** 服务端其它与「请重新授权」等价的错误码。 */
    private val AUTH_RET_CODES = setOf(8011, 8012, 8013)
    fun mcpStructuredOrEmpty(root: JSONObject) {
        val result = root.optJSONObject("result")
            ?: throw QqChannelException("QQ 返回格式不完整")
        val meta = result.optJSONObject("_meta")?.optJSONObject("AdditionalFields")
        val retCode = meta?.optInt("retCode", 0) ?: 0
        val message = meta?.optString("errMsg").orEmpty()
        if (!result.optBoolean("isError") && retCode == 0) return
        val invalidToken = isAuthorizationFailure(retCode, message)
        throw QqChannelException(
            when {
                invalidToken -> "QQ 授权已失效，请重新授权"
                message.isNotBlank() -> message.take(80)
                else -> "QQ 频道拒绝了这次操作"
            },
            authorizationRequired = invalidToken,
        )
    }

    /**
     * `get_my_join_guild_info` → 本人已加入的频道（2.2.10 重写）。
     *
     * 2.2.9 这里是「递归全树，见到 `guildId` + `guildName` 就收」，两个后果：
     *
     *  1. **名字取不到就整行丢掉**。腾讯只在 `bytesName`/`bytes_guild_name` 里给名字是常态，
     *     2.2.9 不认这些键、也不做 Base64 解码，于是列表里只剩下带着 `#腾讯频道：<hash>`
     *     这类占位名的行 —— 用户看到的就是「频道选不了」。
     *  2. **收错层级**。响应里 `guildUserInfo`、推荐位等嵌套对象也带 `guildId`，
     *     全树扫描会把它们当成频道。
     *
     * 现在照参考实现（`QqChannelApi.java:5984-6020`）只读 `msgRspSortGuilds` 下那几个具名数组；
     * 名字走 `guildName → bytes_guild_name（Base64→UTF-8）→ name` 三级回落
     * （`:5345-5351`），id 要求是纯数字（与 `QqMemberParser` 同一口径）。
     * 读不到具名数组时才退回全树扫描当保底，但同样要求 id 形态合法。
     */
    fun guilds(structured: JSONObject): List<QqGuild> {
        val found = LinkedHashMap<String, QqGuild>()
        val rows = sortedGuildRows(structured)
        if (rows.isNotEmpty()) {
            rows.forEach { row -> readGuild(row)?.let { found.putIfAbsent(it.id, it) } }
        }
        if (found.isEmpty()) {
            visit(structured) { obj -> readGuild(obj)?.let { found.putIfAbsent(it.id, it) } }
        }
        return found.values.toList()
    }

    private fun readGuild(obj: JSONObject): QqGuild? {
        val id = text(obj, "guildId", "guild_id", "guildID", "uint64GuildId", "uint64_guild_id")
            ?.takeIf { looksLikeId(it) }
            ?: return null
        // 名字全取不到也要留下这一行：没有名字的频道仍然可以点开看内容，
        // 而从列表里消失会让人以为 App 漏读了。占位名把真实 id 末尾露出来，便于对照。
        val name = text(obj, "guildName", "guild_name")
            ?: decodeBytesName(text(obj, "bytes_guild_name", "bytesGuildName"))
            ?: text(obj, "name")
            ?: "频道 ${id.takeLast(6)}"
        return QqGuild(id, name.take(80))
    }

    /** `msgRspSortGuilds` 下那几个数组；参考实现里同样的六个键（含下划线变体）。 */
    private fun sortedGuildRows(structured: JSONObject): List<JSONObject> {
        val holder = nestedData(structured)
        val sort = holder.optJSONObject("msgRspSortGuilds")
            ?: holder.optJSONObject("msg_rsp_sort_guilds")
            ?: structured.optJSONObject("msgRspSortGuilds")
            ?: structured.optJSONObject("msg_rsp_sort_guilds")
            ?: return emptyList()
        val out = ArrayList<JSONObject>()
        GUILD_ARRAY_KEYS.forEach { key ->
            val arr = sort.optJSONArray(key) ?: return@forEach
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out += it }
        }
        return out
    }

    private val GUILD_ARRAY_KEYS = listOf(
        "rptMsgGuildInfos", "rpt_msg_guild_infos",
        "guildInfos", "guild_infos",
        "createdGuilds", "created_guilds",
        "managedGuilds", "managed_guilds",
        "joinedGuilds", "joined_guilds",
    )

    fun posts(structured: JSONObject): List<QqPost> {
        val found = LinkedHashMap<String, QqPost>()
        visit(structured) { obj ->
            val title = text(obj, "title", "feedTitle", "feed_title", "name").orEmpty()
            val excerpt = text(
                obj, "excerpt", "summary", "content", "text", "feedContent", "feed_content", "description",
            ).orEmpty()
            if (title.isBlank() && excerpt.isBlank()) return@visit
            val feedId = text(obj, "feedId", "feed_id", "feedID").orEmpty()
            val ref = text(obj, "ref", "id", "url") ?: feedId
            if (ref.isBlank() && feedId.isBlank()) return@visit
            val key = feedId.ifBlank { ref }
            found.putIfAbsent(
                key,
                QqPost(
                    id = key.take(300),
                    feedId = feedId.ifBlank { ref }.take(300),
                    title = title.ifBlank { excerpt.take(80) }.take(150),
                    excerpt = excerpt.take(600),
                    channel = text(obj, "channelName", "channel_name")?.take(80).orEmpty(),
                    channelId = text(obj, "channelId", "channel_id")?.take(80).orEmpty(),
                    time = text(obj, "time", "createTime", "create_time", "createdAt", "timestamp")
                        ?.take(40).orEmpty(),
                    commentCount = number(obj, "commentCount", "comment_count", "comments")?.toInt() ?: 0,
                    board = text(obj, "board", "boardName", "board_name")?.take(80).orEmpty(),
                ),
            )
        }
        return found.values.take(100)
    }

    /**
     * `get_guild_channel_list`：频道下的子频道（帖子归属与时间线查询都要用）。
     *
     * 名字同样是「明文 → bytesName（Base64→UTF-8）」两级（参考实现 `:7473`）；
     * 2.2.9 只认明文，服务端只给 `bytesName` 时整个子频道列表是空的。
     */
    fun channels(structured: JSONObject): List<QqChannelRef> {
        val found = LinkedHashMap<String, QqChannelRef>()
        visit(structured) { obj ->
            val id = text(obj, "channelId", "channel_id", "uint64ChannelId", "uint64_channel_id")
                ?.takeIf { looksLikeId(it) }
                ?: return@visit
            val name = text(obj, "channelName", "channel_name")
                ?: decodeBytesName(text(obj, "bytesName", "bytes_name"))
                ?: text(obj, "name")
                // 同 guilds()：没名字也要留下，否则整条时间线无从选择
                ?: "子频道 ${id.takeLast(6)}"
            found.putIfAbsent(id, QqChannelRef(id.take(80), name.take(80)))
        }
        return found.values.toList()
    }

    /**
     * 腾讯把名字放在 `bytesName` 里时是 **Base64 → UTF-8**。
     *
     * 参考实现（`QqChannelApprovalKt.java:176-205`）解完还会检查：解出来是空串、
     * 或含任何 `Character.isISOControl` 字符，就当作没解出来、**回落到原串**。
     *
     * 这里同样「失败也要有值」：返回 null 会让调用方 `continue` 把整行丢掉，
     * 而那正是 2.2.9 让频道列表变成空/占位名的原因。名字难看可以接受，
     * 频道从列表里消失不行。
     *
     * 比参考实现多一条：解出来含 `U+FFFD`（替换字符）也算失败 ——
     * 那段字节不是合法 UTF-8，硬当名字显示只会得到一串方块。
     */
    fun decodeBytesName(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (looksLikePlainName(value)) return value
        val decoded = runCatching {
            String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8)
        }.getOrNull() ?: return value
        if (decoded.isBlank()) return value
        if (decoded.any { it.isISOControl() || it == '�' }) return value
        return decoded.trim()
    }

    /** 已经是可读明文（含中日韩字符或空格，且不像 Base64）时不折腾解码。 */
    private fun looksLikePlainName(value: String): Boolean =
        value.any { it.code > 0x2E80 } || value.any { it == ' ' }

    /**
     * 频道 / 子频道 id 的形态校验：纯数字、≤24 位、不全零。
     *
     * 与 `QqMemberParser` 的 tinyid 校验同一口径。2.2.9 只判了「非空」，
     * 任何字符串都会被拿去拼请求。
     */
    internal fun looksLikeId(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 24) return false
        if (!text.all { it.isDigit() }) return false
        return text.any { it != '0' }
    }

    /** 帖子详情：优先取长正文，取不到就用摘要。 */
    fun feedDetail(structured: JSONObject): QqPost? {
        val candidates = posts(structured)
        return candidates.maxByOrNull { it.excerpt.length + it.title.length }
    }

    /** `get_feed_comments`：一级评论 + 每条的前若干条回复。 */
    fun comments(structured: JSONObject): List<QqComment> {
        val replies = ArrayList<QqComment>()
        visit(structured) { obj ->
            val reply = obj.optJSONArray("replyList") ?: obj.optJSONArray("replies") ?: return@visit
            for (i in 0 until reply.length()) {
                val o = reply.optJSONObject(i) ?: continue
                val text = text(o, "content", "text", "summary") ?: continue
                replies += QqComment(
                    text = text.take(280),
                    time = text(o, "time", "createTime", "created_at")?.take(40).orEmpty(),
                )
            }
        }
        val out = ArrayList<QqComment>()
        visit(structured) { obj ->
            val list = obj.optJSONArray("comments") ?: obj.optJSONArray("feedComments") ?: return@visit
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val body = text(o, "content", "text", "summary") ?: continue
                val nested = o.optJSONArray("replyList") ?: o.optJSONArray("replies")
                val child = ArrayList<QqComment>()
                if (nested != null) {
                    for (j in 0 until nested.length()) {
                        val r = nested.optJSONObject(j) ?: continue
                        val t = text(r, "content", "text", "summary") ?: continue
                        child += QqComment(
                            text = t.take(280),
                            time = text(r, "time", "createTime")?.take(40).orEmpty(),
                            id = commentId(r).orEmpty(),
                            authorId = authorId(r).orEmpty(),
                            replyId = commentId(r).orEmpty(),
                        )
                    }
                }
                out += QqComment(
                    text = body.take(280),
                    time = text(o, "time", "createTime", "created_at")?.take(40).orEmpty(),
                    // 2.2.9：回复要用，取不到就空着（界面据此置灰回复按钮）
                    id = commentId(o).orEmpty(),
                    authorId = authorId(o).orEmpty(),
                    replies = child,
                )
            }
        }
        return out.ifEmpty { replies }.take(50)
    }

    /** `get_interact_notice`：互动通知（点赞、回复等）。 */
    fun notices(structured: JSONObject): List<QqNotice> {
        val out = ArrayList<QqNotice>()
        visit(structured) { obj ->
            val list = obj.optJSONArray("notices") ?: obj.optJSONArray("noticeList") ?: return@visit
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val body = text(o, "content", "text", "title", "summary") ?: continue
                out += QqNotice(
                    text = body.take(300),
                    time = text(o, "time", "createTime", "created_at")?.take(40).orEmpty(),
                    title = text(o, "title", "type")?.take(60).orEmpty(),
                )
            }
        }
        return out.take(60)
    }

    /** `get_share_url`：只接受 `https://pd.qq.com/` 短链。 */
    fun shareUrl(structured: JSONObject): String? {
        val raw = text(structured, "url", "shareUrl", "share_url", "shortUrl") ?: return null
        return runCatching {
            val uri = URI(raw)
            if (uri.scheme.equals("https", true) && uri.host.equals("pd.qq.com", true)) raw else null
        }.getOrNull()
    }

    /** 评论/回复的 id：不同网关给 `commentId` / `comment_id` / `replyId` / `id`。 */
    private fun commentId(obj: JSONObject): String? =
        text(obj, "commentId", "comment_id", "replyId", "reply_id", "id")?.take(64)

    /** 作者 tinyid，回复「@某人」时要用。 */
    private fun authorId(obj: JSONObject): String? =
        text(obj, "authorId", "author_id", "tinyid", "tiny_id", "userId", "user_id")?.take(24)

    private fun nestedData(root: JSONObject): JSONObject =
        root.optJSONObject("data")?.optJSONObject("data")
            ?: root.optJSONObject("data")
            ?: root

    private fun text(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val value = obj.opt(key) ?: continue
            if (value == JSONObject.NULL) continue
            when (value) {
                is String -> if (value.isNotBlank()) return value
                is Number, is Boolean -> return value.toString()
            }
        }
        return null
    }

    private fun number(obj: JSONObject, vararg keys: String): Number? {
        for (key in keys) {
            val value = obj.opt(key) ?: continue
            if (value == JSONObject.NULL) continue
            when (value) {
                is Number -> return value
                is String -> value.toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun visit(root: Any?, accept: (JSONObject) -> Unit) {
        when (root) {
            is JSONObject -> {
                accept(root)
                val keys = root.keys()
                while (keys.hasNext()) visit(root.opt(keys.next()), accept)
            }
            is JSONArray -> for (i in 0 until root.length()) visit(root.opt(i), accept)
        }
    }
}
