package cn.edu.sicnu.scnujw.core.qqchannel

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QqChannelParserTest {
    /** 把一个 structuredContent 片段包成 MCP 响应的形状（多条测试共用）。 */
    private fun structured(body: String) =
        QqChannelParser.mcpStructured(
            JSONObject(
                """{"result":{"isError":false,"structuredContent":$body,"_meta":{"AdditionalFields":{"retCode":0,"errMsg":""}}}}""",
            ),
        )

    @Test
    fun `device code extracts bounded interval and authorized URL`() {
        val json = JSONObject(
            """{"retcode":0,"data":{"data":{"device_code":"DEMO-CODE","verification_uri":"https://connect.qq.com/open-platform/device-bind?device_code=DEMO-CODE","interval":2,"expires_in_s":90}}}""",
        )
        val result = QqChannelParser.deviceCode(json, "device-1", 1_000L)
        assertEquals("device-1", result.deviceId)
        assertEquals("DEMO-CODE", result.deviceCode)
        assertEquals(5, result.intervalSeconds)
        assertEquals(91_000L, result.expiresAtMillis)
        assertTrue(result.verificationUri.startsWith("https://connect.qq.com/open-platform/device-bind"))
    }

    @Test
    fun `untrusted verification host is replaced by the official bind host`() {
        val json = JSONObject(
            """{"retcode":0,"data":{"data":{"device_code":"A/B","verification_uri":"https://connect.qq.com.attacker.invalid/open-platform/device-bind?device_code=x"}}}""",
        )
        val result = QqChannelParser.deviceCode(json, "device-2", 0L)
        assertTrue(result.verificationUri.startsWith("https://connect.qq.com/open-platform/device-bind?device_code="))
        assertFalse(result.verificationUri.contains("attacker.invalid"))
    }

    @Test
    fun `mcp membership and search results normalize nested structures`() {
        val memberships = JSONObject(
            """{"result":{"isError":false,"structuredContent":{"data":{"guilds":[{"guildId":"50085571653018529","guildName":"示例频道"}] }},"_meta":{"AdditionalFields":{"retCode":0,"errMsg":""}}}}""",
        )
        val guilds = QqChannelParser.guilds(QqChannelParser.mcpStructured(memberships))
        assertEquals(listOf(QqGuild("50085571653018529", "示例频道")), guilds)

        val search = JSONObject(
            """{"result":{"isError":false,"structuredContent":{"feeds":[{"ref":"f1","title":"失物招领","excerpt":"找到一把钥匙","channelName":"频道甲","time":"2026-12-08"}]},"_meta":{"AdditionalFields":{"retCode":0,"errMsg":""}}}}""",
        )
        val posts = QqChannelParser.posts(QqChannelParser.mcpStructured(search))
        assertEquals(1, posts.size)
        assertEquals("失物招领", posts.single().title)
        assertEquals("找到一把钥匙", posts.single().excerpt)
        assertEquals("频道甲", posts.single().channel)
    }

    @Test
    fun `invalid token response is surfaced as reauthorization state`() {
        val json = JSONObject(
            """{"result":{"isError":true,"_meta":{"AdditionalFields":{"retCode":8011,"errMsg":"invalid ai token"}}}}""",
        )
        val error = runCatching { QqChannelParser.mcpStructured(json) }.exceptionOrNull() as QqChannelException
        assertTrue(error.authorizationRequired)
    }

    @Test
    fun `sub channels comments notices and share link stay read-only`() {
        val channels = QqChannelParser.channels(
            structured("""{"channels":[{"channelId":"640262393985642391","channelName":"二手集市"}]}"""),
        )
        assertEquals(listOf(QqChannelRef("640262393985642391", "二手集市")), channels)

        val comments = QqChannelParser.comments(
            structured(
                """{"comments":[{"content":"同问","createTime":"2026-12-01","replyList":[{"content":"已私信","time":"2026-12-02"}]}]}""",
            ),
        )
        assertEquals(1, comments.size)
        assertEquals("同问", comments.single().text)
        assertEquals("已私信", comments.single().replies.single().text)

        val notices = QqChannelParser.notices(
            structured("""{"notices":[{"type":"回复","content":"有人回复了你的帖子","time":"2026-12-03"}]}"""),
        )
        assertEquals("有人回复了你的帖子", notices.single().text)

        assertEquals(
            "https://pd.qq.com/s/abc",
            QqChannelParser.shareUrl(structured("""{"url":"https://pd.qq.com/s/abc"}""")),
        )
        assertNull(
            QqChannelParser.shareUrl(structured("""{"url":"https://evil.example.com/s/abc"}""")),
        )
    }

    @Test
    fun `business param encodes protobuf field two of the outer message`() {
        val encoded = QqBusinessParam.of("feed-1")
        val raw = java.util.Base64.getDecoder().decode(encoded)
        // outer: field1 varint 2 → 0x08 0x02；随后 field2 (wire 2) 为 0x12 + 长度
        assertEquals(0x08.toByte(), raw[0])
        assertEquals(0x02.toByte(), raw[1])
        assertEquals(0x12.toByte(), raw[2])
    }

    /* ─────────────────── 2.2.10：频道 / 子频道名字与 id ─────────────────── */

    /**
     * 用户报的「频道选不了」就是这条：腾讯只给 `bytesName`（Base64 → UTF-8），
     * 2.2.9 不认这个键也不解码，于是该行被丢掉，列表里只剩下 `#腾讯频道：<hash>` 这类占位名。
     */
    @Test
    fun `bytesName 解成中文名，明文与空值各自回落`() {
        // "川师狮谷村" 的 UTF-8 Base64
        val encoded = java.util.Base64.getEncoder()
            .encodeToString("川师狮谷村".toByteArray(Charsets.UTF_8))
        assertEquals("川师狮谷村", QqChannelParser.decodeBytesName(encoded))
        // 已经是明文就不折腾
        assertEquals("狮谷二手集市", QqChannelParser.decodeBytesName("狮谷二手集市"))
        // 空 → null
        assertNull(QqChannelParser.decodeBytesName(null))
        assertNull(QqChannelParser.decodeBytesName("   "))
        // 解出来是控制字符 / 非法 UTF-8 → 回落原串（不是 null：整行不能消失）
        assertEquals("/w==", QqChannelParser.decodeBytesName("/w=="))
        // 不是合法 Base64 → 回落原串
        assertEquals("###", QqChannelParser.decodeBytesName("###"))
    }

    @Test
    fun `频道名走 guildName 到 bytes 解码再到 name 三级回落`() {
        val encoded = java.util.Base64.getEncoder()
            .encodeToString("川师狮谷村".toByteArray(Charsets.UTF_8))
        val onlyBytes = QqChannelParser.guilds(
            structured("""{"msgRspSortGuilds":{"rptMsgGuildInfos":[
                {"guildId":"50085571653018529","bytes_guild_name":"$encoded"}]}}"""),
        )
        assertEquals(listOf(QqGuild("50085571653018529", "川师狮谷村")), onlyBytes)

        val nameFallback = QqChannelParser.guilds(
            structured("""{"msgRspSortGuilds":{"joinedGuilds":[
                {"guildId":"640262393985642391","name":"狮谷二手集市"}]}}"""),
        )
        assertEquals(listOf(QqGuild("640262393985642391", "狮谷二手集市")), nameFallback)
    }

    /**
     * 全树扫描会收错层级：`guildUserInfo` 之类的嵌套对象也带 `guildId`，
     * 2.2.9 会把它们当成频道列出来。具名数组存在时只认数组。
     */
    @Test
    fun `有具名数组时不再收嵌套对象里的 guildId`() {
        val guilds = QqChannelParser.guilds(
            structured(
                """{"msgRspSortGuilds":{"rptMsgGuildInfos":[
                    {"guildId":"50085571653018529","guildName":"川师狮谷村",
                     "guildUserInfo":{"guildId":"999","guildName":"不该出现的嵌套"}}]}}""",
            ),
        )
        assertEquals(listOf("50085571653018529"), guilds.map { it.id })
    }

    @Test
    fun `没有具名数组时退回全树扫描，但仍要求 id 形态合法`() {
        val guilds = QqChannelParser.guilds(
            structured(
                """{"data":{"guilds":[
                    {"guildId":"g1","guildName":"非数字 id 要被丢掉"},
                    {"guildId":"50085571653018529","guildName":"川师狮谷村"}]}}""",
            ),
        )
        assertEquals(listOf("50085571653018529"), guilds.map { it.id })
    }

    @Test
    fun `全无名字时用 id 后六位兜底，不让整行消失`() {
        val channels = QqChannelParser.channels(
            structured("""{"channels":[{"channelId":"640262393985642391"}]}"""),
        )
        assertEquals(1, channels.size)
        assertEquals("子频道 642391", channels.single().name)
        assertEquals("640262393985642391", channels.single().id)
    }

    @Test
    fun `id 形态校验：纯数字、不超 24 位、不全零`() {
        assertTrue(QqChannelParser.looksLikeId("50085571653018529"))
        assertFalse("字母不算", QqChannelParser.looksLikeId("g1"))
        assertFalse("空串不算", QqChannelParser.looksLikeId(""))
        assertFalse("全零不算", QqChannelParser.looksLikeId("0000"))
        assertFalse("超长不算", QqChannelParser.looksLikeId("1".repeat(25)))
    }

    /**
     * 授权失效的判定要收紧（2.2.17）。
     *
     * 原来只要 errMsg 里出现 "token" 就认定授权失效，而 `handleError` 一见这个标记
     * 就清本机令牌、逼用户重走设备码授权。限流、`csrftoken invalid` 这类跟授权
     * 毫无关系的失败会把好好的令牌清掉。
     */
    @Test
    fun `只有真正的授权错误才判为失效`() {
        assertTrue("8011 是明确授权失效", QqChannelParser.isAuthorizationFailure(8011, ""))
        assertTrue("原文这么说就是失效", QqChannelParser.isAuthorizationFailure(0, "invalid ai token"))
        assertTrue("未登录", QqChannelParser.isAuthorizationFailure(0, "未登录"))
        assertTrue("令牌过期：token + expire", QqChannelParser.isAuthorizationFailure(0, "token expired"))
        assertFalse("单纯提到 token 不算", QqChannelParser.isAuthorizationFailure(0, "csrftoken 校验失败"))
        assertFalse("限流不算", QqChannelParser.isAuthorizationFailure(0, "rate limit exceeded"))
        assertFalse("上游余额不足不算", QqChannelParser.isAuthorizationFailure(0, "token not enough"))
        assertFalse("普通业务失败不算", QqChannelParser.isAuthorizationFailure(0, "帖子不存在"))
    }}
