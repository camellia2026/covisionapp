package cn.edu.sicnu.scnujw.core.qqchannel

import org.json.JSONObject

/**
 * 一次**待确认**的频道写操作（2.2.9 起，2.2.10 补齐点赞三档）。
 *
 * 与 AI 的 `AiAction` 同一思路：界面先问一句「要发这个吗」，确认之后才真的发。
 * 这里只放「要发什么」，不发请求 —— 发请求在 [QqChannelApi.execute]。
 *
 * [fingerprint] 用来防止「确认卡还开着时学生切了频道/换了帖子」：提交前重算一次，
 * 对不上就提示重新操作，而不是把内容发到另一个频道去。
 */
sealed interface QqWriteRequest {
    val guildId: String
    val channelId: String
    val label: String
    val fingerprint: String

    /** 发帖。 */
    data class Publish(
        override val guildId: String,
        override val channelId: String,
        val title: String,
        val content: String,
        val channelName: String = "",
    ) : QqWriteRequest {
        override val label: String
            get() = "发布到「${channelName.ifBlank { "当前子频道" }}」：" +
                content.take(24) + if (content.length > 24) "…" else ""
        override val fingerprint: String get() = "$guildId|$channelId|publish|${content.hashCode()}"
    }

    /** 评论。 */
    data class Comment(
        override val guildId: String,
        override val channelId: String,
        val feedId: String,
        val content: String,
        val postTitle: String = "",
    ) : QqWriteRequest {
        override val label: String
            get() = "评论「${postTitle.take(16)}」：" + content.take(24) +
                if (content.length > 24) "…" else ""
        override val fingerprint: String get() = "$guildId|$channelId|comment|$feedId|${content.hashCode()}"
    }

    /** 回复某条评论（[replyId] 非空时回复那一条回复）。 */
    data class Reply(
        override val guildId: String,
        override val channelId: String,
        val feedId: String,
        val commentId: String,
        val content: String,
        val targetReplyId: String? = null,
        val targetUserId: String? = null,
        val postTitle: String = "",
    ) : QqWriteRequest {
        override val label: String
            get() = "回复评论：" + content.take(24) + if (content.length > 24) "…" else ""
        override val fingerprint: String
            get() = "$guildId|$channelId|reply|$feedId|$commentId|$targetReplyId|${content.hashCode()}"
    }

    /** 点赞 / 取消点赞**帖子**（2.2.10：走 `do_feed_prefer`，不是 `do_like`）。 */
    data class LikeFeed(
        override val guildId: String,
        override val channelId: String,
        val feedId: String,
        val like: Boolean,
        val postTitle: String = "",
    ) : QqWriteRequest {
        override val label: String
            get() = (if (like) "点赞「" else "取消点赞「") + postTitle.take(20) + "」"
        override val fingerprint: String get() = "$guildId|$channelId|like-feed|$feedId|$like"
    }

    /** 点赞 / 取消点赞**评论**（`do_like`，likeType 3/4）。 */
    data class LikeComment(
        override val guildId: String,
        override val channelId: String,
        val feedId: String,
        val commentId: String,
        val like: Boolean,
    ) : QqWriteRequest {
        override val label: String get() = if (like) "点赞这条评论" else "取消点赞这条评论"
        override val fingerprint: String
            get() = "$guildId|$channelId|like-comment|$feedId|$commentId|$like"
    }

    /** 点赞 / 取消点赞**回复**（`do_like`，likeType 5/6）。 */
    data class LikeReply(
        override val guildId: String,
        override val channelId: String,
        val feedId: String,
        val commentId: String,
        val replyId: String,
        val like: Boolean,
    ) : QqWriteRequest {
        override val label: String get() = if (like) "点赞这条回复" else "取消点赞这条回复"
        override val fingerprint: String
            get() = "$guildId|$channelId|like-reply|$feedId|$commentId|$replyId|$like"
    }
}

/**
 * 写请求 → MCP 工具调用。**纯函数**，可以脱离 Android 与网络单测。
 *
 * 这一段单独抽出来，是因为「参数拼错」与「网络失败」在界面上表现一样（都是没发出去），
 * 但只有前者能用单测钉死。
 */
object QqWritePlanner {

    fun toolOf(request: QqWriteRequest): String = when (request) {
        is QqWriteRequest.Publish -> QqChannelWrite.TOOL_PUBLISH
        is QqWriteRequest.Comment -> QqChannelWrite.TOOL_COMMENT
        is QqWriteRequest.Reply -> QqChannelWrite.TOOL_REPLY
        is QqWriteRequest.LikeFeed -> QqChannelWrite.TOOL_FEED_PREFER
        is QqWriteRequest.LikeComment, is QqWriteRequest.LikeReply -> QqChannelWrite.TOOL_LIKE
    }

    /** 拼参数。[selfTinyId] 由调用方先取（点赞不需要，参考实现也不带）。 */
    fun argumentsOf(request: QqWriteRequest, selfTinyId: String = ""): JSONObject = when (request) {
        is QqWriteRequest.Publish -> QqChannelWrite.publishArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            selfTinyId = selfTinyId,
            title = request.title,
            content = request.content,
        )

        is QqWriteRequest.Comment -> QqChannelWrite.commentArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            feedId = request.feedId,
            selfTinyId = selfTinyId,
            content = request.content,
        )

        is QqWriteRequest.Reply -> QqChannelWrite.replyArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            feedId = request.feedId,
            commentId = request.commentId,
            selfTinyId = selfTinyId,
            content = request.content,
            targetReplyId = request.targetReplyId,
            targetUserId = request.targetUserId,
        )

        is QqWriteRequest.LikeFeed -> QqChannelWrite.feedPreferArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            feedId = request.feedId,
            like = request.like,
        )

        is QqWriteRequest.LikeComment -> QqChannelWrite.commentLikeArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            feedId = request.feedId,
            commentId = request.commentId,
            like = request.like,
        )

        is QqWriteRequest.LikeReply -> QqChannelWrite.replyLikeArgs(
            guildId = request.guildId,
            channelId = request.channelId,
            feedId = request.feedId,
            commentId = request.commentId,
            replyId = request.replyId,
            like = request.like,
        )
    }

    /** 点赞不需要身份，其余都要（参考实现里点赞那一路不带 tinyid）。 */
    fun needsIdentity(request: QqWriteRequest): Boolean = when (request) {
        is QqWriteRequest.Publish, is QqWriteRequest.Comment, is QqWriteRequest.Reply -> true
        is QqWriteRequest.LikeFeed, is QqWriteRequest.LikeComment, is QqWriteRequest.LikeReply -> false
    }

    /** 客户端侧校验。返回 null 表示可以发。 */
    fun validate(request: QqWriteRequest): String? {
        if (request.guildId.isBlank() || request.channelId.isBlank()) return "请先选择频道与子频道"
        return when (request) {
            is QqWriteRequest.Publish -> when {
                request.content.isBlank() -> "帖子正文不能为空"
                request.content.length > 5_000 -> "帖子正文最多 5000 字"
                request.title.length > 150 -> "标题最多 150 字"
                else -> null
            }

            is QqWriteRequest.Comment -> when {
                request.feedId.isBlank() -> "找不到这条帖子"
                request.content.isBlank() -> "评论内容不能为空"
                request.content.length > 5_000 -> "评论最多 5000 字"
                else -> null
            }

            is QqWriteRequest.Reply -> when {
                request.feedId.isBlank() || request.commentId.isBlank() -> "找不到这条评论"
                request.content.isBlank() -> "回复内容不能为空"
                request.content.length > 5_000 -> "回复最多 5000 字"
                else -> null
            }

            is QqWriteRequest.LikeFeed -> if (request.feedId.isBlank()) "找不到这条帖子" else null

            is QqWriteRequest.LikeComment -> when {
                request.feedId.isBlank() -> "找不到这条帖子"
                request.commentId.isBlank() -> "这条评论缺少 id"
                else -> null
            }

            is QqWriteRequest.LikeReply -> when {
                request.feedId.isBlank() -> "找不到这条帖子"
                request.commentId.isBlank() || request.replyId.isBlank() -> "这条回复缺少 id"
                else -> null
            }
        }
    }
}
