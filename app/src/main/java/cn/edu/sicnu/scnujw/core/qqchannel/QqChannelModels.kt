package cn.edu.sicnu.scnujw.core.qqchannel

data class QqDeviceCode(
    val deviceId: String,
    val deviceCode: String,
    val verificationUri: String,
    val intervalSeconds: Int,
    val expiresAtMillis: Long,
)

data class QqDevicePoll(
    val token: String?,
    val status: String,
)

data class QqGuild(
    val id: String,
    val name: String,
)

/** 频道下的子频道（帖子的实际归属）。 */
data class QqChannelRef(
    val id: String,
    val name: String,
)

data class QqPost(
    val id: String,
    /** 详情 / 评论接口要的 feedId；拿不到时退回 [id]。 */
    val feedId: String = "",
    val title: String,
    val excerpt: String,
    val channel: String = "",
    val channelId: String = "",
    val time: String = "",
    val commentCount: Int = 0,
    val board: String = "",
)

/**
 * 一条评论。
 *
 * [id] / [replyId] 是 2.2.9 为写操作补的：回复要带评论 id，回复某条回复还要带它的 id。
 * 解析不到时是空串 —— 界面据此把「回复」按钮置灰，而不是发一个没有目标的请求。
 */
data class QqComment(
    val text: String,
    val time: String,
    val id: String = "",
    val authorId: String = "",
    val replies: List<QqComment> = emptyList(),
    val replyId: String = "",
)

data class QqNotice(
    val text: String,
    val time: String,
    val title: String = "",
)

class QqChannelException(
    message: String,
    val authorizationRequired: Boolean = false,
) : Exception(message)
