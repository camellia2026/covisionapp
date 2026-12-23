package cn.edu.sicnu.scnujw.core.remind

/**
 * 「实时通知（灵动岛）」的通道判定（2.2.9）。
 *
 * 全部输入都在 [LiveInputs] 里，本文件只做纯计算 —— Android 侧的取值与私有接口调用
 * 在 `ui/remind/LiveRouteDetector.kt`，这样四种路由可以完整单测，不必有真机。
 *
 * 三条通道的**事实**（本机 `android-37.0/data/api-versions.xml` 核实）：
 *
 * | 符号 | since |
 * |---|---|
 * | `Notification.ProgressStyle`、`setShortCriticalText`、`canPostPromotedNotifications`、`hasPromotableCharacteristics` | 36 |
 * | `Notification.Builder.setRequestPromotedOngoing`、`POST_PROMOTED_NOTIFICATIONS` | 36.1 |
 *
 * 小米与 OPPO 的判定条件是**观察所得**，没有官方文档：`notification_focus_protocol`
 * 是一个约定俗成的 `Settings.System` 键，`canShowFocus` 是小米 SystemUI 的私有
 * ContentProvider 方法。两者都随 ROM 更新而可能失效 —— 判不出来一律降级成普通通知，
 * 并在设置页如实写「按普通通知显示」，不假装有胶囊。
 */
enum class LiveRoute(val label: String) {
    XIAOMI("小米超级岛"),
    FLUID_CLOUD("流体云"),
    ANDROID_LIVE("实时通知"),
    ORDINARY("普通通知"),
}

/** 探测所需的全部原始值。Android 侧读一次填进来，纯函数消费。 */
data class LiveInputs(
    val sdkInt: Int,
    /** `Build.VERSION.SDK_INT_FULL`；SDK < 36 时没有这个字段，传 null。 */
    val sdkFull: Int? = null,
    val brand: String = "",
    val manufacturer: String = "",
    val release: String = "",
    /** 小米取 `ro.mi.os.version.name`，OPPO 系取 `ro.build.version.oplusrom`；没有就 null。 */
    val romVersion: String? = null,
    /** 小米取 `Build.VERSION.INCREMENTAL`，其余 `Build.DISPLAY`。 */
    val buildId: String = "",
    /** `Settings.System["notification_focus_protocol"]`，缺省 0。 */
    val focusProtocol: Int = 0,
    val canPostPromoted: Boolean = false,
    /** 小米私有 provider 的回答；null = 未知（没问 / 调用失败）。 */
    val canShowFocus: Boolean? = null,
)

data class LiveSupport(
    /** 给用户看的系统名，例：`HyperOS 2.0` / `ColorOS 15.0` / `Android 36`。 */
    val system: String,
    val route: LiveRoute,
    val nativePromotion: Boolean,
    val focusPermission: Boolean? = null,
)


object LiveRouteDecider {

    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")
    private val OPLUS_BRANDS = setOf("oppo", "oneplus", "realme")

    /**
     * `2.0.5.0.VNCCNXM` / `OS2.0.5.0` / `HyperOS 2.0` 都吃。
     *
     * 前缀必须是**可选**的：`ro.mi.os.version.name` 实测有的机型给 `OS2.0.5.0`、有的直接给
     * `2.0.5.0.VNCCNXM`。要求前缀会让后一类机型判不出厂商。
     */
    private val HYPER_OS = Regex("""^(?:Xiaomi\s+)?(?:(?:HyperOS|OS)\s*)?(\d+(?:\.\d+)*)(?:[.\s_-].*|[A-Z].*)?$""")

    /** `V15.0.1` / `ColorOS 15.0` / `15.0.1` 都吃。 */
    private val COLOR_OS = Regex("""^(?:ColorOS\s*|V)?(\d+(?:\.\d+)*)(?:[.\s(_-].*)?$""")

    private val STARTS_COLOR_OS = Regex("""^ColorOS\s*""")

    /**
     * 超级岛从 HyperOS 2.0 起才有。
     *
     * **与参考实现不同**：iSicnu 1.5.0 的门槛写的是 `>= 4`。按它字面执行，今天所有在售的
     * 小米设备（HyperOS 1.0 / 2.0）都会被判成「没有超级岛」，等于这条通道永远走不到。
     * 真正判断「能不能显示」的其实是 `notification_focus_protocol`（下面那行），
     * 版本号只用来**认出这是 HyperOS**，所以门槛取 2 更合乎事实。
     * 若日后发现 2.x 上确实不出岛，把这里调回 4 即可，其余逻辑不用动。
     */
    private const val XIAOMI_MIN_MAJOR = 2

    /** 小米焦点协议版本下限。 */
    private const val FOCUS_PROTOCOL_MIN = 3

    /** ColorOS 17 起才有流体云。 */
    private const val OPLUS_MIN_MAJOR = 17

    fun hyperOsVersion(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return HYPER_OS.matchEntire(text)?.groupValues?.get(1)
    }

    fun colorOsVersion(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return COLOR_OS.matchEntire(text)?.groupValues?.get(1)
    }

    private fun majorOf(version: String?): Int? =
        version?.substringBefore('.')?.toIntOrNull()

    /** 路由判定。四条分支的顺序就是优先级：小米 → OPPO → 原生 → 普通。 */
    fun decide(i: LiveInputs): LiveSupport {
        val brands = setOf(i.brand.trim().lowercase(), i.manufacturer.trim().lowercase())
            .filter { it.isNotEmpty() }
            .toSet()

        // 无品牌白名单：canPostPromotedNotifications() 为真即「系统支持」—— AOSP 的语义就是系统说了算。
        // 发出去的仍要过 hasPromotableCharacteristics() 的裁决，不存在「假装有胶囊」。
        val promotable = i.sdkInt >= 36 && i.canPostPromoted
        var route = if (promotable) LiveRoute.ANDROID_LIVE else LiveRoute.ORDINARY

        if (brands.any { it in XIAOMI_BRANDS }) {
            val version = hyperOsVersion(i.romVersion) ?: hyperOsVersion(i.buildId)
            if (version == null) {
                return LiveSupport("HyperOS", route, promotable, i.canShowFocus)
            }
            val major = majorOf(version) ?: 0
            if (major >= XIAOMI_MIN_MAJOR && i.focusProtocol >= FOCUS_PROTOCOL_MIN) {
                route = LiveRoute.XIAOMI
            }
            return LiveSupport("HyperOS $version", route, promotable, i.canShowFocus)
        }

        if (brands.any { it in OPLUS_BRANDS }) {
            val raw = i.romVersion?.trim().orEmpty()
            val colorLike = STARTS_COLOR_OS.containsMatchIn(raw) ||
                (!raw.startsWith("OxygenOS", ignoreCase = true) &&
                    (brands.contains("oppo") || i.buildId.contains("(CN01)")))
            val version = if (colorLike) colorOsVersion(raw) else null
            if (version == null) {
                return LiveSupport("ColorOS", route, promotable, null)
            }
            val major = majorOf(version) ?: 0
            if (major >= OPLUS_MIN_MAJOR && promotable) {
                route = LiveRoute.FLUID_CLOUD
            }
            return LiveSupport("ColorOS $version", route, promotable, null)
        }

        return LiveSupport("Android ${i.release}", route, promotable, null)
    }

    /**
     * 设置页那一行状态说明。
     *
     * 把探测结果**直接摊给用户看**，而不是让人困惑「为什么我的手机没有灵动岛」。
     * 文案区分「能显示」与「按普通通知显示」两档，不承诺做不到的事。
     */
    fun describe(s: LiveSupport): String {
        if (s.route == LiveRoute.XIAOMI) {
            return when (s.focusPermission) {
                false -> "本机：${s.system} · 超级岛权限未开启，按普通通知显示"
                null -> "本机：${s.system} · 超级岛权限未知，按普通通知显示"
                true -> "本机：${s.system} · 小米超级岛"
            }
        }
        if (s.route == LiveRoute.FLUID_CLOUD) return "本机：${s.system} · 流体云"
        if (s.route == LiveRoute.ANDROID_LIVE) return "本机：${s.system} · 实时通知"
        return "本机：${s.system} · 只发普通通知"
    }
}
