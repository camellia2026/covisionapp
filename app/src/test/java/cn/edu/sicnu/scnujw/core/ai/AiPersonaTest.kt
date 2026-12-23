package cn.edu.sicnu.scnujw.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 人设段的拼装（2.2.14）。
 *
 * 这一层锁的是三件事：
 *  1. 没人设时提示词**一个字都不多** —— 否则「今天性格没了」会变成「今天多了一段空标题」；
 *  2. 有人设时那段真的进了提示词，且位置在 SYSTEM 之后、记忆之前；
 *  3. 语气条款确实从 SYSTEM 里搬走了（这一条最容易被后人「顺手加回去」）。
 */
class PersonaPromptTest {

    private val dream = Personality(
        id = "dream",
        name = "小梦",
        englishName = "Dream",
        brief = "你温柔、细腻、耐心。先给结论，再给理由。",
    )

    @Test
    fun `没有人设时系统提示词就是内置那份`() {
        assertEquals(AiPrompt.SYSTEM, AiPrompt.build(emptyList(), "", null))
        // 显式传 null 与不传等价
        assertEquals(AiPrompt.SYSTEM, AiPrompt.build(emptyList()))
    }

    @Test
    fun `brief 为空白时整段不出现`() {
        val blank = dream.copy(brief = "   ")
        assertEquals(AiPrompt.SYSTEM, AiPrompt.build(emptyList(), "", blank))
    }

    @Test
    fun `有人设时插入「你是谁」段，含名字与英文名`() {
        val prompt = AiPrompt.build(emptyList(), "", dream)
        assertTrue(prompt.contains("【你是谁】"))
        assertTrue(prompt.contains("你叫小梦"))
        assertTrue(prompt.contains("Dream"))
        assertTrue(prompt.contains("你温柔、细腻、耐心"))
    }

    @Test
    fun `人设段在 SYSTEM 之后、记忆之前`() {
        val prompt = AiPrompt.build(listOf("计算机学院 2023 级"), "", dream)
        val systemAt = prompt.indexOf("【数据纪律】")
        // 用「你叫…」定位人设段：`【你是谁】` 这个标题在 SYSTEM 里也出现过一次
        // （那句「你的名字与性格见下文【你是谁】一段」），拿它定位会指错地方。
        val personaAt = prompt.indexOf("你叫小梦")
        val memoryAt = prompt.indexOf("【关于这位学生")
        assertTrue("SYSTEM 应该在最前", systemAt in 0 until personaAt)
        assertTrue("人设应该在记忆之前", personaAt < memoryAt)
    }

    @Test
    fun `英文名为空时不画一对空括号`() {
        val prompt = AiPrompt.build(emptyList(), "", dream.copy(englishName = ""))
        assertTrue(prompt.contains("你叫小梦。"))
        assertFalse(prompt.contains("（）"))
    }

    @Test
    fun `语气条款已经不在 SYSTEM 里 —— 它归人设管`() {
        // 这两句以前写在 SYSTEM 的「回答方式」与「格式」里，会和五张人设卡直接打架
        assertFalse("不该再规定语气", AiPrompt.SYSTEM.contains("语气平实"))
        assertFalse("不该再禁止 emoji", AiPrompt.SYSTEM.contains("不要用 emoji"))
        // 但「空转开场白」这条要留下 —— 它对任何人都成立，不是性格问题
        assertTrue(AiPrompt.SYSTEM.contains("空转的开场白"))
    }

    @Test
    fun `人设段的长度在一个可控范围`() {
        val brief = "间隙".repeat(700) // 1400 字
        val prompt = AiPrompt.build(emptyList(), "", dream.copy(brief = brief))
        // SYSTEM + 段头 + brief，不该再多出别的
        assertTrue(prompt.length < AiPrompt.SYSTEM.length + 1400 + 200)
    }
}

/**
 * 记忆的账号隔离（2.2.14）。
 *
 * 这是本轮唯一真实的隐私缺口：2.2.13 起 AI 强制登录，而记忆一直是设备级的，
 * 同一台设备换账号会把 A 的「我是计科、想保研」注入到 B 的提示词里。
 */
class AiMemoryOwnerTest {

    @Test
    fun `不同账号的键不一样`() {
        val a = AiMemoryStore.keyOf("user-a")
        val b = AiMemoryStore.keyOf("user-b")
        assertTrue(a != b)
        assertTrue(a.startsWith(AiMemoryStore.KEY))
        assertTrue(a.endsWith("user-a"))
    }

    @Test
    fun `空 owner 落到 device 桶`() {
        assertEquals(AiMemoryStore.keyOf(""), AiMemoryStore.keyOf(AiMemoryStore.DEVICE_OWNER))
        assertEquals(AiMemoryStore.keyOf("   "), AiMemoryStore.keyOf(AiMemoryStore.DEVICE_OWNER))
    }

    @Test
    fun `owner 里有斜杠也不会串桶`() {
        // 云账号 id 是服务端生成的，正常不含斜杠；但这里要保证即便含也不会
        // 与另一个 owner 撞在同一个键上
        val a = AiMemoryStore.keyOf("a/b")
        val b = AiMemoryStore.keyOf("a")
        assertTrue(a != b)
    }
}

/**
 * 每日问候的日期边界（2.2.14）。
 *
 * 早 6 点换日：半夜三点还在聊的人，额度已经刷新了，但他心理上还是「今天」。
 */
class AiGreetingTest {

    private fun at(hour: Int, minute: Int = 0) =
        java.time.LocalDateTime.of(2026, 12, 13, hour, minute)

    @Test
    fun `早上 6 点之后算当天`() {
        assertEquals("2026-12-13", AiGreeting.dayKey(at(6)))
        assertEquals("2026-12-13", AiGreeting.dayKey(at(12)))
        assertEquals("2026-12-13", AiGreeting.dayKey(at(23, 59)))
    }

    @Test
    fun `早上 6 点之前算前一天`() {
        assertEquals("2026-12-12", AiGreeting.dayKey(at(0)))
        assertEquals("2026-12-12", AiGreeting.dayKey(at(3, 30)))
        assertEquals("2026-12-12", AiGreeting.dayKey(at(5, 59)))
    }

    @Test
    fun `跨月的凌晨也回到上个月的最后一天`() {
        val jan1Early = java.time.LocalDateTime.of(2027, 1, 1, 2, 0)
        assertEquals("2026-12-31", AiGreeting.dayKey(jan1Early))
    }

    @Test
    fun `时段问候语与首页同一套口径`() {
        assertEquals("夜深了", AiGreeting.timeOfDayWord(3))
        assertEquals("早上好", AiGreeting.timeOfDayWord(8))
        assertEquals("下午好", AiGreeting.timeOfDayWord(14))
        assertEquals("晚上好", AiGreeting.timeOfDayWord(21))
    }

    @Test
    fun `邀请模型写问候时明确禁止编造`() {
        val prompt = AiGreeting.prompt()
        assertTrue(prompt.contains("不要编造"))
        assertTrue(prompt.contains("不超过 50 字"))
    }

    /**
     * 有真实数据时，提示词里要带上它，并允许自然地提一句（2.2.17）。
     *
     * 2.2.14 的提示词只写「不要编造任何课程」，模型于是只剩泛泛寒暄可选。
     * 现在数据由我们给，它负责语气 —— 这两句不能互相抵消。
     */
    @Test
    fun `有本机数据时把它交给模型，并要求自然提起而不是播报`() {
        val prompt = AiGreeting.prompt("第 8 教学周，今天有 3 节课")
        assertTrue("真实数据要进提示词", prompt.contains("第 8 教学周，今天有 3 节课"))
        assertTrue("不要播报", prompt.contains("不要像播报"))
        assertTrue("仍然不许编造", prompt.contains("不要编造"))
    }

    /** 没有数据时明确告诉模型「什么都别提」，避免它自己编一条。 */
    @Test
    fun `没有数据时要求只打招呼、什么都不提`() {
        val prompt = AiGreeting.prompt("")
        assertTrue(prompt.contains("什么都别提"))
    }

    /** 2.2.17：口吻要求里要有「温柔」「有精神」，这是用户点名要的。 */
    @Test
    fun `要求温柔有精神，但不撒娇不客服话术`() {
        val prompt = AiGreeting.prompt()
        assertTrue("要温柔", prompt.contains("温柔"))
        assertTrue("要有精神", prompt.contains("有精神"))
        assertTrue("不要撒娇", prompt.contains("不要撒娇"))
        assertTrue("不要客服话术", prompt.contains("客服话术"))
    }
}

/**
 * 官方的额度比例（2.2.14）。
 *
 * 服务端从这一版起只下发 `remainingRatio`。这里同时锁住「旧服务端也能用」
 * 那条兼容路径 —— 升级顺序不同（App 先升、服务器后升）时不该显示空白。
 */
class QuotaRatioTest {

    private fun quota(json: String): CloudQuota =
        AiQuotaClient.parse(org.json.JSONObject(json))

    @Test
    fun `新服务端：只认 remainingRatio`() {
        val q = quota("""{"remainingRatio":0.62,"unlimited":false,"resetAt":"2026-12-14T16:00:00Z","available":true}""")
        assertEquals(62, q.percent)
        assertFalse(q.exhausted)
        assertTrue(q.available)
    }

    @Test
    fun `旧服务端：用 remaining 除以 limit 现算一次`() {
        val q = quota("""{"limit":100000,"used":38000,"remaining":62000,"resetAt":"2026-12-14T16:00:00Z","available":true}""")
        assertEquals(62, q.percent)
    }

    @Test
    fun `用完了：剩余为 0 且不是不限额度`() {
        val q = quota("""{"remainingRatio":0,"unlimited":false,"resetAt":"x","available":true}""")
        assertTrue(q.exhausted)
        assertEquals(0, q.percent)
    }

    @Test
    fun `不限额度时不算用完`() {
        val q = quota("""{"remainingRatio":1,"unlimited":true,"resetAt":"x","available":true}""")
        assertFalse(q.exhausted)
    }

    @Test
    fun `比例被夹在 0 与 1 之间`() {
        assertEquals(100, quota("""{"remainingRatio":3.5}""").percent)
        assertEquals(0, quota("""{"remainingRatio":-1}""").percent)
    }

    @Test
    fun `series 只读 requests，不读 token 数`() {
        val q = quota(
            """{"remainingRatio":0.5,"series":[
                 {"day":"2026-12-13","requests":12,"tokensIn":8000,"tokensOut":4000}
               ]}""",
        )
        assertEquals(1, q.dailyUsage.size)
        assertEquals("2026-12-13", q.dailyUsage[0].first)
        assertEquals(12, q.dailyUsage[0].second.requests)
    }

    @Test
    fun `补零把缺失的日子填成 0，顺序升序`() {
        val filled = AiQuotaClient.fillSeries(
            listOf("2026-12-13" to 5),
            days = 3,
            today = java.time.LocalDate.of(2026, 12, 13),
        )
        assertEquals(3, filled.size)
        assertEquals(listOf("2026-12-11", "2026-12-12", "2026-12-13"), filled.map { it.first })
        assertEquals(listOf(0, 0, 5), filled.map { it.second })
    }

    @Test
    fun `响应里没有额度信息时不崩，按「满」处理`() {
        val q = quota("""{"available":false}""")
        assertEquals(100, q.percent)
        assertFalse(q.available)
    }
}

/**
 * 「登录后默认用官方」（2.2.14）。
 *
 * 这里只锁判定规则本身（纯函数做不到，所以用一个小的规则复述），
 * 真实的存储行为在 `AiConfigStore.ensureDefault` 里，靠真机验证。
 */
class OfficialDefaultTest {

    private fun shouldSwitch(hasActive: Boolean, isOfficial: Boolean, usable: Boolean): Boolean =
        !hasActive || (!isOfficial && !usable)

    @Test
    fun `一份都没有时切官方`() {
        assertTrue(shouldSwitch(hasActive = false, isOfficial = false, usable = false))
    }

    @Test
    fun `已经是官方时不重复写盘`() {
        assertFalse(shouldSwitch(hasActive = true, isOfficial = true, usable = true))
    }

    @Test
    fun `有可用的自配接口时不覆盖`() {
        assertFalse(shouldSwitch(hasActive = true, isOfficial = false, usable = true))
    }

    @Test
    fun `自配不可用时切回官方`() {
        assertTrue(shouldSwitch(hasActive = true, isOfficial = false, usable = false))
    }

    @Test
    fun `官方配置的 id 与旧的常量一致`() {
        assertEquals("official", AiConfigStore.OFFICIAL_CONFIG_ID)
        assertEquals(AiProviders.OFFICIAL_ID, AiConfigStore.OFFICIAL_CONFIG_ID)
    }
}

/**
 * 官方用量的解析（2.2.15）。
 *
 * 2.2.14 把 `series` 砍成只剩 `requests`，理由是「官方 token 属于运营信息」——
 * 砍过头了：那是**用户自己**的消耗。这一版服务端恢复了 `tokensIn`/`tokensOut`，
 * 而额度总额（`limit`/`used`/`remaining`）仍然不出。
 */
class OfficialUsageSeriesTest {

    private fun quota(json: String): CloudQuota =
        AiQuotaClient.parse(org.json.JSONObject(json))

    @Test
    fun `新服务端：三个字段都读到`() {
        val q = quota(
            """{"remainingRatio":0.5,"series":[
                 {"day":"2026-12-13","requests":7,"tokensIn":12000,"tokensOut":3000}
               ]}""",
        )
        assertEquals(1, q.dailyUsage.size)
        val (day, usage) = q.dailyUsage[0]
        assertEquals("2026-12-13", day)
        assertEquals(7, usage.requests)
        assertEquals(12000L, usage.tokensIn)
        assertEquals(3000L, usage.tokensOut)
        assertEquals(15000L, usage.tokens)
    }

    @Test
    fun `旧服务端只有 requests 时不崩，token 记 0`() {
        val q = quota("""{"remainingRatio":0.5,"series":[{"day":"2026-12-13","requests":7}]}""")
        assertEquals(1, q.dailyUsage.size)
        assertEquals(7, q.dailyUsage[0].second.requests)
        assertEquals(0L, q.dailyUsage[0].second.tokens)
    }

    @Test
    fun `负数被夹到 0`() {
        val q = quota(
            """{"remainingRatio":0.5,"series":[
                 {"day":"2026-12-13","requests":-3,"tokensIn":-1,"tokensOut":-1}
               ]}""",
        )
        assertEquals(0, q.dailyUsage[0].second.requests)
        assertEquals(0L, q.dailyUsage[0].second.tokens)
    }
}
