package cn.edu.sicnu.scnujw.core.qqchannel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/**
 * QQ 频道的写操作参数（2.2.9 起，2.2.10 按静态分析得到的证据重写）。
 *
 * 这一层是**唯一**知道腾讯私有字段名的地方，写歪了只能靠真机发现（服务端要么静默失败、
 * 要么把帖子记错人）。所以这里把六条接口的**结构**钉死 —— 不是「有没有这个键」，
 * 而是「嵌在第几层、键名驼峰还是下划线」。
 *
 * 键名的来源：对 iSicnu 1.5.0 安装包的静态分析（见 README「关于 iSicnu」），不是官方文档
 * —— 哪天服务端改了字段，测试仍然会绿，要同步改的是这个文件与各函数头记下的操作名。
 */
class QqChannelWriteTest {

    private val guild = "50085571653018529"
    private val channel = "640262393985642391"
    private val feed = "feed-123"
    private val tiny = "1234567890"
    private val now = 1_766_000_000_000L

    /** feed 引用对象里那份 channelInfo.sign 用的是**下划线**（与 channelSign 的驼峰不是一回事）。 */
    private fun assertFeedSign(ref: JSONObject) {
        val sign = ref.getJSONObject("channelInfo").getJSONObject("sign")
        assertEquals(guild, sign.getString("guild_id"))
        assertEquals(channel, sign.getString("channel_id"))
        assertFalse("feedSign 不该用驼峰", sign.has("guildId"))
    }

    @Test
    fun `发帖外层是 feed，不是 postUser`() {
        val args = QqChannelWrite.publishArgs(guild, channel, tiny, "标题", "正文内容", now)
        // 2.2.9 这里发的是外层 postUser:{id}，服务端对不上
        assertTrue("外层键必须是 feed", args.has("feed"))
        assertFalse(args.has("postUser"))
        val ref = args.getJSONObject("feed")
        assertEquals(tiny, ref.getJSONObject("poster").getString("id"))
        // createTime 在 feed 引用对象里是秒的字符串
        assertEquals((now / 1000).toString(), ref.getString("createTime"))
        assertFeedSign(ref)
    }

    @Test
    fun `发帖的 jsonFeed 结构照参考实现`() {
        val args = QqChannelWrite.publishArgs(guild, channel, tiny, "标题", "正文内容", now)
        val feedJson = JSONObject(args.getString("jsonFeed"))
        assertEquals(2, feedJson.getInt("feed_type"))
        // 2.2.10：发帖的 createTime 是数字 0，不是当前秒（只有评论那条才是秒的字符串）
        assertEquals(0, feedJson.getInt("createTime"))
        assertEquals(0, feedJson.getInt("createTimeNs"))
        assertEquals(tiny, feedJson.getJSONObject("postUser").getString("id"))
        // channelInfo 里嵌 sign，且是下划线
        val info = feedJson.getJSONObject("channelInfo")
        assertEquals(guild, info.getJSONObject("sign").getString("guild_id"))
        assertEquals(channel, info.getJSONObject("sign").getString("channel_id"))
        assertTrue("发帖要在 sign 这一层标 is_square", info.getBoolean("is_square"))
        assertEquals(0, info.getInt("channel_type"))
        // 正文不是字符串，是富文本块：text_content（不是 textContent，也不是 content）
        val text = feedJson
            .getJSONObject("contents")
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONObject("text_content")
            .getString("text")
        assertEquals("正文内容", text)
        assertTrue(args.has("client_content"))
    }

    @Test
    fun `无标题时按纯正文发，且不写 patternInfo`() {
        val args = QqChannelWrite.publishArgs(guild, channel, tiny, "", "", now)
        val feedJson = JSONObject(args.getString("jsonFeed"))
        assertEquals(1, feedJson.getInt("feed_type"))
        assertFalse("空正文不该带 patternInfo", feedJson.has("patternInfo"))
    }

    @Test
    fun `评论体只有 postUser，正文只走 jsonComment`() {
        val args = QqChannelWrite.commentArgs(guild, channel, feed, tiny, "评论内容", now)
        assertEquals(1, args.getInt("commentType"))
        val comment = args.getJSONObject("comment")
        assertEquals(tiny, comment.getJSONObject("postUser").getString("id"))
        // 2.2.9 往 comment 里塞了 id/channelInfo/content/createTime，参考实现都没有
        assertFalse("comment 体里不该有正文", comment.has("content"))
        assertFalse(comment.has("id"))
        assertFalse(comment.has("channelInfo"))
        // createTime 是**字符串**的秒
        assertEquals((now / 1000).toString(), comment.getString("createTime"))
        assertTrue(args.getString("jsonComment").contains("评论内容"))
        // 外层 feed 引用对象要带 id 与 sign
        val ref = args.getJSONObject("feed")
        assertEquals(feed, ref.getString("id"))
        assertFeedSign(ref)
    }

    @Test
    fun `回复带完整 comment 引用与 targetUser 对象`() {
        val args = QqChannelWrite.replyArgs(
            guildId = guild,
            channelId = channel,
            feedId = feed,
            commentId = "c-1",
            selfTinyId = tiny,
            content = "回复内容",
            targetReplyId = "r-9",
            targetUserId = "999",
            nowMs = now,
        )
        assertEquals(1, args.getInt("replyType"))
        // comment 是引用对象（有 id 与 likeInfo），不是裸 id
        val comment = args.getJSONObject("comment")
        assertEquals("c-1", comment.getString("id"))
        assertTrue("comment 引用要带 likeInfo", comment.has("likeInfo"))
        val reply = args.getJSONObject("reply")
        assertEquals("r-9", reply.getString("targetReplyId"))
        // targetUser 是对象，不是 id 串
        assertEquals("999", reply.getJSONObject("targetUser").getString("id"))
        assertEquals(tiny, reply.getJSONObject("postUser").getString("id"))
        // 正文只走 jsonReply，reply 体里不带 content
        assertFalse(reply.has("content"))
        assertTrue(args.getString("jsonReply").contains("回复内容"))
    }

    @Test
    fun `回复评论本身时 targetReplyId 显式写 null`() {
        val args = QqChannelWrite.replyArgs(guild, channel, feed, "c-1", tiny, "好", nowMs = now)
        val reply = args.getJSONObject("reply")
        // 参考实现是 put(key, null)，不是省略这个键
        assertTrue(reply.has("targetReplyId"))
        assertTrue(reply.isNull("targetReplyId"))
    }

    @Test
    fun `帖子点赞走 do_feed_prefer，action 一赞三取消`() {
        assertEquals(
            "do_feed_prefer",
            QqWritePlanner.toolOf(QqWriteRequest.LikeFeed(guild, channel, feed, true)),
        )
        val on = QqChannelWrite.feedPreferArgs(guild, channel, feed, true)
        assertEquals(guild, on.getString("guildId"))
        assertEquals(feed, on.getString("feedId"))
        assertEquals(channel, on.getString("channelId"))
        assertEquals(1, on.getInt("action"))
        assertEquals(3, QqChannelWrite.feedPreferArgs(guild, channel, feed, false).getInt("action"))
        // 不能再出现 2.2.9 那套 do_like 字段
        assertFalse(on.has("likeType"))
        assertFalse(on.has("like"))
    }

    @Test
    fun `评论点赞是三与四，回复点赞是五与六`() {
        fun commentType(like: Boolean) =
            QqChannelWrite.commentLikeArgs(guild, channel, feed, "c-1", like, tiny, now).getInt("likeType")
        fun replyType(like: Boolean) =
            QqChannelWrite.replyLikeArgs(guild, channel, feed, "c-1", "r-1", like, tiny, now).getInt("likeType")

        // 参考：i13 + (取消 ? 1 : 0)，评论 i13=3、回复 i13=5
        assertEquals(3, commentType(true))
        assertEquals(4, commentType(false))
        assertEquals(5, replyType(true))
        assertEquals(6, replyType(false))
    }

    @Test
    fun `do_like 的 comment 与 reply 两路都要带，不用的那路是 null`() {
        val commentLike = QqChannelWrite.commentLikeArgs(guild, channel, feed, "c-1", true, tiny, now)
        assertEquals("c-1", commentLike.getJSONObject("comment").getString("id"))
        assertTrue("给评论点赞时 reply 传 null", commentLike.has("reply"))
        assertTrue(commentLike.isNull("reply"))
        assertEquals("c-1", commentLike.getJSONObject("like").getString("id"))
        assertEquals(1, commentLike.getJSONObject("like").getInt("status"))
        assertTrue(commentLike.has("feed"))

        val replyLike = QqChannelWrite.replyLikeArgs(guild, channel, feed, "c-1", "r-1", false, tiny, now)
        assertEquals("c-1", replyLike.getJSONObject("comment").getString("id"))
        assertEquals("r-1", replyLike.getJSONObject("reply").getString("id"))
        assertEquals("r-1", replyLike.getJSONObject("like").getString("id"))
        assertEquals(0, replyLike.getJSONObject("like").getInt("status"))
    }

    @Test
    fun `工具名与参考实现一致`() {
        assertEquals("publish_feed", QqWritePlanner.toolOf(QqWriteRequest.Publish(guild, channel, "", "x")))
        assertEquals("do_comment", QqWritePlanner.toolOf(QqWriteRequest.Comment(guild, channel, feed, "x")))
        assertEquals("do_reply", QqWritePlanner.toolOf(QqWriteRequest.Reply(guild, channel, feed, "c", "x")))
        assertEquals("do_like", QqWritePlanner.toolOf(QqWriteRequest.LikeComment(guild, channel, feed, "c", true)))
        assertEquals(
            "do_like",
            QqWritePlanner.toolOf(QqWriteRequest.LikeReply(guild, channel, feed, "c", "r", true)),
        )
    }

    @Test
    fun `写请求的指纹跟着目标与内容变`() {
        val a = QqWriteRequest.Comment(guild, channel, feed, "内容 A")
        val b = QqWriteRequest.Comment(guild, channel, feed, "内容 B")
        val c = QqWriteRequest.Comment(guild, channel, "other-feed", "内容 A")
        assertNotEquals(a.fingerprint, b.fingerprint)
        assertNotEquals(a.fingerprint, c.fingerprint)
        assertEquals(a.fingerprint, QqWriteRequest.Comment(guild, channel, feed, "内容 A").fingerprint)
        // 三种点赞互相不能撞
        val likeFeed = QqWriteRequest.LikeFeed(guild, channel, feed, true).fingerprint
        val likeComment = QqWriteRequest.LikeComment(guild, channel, feed, "c", true).fingerprint
        val likeReply = QqWriteRequest.LikeReply(guild, channel, feed, "c", "r", true).fingerprint
        assertEquals(3, setOf(likeFeed, likeComment, likeReply).size)
    }

    @Test
    fun `校验能挡住空内容与超长内容`() {
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.Comment(guild, channel, feed, "")))
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.Comment(guild, channel, feed, "x".repeat(5_001))))
        assertNull(QqWritePlanner.validate(QqWriteRequest.Comment(guild, channel, feed, "正常评论")))
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.Publish(guild, "", "t", "c")))
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.LikeFeed(guild, channel, "", true)))
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.LikeComment(guild, channel, feed, "", true)))
        assertNotNull(QqWritePlanner.validate(QqWriteRequest.LikeReply(guild, channel, feed, "c", "", true)))
        assertNull(QqWritePlanner.validate(QqWriteRequest.LikeReply(guild, channel, feed, "c", "r", true)))
    }

    @Test
    fun `点赞不需要身份，其余三种需要`() {
        assertFalse(QqWritePlanner.needsIdentity(QqWriteRequest.LikeFeed(guild, channel, feed, true)))
        assertFalse(QqWritePlanner.needsIdentity(QqWriteRequest.LikeComment(guild, channel, feed, "c", true)))
        assertTrue(QqWritePlanner.needsIdentity(QqWriteRequest.Comment(guild, channel, feed, "x")))
        assertTrue(QqWritePlanner.needsIdentity(QqWriteRequest.Publish(guild, channel, "", "x")))
        assertTrue(
            QqWritePlanner.needsIdentity(QqWriteRequest.Reply(guild, channel, feed, "c-1", "x")),
        )
    }

    @Test
    fun `成员 id 只认纯数字且不超 24 位`() {
        val ok = JSONObject().put("msgUserInfo", JSONObject().put("tinyid", "1234567890"))
        assertEquals("1234567890", QqMemberParser.parse(ok)?.tinyId)

        val numeric = JSONObject().put("tinyId", 1234567890L)
        assertEquals("1234567890", QqMemberParser.parse(numeric)?.tinyId)

        val bad = JSONObject().put("tinyid", "not-a-number")
        assertNull(QqMemberParser.parse(bad))

        val tooLong = JSONObject().put("tinyid", "1".repeat(25))
        assertNull(QqMemberParser.parse(tooLong))

        val zero = JSONObject().put("tinyid", "0000")
        assertNull("全零不是有效 id", QqMemberParser.parse(zero))
    }

    @Test
    fun `feed 引用对象在缺字段时整键省略`() {
        val ref = QqChannelWrite.feedRef(guild, channel, posterId = "", nowMs = now, feedId = "")
        assertFalse("没有 feedId 就不写 id", ref.has("id"))
        assertFalse("没有作者就不写 poster", ref.has("poster"))
        // sign 与 createTime 恒有
        assertTrue(ref.has("createTime"))
        assertFeedSign(ref)
    }
}
