package cn.edu.sicnu.scnujw.core.update

/**
 * 更新弹窗的提示语（2.2.13）。
 *
 * 按 `versionCode % size` 取，而不是每次随机：**同一个版本每次显示同一句**。
 * 用户关掉再打开看到不同的文案会觉得「这 App 在耍我」；
 * 而固定下来，它就成了这个版本的一句小尾巴。
 *
 * 语气刻意轻松、不催促 —— 商业应用在这里卖的是「值得升级」，
 * 不是「你必须升级」（后者由 [UpdateSeverity.REQUIRED] 单独表达）。
 */
object UpdatePrompts {

    private val lines = listOf(
        "检测到新版本，立刻更新，快人一步～",
        "新版已经准备好了，点一下就到位。",
        "这次又顺手修了些小毛病，值得一更。",
        "更新一下，用起来更顺。",
        "新版本到了，别让旧版拖后腿。",
        "我们打磨了一阵，就等你点这一下。",
        "装上新版，接下来的体验会更好一点。",
        "小步快跑，这一版又稳了一点。",
        "有更新可用，换上新衣服吧。",
        "保持最新，问题也更少。",
    )

    /** 普通更新用哪句。 */
    fun lineFor(versionCode: Long): String =
        lines[(versionCode.mod(lines.size.toLong())).toInt().coerceIn(lines.indices)]

    /**
     * 强制更新用哪句。
     *
     * 不随机、不卖萌：这时候用户没得选，说清原因比营造气氛重要。
     */
    fun requiredLine(): String = "这一版必须更新，完成后才能继续使用。"

    /** 供测试断言「至少十句」与「同一版本稳定」。 */
    internal val all: List<String> get() = lines
}
