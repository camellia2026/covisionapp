package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 频道写操作的确认卡要说出**哪个频道**（2.2.17）。
 *
 * 背景：以前这件事靠模型把读工具输出里的 `guild` 字段搬进写工具的 `guildName`
 * 参数 —— 读侧叫 `guild`、写侧叫 `guildName`，漏搬一次卡片就降级成「QQ 频道」，
 * 用户看不出自己点的是哪一个。现在名字由客户端在取频道范围时记下，
 * 三个写分支按 `guildId` 自己反查。
 *
 * 这一组只做**纯函数**校验（`AiActionGate.actionOf(call, snapshot)` 不碰磁盘），
 * 所以能在 JVM 上跑。
 */
class AiActionLabelTest {

    private val guildId = "g1"
    private val channelId = "c1"

    private fun snapshot(withName: Boolean) = ActionSnapshot(
        channelGuilds = setOf(guildId),
        channelIds = setOf(channelId),
        guildNames = if (withName) mapOf(guildId to "川师大树洞") else emptyMap(),
    )

    private fun call(name: String, args: String) = AiToolCall("call-1", name, args)

    private fun label(name: String, args: String, withName: Boolean): String {
        val r = AiActionGate.actionOf(call(name, args), snapshot(withName))
        assertTrue("应该被接受：$name $args，实际错误：${r.error}", r.action != null)
        return r.label
    }

    /**
     * 频道名单没取全时**拒绝**，而不是拿一份残缺名单放行（2.2.17）。
     *
     * `withChannelScope` 里原本把整个 `flatMap { listChannels }` 包在一个
     * `runCatching` 里：任何一次请求失败（限流、网络抖动、某个频道被解散），
     * `channelIds` 就变成空集，而校验写的是「集合非空时才检查」——
     * 于是模型随便填一个 channelId 都能通过，归属校验静默失效。
     */
    @Test
    fun `频道范围没取全时拒绝写操作`() {
        val incomplete = snapshot(withName = true).copy(channelScopeComplete = false)
        val r = AiActionGate.actionOf(
            call(
                "publish_channel_post",
                """{"guildId":"$guildId","channelId":"$channelId","content":"测试"}""",
            ),
            incomplete,
        )
        assertTrue("范围不全时必须拒绝，实际被接受了", r.action == null)
        assertTrue("错误要说清原因，实际：${r.error}", r.error?.isNotBlank() == true)
    }

    /** 范围完整但 id 不在里面：同样拒绝（这是原本就该有的行为）。 */
    @Test
    fun `频道不在已取到的名单里时拒绝`() {
        val r = AiActionGate.actionOf(
            call(
                "publish_channel_post",
                """{"guildId":"$guildId","channelId":"c-not-mine","content":"测试"}""",
            ),
            snapshot(withName = true),
        )
        assertTrue("陌生频道必须拒绝", r.action == null)
    }
    @Test
    fun `发帖确认卡写出真实频道名`() {
        val out = label(
            "publish_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","content":"今天食堂有红烧肉"}""",
            withName = true,
        )
        assertTrue("应该带频道名，实际：$out", out.contains("川师大树洞"))
    }

    @Test
    fun `评论确认卡也写出真实频道名`() {
        val out = label(
            "comment_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","feedId":"f1","content":"同意"}""",
            withName = true,
        )
        assertTrue("应该带频道名，实际：$out", out.contains("川师大树洞"))
    }

    @Test
    fun `点赞确认卡也写出真实频道名`() {
        val out = label(
            "like_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","feedId":"f1","like":true}""",
            withName = true,
        )
        assertTrue("应该带频道名，实际：$out", out.contains("川师大树洞"))
    }

    @Test
    fun `没取到频道名时退回原来的文案，不是空字符串`() {
        // 这一步很重要：降级时卡片上「要点的是哪个频道」至少还能靠 feedId 认出来。
        val pub = label(
            "publish_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","content":"x"}""",
            withName = false,
        )
        assertTrue("应该退回「QQ 频道」，实际：$pub", pub.contains("QQ 频道"))

        val like = label(
            "like_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","feedId":"f1","like":true}""",
            withName = false,
        )
        assertTrue("退款文案里应带 feedId，实际：$like", like.contains("f1"))
    }

    @Test
    fun `模型自己填的 guildName 仍然作为兜底被采用`() {
        // 客户端拿不到名字（例如没拉频道列表）时，模型从读工具里搬过来的名字仍有价值。
        val out = label(
            "publish_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","guildName":"模型填的名字","content":"x"}""",
            withName = false,
        )
        assertTrue("应该用模型填的名字，实际：$out", out.contains("模型填的名字"))
    }

    @Test
    fun `客户端记下的名字优先于模型填的名字`() {
        val out = label(
            "publish_channel_post",
            """{"guildId":"$guildId","channelId":"$channelId","guildName":"模型猜的","content":"x"}""",
            withName = true,
        )
        assertTrue("应该用客户端的名字", out.contains("川师大树洞"))
        assertFalse("模型猜的那个不该出现", out.contains("模型猜的"))
    }

    @Test
    fun `频道不在已加入列表里时仍然拒绝`() {
        val r = AiActionGate.actionOf(
            call(
                "publish_channel_post",
                """{"guildId":"other","channelId":"$channelId","content":"x"}""",
            ),
            snapshot(withName = true),
        )
        assertNull(r.action)
        assertTrue("应该给出可读原因，实际：${r.error}", r.error?.isNotBlank() == true)
    }
}
