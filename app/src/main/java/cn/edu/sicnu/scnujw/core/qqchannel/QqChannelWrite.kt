package cn.edu.sicnu.scnujw.core.qqchannel

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONObject as Json

/**
 * QQ 频道的六种写操作参数构造（2.2.10 按静态分析得到的证据重写）。
 *
 * 这里是**唯一**知道这些私有字段名的地方。这些键名**没有任何官方文档**，来源是对
 * iSicnu 1.5.0 安装包的静态分析（见 README「关于 iSicnu」）；每个函数头都标了对应的
 * 操作名，便于服务端改字段时逐个对照。
 *
 * 2.2.9 的四个写接口整组形状都不对，2.2.10 逐条改回参考实现：
 *
 * | 项 | 2.2.9（错） | 2.2.10（按证据） |
 * |---|---|---|
 * | 外层键 | `postUser` / `feedId` | **`feed`**，内容是 feed 引用对象 |
 * | `channelInfo` | 直接放骆驼峰 `{guildId, channelId}` | **`{ sign: { guild_id, channel_id } }`**（下划线，且嵌一层） |
 * | 帖子点赞 | `do_like` | **`do_feed_prefer`**（`action` 1 赞 / 3 取消） |
 * | `do_like` 编号 | 评论 5/6 | 评论 **3/4**、回复 **5/6** |
 * | 评论体 | `{id, channelInfo, content, createTime}` | **`{postUser:{id}}`**，正文只走 `jsonComment` |
 * | 回复体 | 同上 | **`{postUser:{id}, targetReplyId, targetUser}`** |
 * | 发帖 `createTime` | 秒 | **0**（只有评论那条才是秒） |
 *
 * 三条贯穿全篇的口径：
 *  1. **只发一次**。某个键不确定时宁可让服务端回结构化错误，也不要「猜两套一起发」——
 *     发帖会真的产生两条帖子。
 *  2. **正文走 `plainContent`**：腾讯的正文不是纯字符串，是
 *     `{contents:[{type:1, pattern_id:"", text_content:{text}}]}`。评论与帖子结构相同。
 *  3. **两个 sign 的键名不一样**：`channelSign` 是驼峰 `guildId/channelId`（但外面要包
 *     `sign`），`feedSign` 是下划线 `guild_id/channel_id`。写反了服务端不报错，只是找不到目标。
 */
object QqChannelWrite {

    // ── 顶层键 ──
    private const val KEY_FEED = "feed"
    private const val KEY_COMMENT = "comment"
    private const val KEY_REPLY = "reply"
    private const val KEY_LIKE = "like"
    private const val KEY_ID = "id"
    private const val KEY_SIGN = "sign"
    private const val KEY_CHANNEL_INFO = "channelInfo"
    private const val KEY_POST_USER = "postUser"
    private const val KEY_POSTER = "poster"
    private const val KEY_CONTENT = "content"
    private const val KEY_CREATE_TIME = "createTime"
    private const val KEY_CREATE_TIME_NS = "createTimeNs"
    private const val KEY_COMMENT_TYPE = "commentType"
    private const val KEY_REPLY_TYPE = "replyType"
    private const val KEY_LIKE_TYPE = "likeType"
    private const val KEY_TARGET_REPLY_ID = "targetReplyId"
    private const val KEY_TARGET_USER = "targetUser"
    private const val KEY_JSON_FEED = "jsonFeed"
    private const val KEY_JSON_COMMENT = "jsonComment"
    private const val KEY_JSON_REPLY = "jsonReply"
    private const val KEY_CLIENT_CONTENT = "client_content"
    private const val KEY_CLIENT_TASK_ID = "client_task_id"
    private const val KEY_FEED_TYPE = "feed_type"
    private const val KEY_TITLE = "title"
    private const val KEY_CONTENTS = "contents"
    private const val KEY_STATUS = "status"
    private const val KEY_ACTION = "action"
    private const val KEY_IS_SQUARE = "is_square"
    private const val KEY_NAME = "name"
    private const val KEY_CHANNEL_TYPE = "channel_type"
    private const val KEY_PATTERN_INFO = "patternInfo"
    private const val KEY_COUNT = "count"
    private const val KEY_GUILD_ID = "guildId"
    private const val KEY_CHANNEL_ID = "channelId"
    private const val KEY_FEED_ID = "feedId"
    private const val KEY_LIKE_INFO = "likeInfo"

    /** 工具名（MCP `tools/call` 的 `name`）。 */
    const val TOOL_PUBLISH = "publish_feed"
    const val TOOL_COMMENT = "do_comment"
    const val TOOL_REPLY = "do_reply"
    const val TOOL_LIKE = "do_like"
    const val TOOL_FEED_PREFER = "do_feed_prefer"

    /**
     * 发帖。
     *
     * 证据：`QqChannelOperations.java:7459-7502`。结构照抄：
     * 外层 `feed`（内容是 `{poster:{id}, channelInfo:{sign}}`）+ `jsonFeed` + `client_content`。
     *
     * 两处容易写错：
     *  - `createTime` 是 **0**（`:7497`），不是当前秒 —— 与评论不同；
     *  - `patternInfo` 只在有正文时写（`:7499`），且挂在 `channelInfo.sign` 上补
     *    `is_square / name / channel_type`（`:7498`）。
     */
    fun publishArgs(
        guildId: String,
        channelId: String,
        selfTinyId: String,
        title: String,
        content: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Json {
        val feedSign = feedSign(guildId, channelId)
        val feed = Json()
            .put(KEY_FEED_TYPE, if (title.isBlank()) 1 else 2)
            .put(KEY_TITLE, plainContent(if (title.isBlank()) "" else title))
            .put(KEY_CONTENTS, plainContent(content))
            .put(KEY_CLIENT_TASK_ID, taskId())
            .put(KEY_CREATE_TIME, 0)
            .put(KEY_CREATE_TIME_NS, 0)
            .put(KEY_POST_USER, Json().put(KEY_ID, selfTinyId))
            .put(
                KEY_CHANNEL_INFO,
                Json().put(KEY_SIGN, feedSign)
                    .put(KEY_IS_SQUARE, true)
                    .put(KEY_NAME, "")
                    .put(KEY_CHANNEL_TYPE, 0),
            )
        if (content.isNotBlank()) feed.put(KEY_PATTERN_INFO, patternInfo(content))
        return Json()
            .put(KEY_FEED, feedRef(guildId, channelId, selfTinyId, nowMs))
            .put(KEY_JSON_FEED, feed.toString())
            .put(KEY_CLIENT_CONTENT, Json())
    }

    /**
     * 评论帖子。
     *
     * 证据：`QqChannelOperations.java:3196-3201`。参数是
     * `{commentType: 1, feed, comment: {postUser:{id}}, jsonComment}`。
     *
     * 两点与 2.2.9 不同：
     *  - **comment 体里没有正文**，正文只走 `jsonComment`（`plainContent(text).toString()`）；
     *  - `createTime` 由客户端发送前补，且是**字符串**（`QqChannelApi.java:342`：
     *    `put("createTime", String.valueOf(now/1000))`）。参考实现放在 confirm 阶段补，
     *    本端没有两段式，构造时就补。
     */
    fun commentArgs(
        guildId: String,
        channelId: String,
        feedId: String,
        selfTinyId: String,
        content: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Json {
        val comment = Json()
            .put(KEY_POST_USER, Json().put(KEY_ID, selfTinyId))
            .put(KEY_CREATE_TIME, (nowMs / 1000).toString())
        return Json()
            .put(KEY_COMMENT_TYPE, 1)
            .put(KEY_FEED, feedRef(guildId, channelId, selfTinyId, nowMs, feedId = feedId))
            .put(KEY_COMMENT, comment)
            .put(KEY_JSON_COMMENT, plainContent(content).toString())
    }

    /**
     * 回复某条评论（[targetReplyId] 非空时回复那一条回复）。
     *
     * 证据：`QqChannelOperations.java:1500-1525`。参数是
     * `{replyType: 1, feed, comment: <完整评论引用>, reply: {postUser:{id}, targetReplyId, targetUser}, jsonReply}`。
     *
     * 两处易错：
     *  - `comment` 不是只传 id，而是评论引用对象（`interactionRoute`，`:160-177`）；
     *  - `targetUser` 是**对象**不是 id 串；`targetReplyId` 为空时该键传 `null`（不是省略）。
     */
    fun replyArgs(
        guildId: String,
        channelId: String,
        feedId: String,
        commentId: String,
        selfTinyId: String,
        content: String,
        targetReplyId: String? = null,
        targetUserId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Json {
        val reply = Json()
            .put(KEY_POST_USER, Json().put(KEY_ID, selfTinyId))
            .put(KEY_TARGET_REPLY_ID, targetReplyId?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            .put(
                KEY_TARGET_USER,
                if (targetUserId.isNullOrBlank()) JSONObject.NULL
                else Json().put(KEY_ID, targetUserId),
            )
        return Json()
            .put(KEY_REPLY_TYPE, 1)
            .put(KEY_FEED, feedRef(guildId, channelId, selfTinyId, nowMs, feedId = feedId))
            .put(KEY_COMMENT, commentRef(commentId, targetUserId))
            .put(KEY_REPLY, reply)
            .put(KEY_JSON_REPLY, plainContent(content).toString())
    }

    /**
     * 给**评论**点赞 / 取消。
     *
     * 证据：`QqChannelOperations.java:1606-1634`。`likeType` 是
     * `i13 + (取消 ? 1 : 0)`，评论的 `i13 = 3` → **3 赞 / 4 取消**。
     * （2.2.9 写成 5/6，那是回复的编号。）
     */
    fun commentLikeArgs(
        guildId: String,
        channelId: String,
        feedId: String,
        commentId: String,
        like: Boolean,
        selfTinyId: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): Json = likeArgs(
        likeType = if (like) 3 else 4,
        feed = feedRef(guildId, channelId, selfTinyId, nowMs, feedId = feedId),
        comment = commentRef(commentId, null),
        reply = null,
        likeId = commentId,
        like = like,
    )

    /**
     * 给**回复**点赞 / 取消。`i13 = 5` → **5 赞 / 6 取消**（`:1634`）。
     */
    fun replyLikeArgs(
        guildId: String,
        channelId: String,
        feedId: String,
        commentId: String,
        replyId: String,
        like: Boolean,
        selfTinyId: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): Json = likeArgs(
        likeType = if (like) 5 else 6,
        feed = feedRef(guildId, channelId, selfTinyId, nowMs, feedId = feedId),
        comment = commentRef(commentId, null),
        reply = commentRef(replyId, null),
        likeId = replyId,
        like = like,
    )

    /**
     * 帖子级点赞 / 取消。
     *
     * 证据：`QqChannelOperations.java:2436-2450` —— 帖子点赞**不走 `do_like`**，
     * 走 `do_feed_prefer`：`{guildId, feedId, channelId, action: 1(赞)/3(取消)}`。
     * （2.2.9 用 `do_like` + likeType 3/4 是错的。）
     */
    fun feedPreferArgs(
        guildId: String,
        channelId: String,
        feedId: String,
        like: Boolean,
    ): Json = Json()
        .put(KEY_GUILD_ID, guildId)
        .put(KEY_FEED_ID, feedId)
        .put(KEY_CHANNEL_ID, channelId)
        .put(KEY_ACTION, if (like) 1 else 3)

    // ─────────────────────────── 结构助手 ───────────────────────────

    /**
     * feed 引用对象（`:1276`）：
     *
     * ```jsonc
     * { id: <feedId>, poster: {id: <作者 tinyid>}, createTime: "<秒>",
     *   channelInfo: { sign: { guild_id, channel_id } } }
     * ```
     *
     * 取不到的字段**整键省略**：写空串比不写更糟（服务端会当成一个空 id 去查）。
     */
    internal fun feedRef(
        guildId: String,
        channelId: String,
        posterId: String,
        nowMs: Long,
        feedId: String = "",
    ): Json {
        val ref = Json()
        if (feedId.isNotBlank()) ref.put(KEY_ID, feedId)
        if (posterId.isNotBlank()) ref.put(KEY_POSTER, Json().put(KEY_ID, posterId))
        ref.put(KEY_CREATE_TIME, (nowMs / 1000).toString())
        ref.put(KEY_CHANNEL_INFO, Json().put(KEY_SIGN, feedSign(guildId, channelId)))
        return ref
    }

    /**
     * 评论引用对象（`interactionRoute`，`:160-177`）：
     * `{ id, createTime, postUser: {id, nick}, likeInfo: {id, count, status} }`。
     *
     * 本端拿不到真实的 `likeInfo`（我们点赞的评论是当场读出来的，`QqComment` 没有该字段），
     * 按参考实现的缺省形态补 `{id, count:0, status:0}`；`createTime` 同样补当前秒。
     */
    internal fun commentRef(commentId: String, authorId: String?, nowMs: Long = System.currentTimeMillis()): Json {
        val ref = Json().put(KEY_ID, commentId)
        ref.put(KEY_CREATE_TIME, (nowMs / 1000).toString())
        if (authorId.isNullOrBlank()) {
            ref.put(KEY_POST_USER, JSONObject.NULL)
        } else {
            ref.put(KEY_POST_USER, Json().put(KEY_ID, authorId).put("nick", ""))
        }
        ref.put(
            KEY_LIKE_INFO,
            Json().put(KEY_ID, commentId).put(KEY_COUNT, 0).put(KEY_STATUS, 0),
        )
        return ref
    }

    /** `do_like` 的统一构造：`{likeType, feed, comment, reply, like:{id,status,count}}`。 */
    private fun likeArgs(
        likeType: Int,
        feed: Json,
        comment: Json,
        reply: Json?,
        likeId: String,
        like: Boolean,
    ): Json = Json()
        .put(KEY_LIKE_TYPE, likeType)
        .put(KEY_FEED, feed)
        .put(KEY_COMMENT, comment)
        // 不用的那一路传 null，参考实现也是这么写的（fh1.w(str65, null)）
        .put(KEY_REPLY, reply ?: JSONObject.NULL)
        .put(
            KEY_LIKE,
            Json().put(KEY_ID, likeId).put(KEY_STATUS, if (like) 1 else 0).put(KEY_COUNT, 0),
        )

    /** 驼峰：`{guildId, channelId}`。注意塞进 JSON 时外面还要包一层 `sign`。 */
    internal fun channelSign(guildId: String, channelId: String): Json =
        Json().put(KEY_GUILD_ID, guildId).put(KEY_CHANNEL_ID, channelId)

    /** 下划线：`{guild_id, channel_id}` —— feed 的 `channelInfo.sign` 用的是这份。 */
    internal fun feedSign(guildId: String, channelId: String): Json =
        Json().put("guild_id", guildId).put("channel_id", channelId)

    /** 富文本块。腾讯的正文不是字符串。 */
    private fun plainContent(text: String): Json = Json().put(
        KEY_CONTENTS,
        JSONArray().put(
            Json()
                .put("type", 1)
                .put("pattern_id", "")
                .put("text_content", Json().put("text", text)),
        ),
    )

    /**
     * `patternInfo`：一篇内容只有一个段落块。
     *
     * 参考实现里这是一段带随机 id 的 JSON 数组（`QqChannelOperationsKt.smali:143-280`）；
     * 我们的帖子是纯文本，段落就是全部正文。
     */
    private fun patternInfo(text: String): String = JSONArray().put(
        Json()
            .put("type", "blockParagraph")
            .put("id", taskId())
            .put("props", Json().put("textAlignment", 0))
            .put(
                "data",
                JSONArray().put(
                    Json()
                        .put("type", 1)
                        .put("text", text)
                        .put(
                            "props",
                            Json().put("fontWeight", 400).put("italic", false).put("underline", false),
                        ),
                ),
            ),
    ).toString()

    private fun taskId(): String =
        java.util.UUID.randomUUID().toString().uppercase(java.util.Locale.ROOT)
}

/** 点赞的目标类型。`do_like` 用两套编号区分，见 [QqChannelWrite.commentLikeArgs]。 */
enum class QqLikeTarget {
    FEED,
    COMMENT,
    REPLY,
}
